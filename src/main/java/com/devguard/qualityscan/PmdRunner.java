package com.devguard.qualityscan;

import java.nio.file.Path;
import java.util.List;

/**
 * Runs PMD on files that {@link WorkspaceInspector} already accepted and returns plain data. Keeping
 * PMD's own types behind this interface lets tests replace it and keeps the rest of the code
 * independent of the PMD version.
 */
public interface PmdRunner {

	RawPmdReport run(List<Path> files) throws Exception;

	default String version() {
		return "unknown";
	}

	record RawViolation(String absolutePath, String ruleName, int priority, int line, String message) {
	}

	record RawProcessingError(String absolutePath) {
	}

	record RawPmdReport(List<RawViolation> violations, List<RawProcessingError> processingErrors) {

		public RawPmdReport {
			violations = List.copyOf(violations);
			processingErrors = List.copyOf(processingErrors);
		}
	}
}
