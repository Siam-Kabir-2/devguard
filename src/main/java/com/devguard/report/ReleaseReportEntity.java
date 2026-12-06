package com.devguard.report;

import com.devguard.reportview.Decision;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Immutable release readiness decision generated at the end of an analysis run. */
@Entity
@Table(name = "release_reports")
public class ReleaseReportEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "analysis_run_id", nullable = false, unique = true, updatable = false)
	private Long analysisRunId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private Decision decision;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected ReleaseReportEntity() {
	}

	public ReleaseReportEntity(Long analysisRunId, Decision decision, Instant createdAt) {
		this.analysisRunId = analysisRunId;
		this.decision = decision;
		this.createdAt = createdAt;
	}

	public Long getId() {
		return id;
	}

	public Long getAnalysisRunId() {
		return analysisRunId;
	}

	public Decision getDecision() {
		return decision;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}
