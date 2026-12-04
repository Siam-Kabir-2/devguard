package com.devguard.web;

import com.devguard.auth.AuthRestController;
import com.devguard.user.AccountException;
import com.devguard.user.UserAdminController;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = {AuthRestController.class, UserAdminController.class})
public class AccountRestExceptionHandler {

	@ExceptionHandler(AccountException.class)
	ResponseEntity<ProblemDetail> handleAccount(AccountException ex) {
		return ApiProblems.response(ex.status(), ex.status().getReasonPhrase(), ex.getMessage(), ex.code(), Map.of());
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex) {
		Map<String, String> errors = new LinkedHashMap<>();
		ex.getFieldErrors().forEach(error -> {
			String field = switch (error.getField()) {
				case "passwordLengthValid" -> "password";
				case "passwordsMatch" -> "confirmPassword";
				default -> error.getField();
			};
			errors.putIfAbsent(field, error.getDefaultMessage());
		});
		return ApiProblems.response(HttpStatus.BAD_REQUEST, "Validation failed", "Check the highlighted fields.",
				"VALIDATION_FAILED", errors);
	}

	@ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
	ResponseEntity<ProblemDetail> handleUnreadable() {
		return ApiProblems.response(HttpStatus.BAD_REQUEST, "Validation failed", "Check the request format.",
				"VALIDATION_FAILED", Map.of());
	}
}
