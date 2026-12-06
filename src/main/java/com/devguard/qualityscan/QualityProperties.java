package com.devguard.qualityscan;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Caps for a PMD run, set with {@code devguard.quality.*} or environment variables such as
 * {@code DEVGUARD_QUALITY_MAX_FILES}. The workspace must be below {@code allowedRoot}
 * (the system temp directory when not set), so PMD never reads arbitrary local paths.
 */
@ConfigurationProperties(prefix = "devguard.quality")
public record QualityProperties(
		Path allowedRoot,
		@DefaultValue("2000") int maxFiles,
		@DefaultValue("524288") long maxFileBytes,
		@DefaultValue("20971520") long maxTotalBytes,
		@DefaultValue("30") int maxDepth,
		@DefaultValue("60s") Duration timeout,
		@DefaultValue("500") int maxFindings) {

	public QualityProperties {
		if (maxFiles < 1 || maxFileBytes < 1 || maxTotalBytes < 1 || maxDepth < 1 || maxFindings < 1) {
			throw new IllegalArgumentException("devguard.quality limits must be positive");
		}
		if (timeout == null || timeout.isZero() || timeout.isNegative()) {
			throw new IllegalArgumentException("devguard.quality.timeout must be positive");
		}
	}

	public Path effectiveAllowedRoot() {
		return allowedRoot != null ? allowedRoot : Path.of(System.getProperty("java.io.tmpdir"));
	}
}
