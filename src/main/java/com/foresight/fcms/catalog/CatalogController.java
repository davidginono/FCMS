package com.foresight.fcms.catalog;

import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.shared.controller.FormErrors;
import com.foresight.fcms.shared.controller.ResourceFeedback;
import com.foresight.fcms.shared.dto.RegisterQuery;
import java.util.*;
import org.springframework.dao.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/catalog/{section:client-types|services}")
@PreAuthorize("hasAnyAuthority('catalog.manage','client.read','accounting.setup')")
public class CatalogController {
    private final CatalogService catalog;
    private final AccessService access;
    private final com.foresight.fcms.accounting.service.AccountingService accounts;
    public CatalogController(CatalogService catalog,AccessService access,com.foresight.fcms.accounting.service.AccountingService accounts) {
        this.catalog=catalog; this.access=access; this.accounts=accounts;
    }
    private static String kind(String section) { return section.equals("services")?"SERVICE":"TYPE"; }
    private static String base(String section) { return "/catalog/"+section; }
    @InitBinder("form")
    void bind(org.springframework.web.bind.WebDataBinder binder) {
        binder.setAutoGrowCollectionLimit(200);
        binder.setAllowedFields("nameEn","nameSw","prefix","revision","active","typeIds","scope","dataType",
                "required","choices","requestKey","fields[*].nameEn","fields[*].nameSw","fields[*].accountId","fields[*].feeReceivable","fields[*].mainFee");
    }
    @ModelAttribute
    void context(@PathVariable String section,Model m) {
        m.addAttribute("baseUrl",base(section)); m.addAttribute("catalogKind",kind(section));
        m.addAttribute("catalogTitle","catalog."+section);
    }
    @GetMapping
    String list(@PathVariable String section,@ModelAttribute("query") RegisterQuery q,Locale locale,Model m) {
        if ("services".equals(section) && "nameSw".equals(q.getSort())) q.setSort("name");
        m.addAttribute("records",catalog.list(kind(section),q,locale)); return "catalog/register";
    }
    private CatalogService.Definition definition(String section,long id) {
        var d=catalog.get(id);
        if(!kind(section).equals(d.kind())) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        return d;
    }
    @GetMapping("/{id}")
    String detail(@PathVariable String section,@PathVariable long id,@ModelAttribute("query") RegisterQuery q,Model m) {
        var d=definition(section,id);
        if(d.kind().equals("TYPE")) return access.current().has("client.read")
                ? "redirect:/clients/"+d.slug() : "redirect:"+base(section)+"/"+id+"/fields";
        m.addAttribute("definition",d);
        m.addAttribute("breadcrumbCurrentText",d.label(org.springframework.context.i18n.LocaleContextHolder.getLocale()));
        var eligible=catalog.eligible(id);
        m.addAttribute("eligible",catalog.types().stream().filter(type->eligible.contains(type.id())).toList());
        m.addAttribute("activity",catalog.primaryActivity(id).orElse(null));
        if(access.current().has("accounting.read")) {
            m.addAttribute("serviceFields",catalog.serviceFields(id));
            if(access.current().has("accounting.report") && access.current().has("client.read"))
            {
                m.addAttribute("ledger",catalog.ledger(id,q));
                m.addAttribute("controls",catalog.reconcile(id));
            }
        }
        return "catalog/service-detail";
    }

