package com.foresight.fcms.overview;

import com.foresight.fcms.auth.service.AccessService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class OverviewController {
    private final OverviewService overview;
    private final AccessService access;

    public OverviewController(OverviewService overview, AccessService access) {
        this.overview = overview;
        this.access = access;
    }

    @GetMapping({"/", "/dashboard"})
    public String home() {
        return "redirect:" + overview.home();
    }

    @GetMapping({"/admin/dashboard", "/accounting/dashboard", "/director/dashboard", "/staff/dashboard"})
    public String bookmark(jakarta.servlet.http.HttpServletRequest request) {
        String workspace = request.getServletPath().split("/")[1];
        access.require("workspace." + workspace);
        return home();
    }

    @GetMapping("/overview")
    public String index(@RequestParam(defaultValue = "") String mine, @RequestParam(defaultValue = "") String reviews,
            Model model) {
        model.addAttribute("overview", overview.read(mine, reviews));
        model.addAttribute("pageTitleKey", "nav.overview");
        return "overview/index";
    }
}
