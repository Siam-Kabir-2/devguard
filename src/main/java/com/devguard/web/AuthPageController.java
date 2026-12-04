package com.devguard.web;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Renders the sign-in and registration pages only. Credential checking, account creation and
 * logout are handled by Spring Security and the authentication feature (#3).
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
