package com.devguard.project;

import java.util.Set;

/**
 * The signed-in user as the project feature sees them: the numeric user ID and role codes
 * (ADMIN, SELLER, BUYER) without the ROLE_ prefix.
 */
public record ProjectActor(long userId, Set<String> roles) {

	public ProjectActor {
		roles = Set.copyOf(roles);
	}

	public boolean isAdmin() {
		return roles.contains("ADMIN");
	}

	public boolean canCreateProjects() {
		return isAdmin() || roles.contains("SELLER");
	}
}
