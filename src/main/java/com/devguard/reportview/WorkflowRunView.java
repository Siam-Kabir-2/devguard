package com.devguard.reportview;

import java.time.Instant;

/** One GitHub Actions run that was matched to the scanned commit. */
public record WorkflowRunView(String workflowName, long runId, String status, String conclusion,
		String commitSha, String url, Instant finishedAt) {

	public WorkflowRunView {
		workflowName = workflowName == null ? "" : workflowName;
		status = status == null ? "" : status;
		conclusion = conclusion == null ? "" : conclusion;
		url = SafeLinks.https(url);
	}

	/** The conclusion once the run completed, otherwise its current status. */
	public String getResult() {
		return "completed".equalsIgnoreCase(status) && !conclusion.isEmpty() ? conclusion : status;
	}
}
