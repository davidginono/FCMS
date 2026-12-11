package com.foresight.fcms.report.service;

import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.auth.service.AuthRateLimitService;
import com.foresight.fcms.client.service.ClientProfileService;
import com.foresight.fcms.shared.dto.ChoicePage;
import com.foresight.fcms.shared.dto.RegisterPage;
import com.foresight.fcms.shared.dto.RegisterQuery;
import com.foresight.fcms.shared.time.ApplicationCalendar;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
public class ServiceCollectionReport {
    public record Query(Long serviceId,LocalDate asOf,String type,String region,String status,String clientKey,int page) {
        public Query {
            if(asOf==null) asOf=ApplicationCalendar.today();
            type=Objects.toString(type,"").strip();
            region=Objects.toString(region,"").strip();
            clientKey=Objects.toString(clientKey,"").strip();
            status=Objects.toString(status,"");
            if(serviceId==null || serviceId<1 || asOf.getYear()<1 || asOf.getYear()>9999 || type.length()>32
                    || region.length()>160 || clientKey.length()>60 || page<0 || page>10000
                    || !Set.of("","paidStatus","partialStatus","unpaidStatus").contains(status))
                throw new IllegalArgumentException("error.invalid");
        }
    }
    public record Setup(long id,String name,String types,String mainFees,String issue) {
        public boolean ready(){return issue.isEmpty();}
    }
    public record Choice(String id,String name) {}
    public record Options(Setup service,List<Choice> types,List<Choice> regions,List<Choice> clients) {}
    public record Fee(long id,String name,boolean main) {}
    public record Amount(BigDecimal billed,BigDecimal paid) {
        public BigDecimal outstanding(){return billed.subtract(paid);}
    }
    public record Client(String key,String number,String name,String status,List<Amount> amounts) {}
    public record Result(Query query,String serviceLabel,List<Fee> fees,List<Client> rows,List<Amount> totals,
                         boolean next,boolean journalAccess,String typeLabel,String clientLabel) {}
    public record Movement(LocalDate date,String reference,String account,String operation,BigDecimal amount,
                           long journal,String route,String client) {}
    public static final class RequestLimitExceeded extends RuntimeException {}
    public static final class SetupRequired extends RuntimeException {}
    private final NamedParameterJdbcTemplate db;
    private final AccessService access;
    private final AuthRateLimitService limits;

    public ServiceCollectionReport(NamedParameterJdbcTemplate db,AccessService access,AuthRateLimitService limits) {
        this.db=db; this.access=access; this.limits=limits;
    }

    private void authorize(boolean export) {
        var actor=access.require("accounting.report");
        actor.require("client.read");
        if(export) actor.require("client.export");
        if(!limits.allow((export?"service-report-export:":"service-report-read:")+actor.id(),export?60:600))
            throw new RequestLimitExceeded();
    }

