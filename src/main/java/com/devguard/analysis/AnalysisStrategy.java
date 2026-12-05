package com.devguard.analysis;

/**
 * Strategy interface for pluggable release-readiness scanners ({@code DEPENDENCY}, {@code QUALITY},
 * {@code PIPELINE}). Implementations execute outside database transactions against the shared
 * {@link ScanContext}.
 */
public interface AnalysisStrategy {

	ScanType scanType();

	AnalysisResult execute(ScanContext context);
}
