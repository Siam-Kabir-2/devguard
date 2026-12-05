package com.devguard.policy;

import com.devguard.reportview.GateResult;
import com.devguard.reportview.GateStatus;

/** Evaluates PMD major (priority <= 2) and total violation counts against policy limits. */
final class QualityGateRule extends ReleaseGateRule {

	@Override
	protected GateResult evaluateSingle(PolicySnapshot policy, PolicyEvaluationInput input) {
		int major = input.majorQualityIssues();
		int total = input.totalQualityIssues();
		if (major > policy.maxMajorQualityIssues()) {
			return new GateResult("code-quality", "Code quality (PMD)", GateStatus.FAIL,
					"Major PMD issue count " + major + " exceeds allowed " + policy.maxMajorQualityIssues() + ".");
		}
		if (total > policy.maxTotalQualityIssues()) {
			return new GateResult("code-quality", "Code quality (PMD)", GateStatus.FAIL,
					"Total PMD issue count " + total + " exceeds allowed " + policy.maxTotalQualityIssues() + ".");
		}
		if (!input.qualityComplete()) {
			return new GateResult("code-quality", "Code quality (PMD)", GateStatus.UNKNOWN,
					fallback(input.qualityUnavailableReason(), "Code quality coverage is incomplete."));
		}
		return new GateResult("code-quality", "Code quality (PMD)", GateStatus.PASS,
				"PMD issues (" + major + " major, " + total + " total) are within allowed limits ("
						+ policy.maxMajorQualityIssues() + " major, " + policy.maxTotalQualityIssues() + " total).");
	}

	private static String fallback(String reason, String defaultReason) {
		return reason != null && !reason.isBlank() ? reason : defaultReason;
	}
}
