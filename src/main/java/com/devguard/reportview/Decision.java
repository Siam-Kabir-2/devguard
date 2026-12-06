package com.devguard.reportview;

/** Release decision. Only READY is green, and only when every gate passed with complete evidence. */
public enum Decision {
	READY("Ready", "status-ok", "All required gates passed for this policy and commit."),
	NOT_READY("Not ready", "status-danger", "At least one required gate failed."),
	INCOMPLETE("Incomplete", "status-warn",
			"There is not enough evidence to decide. Review the gates marked unknown.");

	private final String label;

	private final String badgeClass;

	private final String summary;

	Decision(String label, String badgeClass, String summary) {
		this.label = label;
		this.badgeClass = badgeClass;
		this.summary = summary;
	}

	public String getLabel() {
		return label;
	}

	public String getBadgeClass() {
		return badgeClass;
	}

	public String getSummary() {
		return summary;
	}

	/**
	 * Decision shown in lists where gate details are not available. READY survives only for a
	 * completed scan; scans without a final result have no decision at all.
	 */
	static Decision forSummary(ScanStatus status, Decision decision) {
		if (status.isActive() || status.isFailed()) {
			return null;
		}
		if (decision == null) {
			return INCOMPLETE;
		}
		return decision == READY && status != ScanStatus.COMPLETED ? INCOMPLETE : decision;
	}
}
