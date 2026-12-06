package com.devguard.analysis;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Persisted GitHub Actions workflow run belonging to a {@code PIPELINE} scan result. */
@Entity
@Table(name = "pipeline_runs")
public class PipelineRunEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "scan_result_id", nullable = false, updatable = false)
	private Long scanResultId;

	@Column(name = "provider_run_id", nullable = false)
	private long providerRunId;

	@Column(name = "workflow_name", nullable = false, length = 160)
	private String workflowName;

	@Column(name = "head_sha", nullable = false, length = 40)
	private String headSha;

	@Column(nullable = false, length = 32)
	private String status;

	@Column(length = 32)
	private String conclusion;

	@Column(name = "run_url", length = 500)
	private String runUrl;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "completed_at")
	private Instant completedAt;

	protected PipelineRunEntity() {
	}

	public PipelineRunEntity(Long scanResultId, long providerRunId, String workflowName, String headSha,
			String status, String conclusion, String runUrl, Instant startedAt, Instant completedAt) {
		this.scanResultId = scanResultId;
		this.providerRunId = providerRunId;
		this.workflowName = workflowName;
		this.headSha = headSha;
		this.status = status;
		this.conclusion = conclusion;
		this.runUrl = runUrl;
		this.startedAt = startedAt;
		this.completedAt = completedAt;
	}

	public Long getId() {
		return id;
	}

	public Long getScanResultId() {
		return scanResultId;
	}

	public long getProviderRunId() {
		return providerRunId;
	}

	public String getWorkflowName() {
		return workflowName;
	}

	public String getHeadSha() {
		return headSha;
	}

	public String getStatus() {
		return status;
	}

	public String getConclusion() {
		return conclusion;
	}

	public String getRunUrl() {
		return runUrl;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getCompletedAt() {
		return completedAt;
	}
}
