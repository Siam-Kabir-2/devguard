package com.devguard.policy;

import org.springframework.http.HttpStatus;

/** Base domain exception for policy CRUD and project assignment operations. */
public class PolicyException extends RuntimeException {

	private final HttpStatus status;
	private final String code;

	public PolicyException(HttpStatus status, String code, String message) {
		super(message);
		this.status = status;
		this.code = code;
	}

	public HttpStatus getStatus() {
		return status;
	}

	public String getCode() {
		return code;
	}
}
