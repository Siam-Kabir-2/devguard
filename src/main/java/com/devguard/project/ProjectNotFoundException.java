package com.devguard.project;

import org.springframework.http.HttpStatus;

public class ProjectNotFoundException extends ProjectException {

	public ProjectNotFoundException() {
		super(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "We couldn't find that project.");
	}
}
