package com.devguard.policy;

import com.devguard.config.ConditionalOnPersistence;
import com.devguard.project.ProjectAccess;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectService;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages versioned release policies and project assignments. Updates create a new immutable
 * version row so prior analysis runs remain linked to the exact thresholds they used.
 */
@Service
@Profile("!starter")
@ConditionalOnPersistence
public class PolicyService {

	public static final int MAX_PAGE_SIZE = 50;

	private final ReleasePolicyRepository policies;
	private final ProjectPolicyAssignmentRepository assignments;
	private final ProjectService projectService;
	private final Clock clock;

	@Autowired
	public PolicyService(ReleasePolicyRepository policies, ProjectPolicyAssignmentRepository assignments,
			ProjectService projectService) {
		this(policies, assignments, projectService, Clock.systemUTC());
	}

	PolicyService(ReleasePolicyRepository policies, ProjectPolicyAssignmentRepository assignments,
			ProjectService projectService, Clock clock) {
		this.policies = policies;
		this.assignments = assignments;
		this.projectService = projectService;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public Page<ReleasePolicy> list(ProjectActor actor, boolean activeOnly, int page, int size) {
		int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
		Pageable pageable = PageRequest.of(Math.max(page, 0), safeSize,
				Sort.by(Sort.Order.desc("defaultPolicy"), Sort.Order.asc("name"), Sort.Order.desc("version")));
		if (!actor.isAdmin() || activeOnly) {
			return policies.findByActiveTrue(pageable);
		}
		return policies.findAll(pageable);
	}

	@Transactional(readOnly = true)
	public ReleasePolicy get(long policyId) {
		return policies.findById(policyId).orElseThrow(PolicyService::policyNotFound);
	}

	@Transactional
	public ReleasePolicy create(ProjectActor actor, CreatePolicyRequest request) {
		requireAdmin(actor);
		String name = request.name().trim();
		if (policies.existsByNameIgnoreCaseAndActiveTrue(name)) {
			throw new PolicyException(HttpStatus.CONFLICT, "POLICY_ALREADY_EXISTS",
					"An active release policy with this name already exists.");
		}
		Instant now = clock.instant();
		boolean makeDefault = Boolean.TRUE.equals(request.makeDefault());
		if (makeDefault) {
			clearExistingDefault(now);
		}
		int nextVersion = policies.findMaxVersionForName(name) + 1;
		ReleasePolicy created = new ReleasePolicy(
				name,
				nextVersion,
				request.maxCriticalVulnerabilities(),
				request.maxHighVulnerabilities(),
				request.maxMajorQualityIssues(),
				request.maxTotalQualityIssues(),
				request.requireSuccessfulCi() == null || request.requireSuccessfulCi(),
				true,
				makeDefault,
				actor.userId(),
				now);
		return saveRevision(created);
	}

	@Transactional
	public ReleasePolicy update(ProjectActor actor, long policyId, UpdatePolicyRequest request) {
		requireAdmin(actor);
		ReleasePolicy current = policies.findByIdForUpdate(policyId).orElseThrow(PolicyService::policyNotFound);
		if (!current.isActive()) {
			throw new PolicyException(HttpStatus.CONFLICT, "POLICY_INACTIVE",
					"Only active release policies can be updated.");
		}
		Instant now = clock.instant();
		boolean wasDefault = current.isDefaultPolicy();
		if (wasDefault && Boolean.FALSE.equals(request.makeDefault())) {
			throw defaultPolicyRequired();
		}
		boolean nextDefault = request.makeDefault() != null ? request.makeDefault() : wasDefault;
		current.deactivate(now);
		policies.saveAndFlush(current);

		if (nextDefault && !wasDefault) {
			clearExistingDefault(now);
		}
		int nextVersion = policies.findMaxVersionForName(current.getName()) + 1;
		ReleasePolicy next = new ReleasePolicy(
				current.getName(),
				nextVersion,
				request.maxCriticalVulnerabilities() != null
						? request.maxCriticalVulnerabilities()
						: current.getMaxCriticalVulnerabilities(),
				request.maxHighVulnerabilities() != null
						? request.maxHighVulnerabilities()
						: current.getMaxHighVulnerabilities(),
				request.maxMajorQualityIssues() != null
						? request.maxMajorQualityIssues()
						: current.getMaxMajorQualityIssues(),
				request.maxTotalQualityIssues() != null
						? request.maxTotalQualityIssues()
						: current.getMaxTotalQualityIssues(),
				request.requireSuccessfulCi() != null
						? request.requireSuccessfulCi()
						: current.isRequireSuccessfulCi(),
				true,
				nextDefault,
				actor.userId(),
				now);
		return saveRevision(next);
	}

	@Transactional
	public void deactivate(ProjectActor actor, long policyId) {
		requireAdmin(actor);
		ReleasePolicy current = policies.findByIdForUpdate(policyId).orElseThrow(PolicyService::policyNotFound);
		if (!current.isActive()) {
			return;
		}
		if (current.isDefaultPolicy()) {
			throw defaultPolicyRequired();
		}
		current.deactivate(clock.instant());
	}

	@Transactional(readOnly = true)
	public ProjectPolicyAssignmentResponse getProjectPolicy(ProjectActor actor, long projectId) {
		ProjectAccess access = projectService.resolveAccess(actor, projectId);
		Optional<ProjectPolicyAssignment> assignment = assignments.findById(access.projectId());
		ReleasePolicy policy = resolvePolicy(assignment);
		Instant assignedAt = assignment.map(ProjectPolicyAssignment::getAssignedAt).orElse(policy.getUpdatedAt());
		return new ProjectPolicyAssignmentResponse(access.projectId(), PolicyResponse.from(policy),
				assignment.isPresent(), assignedAt);
	}

	@Transactional
	public ProjectPolicyAssignmentResponse assignToProject(ProjectActor actor, long projectId, long policyId) {
		ProjectAccess access = projectService.resolveAccess(actor, projectId);
		if (!access.canManage()) {
			throw new PolicyException(HttpStatus.FORBIDDEN, "POLICY_FORBIDDEN",
					"You do not have permission to assign a policy to this project.");
		}
		if (access.archived()) {
			throw new PolicyException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED",
					"Archived projects cannot change their release policy.");
		}
		ReleasePolicy policy = policies.findByIdForUpdate(policyId).orElseThrow(PolicyService::policyNotFound);
		if (!policy.isActive()) {
			throw new PolicyException(HttpStatus.CONFLICT, "POLICY_INACTIVE",
					"Inactive release policies cannot be assigned to a project.");
		}
		Instant now = clock.instant();
		ProjectPolicyAssignment assignment = assignments.findById(access.projectId())
				.map(existing -> {
					existing.assign(policy.getId(), actor.userId(), now);
					return existing;
				})
				.orElseGet(() -> new ProjectPolicyAssignment(access.projectId(), policy.getId(), actor.userId(), now));
		assignments.saveAndFlush(assignment);
		return new ProjectPolicyAssignmentResponse(access.projectId(), PolicyResponse.from(policy), true, now);
	}

