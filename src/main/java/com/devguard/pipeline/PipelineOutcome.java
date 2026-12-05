package com.devguard.pipeline;

/** Outcome of querying GitHub Actions workflow runs for a pinned commit SHA. */
public enum PipelineOutcome {
	SUCCESS,
	PARTIAL,
	UNKNOWN,
	FAILED
}
