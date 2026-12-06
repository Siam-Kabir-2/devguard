package com.devguard.policy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Maps each project to its currently assigned release policy. */
@Entity
@Table(name = "project_policy_assignments")
public class ProjectPolicyAssignment {

	@Id
	@Column(name = "project_id")
	private Long projectId;

	@Column(name = "policy_id", nullable = false)
	private Long policyId;

	@Column(name = "assigned_by")
	private Long assignedBy;

	@Column(name = "assigned_at", nullable = false)
	private Instant assignedAt;

	protected ProjectPolicyAssignment() {
	}

	public ProjectPolicyAssignment(Long projectId, Long policyId, Long assignedBy, Instant assignedAt) {
		this.projectId = projectId;
		this.policyId = policyId;
		this.assignedBy = assignedBy;
		this.assignedAt = assignedAt;
	}

	public void assign(Long policyId, Long assignedBy, Instant assignedAt) {
		this.policyId = policyId;
		this.assignedBy = assignedBy;
		this.assignedAt = assignedAt;
	}

	public Long getProjectId() {
		return projectId;
	}

	public Long getPolicyId() {
		return policyId;
	}

	public Long getAssignedBy() {
		return assignedBy;
	}

	public Instant getAssignedAt() {
		return assignedAt;
	}
}
