package com.devguard.analysis;

import com.devguard.policy.PolicyException;
import com.devguard.project.ProjectException;
import com.devguard.web.ApiProblems;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Converts analysis orchestration and access failures into {@code application/problem+json}. */
@RestControllerAdvice(assignableTypes = AnalysisRestController.class)
public class AnalysisRestExceptionHandler {

	@ExceptionHandler(AnalysisException.class)
	ResponseEntity<ProblemDetail> handleAnalysis(AnalysisException ex) {
		return ApiProblems.response(ex.getStatus(), ex.getStatus().getReasonPhrase(),
				ex.getMessage(), ex.getCode(), Map.of());
	}

	@ExceptionHandler(ProjectException.class)
	ResponseEntity<ProblemDetail> handleProject(ProjectException ex) {
		return ApiProblems.response(ex.getStatus(), ex.getStatus().getReasonPhrase(),
				ex.getMessage(), ex.getCode(), Map.of());
	}

	@ExceptionHandler(PolicyException.class)
	ResponseEntity<ProblemDetail> handlePolicy(PolicyException ex) {
		return ApiProblems.response(ex.getStatus(), ex.getStatus().getReasonPhrase(),
				ex.getMessage(), ex.getCode(), Map.of());
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex) {
		Map<String, String> fieldErrors = new LinkedHashMap<>();
		ex.getBindingResult().getFieldErrors()
				.forEach(error -> fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage()));
		return ApiProblems.response(HttpStatus.BAD_REQUEST, "Validation failed",
				"Check the highlighted fields.", "VALIDATION_FAILED", fieldErrors);
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ProblemDetail> handleUnreadable(HttpMessageNotReadableException ex) {
		return ApiProblems.response(HttpStatus.BAD_REQUEST, "Validation failed",
				"Send a valid JSON request body.", "VALIDATION_FAILED", Map.of());
	}
}
