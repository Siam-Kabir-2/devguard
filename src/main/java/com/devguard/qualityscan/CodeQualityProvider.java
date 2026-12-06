package com.devguard.qualityscan;

import java.nio.file.Path;

/**
 * Port used by the quality analysis strategy (#9). The workspace is the bounded source snapshot of
 * the pinned commit created by the pipeline; it must be below the configured allowed root.
 */
public interface CodeQualityProvider {

	/** Never throws for expected problems; they are returned as PARTIAL, UNSUPPORTED or FAILED. */
	QualityScanResult analyze(Path workspace);
}
