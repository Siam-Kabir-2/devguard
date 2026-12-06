package com.devguard.report;

import com.devguard.reportview.Decision;
import com.devguard.reportview.GateResult;
import com.devguard.reportview.ScanStatus;
import java.time.Instant;
import java.util.List;

/** Immutable REST representation of a published release readiness assessment. */
public record ReportResponse(
		long id,
		long analysisId,
		long projectId,
		String repositoryUrl,
		ScanStatus status,
		Decision decision,
		String commitSha,
		String policyLabel,
		List<GateResult> ruleResults,
		List<ScanCoverageSummary> coverage,
		Instant requestedAt,
		Instant finishedAt,
		Instant createdAt) {

	public record ScanCoverageSummary(
			String scanType,
			String outcome,
			String toolName,
			String toolVersion,
			int totalCount,
			String summary,
			String failureCode) {
	}
}
