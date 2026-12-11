package com.foresight.fcms.accounting.service;

import com.foresight.fcms.accounting.dto.AccountingViews.Journal;
import com.foresight.fcms.accounting.view.AmountInWords;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Service
public class JournalDocumentService {
    private final JdbcTemplate db;
    private final JournalService journals;
    private final VoucherService vouchers;
    private final EquityReportingService equity;

    public JournalDocumentService(JdbcTemplate db, JournalService journals,VoucherService vouchers,EquityReportingService equity) {
        this.db = db;
        this.journals = journals;this.vouchers=vouchers;
        this.equity=equity;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VoucherDocument document(long id, Locale locale) {
        var journal = journals.find(id);
        var values =
                db.queryForMap(
                        "select j.posted_at,coalesce((select sum(l.debit-l.credit) from gl_lines l"
                            + " join gl_accounts a on a.id=l.account_id where l.journal_id=j.id and"
                            + " a.cash_account),0) cash_delta from gl_journals j where j.id=?",
                        id);
        var cash = (BigDecimal) values.get("cash_delta");
        var total =
                switch (journal.kind()) {
                    case "RECEIPT" -> cash;
                    case "PAYMENT" -> cash.negate();
                    default -> journal.total();
                };
        var posted = values.get("posted_at");
        Instant at = posted == null ? null : ((java.sql.Timestamp) posted).toInstant();
        var cashIds =
                db.queryForList(
                        "select distinct a.id from gl_accounts a join gl_lines l on"
                            + " l.account_id=a.id where l.journal_id=? and a.cash_account",
                        Long.class,
                        id);
        // Signed counter-entries reconcile to cash movement, including non-cash adjustments.
        var receiptItems =
                journal.lines().stream()
                        .filter(line -> !cashIds.contains(line.accountId()))
                        .map(
                                line ->
                                        new ReceiptItem(
                                                line.accountCode()
                                                        + " - "
                                                        + line.accountName()
                                                        + (line.description().isBlank()
                                                                ? ""
                                                                : "\n" + line.description()),
                                                line.credit().subtract(line.debit())))
                        .toList();
        var moneyAccounts =
                journal.lines().stream()
                        .filter(line -> cashIds.contains(line.accountId()))
                        .map(line -> line.accountCode() + " - " + line.accountName())
                        .distinct()
                        .toList();
        var header=vouchers.header(id).orElse(null);
        var transactions=header==null?List.<VoucherService.Row>of():vouchers.rows(id);
        if(header!=null) {
            var allocations=new java.util.HashMap<Integer,String>();
            db.query("""
                select s.ordinal,case when ? then f.name_sw else f.name_en end
                from gl_service_voucher_rows s join fcms_catalog_fields f on f.id=s.financial_field_id
                where s.journal_id=? order by s.ordinal limit 50
                """,(org.springframework.jdbc.core.RowCallbackHandler)r->allocations.put(r.getInt(1),r.getString(2)),
                "sw".equals(locale.getLanguage()),id);
            if(!allocations.isEmpty()) transactions=transactions.stream().map(row->{
                var allocation=allocations.get(row.ordinal());
                if(allocation==null) return row;
                return new VoucherService.Row(row.ordinal(),row.mappingId(),row.transactionName(),row.component(),
                        row.description()+"\n"+allocation,row.amount(),row.debit(),row.credit(),row.entries(),row.activityId(),row.activityName());
            }).toList();
            receiptItems=transactions.stream().map(r->new ReceiptItem(r.description(),r.amount())).toList();
        }
        return new VoucherDocument(
                journal,
                total,
                AmountInWords.amountInWords(total, locale),
                at,
                receiptItems,
                moneyAccounts,header,transactions,equity.captured(id));
    }

    public record ReceiptItem(String particulars, BigDecimal amount) {}

    public record VoucherDocument(
            Journal journal,
            BigDecimal amount,
            String words,
            Instant postedAt,
            List<ReceiptItem> receiptItems,
            List<String> moneyAccounts,VoucherService.Header header,List<VoucherService.Row> transactions,
            com.foresight.fcms.accounting.dto.EquityReporting.Classification equity) {
        public VoucherDocument(Journal journal,BigDecimal amount,String words,Instant postedAt,List<ReceiptItem> receiptItems,List<String> moneyAccounts,VoucherService.Header header,List<VoucherService.Row> transactions) {
            this(journal,amount,words,postedAt,receiptItems,moneyAccounts,header,transactions,null);
        }
        public VoucherDocument(Journal journal,BigDecimal amount,String words,Instant postedAt,List<ReceiptItem> receiptItems,List<String> moneyAccounts) {
            this(journal,amount,words,postedAt,receiptItems,moneyAccounts,null,List.of());
        }
    }
}
