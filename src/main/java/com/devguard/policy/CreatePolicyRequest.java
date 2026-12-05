package com.devguard.policy;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request payload to create a new release policy. */
public record CreatePolicyRequest(
		@NotBlank(message = "Policy name is required.")
		@Size(max = 120, message = "Policy name must be at most 120 characters.")
		String name,
		@NotNull(message = "Critical vulnerability threshold is required.")
		@Min(value = 0, message = "Critical vulnerability threshold must be 0 or greater.")
		Integer maxCriticalVulnerabilities,
		@NotNull(message = "High vulnerability threshold is required.")
		@Min(value = 0, message = "High vulnerability threshold must be 0 or greater.")
		Integer maxHighVulnerabilities,
		@NotNull(message = "Major quality issue threshold is required.")
		@Min(value = 0, message = "Major quality issue threshold must be 0 or greater.")
		Integer maxMajorQualityIssues,
		@NotNull(message = "Total quality issue threshold is required.")
		@Min(value = 0, message = "Total quality issue threshold must be 0 or greater.")
		Integer maxTotalQualityIssues,
		Boolean requireSuccessfulCi,
		Boolean makeDefault) {
}
