package com.devguard.policy;

import com.devguard.reportview.Decision;
import com.devguard.reportview.GateResult;
import com.devguard.reportview.GateStatus;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Evaluates normalized evidence across the ordered {@link ReleaseGateRule} chain and computes the
 * conservative release decision: any {@code FAIL} yields {@code NOT_READY}; otherwise any
 * {@code UNKNOWN} or incomplete required scan yields {@code INCOMPLETE}; only all {@code PASS}
 * with complete required evidence yields {@code READY}.
 */
@Component
public class ReleasePolicyEvaluator {

	private final ReleaseGateRule chainHead;

	public ReleasePolicyEvaluator() {
		ReleaseGateRule critical = new CriticalVulnerabilityGateRule();
		ReleaseGateRule high = new HighVulnerabilityGateRule();
		ReleaseGateRule quality = new QualityGateRule();
		ReleaseGateRule pipeline = new PipelineCiGateRule();
		critical.linkWith(high).linkWith(quality).linkWith(pipeline);
		this.chainHead = critical;
	}

	public ReleaseAssessment evaluate(PolicySnapshot policy, PolicyEvaluationInput input) {
		List<GateResult> results = new ArrayList<>(4);
		chainHead.evaluateChain(policy, input, results);

		boolean anyFail = results.stream().anyMatch(gate -> gate.status() == GateStatus.FAIL);
		if (anyFail) {
			return new ReleaseAssessment(Decision.NOT_READY, results);
		}
		boolean anyUnknown = results.stream().anyMatch(gate -> gate.status() == GateStatus.UNKNOWN);
		boolean missingEvidence = !input.dependencyComplete() || !input.qualityComplete()
				|| (policy.requireSuccessfulCi() && !input.pipelineComplete());
		if (anyUnknown || missingEvidence) {
			return new ReleaseAssessment(Decision.INCOMPLETE, results);
		}
		return new ReleaseAssessment(Decision.READY, results);
	}
}
