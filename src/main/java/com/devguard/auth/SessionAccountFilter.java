package com.devguard.auth;

import com.devguard.user.UserAccountRepository;
import com.devguard.user.UserAccountRepository.EnabledGrant;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

/** A role or account change takes effect on the next request that uses the session. */
public final class SessionAccountFilter extends OncePerRequestFilter {

	private final UserAccountRepository users;
	private final SecurityContextLogoutHandler logout = new SecurityContextLogoutHandler();
	private final CookieClearingLogoutHandler clearCookie = new CookieClearingLogoutHandler("JSESSIONID");

	public SessionAccountFilter(UserAccountRepository users) {
		this.users = users;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof DevGuardPrincipal principal) {
			List<EnabledGrant> grants = users.findEnabledGrants(principal.userId());
			Set<String> current = grants.stream().map(grant -> "ROLE_" + grant.getCode())
				.collect(Collectors.toUnmodifiableSet());
			if (!current.equals(principal.authorities()) || grants.isEmpty()
					|| !grants.getFirst().getRevision().equals(principal.accountRevision())) {
				logout.logout(request, response, authentication);
				clearCookie.logout(request, response, authentication);
			}
		}
		chain.doFilter(request, response);
	}
}
