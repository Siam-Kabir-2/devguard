package com.devguard.analysis;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Audit log entry emitted after commit when significant analysis lifecycle events finish. */
@Entity
@Table(name = "audit_events")
public class AuditEvent {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "actor_id")
	private Long actorId;

	@Column(name = "project_id")
	private Long projectId;

	@Column(name = "analysis_run_id")
	private Long analysisRunId;

	@Column(name = "event_type", nullable = false, length = 64)
	private String eventType;

	@Column(length = 400)
	private String details;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected AuditEvent() {
	}

	public AuditEvent(Long actorId, Long projectId, Long analysisRunId, String eventType, String details,
			Instant createdAt) {
		this.actorId = actorId;
		this.projectId = projectId;
		this.analysisRunId = analysisRunId;
		this.eventType = eventType;
		this.details = details;
		this.createdAt = createdAt;
	}

	public Long getId() {
		return id;
	}

	public Long getActorId() {
		return actorId;
	}

	public Long getProjectId() {
		return projectId;
	}

	public Long getAnalysisRunId() {
		return analysisRunId;
	}

	public String getEventType() {
		return eventType;
	}

	public String getDetails() {
		return details;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}
