package com.devguard.reportview;

import com.devguard.project.ProjectException;
import org.springframework.http.HttpStatus;

/** The report does not exist or the user may not see it. Both look the same on purpose. */
public class ReportNotFoundException extends ProjectException {

	public ReportNotFoundException() {
		super(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "We couldn't find that report.");
	}
}
