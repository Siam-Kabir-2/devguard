package com.devguard.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class ProjectActorResolverTest {

	private final ProjectActorResolver resolver = new ProjectActorResolver();

	@Test
	void readsUserIdAndRolesWithoutPrefix() {
		var authentication = new TestingAuthenticationToken("7", "secret", "ROLE_SELLER", "ROLE_BUYER", "SCOPE_x");

		ProjectActor actor = resolver.resolve(authentication);

		assertThat(actor.userId()).isEqualTo(7L);
		assertThat(actor.roles()).containsExactlyInAnyOrder("SELLER", "BUYER");
		assertThat(actor.canCreateProjects()).isTrue();
		assertThat(actor.isAdmin()).isFalse();
	}

	@Test
	void rejectsMissingAuthentication() {
		assertThatThrownBy(() -> resolver.resolve(null))
			.isInstanceOf(ProjectAccessDeniedException.class);
	}

	@Test
	void rejectsAnonymousUsers() {
		var anonymous = new AnonymousAuthenticationToken("key", "anonymousUser",
				List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));

		assertThatThrownBy(() -> resolver.resolve(anonymous))
			.isInstanceOf(ProjectAccessDeniedException.class);
	}

	@Test
	void rejectsPrincipalsWhoseNameIsNotAUserId() {
		var authentication = new TestingAuthenticationToken("someone@example.com", "secret", "ROLE_SELLER");

		assertThatThrownBy(() -> resolver.resolve(authentication))
			.isInstanceOf(ProjectAccessDeniedException.class);
	}
}
