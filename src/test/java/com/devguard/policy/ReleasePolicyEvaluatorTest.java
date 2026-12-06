package com.devguard.policy;

import static org.assertj.core.api.Assertions.assertThat;

import com.devguard.reportview.Decision;
import com.devguard.reportview.GateStatus;
import org.junit.jupiter.api.Test;

class ReleasePolicyEvaluatorTest {

	private static final PolicySnapshot STRICT_POLICY = new PolicySnapshot(
			1L, "Default v1", 0, 2, 5, 10, true);

	private final ReleasePolicyEvaluator evaluator = new ReleasePolicyEvaluator();

	@Test
	void returnsReadyWhenAllGatesPassAtExactThresholds() {
		PolicyEvaluationInput input = new PolicyEvaluationInput(
				true, 0, 2, 0, null,
				true, 5, 10, null,
				true, false, 1, null);

		ReleaseAssessment assessment = evaluator.evaluate(STRICT_POLICY, input);

		assertThat(assessment.decision()).isEqualTo(Decision.READY);
		assertThat(assessment.gates()).hasSize(4);
		assertThat(assessment.gates()).allMatch(gate -> gate.status() == GateStatus.PASS);
	}

	@Test
	void returnsNotReadyWhenAnyThresholdIsExceededByOneAndKeepsAllGates() {
		PolicyEvaluationInput input = new PolicyEvaluationInput(
				true, 1, 2, 0, null,
				false, 0, 0, "PMD timed out",
				false, false, 0, "No workflow runs");

		ReleaseAssessment assessment = evaluator.evaluate(STRICT_POLICY, input);

		assertThat(assessment.decision()).isEqualTo(Decision.NOT_READY);
		assertThat(assessment.gates()).hasSize(4);
		assertThat(assessment.gates().get(0).status()).isEqualTo(GateStatus.FAIL);
		assertThat(assessment.gates().get(1).status()).isEqualTo(GateStatus.PASS);
		assertThat(assessment.gates().get(2).status()).isEqualTo(GateStatus.UNKNOWN);
		assertThat(assessment.gates().get(3).status()).isEqualTo(GateStatus.UNKNOWN);
	}

	@Test
	void unknownSeverityLeavesSeverityGatesUnknownAndDecisionIncomplete() {
		PolicyEvaluationInput input = new PolicyEvaluationInput(
				true, 0, 1, 2, null,
				true, 0, 0, null,
				true, false, 1, null);

		ReleaseAssessment assessment = evaluator.evaluate(STRICT_POLICY, input);

		assertThat(assessment.decision()).isEqualTo(Decision.INCOMPLETE);
		assertThat(assessment.gates().get(0).status()).isEqualTo(GateStatus.UNKNOWN);
		assertThat(assessment.gates().get(1).status()).isEqualTo(GateStatus.UNKNOWN);
		assertThat(assessment.gates().get(2).status()).isEqualTo(GateStatus.PASS);
		assertThat(assessment.gates().get(3).status()).isEqualTo(GateStatus.PASS);
	}

	@Test
	void evaluatesQualityTotalAndOptionalCiRequirement() {
		PolicyEvaluationInput qualityExceeded = new PolicyEvaluationInput(
				true, 0, 0, 0, null,
				true, 1, 11, null,
				true, false, 1, null);
		assertThat(evaluator.evaluate(STRICT_POLICY, qualityExceeded).decision()).isEqualTo(Decision.NOT_READY);

		PolicySnapshot ciOptional = new PolicySnapshot(2L, "No CI v1", 0, 2, 5, 10, false);
		PolicyEvaluationInput noCiRuns = new PolicyEvaluationInput(
				true, 0, 0, 0, null,
				true, 0, 0, null,
				false, false, 0, "No runs");
		ReleaseAssessment optionalCiResult = evaluator.evaluate(ciOptional, noCiRuns);
		assertThat(optionalCiResult.decision()).isEqualTo(Decision.READY);
		assertThat(optionalCiResult.gates().get(3).status()).isEqualTo(GateStatus.PASS);
	}

	@Test
	void returnsNotReadyWhenRequiredWorkflowFailsAndIncompleteWhenMissing() {
		PolicyEvaluationInput failedCi = new PolicyEvaluationInput(
				true, 0, 0, 0, null,
				true, 0, 0, null,
				true, true, 0, null);
		assertThat(evaluator.evaluate(STRICT_POLICY, failedCi).decision()).isEqualTo(Decision.NOT_READY);

		PolicyEvaluationInput missingCi = new PolicyEvaluationInput(
				true, 0, 0, 0, null,
				true, 0, 0, null,
				false, false, 0, "No workflow runs");
		assertThat(evaluator.evaluate(STRICT_POLICY, missingCi).decision()).isEqualTo(Decision.INCOMPLETE);
	}
}
