package com.devguard.qualityscan;

import java.time.Instant;
import java.util.List;

/**
 * Result of one PMD run, shaped like the shared analysis result: outcome, bounded findings,
 * coverage counts, tool metadata, time range and a safe failure code. The failure code is one of the
 * {@code QUALITY_*} constants in {@link PmdCodeQualityProvider}; it never contains tool output.
 * {@code findings} is empty unless the outcome is SUCCESS or PARTIAL.
 */
public record QualityScanResult(QualityScanOutcome outcome, List<QualityFinding> findings, QualityCoverage coverage,
		QualityToolInfo tool, Instant startedAt, Instant finishedAt, String failureCode) {

	public QualityScanResult {
		findings = List.copyOf(findings);
	}
}
