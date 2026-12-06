package com.devguard.analysis;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Summary of one scanner strategy execution for an {@link AnalysisRun}. */
@Entity
@Table(name = "scan_results")
public class ScanResultEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "analysis_run_id", nullable = false, updatable = false)
	private Long analysisRunId;

	@Enumerated(EnumType.STRING)
	@Column(name = "scan_type", nullable = false, updatable = false, length = 16)
	private ScanType scanType;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private ScanOutcome outcome;

	@Column(name = "tool_name", length = 64)
	private String toolName;

	@Column(name = "tool_version", length = 64)
	private String toolVersion;

	@Column(name = "total_count", nullable = false)
	private int totalCount;

	@Column(length = 300)
	private String note;

	@Column(name = "coverage_summary", length = 400)
	private String coverageSummary;

	@Column(name = "failure_code", length = 64)
	private String failureCode;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "completed_at", nullable = false)
	private Instant completedAt;

	protected ScanResultEntity() {
	}

	public ScanResultEntity(Long analysisRunId, ScanType scanType, ScanOutcome outcome, String toolName,
			String toolVersion, int totalCount, String note, String coverageSummary, String failureCode,
			Instant startedAt, Instant completedAt) {
		this.analysisRunId = analysisRunId;
		this.scanType = scanType;
		this.outcome = outcome;
		this.toolName = toolName;
		this.toolVersion = toolVersion;
		this.totalCount = totalCount;
		this.note = note;
		this.coverageSummary = coverageSummary;
		this.failureCode = failureCode;
		this.startedAt = startedAt;
		this.completedAt = completedAt;
	}

	public Long getId() {
		return id;
	}

	public Long getAnalysisRunId() {
		return analysisRunId;
	}

	public ScanType getScanType() {
		return scanType;
	}

	public ScanOutcome getOutcome() {
		return outcome;
	}

	public String getToolName() {
		return toolName;
	}

	public String getToolVersion() {
		return toolVersion;
	}

	public int getTotalCount() {
		return totalCount;
	}

	public String getNote() {
		return note;
	}

	public String getCoverageSummary() {
		return coverageSummary;
	}

	public String getFailureCode() {
		return failureCode;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getCompletedAt() {
		return completedAt;
	}
}
