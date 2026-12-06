package com.devguard.policy;

/** Immutable policy threshold snapshot captured when an analysis run is queued. */
public record PolicySnapshot(
		long policyId,
		String label,
		int maxCriticalVulnerabilities,
		int maxHighVulnerabilities,
		int maxMajorQualityIssues,
		int maxTotalQualityIssues,
		boolean requireSuccessfulCi) {

	public static PolicySnapshot from(ReleasePolicy policy) {
		return new PolicySnapshot(
				policy.getId(),
				policy.label(),
				policy.getMaxCriticalVulnerabilities(),
				policy.getMaxHighVulnerabilities(),
				policy.getMaxMajorQualityIssues(),
				policy.getMaxTotalQualityIssues(),
				policy.isRequireSuccessfulCi());
	}
}
