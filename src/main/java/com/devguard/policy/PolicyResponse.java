package com.devguard.policy;

import java.time.Instant;

/** Immutable REST representation of a release policy. */
public record PolicyResponse(
		long id,
		String name,
		int version,
		String label,
		int maxCriticalVulnerabilities,
		int maxHighVulnerabilities,
		int maxMajorQualityIssues,
		int maxTotalQualityIssues,
		boolean requireSuccessfulCi,
		boolean active,
		boolean defaultPolicy,
		Long createdBy,
		Instant createdAt,
		Instant updatedAt) {

	public static PolicyResponse from(ReleasePolicy policy) {
		return new PolicyResponse(
				policy.getId(),
				policy.getName(),
				policy.getVersion(),
				policy.label(),
				policy.getMaxCriticalVulnerabilities(),
				policy.getMaxHighVulnerabilities(),
				policy.getMaxMajorQualityIssues(),
				policy.getMaxTotalQualityIssues(),
				policy.isRequireSuccessfulCi(),
				policy.isActive(),
				policy.isDefaultPolicy(),
				policy.getCreatedBy(),
				policy.getCreatedAt(),
				policy.getUpdatedAt());
	}
}
