package com.devguard.web;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

public final class ApiProblems {

	private ApiProblems() {
	}

	public static ResponseEntity<ProblemDetail> response(HttpStatus status, String title, String detail,
			String code, Map<String, String> fieldErrors) {
		return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
			.body(problem(status, title, detail, code, fieldErrors));
	}

	public static void write(JsonMapper json, HttpServletResponse response, HttpStatus status, String code,
			String detail) throws IOException {
		response.setStatus(status.value());
		response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
		json.writeValue(response.getOutputStream(), problem(status, status.getReasonPhrase(), detail, code, Map.of()));
	}

	private static ProblemDetail problem(HttpStatus status, String title, String detail, String code,
			Map<String, String> fieldErrors) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setTitle(title);
		problem.setProperty("code", code);
		if (!fieldErrors.isEmpty()) {
			problem.setProperty("fieldErrors", fieldErrors);
		}
		return problem;
	}
}
