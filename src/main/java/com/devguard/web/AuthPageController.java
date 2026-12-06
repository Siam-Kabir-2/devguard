package com.devguard.web;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Renders the sign-in and registration pages, including the database-free starter preview.
 */
@Controller
public class AuthPageController {

	@GetMapping("/login")
	public String login(Authentication authentication) {
		return isSignedIn(authentication) ? "redirect:/dashboard" : "auth/login";
	}

	@GetMapping("/register")
	public String register(Authentication authentication, Model model) {
		if (isSignedIn(authentication)) {
			return "redirect:/dashboard";
		}
		model.addAttribute("registration", new RegistrationForm());
		return "auth/register";
	}

	private static boolean isSignedIn(Authentication authentication) {
		return authentication != null && authentication.isAuthenticated()
				&& !(authentication instanceof AnonymousAuthenticationToken);
	}
}
