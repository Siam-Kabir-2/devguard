package com.devguard.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateProjectRequest(
		@NotBlank(message = "Enter a public GitHub repository URL.")
		@Size(max = 200, message = "Use 200 characters or fewer.")
		String repositoryUrl,
		@Size(max = 120, message = "Use 120 characters or fewer.")
		String displayName,
		@Size(max = 500, message = "Use 500 characters or fewer.")
		String description) {
}
