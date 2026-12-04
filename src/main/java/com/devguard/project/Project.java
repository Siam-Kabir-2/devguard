package com.devguard.project;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "projects")
public class Project {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "owner_id", nullable = false, updatable = false)
	private Long ownerId;

	@Column(name = "repository_owner", nullable = false, updatable = false, length = 39)
	private String repositoryOwner;

	@Column(name = "repository_name", nullable = false, updatable = false, length = 100)
	private String repositoryName;

	@Column(name = "display_name", nullable = false, length = 120)
	private String displayName;

	@Column(length = 500)
	private String description;

	@Column(nullable = false)
	private boolean archived;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected Project() {
	}

	public Project(Long ownerId, GitHubRepository repository, String displayName, String description, Instant now) {
		this.ownerId = ownerId;
		this.repositoryOwner = repository.owner();
		this.repositoryName = repository.name();
		this.displayName = displayName;
		this.description = description;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public void rename(String newDisplayName, Instant now) {
		this.displayName = newDisplayName;
		this.updatedAt = now;
	}

	public void describe(String newDescription, Instant now) {
		this.description = newDescription;
		this.updatedAt = now;
	}

	public void archive(Instant now) {
		this.archived = true;
		this.updatedAt = now;
	}

	public String getRepositoryUrl() {
		return new GitHubRepository(repositoryOwner, repositoryName).canonicalUrl();
	}

	public Long getId() {
		return id;
	}

	public Long getOwnerId() {
		return ownerId;
	}

	public String getRepositoryOwner() {
		return repositoryOwner;
	}

	public String getRepositoryName() {
		return repositoryName;
	}

	public String getDisplayName() {
		return displayName;
	}

	public String getDescription() {
		return description;
	}

	public boolean isArchived() {
		return archived;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}
}
