package com.devguard.auth;

import com.devguard.user.PasswordRules;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;

public final class DatabaseAuthenticationProvider extends DaoAuthenticationProvider {

	public DatabaseAuthenticationProvider(DatabaseUserDetailsService users, PasswordEncoder passwords) {
		super(users);
		setPasswordEncoder(passwords);
	}

	@Override
	public Authentication authenticate(Authentication request) {
		if (!(request.getCredentials() instanceof String password) || !PasswordRules.fitsBcrypt(password)) {
			throw new BadCredentialsException("Invalid credentials.");
		}
		return super.authenticate(request);
	}

	@Override
	protected Authentication createSuccessAuthentication(Object principal, Authentication request, UserDetails user) {
		Set<String> authorities = user.getAuthorities().stream().map(GrantedAuthority::getAuthority)
			.collect(Collectors.toUnmodifiableSet());
		DatabaseUserDetailsService.AccountDetails account = (DatabaseUserDetailsService.AccountDetails) user;
		DevGuardPrincipal identity = new DevGuardPrincipal(Long.parseLong(user.getUsername()), authorities, account.revision());
		UsernamePasswordAuthenticationToken result =
				UsernamePasswordAuthenticationToken.authenticated(identity, null, user.getAuthorities());
		result.setDetails(request.getDetails());
		return result;
	}
}
