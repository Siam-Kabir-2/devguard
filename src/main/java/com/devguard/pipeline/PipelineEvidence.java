package com.devguard.pipeline;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Normalized workflow evidence returned by {@link PipelineStatusProvider}. */
public record PipelineEvidence(
		String commitSha,
		PipelineOutcome outcome,
		List<WorkflowRunEvidence> runs,
		String failureCode,
		String summary,
		Instant checkedAt) {

	public PipelineEvidence {
		Objects.requireNonNull(commitSha, "commitSha");
		Objects.requireNonNull(outcome, "outcome");
		runs = runs == null ? List.of() : List.copyOf(runs);
		Objects.requireNonNull(checkedAt, "checkedAt");
	}
}
