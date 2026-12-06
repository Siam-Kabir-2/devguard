package com.devguard.analysis;

import com.devguard.policy.PolicySnapshot;
import com.devguard.project.GitHubRepository;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable input shared across every {@link AnalysisStrategy} in a single analysis run so all
 * scanners inspect the exact same pinned commit SHA and bounded source snapshot.
 */
public record ScanContext(
		long analysisRunId,
		long projectId,
		long actorId,
		GitHubRepository repository,
		String branch,
		String commitSha,
		Path workspaceRoot,
		PolicySnapshot policySnapshot,
		String correlationId) {

	public ScanContext {
		Objects.requireNonNull(repository, "repository");
		Objects.requireNonNull(commitSha, "commitSha");
		Objects.requireNonNull(workspaceRoot, "workspaceRoot");
		Objects.requireNonNull(policySnapshot, "policySnapshot");
	}
}
