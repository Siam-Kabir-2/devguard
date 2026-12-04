package com.devguard.user;

import org.springframework.http.HttpStatus;

/** Account errors whose messages are safe to show to clients. */
public final class AccountException extends RuntimeException {

	private final HttpStatus status;
	private final String code;

	AccountException(HttpStatus status, String code, String message) {
		super(message);
		this.status = status;
		this.code = code;
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return code;
	}
}
