package com.devguard.project;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Converts project failures into {@code application/problem+json} with a stable {@code code}. */
@RestControllerAdvice(assignableTypes = ProjectRestController.class)
public class ProjectRestExceptionHandler {

	@ExceptionHandler(ProjectException.class)
	ResponseEntity<ProblemDetail> handleProject(ProjectException ex) {
		Map<String, String> fieldErrors = ex instanceof InvalidRepositoryUrlException
				? Map.of("repositoryUrl", ex.getMessage()) : Map.of();
		String title = ex instanceof InvalidRepositoryUrlException ? "Validation failed"
				: ex.getStatus().getReasonPhrase();
		return problem(ex.getStatus(), title, ex.getMessage(), ex.getCode(), fieldErrors);
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex) {
		Map<String, String> fieldErrors = new LinkedHashMap<>();
		ex.getBindingResult().getFieldErrors()
			.forEach(error -> fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage()));
		return problem(HttpStatus.BAD_REQUEST, "Validation failed", "Check the highlighted fields.",
				"VALIDATION_FAILED", fieldErrors);
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ProblemDetail> handleUnreadable(HttpMessageNotReadableException ex) {
		return problem(HttpStatus.BAD_REQUEST, "Validation failed", "Send a valid JSON request body.",
				"VALIDATION_FAILED", Map.of());
	}

	private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String title, String detail,
			String code, Map<String, String> fieldErrors) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setTitle(title);
		problem.setProperty("code", code);
		if (!fieldErrors.isEmpty()) {
			problem.setProperty("fieldErrors", fieldErrors);
		}
		return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
	}
}
