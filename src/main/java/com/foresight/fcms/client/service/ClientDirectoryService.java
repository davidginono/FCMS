package com.foresight.fcms.client.service;

import com.foresight.fcms.auth.service.AccessService;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ClientDirectoryService {
    private final JdbcTemplate db;
    private final AccessService access;

    public ClientDirectoryService(JdbcTemplate db, AccessService access) {
        this.db = db;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public List<Choice> saccos(String search, Long selected) {
        requireLookup();
        return db.query(
                "select id,saccos_name from saccos where (lower(saccos_name) like ? or"
                        + " id=?) order by (id=? ) desc nulls last,saccos_name,id limit 50",
                (r, n) -> new Choice(r.getLong(1), r.getString(2)),
                "%" + (search == null ? "" : search.toLowerCase(java.util.Locale.ROOT)) + "%",
                selected,
                selected);
    }

    @Transactional(readOnly = true)
    public void requireSaccos(long id) {
        requireLookup();
        if (db.queryForObject("select count(*) from saccos where id=?", Long.class, id)
                != 1) throw new IllegalArgumentException("error.missing");
    }

    @Transactional(readOnly = true)
    public com.foresight.fcms.shared.dto.ChoicePage<Choice> search(String search, int page) {
        requireLookup();
        if (page < 0 || page > 1000 || search.length() > 100) throw new IllegalArgumentException();
        var rows =
                db.query(
                        "select id,saccos_name from saccos where lower(saccos_name)"
                                + " like ? order by saccos_name,id limit 26 offset ?",
                        (r, n) -> new Choice(r.getLong(1), r.getString(2)),
                        "%" + search.toLowerCase(java.util.Locale.ROOT) + "%",
                        page * 25);
        return com.foresight.fcms.shared.dto.ChoicePage.from(rows, page);
    }

    public record VoucherClient(String id,String name,String number) {
        public VoucherClient(String id,String name) { this(id,name,null); }
        public String getId() { return id; }
        public String getLabel() { return number==null?name:name+" ("+number+")"; }
    }
    public boolean canLookupVoucherClients() {
        var actor = access.current();
        return actor.has("client.read") || actor.has("client.lookup");
    }
    @Transactional(readOnly=true)
    public com.foresight.fcms.shared.dto.ChoicePage<VoucherClient> voucherClients(String search,int page) {
        return voucherClients(search,page,"");
    }

    @Transactional(readOnly=true)
    public com.foresight.fcms.shared.dto.ChoicePage<VoucherClient> voucherClients(String search,int page,String category) {
        requireLookup();
        if(search==null || search.length()>100 || page<0 || page>1000)throw new IllegalArgumentException("error.invalid");
        var q=new com.foresight.fcms.shared.dto.RegisterQuery(); q.setSearch(search);
        return com.foresight.fcms.shared.dto.ChoicePage.from(db.query("""
                select client_key,name,client_number from client_profile_directory where (?='' or category=?)
                and lower(name) like ? escape '!' order by name,client_key limit 26 offset ?
                """,(r,i)->new VoucherClient(r.getString(1),r.getString(2),r.getString(3)),category,category,q.pattern(),page*25),page);
    }

    @Transactional(readOnly = true)
    public VoucherClient voucherClient(String key) {
        return findVoucherClient(key).orElseThrow(() -> new IllegalArgumentException("error.invalid"));
    }

    @Transactional(readOnly = true)
    public java.util.Optional<VoucherClient> findVoucherClient(String key) {
        requireLookup();
        if(key==null || key.length()>60) return java.util.Optional.empty();
        return db.query("select client_key,name,client_number from client_profile_directory where client_key=?",
                (r,i)->new VoucherClient(r.getString(1),r.getString(2),r.getString(3)),key).stream().findFirst();
    }

    public record Choice(long id, String name) {}

    private void requireLookup() {
        var actor = access.current();
        if (!actor.has("client.read")) actor.require("client.lookup");
    }
}
