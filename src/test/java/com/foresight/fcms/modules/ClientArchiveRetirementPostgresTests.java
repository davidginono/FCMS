package com.foresight.fcms.modules;

import static org.junit.jupiter.api.Assertions.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.*;

@EnabledIfEnvironmentVariable(named="FCMS_TEST_DB_URL",matches="jdbc:postgresql://127.0.0.1:5432/fcms_codex_verify_.*")
class ClientArchiveRetirementPostgresTests {
    @Test void archivedClientsBecomeInactiveWithoutLosingAnyRecordContractMoneyOrAudit() {
        String schema="archive_retire_"+UUID.randomUUID().toString().replace("-","");
        String url=System.getenv("FCMS_TEST_DB_URL")+"?currentSchema="+schema;
        String username=System.getenv().getOrDefault("FCMS_DB_USERNAME","postgres");
        String password=System.getenv("FCMS_DB_PASSWORD");
        Flyway.configure().dataSource(url,username,password).schemas(schema).defaultSchema(schema).target("43").load().migrate();
        var db=new JdbcTemplate(new DriverManagerDataSource(url,username,password));
        var tables=List.of("saccos","amcos","unions","microfinance_clients","other_clients");
        var originals=new LinkedHashMap<String,List<Map<String,Object>>>();
        var ids=new LinkedHashMap<String,List<Long>>();
        long actor=db.queryForObject("select id from users order by id limit 1",Long.class);
        for(String table:tables) {
            var clients=new ArrayList<Long>();
            for(String state:List.of("ARCHIVED","ACTIVE","INACTIVE")) {
                String name=table.equals("saccos")?"saccos_name":"client_name";
                long id=db.queryForObject("insert into "+table+"("+name+",region,entry_date,expire_date,contract_file,financial_year_id,client_status_id,annual_fee,amount,programmer_cost,training_fee,visible,operational_status,version,updated_at) values (?,'Synthetic','2026-01-01','2026-12-31','retained-synthetic.pdf',1,2,1000.25,475.13,12.34,50.67,?,?,7,'2026-01-01T00:00:00Z') returning id",Long.class,state+" "+table,!state.equals("ARCHIVED"),state.equals("INACTIVE")?"INACTIVE":"ACTIVE");
                clients.add(id);
            }
            ids.put(table,List.copyOf(clients));
            db.update("insert into audit_events(actor_id,action,resource,resource_id,detail) values (?,'client.archive',?,?,'Retained original archive reason')",actor,table,clients.getFirst());
            originals.put(table,retained(db,table));
        }
        var auditBefore=db.queryForList("select * from audit_events order by id");
        var financeBefore=db.queryForList("select * from client_finance_balances order by category,client_id,field");
        var flyway=Flyway.configure().dataSource(url,username,password).schemas(schema).defaultSchema(schema).load();
        flyway.migrate();
        for(String table:tables) {
            assertEquals(originals.get(table),retained(db,table),table);
            var clients=ids.get(table);
            for(int n=0;n<clients.size();n++) {
                assertEquals(n==1?"ACTIVE":"INACTIVE",db.queryForObject("select operational_status from "+table+" where id=?",String.class,clients.get(n)));
                assertEquals(n==0?8L:7L,db.queryForObject("select version from "+table+" where id=?",Long.class,clients.get(n)));
            }
            assertEquals(0,db.queryForObject("select count(*) from information_schema.columns where table_schema=? and table_name=? and column_name='visible'",Integer.class,schema,table));
            var event=db.queryForMap("select actor_id,detail,correlation_id from audit_events where action='client.archive.retired' and resource=? and resource_id=?",table,clients.getFirst());
            assertEquals(actor,((Number)event.get("actor_id")).longValue());
            assertTrue(event.get("detail").toString().contains("operational_status=ACTIVE->INACTIVE"));
            assertEquals("migration-V44",event.get("correlation_id"));
        }
        assertEquals(auditBefore,db.queryForList("select * from audit_events where action<>'client.archive.retired' order by id"));
        assertEquals(financeBefore,db.queryForList("select * from client_finance_balances order by category,client_id,field"));
        assertEquals(List.of("id","saccos_name"),db.queryForList("select column_name from information_schema.columns where table_schema=? and table_name='client_saccos_directory' order by ordinal_position",String.class,schema));
        assertEquals(3,db.queryForObject("select count(*) from client_saccos_directory",Integer.class));
        assertEquals(0,db.queryForObject("select count(*) from pg_indexes where schemaname=? and indexdef like '%visible%'",Integer.class,schema));
        int auditCount=db.queryForObject("select count(*) from audit_events",Integer.class);
        flyway.migrate();
        assertEquals(auditCount,db.queryForObject("select count(*) from audit_events",Integer.class));
        tables.forEach(table->assertEquals(originals.get(table),retained(db,table)));
    }

    private List<Map<String,Object>> retained(JdbcTemplate db,String table) {
        return db.queryForList("select to_jsonb(c)-'visible'-'operational_status'-'version'-'updated_at' as client from "+table+" c order by id");
    }
}
