package com.foresight.fcms.accounting.controller;

import com.foresight.fcms.accounting.dto.*;
import com.foresight.fcms.accounting.service.ClientAccountMappingService;
import com.foresight.fcms.shared.controller.*;
import com.foresight.fcms.shared.dto.*;
import jakarta.validation.Valid;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.util.*;

@Controller
@RequestMapping(ClientAccountMappingController.BASE)
@PreAuthorize("hasAuthority('client.accounts.read')")
public class ClientAccountMappingController {
    public static final String BASE="/accounting/config/transactions/client-finance";
    private final ClientAccountMappingService mappings;
    public ClientAccountMappingController(ClientAccountMappingService mappings) { this.mappings=mappings; }
    @InitBinder("mappingForm")
    public void bindMapping(WebDataBinder b) { b.setAllowedFields("category","field","transactionId","reason","requestKey"); }
    @InitBinder("reviewForm")
    public void bindReview(WebDataBinder b) { b.setAllowedFields("version","reason"); }
    private void context(Model m,String category,boolean nested) {
        ClientAccountField.category(category);
        m.addAttribute("clientAccountCategory",category);
        m.addAttribute("clientAccountCategories",List.of("saccos","amcos","unions","microfinance","others"));
        m.addAttribute("categoryLabels",Map.of("saccos","client.category.saccos","amcos","client.category.amcos",
                "unions","client.category.unions","microfinance","client.category.microfinance_clients","others","client.category.other_clients"));
        m.addAttribute("breadcrumbCurrent","client.accounts.title");
        m.addAttribute("breadcrumbUrl",BASE+"?category="+category);
        m.addAttribute("breadcrumbLabel","client.accounts.title");
        m.addAttribute("breadcrumbParentAllowed",true);
        m.addAttribute("breadcrumbCollection",false);
        @SuppressWarnings("unchecked") var permissions=(Set<String>)m.getAttribute("permissions");
        boolean allowed=permissions!=null&&permissions.contains("workspace.accounting")&&permissions.contains("accounting.read");
        m.addAttribute("transactionsAllowed",allowed);
        if(nested&&allowed) {
            m.addAttribute("breadcrumbCategoryUrl","/accounting/config/transactions");
            m.addAttribute("breadcrumbCategoryLabel","config.transactions");
        }
    }
    @GetMapping
    public String register(@RequestParam(defaultValue="saccos") String category,
                           @ModelAttribute("query") RegisterQuery q, Model m) {
        context(m,category,false);
        m.addAttribute("breadcrumbUrl","/accounting/config/transactions");
        m.addAttribute("breadcrumbLabel","config.transactions");
        m.addAttribute("breadcrumbParentAllowed",m.getAttribute("transactionsAllowed"));
        m.addAttribute("records",mappings.register(category,q));
        m.addAttribute("baseUrl",BASE);m.addAttribute("resourceKey","client-account-mappings");
        m.addAttribute("hideDateFilters",true);m.addAttribute("registerStatuses",List.of("PENDING","APPROVED","REJECTED","RETIRED"));
        return "accounting/config/client-account-mappings";
    }
    @GetMapping("/new")
    @PreAuthorize("hasAuthority('client.accounts.configure')")
    public String create(@RequestParam(defaultValue="saccos") String category,
                         @RequestParam(defaultValue="CASH") String field, Model m) {
        var f=new ClientAccountMappingForm();f.setCategory(category);
        f.setField(ClientAccountField.fields(category).stream().anyMatch(x->x.name().equals(field))?field:"CASH");
        m.addAttribute("mappingForm",f);return createModel(f,m);
    }
    private String createModel(ClientAccountMappingForm f,Model m) {
        context(m,f.getCategory(),true);
        m.addAttribute("fields",ClientAccountField.fields(f.getCategory()));
        m.addAttribute("selectedField",ClientAccountField.field(f.getCategory(),f.getField()));
        var choices=new ArrayList<>(mappings.choices(f.getCategory(),f.getField(),"",0).items());
        // Recover a submitted native selection even when it is outside the first choice page.
        if(f.getTransactionId()!=null&&choices.stream().noneMatch(c->c.id()==f.getTransactionId()))
            choices.add(new ClientAccountMappingService.Choice(f.getTransactionId(),"#"+f.getTransactionId()));
        m.addAttribute("transactionChoices",choices);
        m.addAttribute("breadcrumbCurrent","client.accounts.propose");
        return "accounting/config/client-account-mapping-new";
    }
    @GetMapping("/choices")
    @ResponseBody
    @PreAuthorize("hasAuthority('client.accounts.configure')")
    public ChoicePage<ClientAccountMappingService.Choice> choices(@RequestParam String category,@RequestParam String field,
                    @RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page) {
        return mappings.choices(category,field,search,page);
    }
    @PostMapping
    @PreAuthorize("hasAuthority('client.accounts.configure')")
    public String propose(@Valid @ModelAttribute("mappingForm") ClientAccountMappingForm f,BindingResult b,
                          Model m,RedirectAttributes redirect) {
        // Validate category/field before using either to build URLs or page choices.
        ClientAccountField.field(f.getCategory(),f.getField());
        if(!b.hasErrors())try {
            long id=mappings.propose(f);
            return ResourceFeedback.success(redirect,BASE+"?category="+f.getCategory(),
                    "client.accounts.proposed",BASE+"/"+id);
        } catch(IllegalArgumentException e) { FormErrors.reject(b,e,e.getMessage()); }
          catch(DataAccessException e) { FormErrors.conflict(b,e,Map.of("client_finance_mapping_pending","field")); }
        return createModel(f,m);
    }
    @GetMapping("/{id:[0-9]+}")
    public String detail(@PathVariable long id,Model m) {
        var mapping=mappings.find(id);var f=new ClientAccountReviewForm();f.setVersion(mapping.version());
        m.addAttribute("reviewForm",f);return detailModel(mapping,m);
    }
    private String detailModel(ClientAccountMappingService.Mapping mapping,Model m) {
        context(m,mapping.category(),true);m.addAttribute("mapping",mapping);
        m.addAttribute("breadcrumbCurrent","client.accounts.detail");
        return "accounting/config/client-account-mapping-detail";
    }
    @PostMapping("/{id:[0-9]+}/actions/{action:approve|reject}")
    @PreAuthorize("hasAuthority('client.accounts.review')")
    public String review(@PathVariable long id,@PathVariable String action,
                         @Valid @ModelAttribute("reviewForm") ClientAccountReviewForm f,BindingResult b,
                         Model m,RedirectAttributes redirect) {
        if(!b.hasErrors())try {
            mappings.review(id,f,action);
            var mapping=mappings.find(id);
            return ResourceFeedback.success(redirect,BASE+"?category="+mapping.category(),
                    action.equals("approve")?"client.accounts.approved":"client.accounts.rejected",BASE+"/"+id);
        } catch(IllegalArgumentException e) { FormErrors.reject(b,e,e.getMessage()); }
          catch(DataAccessException e) { b.reject("error.conflict"); }
        return detailModel(mappings.find(id),m);
    }
}
