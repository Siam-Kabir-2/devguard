package com.devguard.policy;

import jakarta.validation.constraints.Min;

/** Partial update payload; creates a new immutable policy version and preserves history. */
public record UpdatePolicyRequest(
		@Min(value = 0, message = "Critical vulnerability threshold must be 0 or greater.")
		Integer maxCriticalVulnerabilities,
		@Min(value = 0, message = "High vulnerability threshold must be 0 or greater.")
		Integer maxHighVulnerabilities,
		@Min(value = 0, message = "Major quality issue threshold must be 0 or greater.")
		Integer maxMajorQualityIssues,
		@Min(value = 0, message = "Total quality issue threshold must be 0 or greater.")
		Integer maxTotalQualityIssues,
		Boolean requireSuccessfulCi,
		Boolean makeDefault) {
}
