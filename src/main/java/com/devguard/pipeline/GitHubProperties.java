package com.devguard.pipeline;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration and safety limits for GitHub API metadata, archive snapshots, and Actions runs.
 * Read-only tokens are optional and never written to logs, responses, or redirect requests.
 */
@ConfigurationProperties(prefix = "devguard.github")
public record GitHubProperties(
		String token,
		@DefaultValue("5s") Duration connectTimeout,
		@DefaultValue("15s") Duration requestTimeout,
		@DefaultValue("45s") Duration archiveTimeout,
		@DefaultValue("26214400") long maxArchiveBytes,
		@DefaultValue("52428800") long maxExtractedBytes,
		@DefaultValue("5000") int maxExtractedFiles,
		@DefaultValue("30") int maxPathDepth,
		@DefaultValue("20") int maxWorkflowRuns) {

	public GitHubProperties {
		if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()
				|| requestTimeout == null || requestTimeout.isZero() || requestTimeout.isNegative()
				|| archiveTimeout == null || archiveTimeout.isZero() || archiveTimeout.isNegative()) {
			throw new IllegalArgumentException("devguard.github timeouts must be positive");
		}
		if (maxArchiveBytes < 1 || maxExtractedBytes < 1 || maxExtractedFiles < 1
				|| maxPathDepth < 1 || maxWorkflowRuns < 1) {
			throw new IllegalArgumentException("devguard.github limits must be positive");
		}
	}
}
