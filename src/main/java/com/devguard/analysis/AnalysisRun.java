package com.devguard.analysis;

import com.devguard.reportview.ScanStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Persistent lifecycle record of one project release-readiness analysis run. */
@Entity
@Table(name = "analysis_runs")
public class AnalysisRun {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "project_id", nullable = false, updatable = false)
	private Long projectId;

	@Column(name = "requested_by", nullable = false, updatable = false)
	private Long requestedBy;

	@Column(name = "policy_id", nullable = false, updatable = false)
	private Long policyId;

	@Column(name = "policy_label", nullable = false, updatable = false, length = 160)
	private String policyLabel;

	@Column(name = "max_critical_vulnerabilities", nullable = false, updatable = false)
	private int maxCriticalVulnerabilities;

	@Column(name = "max_high_vulnerabilities", nullable = false, updatable = false)
	private int maxHighVulnerabilities;

	@Column(name = "max_major_quality_issues", nullable = false, updatable = false)
	private int maxMajorQualityIssues;

	@Column(name = "max_total_quality_issues", nullable = false, updatable = false)
	private int maxTotalQualityIssues;

	@Column(name = "require_successful_ci", nullable = false, updatable = false)
	private boolean requireSuccessfulCi;

	@Column(name = "commit_sha", length = 40)
	private String commitSha;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private ScanStatus status;

	@Column(name = "failure_code", length = 64)
	private String failureCode;

	@Column(name = "failure_message", length = 300)
	private String failureMessage;

	@Column(name = "requested_at", nullable = false, updatable = false)
	private Instant requestedAt;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "finished_at")
	private Instant finishedAt;

	protected AnalysisRun() {
	}

	public AnalysisRun(Long projectId, Long requestedBy, Long policyId, String policyLabel,
			int maxCriticalVulnerabilities, int maxHighVulnerabilities, int maxMajorQualityIssues,
			int maxTotalQualityIssues, boolean requireSuccessfulCi, Instant requestedAt) {
		this.projectId = projectId;
		this.requestedBy = requestedBy;
		this.policyId = policyId;
		this.policyLabel = policyLabel;
		this.maxCriticalVulnerabilities = maxCriticalVulnerabilities;
		this.maxHighVulnerabilities = maxHighVulnerabilities;
		this.maxMajorQualityIssues = maxMajorQualityIssues;
		this.maxTotalQualityIssues = maxTotalQualityIssues;
		this.requireSuccessfulCi = requireSuccessfulCi;
		this.status = ScanStatus.QUEUED;
		this.requestedAt = requestedAt;
	}

	public void markRunning(Instant startedAt) {
		this.status = ScanStatus.RUNNING;
		this.startedAt = startedAt;
	}

	public void assignCommitSha(String commitSha) {
		this.commitSha = commitSha;
	}

	public void finish(ScanStatus terminalStatus, String failureCode, String failureMessage, Instant finishedAt) {
		this.status = terminalStatus;
		this.failureCode = failureCode;
		this.failureMessage = failureMessage;
		this.finishedAt = finishedAt;
	}

	public Long getId() {
		return id;
	}

	public Long getProjectId() {
		return projectId;
	}

	public Long getRequestedBy() {
		return requestedBy;
	}

	public Long getPolicyId() {
		return policyId;
	}

	public String getPolicyLabel() {
		return policyLabel;
	}

	public int getMaxCriticalVulnerabilities() {
		return maxCriticalVulnerabilities;
	}

	public int getMaxHighVulnerabilities() {
		return maxHighVulnerabilities;
	}

	public int getMaxMajorQualityIssues() {
		return maxMajorQualityIssues;
	}

	public int getMaxTotalQualityIssues() {
		return maxTotalQualityIssues;
	}

	public boolean isRequireSuccessfulCi() {
		return requireSuccessfulCi;
	}

	public String getCommitSha() {
		return commitSha;
	}

	public ScanStatus getStatus() {
		return status;
	}

	public String getFailureCode() {
		return failureCode;
	}

	public String getFailureMessage() {
		return failureMessage;
	}

	public Instant getRequestedAt() {
		return requestedAt;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getFinishedAt() {
		return finishedAt;
	}
}