	@Transactional(readOnly = true)
	public ReleasePolicy resolveEffectivePolicy(long projectId) {
		return resolvePolicy(assignments.findById(projectId));
	}

	private ReleasePolicy resolvePolicy(Optional<ProjectPolicyAssignment> assignment) {
		if (assignment.isEmpty()) {
			return resolveDefaultPolicy();
		}
		// The assignment keeps its original revision for provenance. New runs use the active revision of that policy.
		return policies.findById(assignment.get().getPolicyId())
				.flatMap(assigned -> policies.findFirstByNameIgnoreCaseAndActiveTrueOrderByVersionDescIdDesc(assigned.getName()))
				.orElseThrow(() -> new PolicyException(HttpStatus.CONFLICT, "ASSIGNED_POLICY_INACTIVE",
						"The assigned release policy has no active revision. Assign an active policy to this project."));
	}

	private ReleasePolicy resolveDefaultPolicy() {
		return policies.findByDefaultPolicyTrue()
				.or(() -> policies.findFirstByActiveTrueOrderByIdAsc())
				.orElseThrow(() -> new PolicyException(HttpStatus.CONFLICT, "DEFAULT_POLICY_REQUIRED",
						"No active release policy is configured."));
	}

	private void clearExistingDefault(Instant now) {
		policies.findByDefaultPolicyTrue().ifPresent(existing -> {
			existing.markDefault(false, now);
			policies.saveAndFlush(existing);
		});
	}

	private ReleasePolicy saveRevision(ReleasePolicy policy) {
		try {
			return policies.saveAndFlush(policy);
		}
		catch (DataIntegrityViolationException ex) {
			throw new PolicyException(HttpStatus.CONFLICT, "POLICY_CONFLICT",
					"Could not save release policy due to a concurrent update.");
		}
	}

	private static PolicyException policyNotFound() {
		return new PolicyException(HttpStatus.NOT_FOUND, "POLICY_NOT_FOUND", "Release policy not found.");
	}

	private static PolicyException defaultPolicyRequired() {
		return new PolicyException(HttpStatus.CONFLICT, "DEFAULT_POLICY_REQUIRED",
				"Choose another default release policy before removing the current default.");
	}

	private static void requireAdmin(ProjectActor actor) {
		if (!actor.isAdmin()) {
			throw new PolicyException(HttpStatus.FORBIDDEN, "POLICY_FORBIDDEN",
					"Only administrators may create, edit, or deactivate release policies.");
		}
	}
}
