package com.travelassistant.server.controller.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** 为已知的前端路由提供 SPA 入口，API 和静态资源保持独立处理。 */
@Controller
public class PageController {
    @GetMapping({
        "/",
        "/login",
        "/app",
        "/planner",
        "/admin",
        "/api-console",
        "/food",
        "/mobile",
        "/settings",
        "/demo",
        "/planner.html",
        "/admin.html",
        "/api-console.html",
        "/food.html",
        "/mobile.html",
        "/settings.html",
        "/demo.html"
    })
    public String appPage() {
        return "forward:/index.html";
    }

    @GetMapping({"/login.html", "/app.html"})
    public String legacyLogin() {
        return "redirect:/";
    }

    @GetMapping({"/chat.html", "/ticket-assistant.html"})
    public String legacyPlanner() {
        return "redirect:/planner";
    }
}
