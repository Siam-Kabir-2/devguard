package com.devguard.report;

import com.devguard.project.ProjectException;
import com.devguard.reportview.ReportNotFoundException;
import com.devguard.web.ApiProblems;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Converts report and project visibility failures into {@code application/problem+json}. */
@RestControllerAdvice(assignableTypes = ReportRestController.class)
public class ReportRestExceptionHandler {

	@ExceptionHandler(ReportNotFoundException.class)
	ResponseEntity<ProblemDetail> handleReportNotFound(ReportNotFoundException ex) {
		return ApiProblems.response(HttpStatus.NOT_FOUND, "Not Found",
				ex.getMessage(), "REPORT_NOT_FOUND", Map.of());
	}

	@ExceptionHandler(ProjectException.class)
	ResponseEntity<ProblemDetail> handleProject(ProjectException ex) {
		return ApiProblems.response(ex.getStatus(), ex.getStatus().getReasonPhrase(),
				ex.getMessage(), ex.getCode(), Map.of());
	}
}
