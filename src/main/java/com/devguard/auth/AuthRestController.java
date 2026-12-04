package com.devguard.auth;

import com.devguard.user.AccountRegistration;
import com.devguard.web.RegistrationForm;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!starter")
@RequestMapping("/api/v1/auth")
public class AuthRestController {

	private final AccountRegistration registration;

	public AuthRestController(AccountRegistration registration) {
		this.registration = registration;
	}

	@PostMapping("/register")
	ResponseEntity<Void> register(@Valid @RequestBody RegistrationForm request) {
		long id = registration.register(request.getEmail(), request.getPassword());
		return ResponseEntity.created(URI.create("/api/v1/users/" + id)).build();
	}

	@GetMapping("/me")
	IdentityResponse me(@AuthenticationPrincipal DevGuardPrincipal principal) {
		return new IdentityResponse(principal.userId(), principal.authorities());
	}

	record IdentityResponse(long userId, Set<String> authorities) {
	}
}
