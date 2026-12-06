package com.devguard.policy;

/** Normalized scanner evidence counters evaluated by the release gate chain. */
public record PolicyEvaluationInput(
		boolean dependencyComplete,
		int criticalVulnerabilities,
		int highVulnerabilities,
		int unknownSeverityVulnerabilities,
		String dependencyUnavailableReason,
		boolean qualityComplete,
		int majorQualityIssues,
		int totalQualityIssues,
		String qualityUnavailableReason,
		boolean pipelineComplete,
		boolean anyWorkflowFailed,
		int completedSuccessfulWorkflows,
		String pipelineUnavailableReason) {
}
