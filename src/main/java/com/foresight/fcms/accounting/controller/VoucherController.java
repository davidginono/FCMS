package com.foresight.fcms.accounting.controller;

import com.foresight.fcms.accounting.dto.VoucherForm;
import com.foresight.fcms.accounting.service.*;
import com.foresight.fcms.client.service.ClientDirectoryService;
import com.foresight.fcms.shared.controller.*;
import com.foresight.fcms.shared.dto.RegisterQuery;
import org.springframework.stereotype.Controller;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.http.*;
import java.util.*;

@Controller
@RequestMapping("/accounting/vouchers/{route:receipts|payments|journals}")
@PreAuthorize("hasAuthority('accounting.read')")
public class VoucherController {
    private final com.foresight.fcms.catalog.CatalogService catalog;
    private final VoucherService vouchers;
    private final JournalService journals;
    private final ActivityTransactionService activities;
    private final AccountingService accounts;
    private final PostingMappingService mappings;
    private final ClientDirectoryService clients;
    private final JournalDocumentService documents;
    private final AccountingDocumentPdfService pdf;
    private final SourceBindingService sources;
    private final PettyCashService pettyCash;
    private final EquityReportingService equity;
    private final ServiceVoucherService serviceVouchers;
    private final org.springframework.context.MessageSource messages;
    public VoucherController(VoucherService vouchers,JournalService journals,ActivityTransactionService activities,
            AccountingService accounts,PostingMappingService mappings,ClientDirectoryService clients,
            JournalDocumentService documents,AccountingDocumentPdfService pdf,SourceBindingService sources,org.springframework.context.MessageSource messages,PettyCashService pettyCash,EquityReportingService equity,ServiceVoucherService serviceVouchers,com.foresight.fcms.catalog.CatalogService catalog) {
        this.catalog=catalog;
        this.vouchers=vouchers;this.journals=journals;this.activities=activities;this.accounts=accounts;
        this.mappings=mappings;this.clients=clients;this.documents=documents;this.pdf=pdf;this.sources=sources;this.messages=messages;
        this.pettyCash=pettyCash;
        this.equity=equity;
        this.serviceVouchers=serviceVouchers;
    }
    @InitBinder("voucherForm")
    public void bind(WebDataBinder b) {
        b.setAutoGrowCollectionLimit(50);
        b.setAllowedFields("activityChoice","equity","equityChoice","equityReason","pettyCashExpense","requestKey","date","party","reference","description","evidenceReference","activityId","moneyAccountId","clientKey","clientCategory","financialYearId",
                "rows[*].activityId","rows[*].cashAccountId","rows[*].smsUnits","rows[*].transactionChoice","rows[*].mappingId","rows[*].component","rows[*].description","rows[*].amount","rows[*].debitAccountId","rows[*].creditAccountId","rows[*].entries[*].side","rows[*].entries[*].accountId","rows[*].entries[*].amount");
    }
    @ModelAttribute
    public void context(@PathVariable String route,Model m) {
        m.addAttribute("voucherKind",VoucherService.kind(route));m.addAttribute("voucherRoute",route);
        m.addAttribute("baseUrl","/accounting/vouchers/"+route);m.addAttribute("resourceKey","vouchers-"+route);
        m.addAttribute("registerStatuses",List.of("DRAFT","SUBMITTED","POSTED","REJECTED","CANCELLED"));
    }
    @GetMapping
    public String register(@PathVariable String route,@ModelAttribute("query") RegisterQuery q,Model m) {
        m.addAttribute("records",journals.list(q,VoucherService.kind(route)));return "accounting/vouchers/register";
    }
    @GetMapping("/new") @PreAuthorize("hasAuthority('accounting.write')")
    public String create(@PathVariable String route,@RequestParam(defaultValue="false") boolean pettyCashExpense,
            @RequestParam(defaultValue="") String clientKey, @RequestParam(required=false) Long activityId, Model m) {
        var form=new VoucherForm();
        if (activityId != null) form.setActivityId(activities.activity(activityId).id());
        if (!clientKey.isBlank()) {
            form.setClientKey(clients.voucherClient(clientKey).id());
            form.setClientCategory(clientKey.substring(0, clientKey.indexOf(':')));
        }
        if(pettyCashExpense) {
            if(!route.equals("payments"))throw new IllegalArgumentException("error.invalid");
            form.setPettyCashExpense(true);form.setMoneyAccountId(pettyCash.expenseAccount().id());
        }
        m.addAttribute("voucherForm",form);options(route,form,m);return "accounting/vouchers/form";
    }
    @PostMapping(params="action=addRow") @PreAuthorize("hasAuthority('accounting.write')")
    public String addRow(@PathVariable String route, @ModelAttribute("voucherForm") VoucherForm form,
            BindingResult errors, Model model) {
        if (form.getRows().size() < 50) form.getRows().add(new VoucherForm.Row());
        options(route, form, model);
        return "accounting/vouchers/form";
    }

