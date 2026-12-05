package com.devguard.reportview;

/** Lifecycle of a scan as the UI shows it. This is never the release decision. */
public enum ScanStatus {
	QUEUED("Queued", "status-neutral"),
	RUNNING("Running", "status-info"),
	COMPLETED("Completed", "status-info"),
	PARTIAL("Partial", "status-warn"),
	FAILED("Failed", "status-danger");

	private final String label;

	private final String badgeClass;

	ScanStatus(String label, String badgeClass) {
		this.label = label;
		this.badgeClass = badgeClass;
	}

	public String getLabel() {
		return label;
	}

	public String getBadgeClass() {
		return badgeClass;
	}

	/** Waiting or in progress: no evidence and no decision yet. */
	public boolean isActive() {
		return this == QUEUED || this == RUNNING;
	}

	public boolean isFailed() {
		return this == FAILED;
	}

	/** Completed or partial scans have evidence worth showing. */
	public boolean isEvidenceAvailable() {
		return this == COMPLETED || this == PARTIAL;
	}
}
