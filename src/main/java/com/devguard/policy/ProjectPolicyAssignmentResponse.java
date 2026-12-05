package com.devguard.policy;

import java.time.Instant;

/** Response for the policy currently assigned to a project. */
public record ProjectPolicyAssignmentResponse(
		long projectId,
		PolicyResponse policy,
		boolean explicitAssignment,
		Instant assignedAt) {
}