    @GetMapping("/{id}/fields")
    @PreAuthorize("hasAuthority('catalog.manage')")
    String fieldSettings(@PathVariable String section,@PathVariable long id,Model m) {
        var definition=definition(section,id);
        m.addAttribute("breadcrumbCurrent","catalog.manageFields");
        if(definition.kind().equals("TYPE") && access.current().has("client.read")) {
            m.addAttribute("breadcrumbRecordUrl","/clients/"+definition.slug());
            m.addAttribute("breadcrumbRecordName",definition.label(org.springframework.context.i18n.LocaleContextHolder.getLocale()));
        }
        requireType(section);
        m.addAttribute("definition",definition);
        m.addAttribute("fields",catalog.fields(id,"CLIENT",definition.revision()));
        return "catalog/detail";
    }
    private static void requireType(String section) {
        if(!"client-types".equals(section)) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
    }
    @GetMapping({"/new","/{id}/edit"})
    @PreAuthorize("hasAuthority('catalog.manage')")
    String edit(@PathVariable String section,@PathVariable(required=false) Long id,Model m) {
        var f=new CatalogForm();
        if(id!=null) {
            var d=definition(section,id); f.setNameEn(d.nameEn());f.setNameSw(d.nameSw());f.setPrefix(d.prefix());
            f.setActive(d.active());f.setRevision(d.revision());
            if(section.equals("services")) {
                f.setTypeIds(catalog.eligible(id));
                for(var field:catalog.serviceFields(id)) {
                    var row=new CatalogForm.FieldRow();
                    row.setNameEn(field.nameEn());row.setNameSw(field.nameSw());row.setAccountId(field.accountId());
                    row.setFeeReceivable(field.feeReceivable());row.setMainFee(field.mainFee());
                    f.getFields().add(row);
                }
            }
        }
        m.addAttribute("form",f); return setup(section,id,m);
    }
    private String setup(String section,Long id,Model m) {
        m.addAttribute("id",id); m.addAttribute("formAction",base(section)+(id==null?"":"/"+id));
        if(section.equals("services")) {
            var form=(CatalogForm)m.getAttribute("form");
            if(form.getFields().isEmpty()) form.getFields().add(new CatalogForm.FieldRow());
            var options=new LinkedHashMap<Long,com.foresight.fcms.accounting.service.AccountingService.Choice>();
            accounts.choices("",0,false,"SERVICE").items().forEach(a->options.put(a.id(),a));
            var ids=form.getFields().stream().filter(Objects::nonNull).map(CatalogForm.FieldRow::getAccountId).filter(Objects::nonNull).distinct().limit(32).toList();
            accounts.selected(ids).forEach(a->options.put(a.id(),a));
            m.addAttribute("accountChoices",options.values());
            m.addAttribute("types",catalog.types());
        }
        if(id!=null) recordBreadcrumb(section,definition(section,id),m);
        m.addAttribute("breadcrumbCurrent",id==null?"common.create":"common.edit");
        return "catalog/definition-form";
    }
    @PostMapping({"","/{id}"})
    @PreAuthorize("hasAuthority('catalog.manage')")
    String save(@PathVariable String section,@PathVariable(required=false) Long id,@ModelAttribute("form") CatalogForm f,
            BindingResult errors,Model m,RedirectAttributes out,@RequestParam(defaultValue="save") String command) {
        if(!command.equals("save")) {
            if(!section.equals("services") || f.getFields().size()>32) throw new IllegalArgumentException("error.invalid");
            if(command.equals("add")) {
                if(f.getFields().size()<32) f.getFields().add(new CatalogForm.FieldRow());
            } else if(command.matches("(remove|up|down)-[0-9]{1,2}")) {
                var action=command.split("-");
                int index=Integer.parseInt(action[1]);
                if(index>=f.getFields().size()) throw new IllegalArgumentException("error.invalid");
                if(action[0].equals("remove")) {
                    if(f.getFields().size()>1) f.getFields().remove(index);
                } else {
                    int target=index+(action[0].equals("up")?-1:1);
                    if(target>=0 && target<f.getFields().size()) Collections.swap(f.getFields(),index,target);
                }
            } else throw new IllegalArgumentException("error.invalid");
            return setup(section,id,m);
        }
        if(!errors.hasErrors()) try {
            long saved=catalog.save(kind(section),id,f);
            String detail=base(section)+"/"+saved;
            if(section.equals("client-types")) {
                var type=catalog.get(saved);
                detail=access.current().has("client.read")?"/clients/"+type.slug():detail+"/fields";
            }
            return ResourceFeedback.success(out,id==null?base(section):detail,"feedback.saved",id==null?detail:null);
        } catch(RuntimeException e) { recover(errors,e); }
        return setup(section,id,m);
    }
    @GetMapping("/{id}/{task:fields}/new")
    String setupTask(@PathVariable String section,@PathVariable long id,@PathVariable String task,Model m) {
        requireType(section); var d=definition(section,id); var f=new CatalogForm(); f.setRevision(d.revision()); 
        m.addAttribute("form",f); return taskForm(section,id,task,m);
    }
    private String taskForm(String section,long id,String task,Model m) {
        access.require("catalog.manage");
        var d=definition(section,id);
        m.addAttribute("definition",d); m.addAttribute("task",task);
        recordBreadcrumb(section,d,m);
        m.addAttribute("breadcrumbCurrent","catalog.fieldNew");
        m.addAttribute("formAction",base(section)+"/"+id+"/"+task); return "catalog/setup-form";
    }
    private void recordBreadcrumb(String section,CatalogService.Definition definition,Model model) {
        model.addAttribute("breadcrumbRecordUrl",base(section)+"/"+definition.id()
                +(section.equals("client-types")?"/fields":""));
        model.addAttribute("breadcrumbRecordName",definition.label(org.springframework.context.i18n.LocaleContextHolder.getLocale()));
    }

    @PostMapping("/{id}/{task:fields}")
    String apply(@PathVariable String section,@PathVariable long id,@PathVariable String task,
            @ModelAttribute("form") CatalogForm f,BindingResult errors,Model m,RedirectAttributes out) {
        definition(section,id);
        if(!errors.hasErrors()) try {
            requireType(section); catalog.field(id,null,f);
            return ResourceFeedback.success(out, base(section)+"/"+id+(section.equals("client-types")?"/fields":""), "feedback.saved", null);
        } catch(RuntimeException e) { recover(errors,e); }
        return taskForm(section,id,task,m);
    }
    @PostMapping("/{id}/fields/{field}/retire")
    @PreAuthorize("hasAuthority('catalog.manage')")
    String retire(@PathVariable String section,@PathVariable long id,@PathVariable long field,@ModelAttribute CatalogForm form,RedirectAttributes out) {
        requireType(section); definition(section,id); catalog.field(id,field,form); return ResourceFeedback.success(out, base(section)+"/"+id+(section.equals("client-types")?"/fields":""), "feedback.saved", null);
    }
    private static void recover(BindingResult errors,RuntimeException e) {
        if(e instanceof OptimisticLockingFailureException) errors.reject("error.stale");
        else if(e instanceof IllegalArgumentException invalid) FormErrors.reject(errors,invalid,"error.invalid");
        else if(e instanceof DataIntegrityViolationException conflict) FormErrors.conflict(errors,conflict,
                Map.of("fcms_catalog_name","nameEn","fcms_catalog_prefix_key","prefix","fcms_catalog_active_field","nameEn"));
        else throw e;
    }
}
