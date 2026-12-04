package com.devguard.qualityscan;

/** Same four values as the shared analysis result contract. Only SUCCESS means full coverage. */
public enum QualityScanOutcome {
	SUCCESS,
	PARTIAL,
	UNSUPPORTED,
	FAILED
}
