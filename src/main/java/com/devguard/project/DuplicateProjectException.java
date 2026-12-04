package com.devguard.project;

import org.springframework.http.HttpStatus;

public class DuplicateProjectException extends ProjectException {

	public DuplicateProjectException() {
		super(HttpStatus.CONFLICT, "PROJECT_ALREADY_EXISTS", "You already added this repository.");
	}
}
