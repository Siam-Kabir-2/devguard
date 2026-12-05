package com.devguard.qualityscan;

/** The supplied workspace is not an allowed, readable directory. The message is safe to log. */
public class WorkspaceRejectedException extends RuntimeException {

	public WorkspaceRejectedException(String message) {
		super(message);
	}
}