    @PostMapping(params="activityAction") @PreAuthorize("hasAuthority('accounting.write')")
    public String activityRows(@PathVariable String route,@ModelAttribute("voucherForm") VoucherForm form,
            BindingResult errors,@RequestParam String activityAction,@RequestParam(required=false) Long additionalActivity,
            Model model) {
        if(form.getEquity() || form.getPettyCashExpense()) throw new IllegalArgumentException("error.invalid");
        Set<Long> selected=new LinkedHashSet<>();
        if(form.getActivityId()!=null) selected.add(form.getActivityId());
        for(var row:form.getRows()) if(row.getActivityId()!=null) selected.add(row.getActivityId());
        if(activityAction.equals("add")) {
            if(additionalActivity==null || selected.contains(additionalActivity) || !activities.activity(additionalActivity).active())
                errors.reject("error.invalid");
            else if(form.getRows().size()<50) {
                if(form.getActivityId()==null && selected.isEmpty()) form.setActivityId(additionalActivity);
                else {
                    var row=new VoucherForm.Row();
                    row.setActivityId(additionalActivity);
                    form.getRows().add(row);
                }
            }
        } else if(activityAction.matches("(row|remove|confirm)-[0-9]{1,18}")) {
            int separator=activityAction.indexOf('-');
            long id=Long.parseLong(activityAction.substring(separator+1));
            if(!selected.contains(id)) throw new IllegalArgumentException("error.invalid");
            if(activityAction.startsWith("row-") && form.getRows().size()<50) {
                var row=new VoucherForm.Row();row.setActivityId(id);form.getRows().add(row);
            } else if(activityAction.startsWith("remove-")) {
                model.addAttribute("confirmRemoveActivity",id);
            } else if(activityAction.startsWith("confirm-")) {
                Long defaultId=form.getActivityId();
                form.getRows().removeIf(row->Objects.equals(row.getActivityId()==null?defaultId:row.getActivityId(),id));
                if(Objects.equals(defaultId,id)) {
                    var first=form.getRows().stream().map(VoucherForm.Row::getActivityId).filter(Objects::nonNull).findFirst().orElse(null);
                    form.setActivityId(first);
                }
                if(form.getRows().isEmpty()) form.getRows().add(new VoucherForm.Row());
            }
        } else throw new IllegalArgumentException("error.invalid");
        options(route,form,model);
        return "accounting/vouchers/form";
    }

