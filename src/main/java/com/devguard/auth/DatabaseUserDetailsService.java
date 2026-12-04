package com.devguard.auth;

import com.devguard.user.UserAccount;
import com.devguard.user.UserAccountRepository;
import java.time.Instant;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("!starter")
public class DatabaseUserDetailsService implements UserDetailsService {

	private final UserAccountRepository users;

	public DatabaseUserDetailsService(UserAccountRepository users) {
		this.users = users;
	}

	@Override
	@Transactional(readOnly = true)
	public UserDetails loadUserByUsername(String email) {
		if (email == null || email.isBlank() || email.strip().length() > 254) {
			throw new UsernameNotFoundException("Invalid credentials.");
		}
		UserAccount account = users.lookupByEmail(email).orElseThrow(
				() -> new UsernameNotFoundException("Invalid credentials."));
		if (account.getRoles().isEmpty()) {
			throw new UsernameNotFoundException("Invalid credentials.");
		}
		return new AccountDetails(account);
	}

	/** Used only for credential verification. The authenticated session gets a DevGuardPrincipal. */
	static final class AccountDetails extends User {

		private final Instant revision;

		AccountDetails(UserAccount account) {
			super(account.getId().toString(), account.passwordHash(), account.isEnabled(), true, true, true,
					account.getRoles().stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role.getCode())).toList());
			revision = account.getUpdatedAt();
		}

		Instant revision() {
			return revision;
		}
	}
}
