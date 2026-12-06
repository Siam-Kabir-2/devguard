package com.devguard.policy;

import jakarta.validation.constraints.NotNull;

/** Assigns an active release policy to a project. */
public record AssignProjectPolicyRequest(
		@NotNull(message = "Policy ID is required.")
		Long policyId) {
}
