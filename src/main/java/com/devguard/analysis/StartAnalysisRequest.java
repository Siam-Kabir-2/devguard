package com.devguard.analysis;

import jakarta.validation.constraints.Size;

/** Optional request body when queueing a repository analysis run. */
public record StartAnalysisRequest(
		@Size(max = 120, message = "Branch name must be at most 120 characters.")
		String branch) {
}
