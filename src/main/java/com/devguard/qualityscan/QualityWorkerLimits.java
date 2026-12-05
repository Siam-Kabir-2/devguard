package com.devguard.qualityscan;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Hard limits on PMD work inside this JVM, set with {@code devguard.quality.worker.*} or the
 * environment variables {@code DEVGUARD_QUALITY_WORKER_MAX_ACTIVE} and
 * {@code DEVGUARD_QUALITY_WORKER_MAX_PENDING}.
 *
 * @param maxActive most PMD runs that may execute at the same time, counting runs whose caller already
 *        timed out but whose thread has not exited yet
 * @param maxPending most scans that may wait for a free worker; further scans are answered with
 *        {@code QUALITY_BUSY} immediately
 */
@ConfigurationProperties(prefix = "devguard.quality.worker")
public record QualityWorkerLimits(@DefaultValue("1") int maxActive, @DefaultValue("2") int maxPending) {

	public QualityWorkerLimits {
		if (maxActive < 1) {
			throw new IllegalArgumentException("devguard.quality.worker.max-active must be at least 1");
		}
		if (maxPending < 0) {
			throw new IllegalArgumentException("devguard.quality.worker.max-pending must not be negative");
		}
	}

	public static QualityWorkerLimits defaults() {
		return new QualityWorkerLimits(1, 2);
	}
}
