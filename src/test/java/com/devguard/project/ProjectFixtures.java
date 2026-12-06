package com.devguard.project;

import java.time.Instant;
import org.springframework.test.util.ReflectionTestUtils;

/** Builds projects with an ID for tests that do not touch a database. */
public final class ProjectFixtures {

	public static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

	private ProjectFixtures() {
	}

	public static Project project(long id, long ownerId, String displayName) {
		Project project = new Project(ownerId, new GitHubRepository("acme", "shop"), displayName, null, NOW);
		ReflectionTestUtils.setField(project, "id", id);
		return project;
	}

	public static Project archivedProject(long id, long ownerId, String displayName) {
		Project project = project(id, ownerId, displayName);
		project.archive(NOW);
		return project;
	}
}
