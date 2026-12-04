package com.devguard.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Dashboard shell. It deliberately shows no counts until the project (#5) and analysis (#9)
 * services exist, so the page never displays invented figures.
 */
@Controller
public class DashboardController {

	@GetMapping("/dashboard")
	public String dashboard() {
		return "dashboard/index";
	}
}
