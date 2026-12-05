package com.devguard.reportview;

/** One release gate with its own status and a human-readable reason. */
public record GateResult(String id, String label, GateStatus status, String reason) {

	public GateResult {
		id = id == null ? "" : id;
		label = label == null ? "" : label;
		status = status == null ? GateStatus.UNKNOWN : status;
		reason = reason == null ? "" : reason.trim();
	}
}
