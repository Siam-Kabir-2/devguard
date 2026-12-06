package com.devguard.pipeline;

import com.devguard.project.GitHubRepository;

/**
 * Port for resolving a public GitHub repository to an immutable commit SHA and bounded source
 * workspace. Callers own closing the returned {@link RepositorySnapshot}.
 */
public interface RepositorySnapshotProvider {

	RepositoryMetadata fetchMetadata(GitHubRepository repository);

	RepositorySnapshot fetchSnapshot(GitHubRepository repository, String requestedBranch);
}
