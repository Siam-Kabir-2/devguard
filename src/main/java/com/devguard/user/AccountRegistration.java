package com.devguard.user;

import java.time.Instant;
import java.util.Set;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!starter")
public class AccountRegistration {

	private final UserAccountRepository users;
	private final RoleRepository roles;
	private final PasswordEncoder passwords;

	public AccountRegistration(UserAccountRepository users, RoleRepository roles, PasswordEncoder passwords) {
		this.users = users;
		this.roles = roles;
		this.passwords = passwords;
	}

	@Transactional
	public long register(String email, String password) {
		return create(email, password, null, Set.of(RoleCode.SELLER)).getId();
	}

	// Administrative creation uses this operation inside the account administration transaction.
	UserAccount create(String email, String password, String displayName, Set<RoleCode> rolesToGrant) {
		String normalizedEmail = UserAccount.normalizeEmail(email);
		if (!PasswordRules.isValidNewPassword(password)) {
			throw new AccountException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", PasswordRules.LENGTH_MESSAGE);
		}
		if (users.existsByEmail(normalizedEmail)) {
			throw duplicateEmail();
		}
		Instant now = Instant.now();
		String name = displayName == null || displayName.isBlank() ? null : displayName.strip();
		UserAccount account = new UserAccount(normalizedEmail, passwords.encode(password), name, now);
		for (RoleCode code : rolesToGrant) {
			account.grantRole(requiredRole(code), now);
		}
		try {
			return users.saveAndFlush(account);
		}
		catch (DataIntegrityViolationException ex) {
			if (ex.getCause() instanceof ConstraintViolationException violation
					&& "uq_users_email".equals(violation.getConstraintName())) {
				throw duplicateEmail();
			}
			throw ex;
		}
	}

	private Role requiredRole(RoleCode code) {
		return roles.findByCode(code).orElseThrow(() -> new IllegalStateException("A required role is missing."));
	}

	private static AccountException duplicateEmail() {
		return new AccountException(HttpStatus.CONFLICT, "EMAIL_IN_USE", "An account already uses this email address.");
	}
}
