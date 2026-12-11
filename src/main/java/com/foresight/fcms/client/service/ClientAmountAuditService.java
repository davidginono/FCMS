package com.foresight.fcms.client.service;

import com.foresight.fcms.audit.service.AuditService;
import com.foresight.fcms.auth.service.AccessService;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.jdbc.support.JdbcUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;

/** Audit of editable client register amounts; it never creates accounting entries. */
@Service
public class ClientAmountAuditService {
    private static final Set<String> FIELDS=Set.of("annualFee","amount","withholdingTax","commission",
            "programmerCost","systemInstallFee","trainingFee","androidFee","androidCost",
            "systemReinstallFee","bulkSmsFee","hostingFee","essFee","cloudBackupFee","cloudBackupCost");
    private final AuditService audit;
    private final AccessService access;
    public ClientAmountAuditService(AuditService audit,AccessService access){this.audit=audit;this.access=access;}

    public Map<String,BigDecimal> snapshot(Object bean) {
        var properties=new BeanWrapperImpl(bean);var values=new TreeMap<String,BigDecimal>();
        for(var field:FIELDS)if(properties.isReadableProperty(field)) {
            var value=(BigDecimal)properties.getPropertyValue(field);
            values.put(field,value==null?BigDecimal.ZERO:value);
        }
        return Map.copyOf(values);
    }

    public Map<String,BigDecimal> snapshot(Map<String,?> columns) {
        var values=new TreeMap<String,BigDecimal>();
        columns.forEach((column,value)->{
            String field=JdbcUtils.convertUnderscoreNameToPropertyName(column);
            if(FIELDS.contains(field)&&value instanceof BigDecimal amount)values.put(field,amount);
        });
        return Map.copyOf(values);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void record(String table,long id,long version,Map<String,BigDecimal> before,Map<String,BigDecimal> after) {
        var actor=access.require("client.write");
        if(!Set.of("saccos","amcos","unions","microfinance_clients","other_clients").contains(table))throw new IllegalArgumentException("error.invalid");
        after.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry->{
            var previous=before.get(entry.getKey());
            if(previous!=null&&previous.compareTo(entry.getValue())!=0)
                audit.record(actor.id(),"client.amount.update",table,id,"Client edit; version="+version+"; field="+entry.getKey()+"; before="+previous.toPlainString()+"; after="+entry.getValue().toPlainString());
        });
    }
}
