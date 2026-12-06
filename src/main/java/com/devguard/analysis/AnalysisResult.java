package com.devguard.analysis;

import com.devguard.pipeline.WorkflowRunEvidence;
import com.devguard.qualityscan.QualityFinding;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Normalized output produced by an {@link AnalysisStrategy}. */
public record AnalysisResult(
		ScanType scanType,
		ScanOutcome outcome,
		String toolName,
		String toolVersion,
		int totalCount,
		int majorQualityCount,
		String note,
		String coverageSummary,
		String failureCode,
		Instant startedAt,
		Instant completedAt,
		List<VulnerabilityItem> vulnerabilities,
		List<QualityFinding> qualityFindings,
		List<WorkflowRunEvidence> workflowRuns) {

	private static final Set<String> FAILING_CONCLUSIONS = Set.of(
			"failure", "timed_out", "cancelled", "action_required", "startup_failure", "stale");

	public AnalysisResult {
		vulnerabilities = vulnerabilities == null ? List.of() : List.copyOf(vulnerabilities);
		qualityFindings = qualityFindings == null ? List.of() : List.copyOf(qualityFindings);
		workflowRuns = workflowRuns == null ? List.of() : List.copyOf(workflowRuns);
		int retainedMajor = (int) qualityFindings.stream().filter(f -> f.priority() <= 2).count();
		majorQualityCount = Math.max(majorQualityCount, retainedMajor);
	}

	public AnalysisResult(
			ScanType scanType,
			ScanOutcome outcome,
			String toolName,
			String toolVersion,
			int totalCount,
			String note,
			String coverageSummary,
			String failureCode,
			Instant startedAt,
			Instant completedAt,
			List<VulnerabilityItem> vulnerabilities,
			List<QualityFinding> qualityFindings,
			List<WorkflowRunEvidence> workflowRuns) {
		this(scanType, outcome, toolName, toolVersion, totalCount, 0, note, coverageSummary, failureCode,
				startedAt, completedAt, vulnerabilities, qualityFindings, workflowRuns);
	}

	public int criticalVulnerabilityCount() {
		return (int) vulnerabilities.stream().filter(v -> "CRITICAL".equalsIgnoreCase(v.severity())).count();
	}

	public int highVulnerabilityCount() {
		return (int) vulnerabilities.stream().filter(v -> "HIGH".equalsIgnoreCase(v.severity())).count();
	}

	public int unknownSeverityCount() {
		return (int) vulnerabilities.stream().filter(v -> "UNKNOWN".equalsIgnoreCase(v.severity())).count();
	}

	public boolean anyWorkflowFailed() {
		return workflowRuns.stream()
				.anyMatch(run -> run.conclusion() != null
						&& FAILING_CONCLUSIONS.contains(run.conclusion().toLowerCase(Locale.ROOT)));
	}

	public int completedSuccessfulWorkflows() {
		return (int) workflowRuns.stream()
				.filter(run -> "completed".equalsIgnoreCase(run.status())
						&& "success".equalsIgnoreCase(run.conclusion()))
				.count();
	}

	/** Normalized vulnerability item ready for persistence and report display. */
	public record VulnerabilityItem(
			String packageName,
			String packageVersion,
			String advisoryId,
			String severity,
			Double cvssScore,
			String summary,
			String fixedVersions,
			String referenceUrl) {
	}
}
