package com.devguard.project;

import org.springframework.http.HttpStatus;

public class ReviewerNotFoundException extends ProjectException {

	public ReviewerNotFoundException() {
		super(HttpStatus.NOT_FOUND, "REVIEWER_NOT_FOUND", "We couldn't find that reviewer.");
	}
}
