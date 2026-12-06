package com.devguard.qualityscan;

/**
 * What the run covered. {@code totalFindings} and {@code majorFindings} count every violation
 * across analyzed files even when the list of findings was cut to the configured maximum.
 */
public record QualityCoverage(int javaFilesFound, int filesAnalyzed, int filesSkipped, int processingErrors,
		int totalFindings, int majorFindings, boolean findingsTruncated) {

	public QualityCoverage(int javaFilesFound, int filesAnalyzed, int filesSkipped, int processingErrors,
			int totalFindings, boolean findingsTruncated) {
		this(javaFilesFound, filesAnalyzed, filesSkipped, processingErrors, totalFindings, 0, findingsTruncated);
	}

	public static QualityCoverage empty() {
		return new QualityCoverage(0, 0, 0, 0, 0, 0, false);
	}
}
