package com.devguard.reportview;

import java.time.Instant;
import java.util.Objects;

/** One row in a scan list. */
public record AnalysisSummary(long id, long projectId, String projectName, ScanStatus status, Decision decision,
		String commitSha, Instant requestedAt, Instant finishedAt, QualitySummary quality, String dependencyEvidence) {

	public AnalysisSummary(long id, long projectId, String projectName, ScanStatus status, Decision decision,
			String commitSha, Instant requestedAt, Instant finishedAt) {
		this(id, projectId, projectName, status, decision, commitSha, requestedAt, finishedAt, null, null);
	}

	public AnalysisSummary {
		Objects.requireNonNull(status, "status");
		projectName = projectName == null ? "" : projectName;
		commitSha = SafeLinks.isSha(commitSha) ? commitSha : null;
		decision = Decision.forSummary(status, decision);
	}

	public String getShortSha() {
		return commitSha == null ? null : commitSha.substring(0, 7);
	}

	public String getQualityLabel() {
		return quality == null ? unavailableEvidenceLabel() : quality.label();
	}

	public String getDependencyLabel() {
		return dependencyEvidence == null ? unavailableEvidenceLabel() : dependencyEvidence;
	}

	private String unavailableEvidenceLabel() {
		return status.isActive() ? "Pending" : "Not evaluated";
	}
}
