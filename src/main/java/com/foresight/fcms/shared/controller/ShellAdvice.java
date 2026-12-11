package com.foresight.fcms.shared.controller;

import com.foresight.fcms.auth.service.AccessService;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice(annotations = Controller.class)
public class ShellAdvice {
    private final AccessService access;

    public ShellAdvice(AccessService a) {
        access = a;
    }

    @ModelAttribute
    public void shell(jakarta.servlet.http.HttpServletRequest req, Model m) {
        var uri = req.getRequestURI();
        if (req.getUserPrincipal() != null
                && !uri.equals("/error")
                && !uri.startsWith("/password/")
                && !uri.startsWith("/lookups/")
                && !uri.endsWith(".pdf")
                && !uri.endsWith(".csv")
                && !uri.endsWith("/choices")
                && !uri.endsWith("/next-code")
                && !uri.endsWith("/form-session")
                && !uri.equals("/accounting/accounts/children")
                && !uri.endsWith("/photo")) {
            var actor = access.current();
            m.addAttribute("permissions", actor.claims());
            m.addAttribute("actorId", actor.id());
            m.addAttribute("staffWorkspace", actor.has("workspace.staff"));
            m.addAttribute("accountingWorkspace", actor.has("workspace.accounting"));
            m.addAttribute("directorWorkspace", actor.has("workspace.director"));
            m.addAttribute("administrationWorkspace", actor.has("workspace.admin"));
            var routes =
                    java.util.Map.ofEntries(
                            java.util.Map.entry("/overview", "nav.overview"),
                            java.util.Map.entry("/accounting/accounts", "gl.accounts"),
                            java.util.Map.entry("/accounting/config/periods", "period.title"),
                            java.util.Map.entry("/accounting/depreciation", "depreciation.title"),
                            java.util.Map.entry("/accounting/journals", "gl.journals"),
                            java.util.Map.entry(
                                    "/accounting/vouchers/receipts", "voucher.register.RECEIPT"),
                            java.util.Map.entry(
                                    "/accounting/vouchers/payments", "voucher.register.PAYMENT"),
                            java.util.Map.entry(
                                    "/accounting/vouchers/journals", "voucher.register.JOURNAL"),
                            java.util.Map.entry("/accounting/sources", "gl.sources"),
                            java.util.Map.entry(
                                    "/accounting/config/activities", "config.activities"),
                            java.util.Map.entry(
                                    "/accounting/config/transactions", "config.transactions"),
                            java.util.Map.entry("/accounting/statements", "gl.statements"),
                            java.util.Map.entry("/sales/prospects", "sales.prospect.title"),
                            java.util.Map.entry("/sales/invoices", "sales.invoice.title"),
                            java.util.Map.entry("/tasks", "nav.tasks"),
                            java.util.Map.entry("/leaves", "nav.leaves"),
                            java.util.Map.entry("/staff-reports", "nav.staffReports"),
                            java.util.Map.entry("/admin/users", "nav.users"),
                            java.util.Map.entry("/backups", "nav.backups"),
                            java.util.Map.entry("/account", "nav.account"),
                            java.util.Map.entry("/finance/petty-cash", "nav.petty"),
                            java.util.Map.entry("/finance/bulk-sms", "nav.bulk"),
                            java.util.Map.entry("/catalog/client-types","catalog.client-types"),
                            java.util.Map.entry("/catalog/services","catalog.services"),
                            java.util.Map.entry("/reports/services","catalog.reports"));
            var path = req.getServletPath();
            routes.entrySet().stream()
                    .filter(e -> path.equals(e.getKey()) || path.startsWith(e.getKey() + "/"))
                    .sorted(java.util.Comparator.comparingInt(
                            (java.util.Map.Entry<String, String> e) -> e.getKey().length()).reversed())
                    .findFirst()
                    .ifPresent(
                            e -> {
                                boolean collection = path.equals(e.getKey()) && req.getMethod().equals("GET");
                                m.addAttribute("breadcrumbUrl", e.getKey());
                                m.addAttribute("breadcrumbParentAllowed", !e.getKey().startsWith("/accounting/") || actor.has("workspace.accounting") || e.getKey().equals("/accounting/statements") && actor.has("accounting.report"));
                                m.addAttribute("breadcrumbLabel", e.getValue());
                                m.addAttribute("breadcrumbCollection", collection);
                                m.addAttribute("breadcrumbAccountGroups", collection && path.equals("/accounting/accounts"));
                                m.addAttribute(
                                        "breadcrumbCurrent",
                                        collection || path.equals("/accounting/depreciation") ? e.getValue() : path.equals(e.getKey()) || path.endsWith("/new")
                                                ? "common.create"
                                                : uri.endsWith("/edit") || uri.endsWith("/password")
                                                        ? "common.edit"
                                                        : "common.details");
                            });
        }
    }
}
