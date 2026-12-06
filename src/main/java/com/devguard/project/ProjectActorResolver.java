package com.devguard.project;

import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

/**
 * Turns the Spring Security session into a {@link ProjectActor}.
 *
 * <p>Contract with the authentication feature (#3): the principal name is the numeric user ID and
 * roles are granted as {@code ROLE_ADMIN}, {@code ROLE_SELLER} and {@code ROLE_BUYER}. If #3 exposes
 * a dedicated current-user type, change only this class.
 */
@Component
public class ProjectActorResolver {

	private static final String ROLE_PREFIX = "ROLE_";

	public ProjectActor resolve(Authentication authentication) {
		if (authentication == null || !authentication.isAuthenticated()
				|| authentication instanceof AnonymousAuthenticationToken) {
			throw new ProjectAccessDeniedException();
		}
		long userId;
		try {
			userId = Long.parseLong(authentication.getName());
		}
		catch (NumberFormatException ex) {
			throw new ProjectAccessDeniedException();
		}
		Set<String> roles = authentication.getAuthorities().stream()
			.map(GrantedAuthority::getAuthority)
			.filter(authority -> authority.startsWith(ROLE_PREFIX))
			.map(authority -> authority.substring(ROLE_PREFIX.length()))
			.collect(Collectors.toUnmodifiableSet());
		return new ProjectActor(userId, roles);
	}
}
