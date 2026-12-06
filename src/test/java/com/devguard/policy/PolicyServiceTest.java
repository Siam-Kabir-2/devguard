package com.devguard.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import com.devguard.project.ProjectAccess;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class PolicyServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-06T00:00:00Z");
	private static final ProjectActor ADMIN = new ProjectActor(1L, Set.of("ADMIN"));
	private static final ProjectActor SELLER = new ProjectActor(7L, Set.of("SELLER"));
	private static final ProjectActor BUYER = new ProjectActor(9L, Set.of("BUYER"));

	@Mock
	private ReleasePolicyRepository policies;

	@Mock
	private ProjectPolicyAssignmentRepository assignments;

	@Mock
	private ProjectService projectService;

	private PolicyService service() {
		return new PolicyService(policies, assignments, projectService, Clock.fixed(NOW, ZoneOffset.UTC));
	}

	@Test
	void rejectsNonAdminPolicyWritesAndDuplicateActiveNames() {
		CreatePolicyRequest req = new CreatePolicyRequest("Strict", 0, 1, 2, 5, true, false);
		assertThatThrownBy(() -> service().create(SELLER, req))
				.isInstanceOf(PolicyException.class)
				.extracting("status")
				.isEqualTo(HttpStatus.FORBIDDEN);

		given(policies.existsByNameIgnoreCaseAndActiveTrue("Strict")).willReturn(true);
		assertThatThrownBy(() -> service().create(ADMIN, req))
				.isInstanceOf(PolicyException.class)
				.extracting("status")
				.isEqualTo(HttpStatus.CONFLICT);
	}

	@Test
	void updateCreatesNextImmutableVersionAndDeactivatesPriorPolicy() {
		ReleasePolicy existing = new ReleasePolicy("Strict", 1, 0, 2, 5, 10, true, true, false, 1L, NOW);
		given(policies.findByIdForUpdate(5L)).willReturn(Optional.of(existing));
		given(policies.findMaxVersionForName("Strict")).willReturn(1);
		given(policies.saveAndFlush(any(ReleasePolicy.class))).willAnswer(inv -> inv.getArgument(0));

		ReleasePolicy updated = service().update(ADMIN, 5L, new UpdatePolicyRequest(0, 1, null, null, null, null));

		assertThat(existing.isActive()).isFalse();
		assertThat(updated.getVersion()).isEqualTo(2);
		assertThat(updated.getMaxHighVulnerabilities()).isEqualTo(1);
		assertThat(updated.getMaxMajorQualityIssues()).isEqualTo(5);
	}

	@Test
	void preventsDeactivatingDefaultPolicy() {
		ReleasePolicy defaultPolicy = new ReleasePolicy("Default", 1, 0, 2, 5, 10, true, true, true, null, NOW);
		given(policies.findByIdForUpdate(1L)).willReturn(Optional.of(defaultPolicy));

		assertThatThrownBy(() -> service().deactivate(ADMIN, 1L))
				.isInstanceOf(PolicyException.class)
				.extracting("code")
				.isEqualTo("DEFAULT_POLICY_REQUIRED");
		assertThatThrownBy(() -> service().update(ADMIN, 1L, new UpdatePolicyRequest(null, null, null, null, null, false)))
				.isInstanceOf(PolicyException.class)
				.extracting("code")
				.isEqualTo("DEFAULT_POLICY_REQUIRED");
		assertThat(defaultPolicy.isDefaultPolicy()).isTrue();
	}

	@Test
	void assignmentEnforcesManagePermissionArchivedGuardAndActivePolicy() {
		given(projectService.resolveAccess(BUYER, 10L))
				.willReturn(new ProjectAccess(10L, 7L, "https://github.com/octo/demo", false, false));
		assertThatThrownBy(() -> service().assignToProject(BUYER, 10L, 1L))
				.isInstanceOf(PolicyException.class)
				.extracting("status")
				.isEqualTo(HttpStatus.FORBIDDEN);

		given(projectService.resolveAccess(SELLER, 10L))
				.willReturn(new ProjectAccess(10L, 7L, "https://github.com/octo/demo", true, true));
		assertThatThrownBy(() -> service().assignToProject(SELLER, 10L, 1L))
				.isInstanceOf(PolicyException.class)
				.extracting("code")
				.isEqualTo("PROJECT_ARCHIVED");

		given(projectService.resolveAccess(SELLER, 10L))
				.willReturn(new ProjectAccess(10L, 7L, "https://github.com/octo/demo", false, true));
		ReleasePolicy active = new ReleasePolicy("Strict", 1, 0, 1, 3, 8, true, true, false, 1L, NOW);
		ReflectionTestUtils.setField(active, "id", 2L);
		given(policies.findByIdForUpdate(2L)).willReturn(Optional.of(active));
		given(assignments.findById(10L)).willReturn(Optional.empty());

		ProjectPolicyAssignmentResponse response = service().assignToProject(SELLER, 10L, 2L);
		verify(assignments).saveAndFlush(any(ProjectPolicyAssignment.class));
		assertThat(response.explicitAssignment()).isTrue();
		assertThat(response.policy().label()).isEqualTo("Strict v1");
	}
}
