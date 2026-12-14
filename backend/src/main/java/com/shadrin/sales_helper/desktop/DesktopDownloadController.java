package com.shadrin.sales_helper.desktop;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class DesktopDownloadController {

    @GetMapping({"/desktop-updates", "/desktop-updates/"})
    public String index() {
        return "redirect:/desktop-updates/index.html";
    }
}
