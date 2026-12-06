package com.devguard.project;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

/** Grants a reviewer (BUYER) read access to one project. */
@Entity
@Table(name = "project_reviewers")
public class ProjectReviewer {

	@EmbeddedId
	private ProjectReviewerId id;

	@Column(name = "granted_at", nullable = false, updatable = false)
	private Instant grantedAt;

	protected ProjectReviewer() {
	}

	public ProjectReviewer(ProjectReviewerId id, Instant grantedAt) {
		this.id = id;
		this.grantedAt = grantedAt;
	}

	public ProjectReviewerId getId() {
		return id;
	}

	public Instant getGrantedAt() {
		return grantedAt;
	}
}