    @PostMapping(params="action=refresh") @PreAuthorize("hasAuthority('accounting.write')")
    public String refresh(@PathVariable String route,@ModelAttribute("voucherForm") VoucherForm form,
            BindingResult errors,Model m) {
        options(route,form,m);return "accounting/vouchers/form";
    }
    @PostMapping @PreAuthorize("hasAuthority('accounting.write')")
    public String create(@PathVariable String route,@jakarta.validation.Valid @ModelAttribute("voucherForm") VoucherForm form,
            BindingResult errors,@RequestParam(defaultValue="submit") String action,Model m,RedirectAttributes redirect) {
        form.setChartFlow(true);
        if(!Set.of("preview","draft","submit").contains(action))throw new IllegalArgumentException("error.invalid");
        if(form.getRows().stream().mapToInt(row->row.getEntries().isEmpty()?2:row.getEntries().size()).sum()>500)errors.reject("voucher.error.entries");
        if(!errors.hasErrors())try {
            if(action.equals("preview"))m.addAttribute("preview",vouchers.preview(VoucherService.kind(route),form));
            else {
                long id=vouchers.create(VoucherService.kind(route),form,action.equals("submit"));
                return ResourceFeedback.success(redirect,"/accounting/vouchers/"+route,action.equals("submit")?"feedback.voucherSubmitted":"feedback.voucherDraftCreated","/accounting/vouchers/"+route+"/"+id);
            }
        }catch(IllegalArgumentException failure){FormErrors.reject(errors,failure,"error.conflict".equals(failure.getMessage())?"error.conflict":"error.invalid");}
         catch(org.springframework.dao.DataAccessException failure){FormErrors.conflict(errors,failure,Map.of("gl_voucher_money_reference","reference"));}
        options(route,form,m);return "accounting/vouchers/form";
    }
    private void options(String route,VoucherForm f,Model m) {
        boolean allowed=equity.canConfigure() && !f.getPettyCashExpense();
        m.addAttribute("equityAllowed",allowed);
        var equityChoices=allowed?equity.options(VoucherService.kind(route)):List.<com.foresight.fcms.accounting.dto.EquityReporting.Option>of();
        m.addAttribute("equityOptions",equityChoices);
        m.addAttribute("equityChoiceUnavailable",!f.getEquityChoice().isBlank() && equityChoices.stream().noneMatch(o->o.value().equals(f.getEquityChoice())));
        if(f.getPettyCashExpense())m.addAttribute("pettyCashAccount",pettyCash.account().orElse(null));
        m.addAttribute("breadcrumbCurrent", "voucher.title."+VoucherService.kind(route));
        // Native manual forms start with an explicit debit and credit, also on error recovery.
        for(var row:f.getRows())if(f.getActivityId()==null && row.getActivityId()==null && row.getEntries().isEmpty()) {
            for(String side:List.of("DEBIT","CREDIT")) {
                var entry=new VoucherForm.Entry();entry.setSide(side);entry.setAmount(row.getAmount());
                entry.setAccountId(side.equals("DEBIT")?(route.equals("receipts")?f.getMoneyAccountId():row.getDebitAccountId()):(route.equals("payments")?f.getMoneyAccountId():row.getCreditAccountId()));
                row.getEntries().add(entry);
            }
        }
        var activityChoices=new LinkedHashMap<Long,ActivityTransactionService.Choice>();
        activities.activityChoices("",0).items().forEach(a->activityChoices.put(a.id(),a));
        var requestedActivities = new TreeSet<Long>();
        if (f.getActivityId() != null) requestedActivities.add(f.getActivityId());
        f.getRows().stream().map(VoucherForm.Row::getActivityId).filter(Objects::nonNull).forEach(requestedActivities::add);
        if (!requestedActivities.isEmpty())
            activities.selectedActivities(requestedActivities).forEach(a -> activityChoices.putIfAbsent(a.id(),a));
        var annual=serviceVouchers.annualActivityIds();
        m.addAttribute("annualActivities",annual);
        m.addAttribute("hasConfiguredRows", requestedActivities.stream().anyMatch(id->(","+annual+",").contains(","+id+",")));
        m.addAttribute("selectedActivities",requestedActivities.stream().map(activityChoices::get).filter(Objects::nonNull).toList());
        m.addAttribute("activities",activityChoices.values());
        m.addAttribute("serviceYears",serviceVouchers.years());
        if(clients.canLookupVoucherClients()) {
            m.addAttribute("catalogTypes",catalog.types());
        }
        if(!route.equals("journals")) {
            m.addAttribute("cashGroup",accounts.cashGroup());
            var cash=new LinkedHashMap<Long,VoucherService.Account>();
            vouchers.accounts("",0,"MONEY").items().forEach(item->cash.put(item.id(),item));
            var selected=f.getRows().stream().map(VoucherForm.Row::getCashAccountId).filter(Objects::nonNull).distinct().toList();
            accounts.selected(selected).forEach(item->cash.putIfAbsent(item.id(),new VoucherService.Account(item.id(),item.name(),true)));
            m.addAttribute("cashChoices",cash.values());
        }
        m.addAttribute("smsActivityIds",serviceVouchers.smsActivityIds());
        if (route.equals("receipts") && f.getFinancialYearId()!=null && f.getDate()!=null
                && !f.getClientKey().isBlank() && !requestedActivities.isEmpty()) {
            try {
                clients.voucherClient(f.getClientKey());
                m.addAttribute("openServiceBalances",serviceVouchers.openBalances(requestedActivities,
                        f.getFinancialYearId(),f.getClientKey(),f.getDate()));
            } catch (IllegalArgumentException ignored) { /* Keep the affected fields available to correct. */ }
        }
        var ids=new HashSet<Long>();if(f.getMoneyAccountId()!=null)ids.add(f.getMoneyAccountId());
        if(f.getPettyCashExpense())vouchers.accounts("",0,"EXPENSE").items().forEach(a->ids.add(a.id()));
        for(var row:f.getRows()){if(row.getDebitAccountId()!=null)ids.add(row.getDebitAccountId());if(row.getCreditAccountId()!=null)ids.add(row.getCreditAccountId());for(var entry:row.getEntries())if(entry.getAccountId()!=null)ids.add(entry.getAccountId());}
        var choices=new LinkedHashMap<Long,AccountingService.Choice>();accounts.choices("",0,true).items().forEach(a->choices.put(a.id(),a));
        var selectedIds=ids.stream().sorted().limit(501).toList();
        for(int start=0;start<selectedIds.size();start+=50)
            accounts.selected(selectedIds.subList(start,Math.min(start+50,selectedIds.size()))).forEach(a->choices.put(a.id(),a));
        m.addAttribute("accounts",choices.values());
        var selectedMappings=new LinkedHashMap<String,VoucherService.MappingChoice>();
        vouchers.formChoices(VoucherService.kind(route),requestedActivities)
                .forEach(choice -> selectedMappings.put(choice.id() + ":" + choice.component(), choice));
        try {
            var mappingIds=f.getRows().stream().map(VoucherForm.Row::getMappingId).filter(Objects::nonNull).distinct().toList();
            for(var mapping:mappings.voucherTemplates(mappingIds).values())for(var rule:mapping.rules())selectedMappings.put(mapping.id()+":"+rule.component(),new VoucherService.MappingChoice(mapping.id(),mapping.name(),rule.component(),rule.debitAccountId(),rule.creditAccountId(),mapping.flow(),mapping.activityId()));
        }catch(IllegalArgumentException ignored) { /* A retired selection remains a field error. */ }
        m.addAttribute("mappingChoices",selectedMappings.values());
        if (!f.getClientCategory().isBlank() && clients.canLookupVoucherClients())
            m.addAttribute("clientChoices", clients.voucherClients("", 0, f.getClientCategory()).items());
        if(!f.getClientKey().isBlank())try{m.addAttribute("selectedClient",clients.voucherClient(f.getClientKey()));}catch(IllegalArgumentException ignored) { /* Retain field error. */ }
    }
    private long check(String route,long id) {
        if(!journals.find(id).kind().equals(VoucherService.kind(route)))throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND);return id;
    }
    @GetMapping("/{id}")
    public String details(@PathVariable String route,@PathVariable long id,Model m) {
        var doc=documents.document(check(route,id),org.springframework.context.i18n.LocaleContextHolder.getLocale());
        m.addAttribute("actionBase","/accounting/vouchers/"+route+"/"+id);
        m.addAttribute("journal",doc.journal());m.addAttribute("voucherDocument",doc);m.addAttribute("voucherHeader",vouchers.header(id).orElse(null));m.addAttribute("voucherRows",doc.transactions());
        var header=(VoucherService.Header)m.getAttribute("voucherHeader");
        if(header!=null)m.addAttribute("breadcrumbCurrentText",header.number());
        m.addAttribute("sourceBinding",sources.forJournal(id).orElse(null));m.addAttribute("sourceReviewAllowed",sources.canReview(id));
        m.addAttribute("retiredSource",journals.retiredSource(id));m.addAttribute("requestKey",UUID.randomUUID());
        return "accounting/vouchers/details";
    }
    @PostMapping("/{id}/actions/{action}")
    public String action(@PathVariable String route,@PathVariable long id,@PathVariable String action,@RequestParam long version,@RequestParam(defaultValue="") String reason,Model m,RedirectAttributes redirect) {
        check(route,id);
        try{journals.transition(id,version,action,reason);return ResourceFeedback.success(redirect,"/accounting/vouchers/"+route+"/"+id,"feedback.saved",null);}
        catch(IllegalArgumentException|org.springframework.dao.DataAccessException failure){m.addAttribute("actionError",true);return details(route,id,m);}
    }
    @PostMapping("/{id}/reverse") @PreAuthorize("hasAuthority('accounting.reverse')")
    public String reverse(@PathVariable String route,@PathVariable long id,@RequestParam UUID requestKey,@RequestParam java.time.LocalDate date,@RequestParam String reason,Model m,RedirectAttributes redirect) {
        check(route,id);
        try{long saved=journals.reverse(id,requestKey,date,reason);return ResourceFeedback.success(redirect,"/accounting/journals/"+saved,"feedback.saved",null);}
        catch(IllegalArgumentException|org.springframework.dao.DataAccessException failure){m.addAttribute("actionError",true);return details(route,id,m);}
    }
    @GetMapping({"/{id}/pdf","/{id}/print"}) @PreAuthorize("hasAuthority('accounting.report')")
    public ResponseEntity<byte[]> pdf(@PathVariable String route,@PathVariable long id,Locale locale) {
        var document=documents.document(check(route,id),locale);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF).header(HttpHeaders.CONTENT_DISPOSITION,"inline; filename=fcms-"+route+"-"+id+".pdf").body(pdf.voucher(document,locale));
    }
    public record MappingOption(String id,String name,long debit,long credit,String flow) {}
    public record ActivityOption(String id,String name) {}
    @GetMapping("/activities") @ResponseBody @PreAuthorize("hasAuthority('accounting.write')")
    public com.foresight.fcms.shared.dto.ChoicePage<ActivityOption> activityChoices(@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="false") boolean configuredOnly, Locale locale) {
        var result=activities.activityChoices(search,page);var choices=new ArrayList<ActivityOption>();
        String label=messages.getMessage("equity.activity",null,locale);
        if(!configuredOnly && page==0 && equity.canConfigure() && label.toLowerCase(locale).contains(search.toLowerCase(locale)))choices.add(new ActivityOption("EQUITY",label));
        result.items().forEach(a->choices.add(new ActivityOption(String.valueOf(a.id()),a.name())));
        return new com.foresight.fcms.shared.dto.ChoicePage<>(choices,page,result.hasNext());
    }
    @PostMapping("/number") @ResponseBody @PreAuthorize("hasAuthority('accounting.write')")
    public VoucherService.NumberReservation number(@PathVariable String route,@RequestParam UUID requestKey,@RequestParam java.time.LocalDate date) {
        return vouchers.reserve(VoucherService.kind(route),requestKey,date);
    }
    @GetMapping("/choices") @ResponseBody @PreAuthorize("hasAuthority('accounting.write')")
    public com.foresight.fcms.shared.dto.ChoicePage<MappingOption> choices(@PathVariable String route,@RequestParam Long activityId,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page) {
        var result=vouchers.choices(VoucherService.kind(route),activityId,search,page);
        var locale=org.springframework.context.i18n.LocaleContextHolder.getLocale();
        return new com.foresight.fcms.shared.dto.ChoicePage<>(result.items().stream().map(a->new MappingOption(a.id()+":"+a.component(),a.name()+" / "+messages.getMessage("voucher.component."+a.component(),null,locale),a.debitAccountId(),a.creditAccountId(),a.cashFlow())).toList(),result.page(),result.hasNext());
    }
    @GetMapping("/receivables") @ResponseBody @PreAuthorize("hasAuthority('accounting.write')")
    public Map<Long,ServiceVoucherService.Balance> receivables(@PathVariable String route,
            @RequestParam List<Long> activityId,@RequestParam long financialYearId,
            @RequestParam String clientKey,@RequestParam java.time.LocalDate date) {
        if (!route.equals("receipts")) throw new IllegalArgumentException("error.invalid");
        return serviceVouchers.openBalances(activityId,financialYearId,clients.voucherClient(clientKey).id(),date);
    }

    @GetMapping("/accounts") @ResponseBody @PreAuthorize("hasAuthority('accounting.write')")
    public com.foresight.fcms.shared.dto.ChoicePage<VoucherService.Account> accounts(@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="") String purpose){return vouchers.accounts(search,page,purpose);}
    @GetMapping("/clients") @ResponseBody @PreAuthorize("hasAuthority('accounting.write')")
    public com.foresight.fcms.shared.dto.ChoicePage<ClientDirectoryService.VoucherClient> clients(@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="") String category){
        var choices = clients.voucherClients(search,page,category);
        return new com.foresight.fcms.shared.dto.ChoicePage<>(choices.items().stream()
                .map(c -> new ClientDirectoryService.VoucherClient(c.id(), c.getLabel())).toList(),page,choices.hasNext());
    }
}
