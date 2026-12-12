package com.shadrin.sales_helper.admin;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Serves the Vite admin SPA from classpath:/static/admin/ (baked into the jar).
 */
@Controller
public class AdminUiController {

    @GetMapping({"/admin", "/admin/"})
    public String adminIndex() {
        return "forward:/admin/index.html";
    }
}
