package com.devguard.project;

import org.springframework.http.HttpStatus;

public class ProjectAccessDeniedException extends ProjectException {

	public ProjectAccessDeniedException() {
		super(HttpStatus.FORBIDDEN, "PROJECT_FORBIDDEN", "You don't have permission to do that with this project.");
	}
}
