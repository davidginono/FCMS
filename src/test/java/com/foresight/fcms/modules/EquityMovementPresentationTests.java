package com.foresight.fcms.modules;

import com.foresight.fcms.accounting.dto.EquityReporting.*;
import com.foresight.fcms.accounting.service.EquityMatrixCalculator;
import com.foresight.fcms.accounting.service.StatementService.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class EquityMovementPresentationTests {
    @Test void namedRowsFollowMicrofinanceOrderAndRetainOffsettingMovements() {
        var zero=new BigDecimal("0.00");
        var ten=new BigDecimal("10.00");
        var balance=new TrialRow(1,"311001","Capital","EQUITY",zero,ten,ten,zero,zero);
        var setup=new Setup(List.of(new Component("Capital","",List.of(1L),false)));
        var movements=List.of(
                new Movement(1,Category.TRANSFER,false,ten,ten,"custom-2-0","Zulu",""),
                new Movement(1,Category.TRANSFER,false,ten,ten,"custom-9-0","Alpha",""),
                new Movement(1,Category.TRANSFER,true,ten,ten,"custom-1-0","Prior only",""));
        var matrix=EquityMatrixCalculator.calculate(List.of(new ComparedAccount(balance,balance)),movements,setup,true,List.of());
        assertEquals(List.of("opening","profit","custom-9-0","custom-2-0","closing"),matrix.current().stream().map(MatrixRow::key).toList());
        assertEquals(List.of("opening","profit","custom-1-0","closing"),matrix.previous().stream().map(MatrixRow::key).toList());
        assertEquals("Alpha",matrix.current().get(2).name());
        assertEquals(0,matrix.current().get(2).total().signum());
        assertTrue(matrix.checks().isEmpty());
    }
}
