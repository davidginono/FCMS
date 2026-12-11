package com.foresight.fcms.accounting.service;

import com.foresight.fcms.accounting.dto.VoucherForm;
import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.shared.validation.FieldValidationException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ServiceVoucherService {
    public record Year(long id, String label) {}
    public record Balance(BigDecimal expected, BigDecimal received) {
        public BigDecimal getOutstanding() { return expected.subtract(received); }
        public BigDecimal outstanding() { return getOutstanding(); }
    }
    public record ServiceRow(int ordinal, long activityId, String operation, Long financialYearId,
            Long receivableAccountId, long units, Balance balance,Long financialFieldId,Long incomeFieldId) {}
    private record Charge(long activity,long year) {}
    private record Control(long service,long account) {}
    private record Activity(String mode, Long accountId) {}

    private final JdbcTemplate db;
    private final AccessService access;

    public ServiceVoucherService(JdbcTemplate db, AccessService access) {
        this.db = db;
        this.access = access;
    }

    @Transactional(readOnly=true)
    public String annualActivityIds() {
        access.require("accounting.write");
        return db.queryForList("select id::text from gl_activities where active and client_mode='FEE' and id not in (select activity_id from fcms_service_activities) order by id limit 200",String.class)
                .stream().collect(java.util.stream.Collectors.joining(","));
    }

    @Transactional(readOnly=true)
    public String smsActivityIds() {
        access.require("accounting.write");
        return db.queryForList("select id::text from gl_activities where active and client_mode='SMS' order by id limit 200",String.class)
                .stream().collect(java.util.stream.Collectors.joining(","));
    }

    @Transactional(readOnly = true)
    public List<Year> years() {
        access.require("accounting.write");
        return db.query("select id,fyear from financial_year order by fyear desc limit 150",
                (r, n) -> new Year(r.getLong(1), r.getString(2)));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<ServiceRow> resolve(String kind, VoucherForm form, List<VoucherService.Row> rows) {
        var activityIds = rows.stream().map(VoucherService.Row::activityId)
                .filter(Objects::nonNull).distinct().toArray(Long[]::new);
        if (activityIds.length == 0) {
            for (int i = 0; i < rows.size(); i++) {
                if (form.getRows().get(i).getSmsUnits() != 0)
                    throw new FieldValidationException("error.invalid", "rows[" + i + "].smsUnits");
            }
            return List.of();
        }
        var activities = new HashMap<Long, Activity>();
        db.query("select id,client_mode,receivable_account_id from gl_activities where id=any(?)",
                (org.springframework.jdbc.core.RowCallbackHandler) r -> activities.put(r.getLong(1),
                        new Activity(r.getString(2), r.getObject(3, Long.class))), (Object) activityIds);
        var services=new HashMap<Long,Long>();
        db.query("select activity_id,service_id from fcms_service_activities where activity_id=any(?)",
                (org.springframework.jdbc.core.RowCallbackHandler)r->services.put(r.getLong(1),r.getLong(2)),(Object)activityIds);
        var eligible=new java.util.HashSet<Long>(db.queryForList("""
                select s.service_id from fcms_service_types s join fcms_catalog t on t.id=s.type_id
                join fcms_catalog d on d.id=s.service_id where t.slug=split_part(?,':',1) and t.active and d.active and s.service_id=any(?)
                """,Long.class,form.getClientKey(),services.values().toArray(Long[]::new)));
        boolean creditEligible=activities.values().stream().anyMatch(a->"CREDIT".equals(a.mode()))
                && Boolean.TRUE.equals(db.queryForObject("""
                    select exists(select 1 from fcms_service_types st join fcms_catalog t on t.id=st.type_id
                    join fcms_catalog s on s.id=st.service_id where t.slug=split_part(?,':',1) and t.active and s.active)
                    """,Boolean.class,form.getClientKey()));
        Long year=form.getFinancialYearId();
        boolean validYear=year!=null && Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from financial_year where id=?)",Boolean.class,year));
        var accountIds = rows.stream().filter(r -> r.mappingId() != null)
                .flatMap(r -> java.util.stream.Stream.of(r.debit().id(), r.credit().id())).distinct().toArray(Long[]::new);
        var accountClasses = new HashMap<Long, String>();
        if (accountIds.length > 0) db.query("select id,classification from gl_accounts where id=any(?)",
                (org.springframework.jdbc.core.RowCallbackHandler) r -> accountClasses.put(r.getLong(1), r.getString(2)),
                (Object) accountIds);

        var balances=new HashMap<Charge,Balance>();
        if(validYear) balances(activityIds,year,form.getClientKey(),form.getDate()).forEach((id,b)->balances.put(new Charge(id,year),b));
        var fields=new HashMap<Control,Long>();
        var outstanding=new HashMap<Control,Balance>();
        var applied=new HashMap<Control,BigDecimal>();
        if(!services.isEmpty()) {
            Long[] selected=services.values().stream().distinct().sorted().toArray(Long[]::new);
            db.query("""
                select f.catalog_id,f.account_id,f.id from fcms_catalog_fields f
                where f.catalog_id=any(?) and f.scope='SERVICE' and f.retired is null
                order by f.catalog_id,f.id for share
                """,(org.springframework.jdbc.core.RowCallbackHandler) r->fields.put(new Control(r.getLong(1),r.getLong(2)),r.getLong(3)),(Object)selected);
            db.query("""
                select service_id,case when operation='CHARGE' then debit_account_id else credit_account_id end,
                    sum(case when operation='CHARGE' then amount else 0 end),
                    sum(case when operation='CHARGE' then 0 else amount end)
                from fcms_service_movements where service_id=any(?) and client_key=? and effective_date<=?
                 and operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT') group by 1,2
                """,(org.springframework.jdbc.core.RowCallbackHandler) r->outstanding.put(new Control(r.getLong(1),r.getLong(2)),
                    new Balance(r.getBigDecimal(3),r.getBigDecimal(4))),selected,form.getClientKey(),form.getDate());
        }
        var running=new HashMap<Charge,BigDecimal>();
        var result = new ArrayList<ServiceRow>();
        for (var row : rows) {
            var activity = activities.get(row.activityId());
            var submitted = form.getRows().get(row.ordinal() - 1);
            String field = "rows[" + (row.ordinal() - 1) + "]";
            Long service=services.get(row.activityId());
            if(service!=null) {

                if(form.getClientKey().isBlank()) throw new FieldValidationException("error.required","clientKey");
                if(submitted.getSmsUnits()!=0) throw new FieldValidationException("error.invalid",field+".smsUnits");
                long debit=row.debit().id(), credit=row.credit().id();
                boolean cost=kind.equals("PAYMENT");
                boolean charge=kind.equals("JOURNAL") && "INCOME".equals(accountClasses.get(credit));
                boolean apply=kind.equals("JOURNAL") && "LIABILITY".equals(accountClasses.get(debit));
                var key=new Control(service,cost||charge?debit:credit);
                Long fieldId=fields.get(key);
                Long income=charge?fields.get(new Control(service,credit)):null;
                if(fieldId==null || (charge && income==null) || !(cost?"EXPENSE":"ASSET").equals(accountClasses.get(key.account()))
                        || !(cost || charge || apply || kind.equals("RECEIPT")))
                    throw new FieldValidationException("catalog.accountMismatch",field+".mappingId");
                var balance=outstanding.getOrDefault(key,new Balance(BigDecimal.ZERO,BigDecimal.ZERO));
                if((charge || cost) && !eligible.contains(service)) throw new FieldValidationException("catalog.ineligible","clientKey");
                if(!charge && !cost && applied.merge(key,row.amount(),BigDecimal::add).compareTo(balance.outstanding())>0)
                    throw new FieldValidationException("service.error.outstanding",field+".amount");
                result.add(new ServiceRow(row.ordinal(),row.activityId(),cost?"COST":charge?"CHARGE":apply?"APPLY_CREDIT":"SETTLEMENT",
                        null,cost?null:key.account(),0,cost?null:balance,fieldId,income));
                continue;
            }
            if (activity == null || activity.mode().equals("NONE")) {
                if (submitted.getSmsUnits() != 0) throw new FieldValidationException("error.invalid", field + ".smsUnits");
                continue;
            }
            boolean clientRequired = !activity.mode().equals("SMS") || kind.equals("RECEIPT");
            boolean ordinary=form.getClientKey().matches("(saccos|amcos|unions|microfinance):[1-9][0-9]{0,17}");
            if(clientRequired && (form.getClientKey().isBlank() || service==null && !ordinary
                    && !(activity.mode().equals("CREDIT") && creditEligible)))
                throw new FieldValidationException("error.required","clientKey");
            if (activity.mode().equals("CLIENT")) continue;
            if (submitted.getSmsUnits() != 0 && !activity.mode().equals("SMS"))
                throw new FieldValidationException("error.invalid", field + ".smsUnits");
            String operation;
            Balance balance = null;
            switch (activity.mode()) {
                case "FEE" -> {
                    if(!validYear) throw new FieldValidationException("error.required","financialYearId");
                    var charge=new Charge(row.activityId(),year);
                    balance=balances.get(charge);
                    if (kind.equals("JOURNAL") && Objects.equals(activity.accountId(), row.debit().id())
                            && java.util.Set.of("INCOME", "LIABILITY").contains(accountClasses.get(row.credit().id()))) {
                        operation = "CHARGE";
                        if (balance != null || running.putIfAbsent(charge, row.amount()) != null)
                            throw new FieldValidationException("service.error.duplicateFee", field + ".amount");
                    } else if ((kind.equals("RECEIPT") || kind.equals("JOURNAL") && "LIABILITY".equals(accountClasses.get(row.debit().id()))) && Objects.equals(activity.accountId(), row.credit().id())) {
                        operation = kind.equals("RECEIPT")?"SETTLEMENT":"APPLY_CREDIT";
                        var allocated = running.merge(charge, row.amount(), BigDecimal::add);
                        if (balance == null || allocated.compareTo(balance.outstanding()) > 0)
                            throw new FieldValidationException("service.error.outstanding", field + ".amount");
                    } else {
                        throw new FieldValidationException("voucher.error.mapping", field + ".mappingId");
                    }
                }
                case "COST" -> {

                    if (!kind.equals("PAYMENT") || !"EXPENSE".equals(accountClasses.get(row.debit().id())))
                        throw new FieldValidationException("voucher.error.mapping", field + ".mappingId");
                    operation = "COST";
                }
                case "CREDIT" -> {
                    if (!kind.equals("RECEIPT") || !"LIABILITY".equals(accountClasses.get(row.credit().id())))
                        throw new FieldValidationException("voucher.error.mapping", field + ".mappingId");
                    operation = "CREDIT";
                }
                case "SMS" -> {
                    if (kind.equals("JOURNAL"))
                        throw new FieldValidationException("voucher.error.mapping", field + ".mappingId");
                    operation = kind.equals("PAYMENT") ? "SMS_IN" : "SMS_OUT";
                }
                default -> throw new FieldValidationException("voucher.error.mapping", field + ".mappingId");
            }
            result.add(new ServiceRow(row.ordinal(), row.activityId(), operation,
                    activity.mode().equals("FEE") ? year : null, activity.accountId(), submitted.getSmsUnits(), balance,null,null));
        }
        return List.copyOf(result);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void capture(long journal, String clientKey, List<ServiceRow> rows) {
        if (rows.isEmpty()) return;
        db.batchUpdate("""
                insert into gl_service_voucher_rows
                    (journal_id,ordinal,activity_id,client_key,operation,financial_year_id,receivable_account_id,units,financial_field_id,income_field_id)
                values (?,?,?,?,?,?,?,?,?,?)
                """, rows.stream().map(r -> new Object[]{journal,r.ordinal(),r.activityId(),clientKey,r.operation(),
                        r.financialYearId(),r.receivableAccountId(),r.units(),r.financialFieldId(),r.incomeFieldId()}).toList());
    }

    @Transactional(readOnly = true)
    public Map<Long, Balance> openBalances(java.util.Collection<Long> activities, long year, String client, LocalDate asOf) {
        access.require("accounting.write");
        if (activities.isEmpty() || activities.size()>50 || year<=0 || asOf == null)
            throw new IllegalArgumentException("error.invalid");
        return balances(activities.stream().distinct().toArray(Long[]::new),year,client,asOf);
    }

    private Map<Long, Balance> balances(Long[] activities, long year, String client, LocalDate asOf) {
        var result = new HashMap<Long, Balance>();
        db.query("""
                select activity_id,sum(expected),sum(received)
                from gl_service_fee_movements
                where activity_id=any(?) and financial_year_id=? and client_key=? and effective_date<=? and activity_id not in (select activity_id from fcms_service_activities)
                group by activity_id having sum(expected)>0
                """, (org.springframework.jdbc.core.RowCallbackHandler) r ->
                result.put(r.getLong(1), new Balance(r.getBigDecimal(2), r.getBigDecimal(3))),
                (Object) activities, year, client, asOf);
        return result;
    }
}
