package com.devguard.auth;

import java.io.Serializable;
import java.security.Principal;
import java.time.Instant;
import java.util.Set;

public record DevGuardPrincipal(long userId, Set<String> authorities, Instant accountRevision)
		implements Principal, Serializable {

	public DevGuardPrincipal {
		authorities = Set.copyOf(authorities);
	}

	@Override
	public String getName() {
		return Long.toString(userId);
	}
}
