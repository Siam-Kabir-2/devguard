package com.devguard.pipeline;

/** Safe domain exception for fatal GitHub snapshot resolution or archive extraction errors. */
public class PipelineException extends RuntimeException {

	public enum FailureCode {
		REPO_NOT_FOUND,
		REPO_PRIVATE,
		BRANCH_NOT_FOUND,
		RATE_LIMITED,
		UPSTREAM_UNAVAILABLE,
		UPSTREAM_TIMEOUT,
		INVALID_RESPONSE,
		ARCHIVE_LIMIT_EXCEEDED,
		ARCHIVE_UNSAFE,
		INTERRUPTED
	}

	private final FailureCode failureCode;

	public PipelineException(FailureCode failureCode, String message) {
		super(message);
		this.failureCode = failureCode;
	}

	public PipelineException(FailureCode failureCode, String message, Throwable cause) {
		super(message, cause);
		this.failureCode = failureCode;
	}

	public FailureCode failureCode() {
		return failureCode;
	}
}
