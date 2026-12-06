package com.devguard.project;

import org.springframework.http.HttpStatus;

public class InvalidRepositoryUrlException extends ProjectException {

	public InvalidRepositoryUrlException() {
		super(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Use a public GitHub repository URL such as https://github.com/owner/repo.");
	}
}
