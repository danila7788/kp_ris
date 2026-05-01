package org.example.lawyer_platform.service;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class UiController {
    @GetMapping({"/", "/ui"})
    public String home() {
        return "ui/index";
    }
}
