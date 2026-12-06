package com.devguard.pipeline;

import com.devguard.project.GitHubRepository;

/**
 * Port for gathering CI/CD workflow evidence for a resolved commit SHA. Implementations never throw
 * for expected upstream unavailability, rate limits, or missing runs; those map to explicit
 * {@link PipelineOutcome} values and safe failure codes.
 */
public interface PipelineStatusProvider {

	PipelineEvidence fetchWorkflowEvidence(GitHubRepository repository, String commitSha);
}
