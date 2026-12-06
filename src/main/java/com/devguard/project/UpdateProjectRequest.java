package com.devguard.project;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Partial update: a field that is left out (null) keeps its current value. */
public record UpdateProjectRequest(
		@Size(max = 120, message = "Use 120 characters or fewer.")
		@Pattern(regexp = ".*\\S.*", message = "Enter a name or leave it out.")
		String displayName,
		@Size(max = 500, message = "Use 500 characters or fewer.")
		String description) {
}
