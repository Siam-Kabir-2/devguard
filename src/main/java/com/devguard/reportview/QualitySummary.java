package com.devguard.reportview;

import com.devguard.analysis.ScanOutcome;

/** Persisted PMD totals with major counts derived from the retained findings. */
public record QualitySummary(ScanOutcome outcome, int total, long retained, long retainedMajor) {

	public String label() {
		return switch (outcome) {
			case SUCCESS -> counts();
			case PARTIAL -> total == 0 ? "Partial coverage" : counts() + " · partial coverage";
			case UNSUPPORTED -> "No supported Java source";
			case FAILED -> "PMD failed";
		};
	}

	private String counts() {
		return total + (total == 1 ? " finding · " : " findings · ") + retainedMajor + " major"
				+ (retained < total ? " in retained results" : "");
	}
}
