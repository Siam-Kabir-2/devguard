package com.devguard.policy;

import com.devguard.reportview.GateResult;
import java.util.List;

/**
 * Chain-of-Responsibility node for evaluating one release readiness gate and passing control to
 * the next gate without silently short-circuiting remaining evidence.
 */
public abstract class ReleaseGateRule {

	private ReleaseGateRule next;

	public ReleaseGateRule linkWith(ReleaseGateRule next) {
		this.next = next;
		return next;
	}

	public final void evaluateChain(PolicySnapshot policy, PolicyEvaluationInput input, List<GateResult> results) {
		results.add(evaluateSingle(policy, input));
		if (next != null) {
			next.evaluateChain(policy, input, results);
		}
	}

	protected abstract GateResult evaluateSingle(PolicySnapshot policy, PolicyEvaluationInput input);
}
