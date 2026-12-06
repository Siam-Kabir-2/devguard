package com.devguard.reportview;

import com.devguard.qualityscan.QualityFinding;
import java.time.Instant;
import java.util.List;

/**
 * Everything the report page shows. The constructor enforces the one rule the UI must never break: a
 * green READY needs a completed scan, every gate passing and complete evidence from every scanner.
 * Anything weaker is shown as INCOMPLETE, and scans without a final result have no decision.
 */
public record ReportView(long analysisId, long projectId, String projectName, String repositoryUrl,
		ScanStatus status, Decision decision, String commitSha, String policyLabel, Instant requestedAt,
		Instant finishedAt, String failureMessage, boolean canStartScan, boolean ciRequired, List<GateResult> gates,
		EvidenceSection<VulnerabilityView> vulnerabilities, EvidenceSection<QualityFinding> quality,
		EvidenceSection<WorkflowRunView> workflows) {

	public ReportView {
		if (status == null) {
			status = ScanStatus.FAILED;
		}
		projectName = projectName == null ? "" : projectName;
		commitSha = SafeLinks.isSha(commitSha) ? commitSha : null;
		policyLabel = policyLabel == null || policyLabel.isBlank() ? "Not recorded" : policyLabel;
		failureMessage = failureMessage == null ? "" : failureMessage.trim();
		gates = gates == null ? List.of() : List.copyOf(gates);
		vulnerabilities = vulnerabilities != null ? vulnerabilities
				: EvidenceSection.unavailable("Dependency results are not available.");
		quality = quality != null ? quality : EvidenceSection.unavailable("Code quality results are not available.");
		workflows = workflows != null ? workflows
				: EvidenceSection.unavailable("Workflow evidence is not available.");
		decision = effectiveDecision(status, decision, gates, ciRequired, vulnerabilities, quality, workflows);
	}

	public ReportView(long analysisId, long projectId, String projectName, String repositoryUrl,
			ScanStatus status, Decision decision, String commitSha, String policyLabel, Instant requestedAt,
			Instant finishedAt, String failureMessage, boolean canStartScan, List<GateResult> gates,
			EvidenceSection<VulnerabilityView> vulnerabilities, EvidenceSection<QualityFinding> quality,
			EvidenceSection<WorkflowRunView> workflows) {
		this(analysisId, projectId, projectName, repositoryUrl, status, decision, commitSha, policyLabel, requestedAt,
				finishedAt, failureMessage, canStartScan, true, gates, vulnerabilities, quality, workflows);
	}

	static Decision effectiveDecision(ScanStatus status, Decision requested, List<GateResult> gates,
			boolean ciRequired, EvidenceSection<?> vulnerabilities, EvidenceSection<?> quality,
			EvidenceSection<?> workflows) {
		if (status.isActive() || status.isFailed()) {
			return null;
		}
		if (requested == null) {
			return Decision.INCOMPLETE;
		}
		if (requested != Decision.READY) {
			return requested;
		}
		boolean allPass = !gates.isEmpty() && gates.stream().allMatch(gate -> gate.status() == GateStatus.PASS);
		boolean requiredComplete = vulnerabilities.isComplete() && quality.isComplete()
				&& (!ciRequired || workflows.isComplete());
		return status == ScanStatus.COMPLETED && allPass && requiredComplete ? Decision.READY : Decision.INCOMPLETE;
	}

	public ReportView withCanStartScan(boolean allowed) {
		return new ReportView(analysisId, projectId, projectName, repositoryUrl, status, decision, commitSha,
				policyLabel, requestedAt, finishedAt, failureMessage, allowed, ciRequired, gates, vulnerabilities,
				quality, workflows);
	}

	public String getShortSha() {
		return commitSha == null ? null : commitSha.substring(0, 7);
	}

	/** Link to the commit on GitHub, or {@code null} when the repository or SHA is not trustworthy. */
	public String getCommitUrl() {
		return SafeLinks.githubCommit(repositoryUrl, commitSha);
	}

	public long getFailedGateCount() {
		return gates.stream().filter(gate -> gate.status() == GateStatus.FAIL).count();
	}

	public long getUnknownGateCount() {
		return gates.stream().filter(gate -> gate.status() == GateStatus.UNKNOWN).count();
	}
}