    private static final String SETUPS="""
        select s.id,case when :sw then s.name_sw else s.name_en end as name,
          t.types,f.main_fees,case when t.types is null then 'missingTypes'
          when f.fees=0 then 'missingFees' when f.main_fees is null then 'missingMain' else '' end as issue
        from fcms_catalog s
        cross join lateral (
          select string_agg(case when :sw then c.name_sw else c.name_en end, ', ' order by c.id) types
          from fcms_service_types st join fcms_catalog c on c.id=st.type_id where st.service_id=s.id
        ) t
        cross join lateral (
          select count(*) fees,string_agg(case when :sw then x.name_sw else x.name_en end, ', '
            order by x.position_no,x.id) filter(where x.main_fee) main_fees
          from fcms_catalog_fields x where x.catalog_id=s.id and x.retired is null and x.fee_receivable
        ) f where s.kind='SERVICE'
        """;
    private static Setup setup(java.sql.ResultSet r,int i) throws java.sql.SQLException {
        return new Setup(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5));
    }
    private Setup find(long id,Locale locale) {
        return db.query(SETUPS+" and s.id=:id",Map.of("id",id,"sw","sw".equals(locale.getLanguage())),
                ServiceCollectionReport::setup).stream().findFirst().orElseThrow(()->new IllegalArgumentException("error.invalid"));
    }
    public RegisterPage<Setup> list(RegisterQuery q,Locale locale) {
        authorize(false);
        String order=q.order(Map.of("name","name","types","types","mainFees","main_fees","status","issue"));
        var params=Map.of("sw","sw".equals(locale.getLanguage()),"search",q.pattern(),"limit",q.getSize()+1,"offset",q.offset());
        return RegisterPage.of(db.query("select * from ("+SETUPS+") r where lower(concat_ws(' ',name,types,main_fees)) "
                +"like :search escape '!' order by "+order+" limit :limit offset :offset",params,ServiceCollectionReport::setup),q);
    }

    // Start from the registered client types, including clients that have never had a voucher.
    private static final String ELIGIBLE="""
        select p.client_key,p.client_number,coalesce(nullif(trim(p.name),''),p.client_number) client_name,
               trim(p.region) region,p.category
        from fcms_service_types st join fcms_catalog t on t.id=st.type_id
        join client_profile_directory p on p.category=t.slug where st.service_id=:service
        """;
    private static MapSqlParameterSource parameters(Query q,Locale locale) {
        return new MapSqlParameterSource().addValue("service",q.serviceId()).addValue("sw","sw".equals(locale.getLanguage()))
                .addValue("asOf",q.asOf()).addValue("type",q.type()).addValue("region",q.region())
                .addValue("client",q.clientKey()).addValue("status",q.status());
    }
    public ChoicePage<Choice> choices(long id,String kind,String search,int page) {
        authorize(false);
        if(id<1 || page<0 || page>10000 || search.length()>100 || !Set.of("client","region").contains(kind))
            throw new IllegalArgumentException("error.invalid");
        return choices(id,kind,search,page,"");
    }
    private ChoicePage<Choice> choices(long id,String kind,String search,int page,String selected) {
        String values=kind.equals("region")?"select distinct region id,region name from eligible where region<>''":
                "select client_key id,client_name||' ('||client_number||')' name from eligible";
        return ChoicePage.from(db.query("with eligible as ("+ELIGIBLE+"), options as ("+values+") "
                +"select id,name from options where position(lower(:search) in lower(name))>0 "
                +"order by (id=:selected) desc,name,id limit 26 offset :offset",
                Map.of("service",id,"search",search,"selected",selected,"offset",page*25),
                (r,i)->new Choice(r.getString(1),r.getString(2))),page);
    }
    public Options options(Query q,Locale locale) {
        authorize(false);
        var service=find(q.serviceId(),locale);
        if(!service.ready()) return new Options(service,List.of(),List.of(),List.of());
        var types=db.query("""
                select c.slug,case when :sw then c.name_sw else c.name_en end label
                from fcms_service_types st join fcms_catalog c on c.id=st.type_id
                where st.service_id=:service order by label,c.id limit 200
                """,parameters(q,locale),(r,i)->new Choice(r.getString(1),r.getString(2)));
        return new Options(service,types,choices(q.serviceId(),"region","",0,q.region()).items(),
                choices(q.serviceId(),"client","",0,q.clientKey()).items());
    }

    // Match the immutable posted account, including previous field revisions and signed reversals.
    private static final String AMOUNTS="""
        with eligible as (
        """+ELIGIBLE+"""
          and (:type='' or p.category=:type) and (:region='' or trim(p.region)=:region)
          and (:client='' or p.client_key=:client)
        ), fees as (
          select id,account_id,position_no,main_fee from fcms_catalog_fields
          where catalog_id=:service and retired is null and fee_receivable
        ), movements as (
          select m.client_key,case when m.operation='CHARGE' then m.debit_account_id else m.credit_account_id end account_id,
             sum(case when m.operation='CHARGE' then m.amount else 0 end) billed,
             sum(case when m.operation='CHARGE' then 0 else m.amount end) paid
          from fcms_service_movements m where m.service_id=:service and m.effective_date<=:asOf
            and m.operation in ('CHARGE','SETTLEMENT','APPLY_CREDIT') group by 1,2
        ), amounts as (
          select e.client_key,e.client_name,e.client_number,f.id,f.position_no,f.main_fee,
            coalesce(m.billed,0) billed,coalesce(m.paid,0) paid
          from eligible e cross join fees f left join movements m
            on m.client_key=e.client_key and m.account_id=f.account_id
        ), clients as (
          select client_key,client_name,client_number,case
            when bool_and(billed>0 and paid>=billed) filter(where main_fee) then 'paidStatus'
            when bool_or(paid>0) filter(where main_fee) then 'partialStatus' else 'unpaidStatus' end status
          from amounts group by 1,2,3
        ), selected as (
          select * from clients where :status='' or status=:status
        ), page as (
          select * from selected order by lower(client_name),client_key limit :limit offset :offset
        ), lines as (
          select p.client_key,p.client_name,p.client_number,p.status,a.position_no,a.id,a.billed,a.paid
          from page p join amounts a using(client_key)
          union all
          select null,null,null,null,a.position_no,a.id,sum(a.billed),sum(a.paid)
          from amounts a join selected s using(client_key) group by a.position_no,a.id
        )
        select * from lines order by lower(client_name),client_key,position_no,id
        """;

    public Result run(Query q,Locale locale,boolean export) {
        authorize(export);
        var setup=find(q.serviceId(),locale);
        if(!setup.ready()) throw new SetupRequired();
        int size=export?5000:50;
        var params=parameters(q,locale).addValue("limit",size+1).addValue("offset",export?0:q.page()*size);
        var fees=db.query("""
            select id,case when :sw then name_sw else name_en end,main_fee from fcms_catalog_fields
            where catalog_id=:service and retired is null and fee_receivable order by position_no,id limit 32
            """,params,(r,n)->new Fee(r.getLong(1),r.getString(2),r.getBoolean(3)));
        var labels=db.queryForObject("with eligible as ("+ELIGIBLE+") "+"""
            select (select case when :sw then name_sw else name_en end from fcms_catalog t
              join fcms_service_types st on t.id=st.type_id where st.service_id=:service and t.slug=:type),
              (select client_name||' ('||client_number||')' from eligible where client_key=:client),
              exists(select from eligible where region=:region)
            """,params,(r,i)->{
                if(!q.type().isEmpty() && r.getString(1)==null || !q.clientKey().isEmpty() && r.getString(2)==null
                        || !q.region().isEmpty() && !r.getBoolean(3)) throw new IllegalArgumentException("error.invalid");
                return List.of(Objects.toString(r.getString(1),""),Objects.toString(r.getString(2),""));
            });
        var rows=new ArrayList<Client>();
        var totals=new ArrayList<Amount>();
        db.query(AMOUNTS,params,(RowCallbackHandler)r->{
            String key=r.getString("client_key");
            var amount=new Amount(r.getBigDecimal("billed"),r.getBigDecimal("paid"));
            if(key==null) { totals.add(amount); return; }
            if(rows.isEmpty() || !key.equals(rows.getLast().key()))
                rows.add(new Client(key,r.getString("client_number"),r.getString("client_name"),
                        r.getString("status"),new ArrayList<>()));
            rows.getLast().amounts().add(amount);
        });
        if(export && rows.size()>size) throw new ClientProfileService.ExportLimitExceeded();
        boolean next=rows.size()>size;
        if(next) rows.removeLast();
        return new Result(q,setup.name(),fees,rows,totals,next,access.current().has("accounting.read"),labels.get(0),labels.get(1));
    }

    public List<Movement> movements(Query q,Long fieldId,Locale locale) {
        authorize(false);
        var actor=access.require("accounting.read");
        if(q.clientKey().isBlank()) throw new IllegalArgumentException("error.invalid");
        find(q.serviceId(),locale);
        var params=parameters(q,locale).addValue("field",fieldId,java.sql.Types.BIGINT).addValue("offset",q.page()*50);
        boolean vouchers=actor.has("workspace.accounting");
        return db.query("""
            select m.effective_date,case when m.journal_id=m.source_id then v.number else coalesce(nullif(j.reference,''),'#'||j.id) end,
              a.code||' '||a.name,m.operation,m.amount,j.id,case when m.journal_id=m.source_id then j.kind end,
              coalesce(nullif(trim(p.name),''),p.client_number,v.client_name)
            from fcms_service_movements m join gl_journals j on j.id=m.journal_id
            join gl_vouchers v on v.journal_id=m.source_id left join client_profile_directory p on p.client_key=m.client_key
            join gl_accounts a on a.id=case when m.operation in ('CHARGE','COST') then m.debit_account_id else m.credit_account_id end
            where m.service_id=:service and m.client_key=:client and m.effective_date<=:asOf
              and (cast(:field as bigint) is null or exists(select from fcms_catalog_fields f
                   where f.catalog_id=:service and f.id=:field and f.fee_receivable and f.retired is null and f.account_id=a.id))
            order by m.effective_date desc,j.id desc,m.ordinal desc limit 51 offset :offset
            """,params,(r,i)->new Movement(r.getObject(1,LocalDate.class),r.getString(2),r.getString(3),
                r.getString(4),r.getBigDecimal(5),r.getLong(6),vouchers?r.getString(7):null,r.getString(8)));
    }
}
