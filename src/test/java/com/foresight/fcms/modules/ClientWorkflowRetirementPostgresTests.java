package com.foresight.fcms.modules;

import static org.junit.jupiter.api.Assertions.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@EnabledIfEnvironmentVariable(named="FCMS_TEST_DB_URL",matches="jdbc:postgresql://127.0.0.1:5432/fcms_codex_verify_.*")
class ClientWorkflowRetirementPostgresTests {
    @Test void retirementPreservesPostedEvidenceCancelsPendingGroupsAndRestoresOrdinaryEdits() {
        String schema="client_retire_"+UUID.randomUUID().toString().replace("-","");
        String url=System.getenv("FCMS_TEST_DB_URL")+"?currentSchema="+schema;
        String user=System.getenv().getOrDefault("FCMS_DB_USERNAME","postgres"),password=System.getenv("FCMS_DB_PASSWORD");
        Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).target("40").load().migrate();
        var source=new DriverManagerDataSource(url,user,password);var db=new JdbcTemplate(source);
        long client=db.queryForObject("insert into saccos(saccos_name,region,annual_fee,amount,financial_year_id) select 'Synthetic historical client','Synthetic',1000.25,475.13,id from financial_year order by id limit 1 returning id",Long.class);
        Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).target("41").load().migrate();
        long maker=db.queryForObject("select id from users where email='admin@fcms.local'",Long.class);
        db.update("insert into user_claim_denials(user_id,claim) values (?,'client.finance.write')",maker);
        long checker=db.queryForObject("insert into users(first_name,last_name,email,password,status_id,role_id) select 'Synthetic','Checker','retirement-checker@test.invalid',password,1,1 from users where id=? returning id",Long.class,maker);
        long allocation=db.queryForObject("insert into gl_client_finance_mappings(category,field,transaction_id,maker_id,reason) select 'saccos','CASH',id,?,'Original allocation evidence' from gl_transactions order by id limit 1 returning id",Long.class,maker);
        db.update("update gl_client_finance_mappings set state='APPROVED',checker_id=?,review_reason='Original independent approval',reviewed_at=current_timestamp,version=version+1 where id=?",checker,allocation);
        var allocationBefore=db.queryForMap("select * from gl_client_finance_mappings where id=?",allocation);
        AccountingHistoryFixtures.books(db,LocalDate.of(2026,1,1),"ZERO","admin@fcms.local","retirement-checker@test.invalid");
        long period=AccountingHistoryFixtures.period(db,"Synthetic retirement",LocalDate.of(2026,1,1),LocalDate.of(2026,12,31),"admin@fcms.local");
        account(db,"510000","500000",2,"INCOME","CREDIT",maker);account(db,"511000","510000",3,"INCOME","CREDIT",maker);
        long income=account(db,"511001","511000",4,"INCOME","CREDIT",maker),tax=account(db,"111001","111000",4,"ASSET","DEBIT",maker);
        var tx=new TransactionTemplate(new JdbcTransactionManager(source));
        long posted=tx.execute(status->{
            long operation=operation(db,client,maker,"RECEIPT",new BigDecimal("25.12"));
            long journal=journal(db,operation,maker,period,tax,income,new BigDecimal("25.12"));
            db.update("insert into gl_client_finance_lines(operation_id,field,amount) values (?,'WHT',25.12)",operation);
            db.queryForObject("select set_config('fcms.client_finance_write','on',true)",String.class);
            db.update("update saccos set withholding_tax=25.12 where id=?",client);
            db.update("update client_finance_balances set current_amount=current_amount+25.12 where category='saccos' and client_id=? and field='WHT'",client);
            db.update("insert into client_finance_applications(operation_id,category,client_id) values (?,'saccos',?)",operation,client);
            db.update("insert into client_finance_application_lines values (?,'WHT',25.12)",operation);
            db.update("update gl_journals set state='POSTED',checker_id=?,review_comment='Independent synthetic review',posted_at=current_timestamp,version=version+1 where id=?",checker,journal);
            db.update("update gl_client_finance_operations set state='POSTED',checker_id=?,review_reason='Independent synthetic review',posted_at=current_timestamp,version=version+1 where id=?",checker,operation);
            return journal;
        });
        long pending=tx.execute(status->{long operation=operation(db,client,maker,"FEE",BigDecimal.ZERO);return journal(db,operation,maker,period,tax,income,new BigDecimal("10.00"));});
        var postedBefore=db.queryForMap("select * from gl_journals where id=?",posted);
        var linesBefore=db.queryForList("select * from gl_lines order by id");
        var balancesBefore=db.queryForList("select * from client_finance_balances order by category,client_id,field");
        var flyway=Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).load();flyway.migrate();
        assertEquals(postedBefore,db.queryForMap("select * from gl_journals where id=?",posted));
        assertEquals(linesBefore,db.queryForList("select * from gl_lines order by id"));
        assertEquals(balancesBefore,db.queryForList("select * from client_finance_balances order by category,client_id,field"));
        var allocationAfter=db.queryForMap("select * from gl_client_finance_mappings where id=?",allocation);
        for(var column:allocationBefore.entrySet())assertEquals(column.getValue(),allocationAfter.get(column.getKey()),column.getKey());
        assertNotNull(allocationAfter.get("request_key"));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("delete from gl_client_finance_mappings where id=?",allocation));
        assertEquals("CANCELLED",db.queryForObject("select state from gl_journals where id=?",String.class,pending));
        assertEquals(2,db.queryForObject("select count(*) from gl_retired_source_journals",Integer.class));
        assertEquals(1,db.queryForObject("select count(*) from audit_events where action='client.finance.retired'",Integer.class));
        assertEquals(0,db.queryForObject("select count(*) from claims where name like 'client.finance.%'",Integer.class));
        assertEquals(0,db.queryForObject("select count(*) from user_claim_denials where claim like 'client.finance.%'",Integer.class));
        assertEquals(new BigDecimal("475.13"),db.queryForObject("select amount from saccos where id=?",BigDecimal.class,client));
        db.update("update saccos set amount=500.13,annual_fee=1100.25 where id=?",client);
        assertEquals(new BigDecimal("500.13"),db.queryForObject("select amount from saccos where id=?",BigDecimal.class,client));
        for(String table:List.of("client_finance_balances","gl_client_finance_operations","gl_client_finance_policies"))
            assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("delete from "+table));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("update gl_journals set state='DRAFT' where id=?",pending));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("insert into gl_journals(kind,reference,description,evidence_reference,effective_date,period_id,cash_flow,state,maker_id,request_key,payload_hash,reverses_id) values ('REVERSAL','retired','Synthetic','Synthetic','2026-11-01',?,'NONE','DRAFT',?,?,'retired',?)",period,checker,UUID.randomUUID(),posted));
        int journals=db.queryForObject("select count(*) from gl_journals",Integer.class);flyway.migrate();assertEquals(journals,db.queryForObject("select count(*) from gl_journals",Integer.class));
        assertEquals("ACTIVE",db.queryForObject("insert into other_clients(client_name,region) values ('Synthetic other','Synthetic') returning operational_status",String.class));
    }
    long account(JdbcTemplate db,String code,String parent,int depth,String classification,String normal,long maker) {
        var existing=db.queryForList("select id from gl_accounts where code=?",Long.class,code);if(!existing.isEmpty())return existing.getFirst();
        return db.queryForObject("insert into gl_accounts(code,name,classification,normal_balance,depth,parent_id,cash_account,created_by) select ?,'Synthetic retirement account',?,?,?,id,false,? from gl_accounts where code=? returning id",Long.class,code,classification,normal,depth,maker,parent);
    }
    long operation(JdbcTemplate db,long client,long maker,String kind,BigDecimal wht) {
        return db.queryForObject("insert into gl_client_finance_operations(category,client_id,client_name,kind,capture_kind,effective_date,reference,evidence,reason,maker_id,policy_id,review_required,request_key,payload_hash,balance_version,wht_movement) select 'saccos',?,'Synthetic historical client',?,?,'2026-11-01',?,'Synthetic','Synthetic',?,id,true,?,'"+"0".repeat(64)+"',0,? from gl_client_finance_policies order by id limit 1 returning id",Long.class,client,kind,kind,"RET-"+UUID.randomUUID(),maker,UUID.randomUUID(),wht);
    }
    long journal(JdbcTemplate db,long operation,long maker,long period,long debit,long credit,BigDecimal amount) {
        long id=db.queryForObject("insert into gl_journals(kind,reference,description,evidence_reference,effective_date,period_id,cash_flow,state,maker_id,request_key,payload_hash) values ('JOURNAL',?,'Synthetic retirement','Synthetic','2026-11-01',?,'NONE','DRAFT',?,?,'retirement') returning id",Long.class,"RET-"+UUID.randomUUID(),period,maker,UUID.randomUUID());
        for(var entry:List.of(Map.entry(debit,true),Map.entry(credit,false)))db.update("insert into gl_lines(journal_id,line_number,account_id,account_code,account_name,debit,credit,description) select ?,?,id,code,name,?,?,'Synthetic' from gl_accounts where id=?",id,entry.getValue()?1:2,entry.getValue()?amount:BigDecimal.ZERO,entry.getValue()?BigDecimal.ZERO:amount,entry.getKey());
        db.update("update gl_journals set state='SUBMITTED',version=version+1 where id=?",id);
        db.update("insert into gl_client_finance_journals(operation_id,journal_id) values (?,?)",operation,id);return id;
    }
}
