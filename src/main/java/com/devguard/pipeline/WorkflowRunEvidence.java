package com.devguard.pipeline;

import java.time.Instant;

/** Normalized GitHub Actions workflow run record for a specific commit SHA. */
public record WorkflowRunEvidence(
		long providerRunId,
		String workflowName,
		String headSha,
		String status,
		String conclusion,
		String runUrl,
		Instant startedAt,
		Instant completedAt) {
}
