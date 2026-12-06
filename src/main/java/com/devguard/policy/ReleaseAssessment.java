package com.devguard.policy;

import com.devguard.reportview.Decision;
import com.devguard.reportview.GateResult;
import java.util.List;

/** Final release readiness decision and ordered per-gate explanations. */
public record ReleaseAssessment(Decision decision, List<GateResult> gates) {

	public ReleaseAssessment {
		gates = List.copyOf(gates);
	}
}
