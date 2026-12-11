package com.foresight.fcms.finance.ledger.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record LedgerView(
        long id,
        String kind,
        LocalDate date,
        String description,
        String category,
        String reference,
        String paymentMode,
        BigDecimal amount,
        long units,
        BigDecimal balance,
        long unitBalance,
        long actorId,
        String actor,
        Long reversalOf,
        Long reversedBy,
        String client,
        Long voucherId,
        Long adjustmentId,
        String voucherKind) {
    public LedgerView(long id, String kind, LocalDate date, String description, String category,
            String reference, String paymentMode, BigDecimal amount, long units, BigDecimal balance,
            long unitBalance, long actorId, String actor, Long reversalOf, Long reversedBy, String client) {
        this(id,kind,date,description,category,reference,paymentMode,amount,units,balance,unitBalance,actorId,
                actor,reversalOf,reversedBy,client,null,null,"");
    }
    public BigDecimal amountIn() { return amount.max(BigDecimal.ZERO); }
    public BigDecimal amountOut() { return amount.negate().max(BigDecimal.ZERO); }
    public long unitsIn() { return Math.max(units, 0); }
    public long unitsOut() { return Math.max(-units, 0); }
    public long unitsBefore() { return Math.subtractExact(unitBalance, units); }
}
