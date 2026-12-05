package com.devguard.qualityscan;

/**
 * What the run covered. {@code totalFindings} counts every violation even when the list of findings
 * was cut to the configured maximum.
 */
public record QualityCoverage(int javaFilesFound, int filesAnalyzed, int filesSkipped, int processingErrors,
		int totalFindings, boolean findingsTruncated) {

	public static QualityCoverage empty() {
		return new QualityCoverage(0, 0, 0, 0, 0, false);
	}
}
