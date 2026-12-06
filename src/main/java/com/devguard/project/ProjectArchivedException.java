package com.devguard.project;

import org.springframework.http.HttpStatus;

public class ProjectArchivedException extends ProjectException {

	public ProjectArchivedException() {
		super(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "Archived projects cannot be changed.");
	}
}
