package com.bizpilot.common;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class SpaForwardController {

  @GetMapping({
    "/demo",
    "/workspace",
    "/login",
    "/register",
    "/setup",
    "/workspaces/{workspaceId}"
  })
  public String forwardSpaRoutes() {
    return "forward:/index.html";
  }
}
