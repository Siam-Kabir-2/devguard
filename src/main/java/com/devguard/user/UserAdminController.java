package com.devguard.user;

import com.devguard.auth.DevGuardPrincipal;
import com.devguard.user.UserAdminService.AccountResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!starter")
@RequestMapping("/api/v1/users")
public class UserAdminController {

	private final UserAdminService users;

	public UserAdminController(UserAdminService users) {
		this.users = users;
	}

	@GetMapping
	AccountPage list(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		Page<AccountResponse> result = users.list(page, size);
		return new AccountPage(result.getContent(), result.getNumber(), result.getSize(), result.getTotalElements());
	}

	@GetMapping("/{id}")
	AccountResponse get(@PathVariable long id) {
		return users.get(id);
	}

	@PostMapping
	ResponseEntity<AccountResponse> create(@AuthenticationPrincipal DevGuardPrincipal actor,
			@Valid @RequestBody CreateAccount request) {
		AccountResponse account = users.create(actor.userId(), request.email(), request.password(),
				request.displayName(), request.roles());
		return ResponseEntity.created(URI.create("/api/v1/users/" + account.id())).body(account);
	}

	@PatchMapping("/{id}")
	AccountResponse update(@AuthenticationPrincipal DevGuardPrincipal actor, @PathVariable long id,
			@Valid @RequestBody UpdateAccount request) {
		return users.update(actor.userId(), id, request.displayName(), request.enabled(), request.roles());
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void disable(@AuthenticationPrincipal DevGuardPrincipal actor, @PathVariable long id) {
		users.disable(actor.userId(), id);
	}

	record CreateAccount(
			@NotBlank @Email @Pattern(regexp = "(?U)\\S+") @Size(max = 254) String email,
			@NotBlank @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String password,
			@Size(max = 120) String displayName,
			@NotNull @Size(min = 1, max = 3) Set<@NotNull RoleCode> roles) {

		CreateAccount {
			email = email == null ? null : email.strip();
		}

		@AssertTrue(message = PasswordRules.LENGTH_MESSAGE)
		public boolean isPasswordLengthValid() {
			return password == null || password.isBlank() || PasswordRules.isValidNewPassword(password);
		}

		@Override
		public String toString() {
			return "CreateAccount";
		}
	}

	record UpdateAccount(@Size(max = 120) String displayName, Boolean enabled,
			@Size(min = 1, max = 3) Set<@NotNull RoleCode> roles) {
	}

	record AccountPage(List<AccountResponse> items, int page, int size, long totalElements) {
	}
}
