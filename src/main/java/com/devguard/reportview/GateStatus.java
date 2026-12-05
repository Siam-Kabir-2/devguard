package com.devguard.reportview;

public enum GateStatus {
	PASS("Pass", "status-ok"),
	FAIL("Fail", "status-danger"),
	UNKNOWN("Unknown", "status-warn");

	private final String label;

	private final String badgeClass;

	GateStatus(String label, String badgeClass) {
		this.label = label;
		this.badgeClass = badgeClass;
	}

	public String getLabel() {
		return label;
	}

	public String getBadgeClass() {
		return badgeClass;
	}
}
