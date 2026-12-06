package com.devguard.analysis;

import com.devguard.reportview.ScanStatus;
import java.time.Instant;

/** Immutable REST response describing an analysis run's lifecycle state. */
public record AnalysisRunResponse(
		long id,
		long analysisId,
		long projectId,
		ScanStatus status,
		String commitSha,
		String policyLabel,
		Instant requestedAt,
		Instant startedAt,
		Instant finishedAt,
		String failureCode,
		String failureMessage) {

	public static AnalysisRunResponse from(AnalysisRun run) {
		return new AnalysisRunResponse(
				run.getId(),
				run.getId(),
				run.getProjectId(),
				run.getStatus(),
				run.getCommitSha(),
				run.getPolicyLabel(),
				run.getRequestedAt(),
				run.getStartedAt(),
				run.getFinishedAt(),
				run.getFailureCode(),
				run.getFailureMessage());
	}
}
