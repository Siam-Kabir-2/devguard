package com.devguard.project;

import java.time.Instant;

public record ProjectResponse(Long id, String displayName, String repositoryUrl, Long ownerId,
		String description, boolean archived, Instant createdAt, Instant updatedAt) {

	public static ProjectResponse from(Project project) {
		return new ProjectResponse(project.getId(), project.getDisplayName(), project.getRepositoryUrl(),
				project.getOwnerId(), project.getDescription(), project.isArchived(), project.getCreatedAt(),
				project.getUpdatedAt());
	}
}
