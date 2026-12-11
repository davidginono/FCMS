package com.foresight.fcms.accounting.controller;

import com.foresight.fcms.accounting.dto.*;
import com.foresight.fcms.accounting.service.*;
import com.foresight.fcms.shared.controller.*;
import com.foresight.fcms.shared.dto.RegisterQuery;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/accounting/statements")
@PreAuthorize("hasAuthority('accounting.report')")
public class EquityConfigurationController {
    private final EquityReportingService equity;
    private final JournalService journals;
    public EquityConfigurationController(EquityReportingService equity,JournalService journals) {this.equity=equity;this.journals=journals;}
    @InitBinder("layoutForm") public void layoutBinder(WebDataBinder b) {
        b.setAllowedFields("requestKey","revision","name","nameSw","accounts","retained","position","category","reason","remove");b.setAutoGrowCollectionLimit(1000);
    }
    @InitBinder("movementForm") public void movementBinder(WebDataBinder b) {b.setAllowedFields("requestKey","revision","choice","reason");}
    @GetMapping("/layout") public String layout(@ModelAttribute("query") RegisterQuery q,Model m) {
        m.addAttribute("layout",equity.layout());m.addAttribute("pending",equity.pending(q));return "accounting/equity/layout";
    }
    @GetMapping("/layout/{type:groups|movements}/{index}") @PreAuthorize("hasAuthority('accounting.setup') and hasAuthority('accounting.report')")
    public String edit(@PathVariable String type,@PathVariable int index,@RequestParam long revision,Model m) {
        m.addAttribute("layoutForm",equity.edit(type,index,revision));itemOptions(type,index,m);return "accounting/equity/item";
    }
    private void itemOptions(String type,int index,Model m) {
        m.addAttribute("itemType",type);m.addAttribute("itemIndex",index);m.addAttribute("types",EquityReportingService.types("JOURNAL"));
        if(type.equals("groups"))m.addAttribute("accounts",equity.accounts());
    }
    @PostMapping("/layout/{type:groups|movements}/{index}") @PreAuthorize("hasAuthority('accounting.setup') and hasAuthority('accounting.report')")
    public String save(@PathVariable String type,@PathVariable int index,@Valid @ModelAttribute("layoutForm") EquityLayoutForm f,BindingResult errors,Model m,RedirectAttributes redirect) {
        if(!errors.hasErrors())try {
            long id=equity.saveItem(type,index,f);
            if(id==0)return ResourceFeedback.info(redirect,"/accounting/statements/layout","equity.unchanged");
            return ResourceFeedback.success(redirect,"/accounting/statements/layout","equity.feedback.proposed","/accounting/statements/layout/revisions/"+id);
        }catch(IllegalArgumentException e){FormErrors.reject(errors,e,"error.conflict");}
         catch(org.springframework.dao.DataAccessException e){errors.reject("error.conflict");}
        itemOptions(type,index,m);return "accounting/equity/item";
    }
    @GetMapping("/layout/revisions/{id}") public String revision(@PathVariable long id,Model m) {
        m.addAttribute("revision",equity.revision(id));return "accounting/equity/revision";
    }
    @PostMapping("/layout/revisions/{id}") @PreAuthorize("hasAuthority('accounting.review') and hasAuthority('accounting.report')")
    public String review(@PathVariable long id,@RequestParam long version,@RequestParam boolean approve,@RequestParam String reason,Model m,RedirectAttributes redirect) {
        try {equity.review(id,version,approve,reason);return ResourceFeedback.success(redirect,"/accounting/statements/layout","feedback.saved",null);}
        catch(IllegalArgumentException|org.springframework.dao.DataAccessException e){m.addAttribute("reviewError",true);m.addAttribute("reason",reason);return revision(id,m);}
    }
    @GetMapping("/movements") public String movements(@ModelAttribute("query") RegisterQuery q,Model m) {
        m.addAttribute("records",equity.movements(q));m.addAttribute("resourceKey","equity-movements");m.addAttribute("baseUrl","/accounting/statements/movements");return "accounting/equity/movements";
    }
    @GetMapping("/movements/{id}") @PreAuthorize("hasAuthority('accounting.setup') and hasAuthority('accounting.report') and hasAuthority('accounting.read')")
    public String movement(@PathVariable long id,Model m) {
        var f=new EquityMovementForm();f.setRevision(equity.journalRevision(id));
        var selected=equity.captured(id);if(selected!=null)f.setChoice(selected.rowKey()==null || selected.rowKey().isBlank()?selected.category().name():selected.rowKey());
        m.addAttribute("movementForm",f);movementOptions(id,m);return "accounting/equity/movement";
    }
    private void movementOptions(long id,Model m) {
        var j=journals.find(id);var options=equity.options(j.kind());m.addAttribute("journal",j);m.addAttribute("options",options);
        var form=(EquityMovementForm)m.getAttribute("movementForm");
        m.addAttribute("choiceUnavailable",!form.getChoice().isBlank() && options.stream().noneMatch(o->o.value().equals(form.getChoice())));
    }
    @PostMapping("/movements/{id}") @PreAuthorize("hasAuthority('accounting.setup') and hasAuthority('accounting.report') and hasAuthority('accounting.read')")
    public String classify(@PathVariable long id,@Valid @ModelAttribute("movementForm") EquityMovementForm f,BindingResult errors,Model m,RedirectAttributes redirect) {
        if(!errors.hasErrors())try {
            long revision=equity.classify(id,f);
            return ResourceFeedback.success(redirect,"/accounting/statements/movements","equity.feedback.proposed","/accounting/statements/layout/revisions/"+revision);
        }catch(IllegalArgumentException e){FormErrors.reject(errors,e,"error.conflict");}
         catch(org.springframework.dao.DataAccessException e){errors.reject("error.conflict");}
        movementOptions(id,m);return "accounting/equity/movement";
    }
}
