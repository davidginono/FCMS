package com.foresight.fcms.client;

import static org.junit.jupiter.api.Assertions.*;
import com.foresight.fcms.client.saccos.model.Saccos;
import com.foresight.fcms.client.saccos.dto.SaccosRowDto;
import com.foresight.fcms.client.saccos.dto.SaccosForm;
import java.math.BigDecimal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ClientSettlementTests {
    @ParameterizedTest
    @CsvSource({"475,25,500", "950,50,0", "0,50,950"})
    void withholdingSettlesAnnualFeesWithoutIncreasingCash(String cash,String tax,String remaining) {
        var client=new Saccos();
        var form=new SaccosForm();
        form.setAnnualFee(new BigDecimal("1000"));
        form.setAmount(new BigDecimal(cash));
        form.setWithholdingTax(new BigDecimal(tax));
        client.apply(form,null,null,null);
        var row=SaccosRowDto.from(client);
        assertEquals(0,new BigDecimal(remaining).compareTo(client.getAmountRemaining()));
        assertEquals(0,new BigDecimal(remaining).compareTo(row.amountRemaining()));
        assertEquals(0,new BigDecimal(cash).compareTo(row.amount()));
        assertEquals(0,new BigDecimal(tax).compareTo(row.withholdingTax()));
    }
}
