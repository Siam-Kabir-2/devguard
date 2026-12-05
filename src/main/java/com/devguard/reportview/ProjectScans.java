package com.devguard.reportview;

/** A project's scan history plus what the current user may do with it. */
public record ProjectScans(long projectId, String projectName, boolean archived, boolean canStartScan,
		ScanPage scans) {
}
