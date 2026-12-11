package com.foresight.fcms.finance.ledger.controller;

import com.foresight.fcms.finance.ledger.dto.LedgerQuery;
import com.foresight.fcms.finance.ledger.model.LedgerKind;
import com.foresight.fcms.finance.ledger.service.LedgerService;


import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
@RequestMapping("/finance/{ledger:petty-cash|bulk-sms}")
public class LedgerController {
    private final LedgerService ledger;
    private final com.foresight.fcms.accounting.service.PettyCashService pettyCash;

    public LedgerController(LedgerService ledger, com.foresight.fcms.accounting.service.PettyCashService pettyCash) {
        this.ledger = ledger;
        this.pettyCash = pettyCash;
    }

    @ModelAttribute
    public void context(@PathVariable String ledger, Model m) {
        var k = LedgerKind.from(ledger);
        m.addAttribute("kind", k);
        m.addAttribute("baseUrl", k.getRoute());
        m.addAttribute("resourceKey", ledger);
    }

    @GetMapping
    public String list(
            @PathVariable String ledger,
            @ModelAttribute("query") LedgerQuery q,
            Model m,
            jakarta.servlet.http.HttpServletRequest request) {
        var k = LedgerKind.from(ledger);
        if (k == LedgerKind.PETTY) {
            if (request.getParameter("sort") == null) q.setSort("date");
            var workspace = pettyCash.workspace(q);
            m.addAttribute("resourceKey", "petty-cash-" + q.getStatus().toLowerCase(java.util.Locale.ROOT));
            m.addAttribute("cashbook", workspace);
            m.addAttribute("records", workspace.records());
            m.addAttribute("today", workspace.today());
            return "ledger/petty-cash";
        }
        if (k == LedgerKind.BULK
                && request.getParameter("year") == null
                && q.getFrom() == null
                && q.getTo() == null)
            q.setYear(
                    String.valueOf(
                            com.foresight.fcms.shared.time.ApplicationCalendar.today().getYear()));
        if (request.getParameter("sort") == null) q.setSort("date");
        var workspace = this.ledger.workspace(k, q);
        m.addAttribute("records", workspace.records());
        m.addAttribute("balance", workspace.balance());
        m.addAttribute("ledgerTotals", workspace.totals());
        m.addAttribute("ledgerYears", workspace.years());
        m.addAttribute("ledgerFilters", true);
        return "ledger/index";
    }

    @RequestMapping(path = {"/new", ""}, method = {RequestMethod.POST})
    public void retiredPost() {
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.GONE);
    }

    @GetMapping("/new")
    public void retiredForm() {
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.GONE);
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable String ledger, @PathVariable long id, Model m) {
        m.addAttribute("record", this.ledger.find(LedgerKind.from(ledger), id));
        m.addAttribute("requestKey", java.util.UUID.randomUUID());
        return "ledger/detail";
    }

    @PostMapping("/{id}/reverse")
    public String reverse(
            @PathVariable String ledger,
            @PathVariable long id,
            @RequestParam java.util.UUID requestKey,
            @RequestParam String reason) {
        var k = LedgerKind.from(ledger);
        return "redirect:" + k.getRoute() + "/" + this.ledger.reverse(k, id, requestKey, reason);
    }
}
