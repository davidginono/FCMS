package com.foresight.fcms.client.service;

import com.foresight.fcms.audit.service.AuditService;
import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.client.saccos.service.SaccosStorageService;
import com.foresight.fcms.shared.validation.FieldValidationException;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

/** Private, version-checked contract replacement; prior files remain retained. */
@Service
public class ClientContractService {
    private final JdbcTemplate db;
    private final AccessService access;
    private final AuditService audit;
    private final SaccosStorageService storage;
    private final TransactionTemplate writes;
    public ClientContractService(
            JdbcTemplate db,
            AccessService access,
            AuditService audit,
            SaccosStorageService storage,
            org.springframework.transaction.PlatformTransactionManager transactions) {
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.storage = storage;
        this.writes = new TransactionTemplate(transactions);
    }

    private AccessService.Actor actor() {
        var actor = access.require("client.read");
        actor.require("client.write");
        return actor;
    }

    private String table(String slug) {
        if(slug.matches("type-[1-9][0-9]*")) return "fcms_clients";
        return slug.equals("saccos") ? "saccos" : com.foresight.fcms.client.category.model.ClientCategory.fromSlug(slug).getTableName();
    }

    private Map<String, Object> load(String slug, long id, boolean lock) {
        String table = table(slug);
        var rows =
                db.queryForList(
                        "select * from "
                                + table
                                + " where id=? and "+(table.equals("fcms_clients")?"type_slug=?":"?::text is not null")
                                + (lock ? " for update" : ""),
                        id,slug);
        if (rows.isEmpty()) throw new IllegalArgumentException("error.missing");
        return rows.getFirst();
    }

    @Transactional(readOnly = true)
    public ClientContract find(String slug, long id) {
        actor();
        var row = load(slug, id, false);
        return action(slug, row);
    }

    private ClientContract action(String slug, Map<String, Object> row) {
        String contract = (String) row.get("contract_file");
        return new ClientContract(((Number) row.get("id")).longValue(),
                (String) row.get(slug.equals("saccos") ? "saccos_name" : "client_name"), ((Number) row.get("version")).longValue(),
                contract != null && !contract.isBlank());
    }

    public void updateContract(String slug, long id, long version, MultipartFile file) {
        actor();
        if (file == null || file.isEmpty())
            throw new FieldValidationException("NotNull", "contractUpload");
        // Inspect outside the database transaction; retain all previously committed contracts.
        String stored = storage.storeContract(file);
        var registered = new java.util.concurrent.atomic.AtomicBoolean();
        try {
            writes.executeWithoutResult(
                    tx -> {
                        storage.discardOnRollback(stored);
                        registered.set(true);
                        var actor = actor();
                        String table = table(slug);
                        var row = load(slug, id, true);
                        if (((Number) row.get("version")).longValue() != version)
                            throw new OptimisticLockingFailureException("stale");
                        db.update(
                                "update "
                                        + table
                                        + " set contract_file=?,version=version+1,updated_at=current_timestamp"
                                        + " where id=?",
                                stored,
                                id);
                        audit.record(
                                actor.id(),
                                "client.contract.update",
                                table,
                                id,
                                "before=" + row.get("contract_file") + "; after=" + stored);
                    });
        } catch (RuntimeException e) {
            if (!registered.get()) storage.discardUncommitted(stored);
            throw e;
        }
    }

    @Transactional(readOnly=true)
    public org.springframework.core.io.Resource download(String slug,long id) {
        access.require("client.read");
        var row=load(slug,id,false);
        return storage.loadContract((String)row.get("contract_file"));
    }
    public record ClientContract(long id, String name, long version, boolean hasContract) {}
}
