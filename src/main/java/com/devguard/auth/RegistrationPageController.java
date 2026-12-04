package com.devguard.auth;

import com.devguard.user.AccountException;
import com.devguard.user.AccountRegistration;
import com.devguard.web.RegistrationForm;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
@Profile("!starter")
public class RegistrationPageController {

	private final AccountRegistration registration;

	public RegistrationPageController(AccountRegistration registration) {
		this.registration = registration;
	}

	@InitBinder("registration")
	void allowRegistrationFields(WebDataBinder binder) {
		binder.setAllowedFields("email", "password", "confirmPassword");
	}

	@PostMapping("/register")
	String register(@Valid @ModelAttribute("registration") RegistrationForm form, BindingResult errors,
			Authentication authentication) {
		if (authentication != null && authentication.isAuthenticated()) {
			return "redirect:/dashboard";
		}
		if (!errors.hasErrors()) {
			try {
				registration.register(form.getEmail(), form.getPassword());
				return "redirect:/login?registered";
			}
			catch (AccountException ex) {
				if (ex.status() != HttpStatus.CONFLICT) {
					throw ex;
				}
				errors.rejectValue("email", ex.code(), ex.getMessage());
			}
		}
		// The template uses plain password inputs, so even rejected binding values stay off the page.
		form.setPassword(null);
		form.setConfirmPassword(null);
		return "auth/register";
	}
}
