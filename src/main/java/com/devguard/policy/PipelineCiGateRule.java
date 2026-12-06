package com.devguard.policy;

import com.devguard.reportview.GateResult;
import com.devguard.reportview.GateStatus;

/** Evaluates GitHub Actions workflow evidence for the pinned commit SHA. */
final class PipelineCiGateRule extends ReleaseGateRule {

	@Override
	protected GateResult evaluateSingle(PolicySnapshot policy, PolicyEvaluationInput input) {
		if (!policy.requireSuccessfulCi()) {
			return new GateResult("ci-workflow", "CI workflow evidence", GateStatus.PASS,
					"Successful CI is not required by the assigned policy.");
		}
		if (input.anyWorkflowFailed()) {
			return new GateResult("ci-workflow", "CI workflow evidence", GateStatus.FAIL,
					"One or more GitHub Actions workflows for this commit failed.");
		}
		if (!input.pipelineComplete() || input.completedSuccessfulWorkflows() == 0) {
			return new GateResult("ci-workflow", "CI workflow evidence", GateStatus.UNKNOWN,
					fallback(input.pipelineUnavailableReason(),
							"No completed GitHub Actions workflow run was found for this commit."));
		}
		return new GateResult("ci-workflow", "CI workflow evidence", GateStatus.PASS,
				input.completedSuccessfulWorkflows() + " completed workflow run(s) succeeded for this commit.");
	}

	private static String fallback(String reason, String defaultReason) {
		return reason != null && !reason.isBlank() ? reason : defaultReason;
	}
}
