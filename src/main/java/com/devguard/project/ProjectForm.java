package com.devguard.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Form for adding a project. */
public class ProjectForm {

	@NotBlank(message = "Enter a public GitHub repository URL.")
	@Size(max = 200, message = "Use 200 characters or fewer.")
	private String repositoryUrl;

	@Size(max = 120, message = "Use 120 characters or fewer.")
	private String displayName;

	@Size(max = 500, message = "Use 500 characters or fewer.")
	private String description;

	public String getRepositoryUrl() {
		return repositoryUrl;
	}

	public void setRepositoryUrl(String repositoryUrl) {
		this.repositoryUrl = repositoryUrl;
	}

	public String getDisplayName() {
		return displayName;
	}

	public void setDisplayName(String displayName) {
		this.displayName = displayName;
	}

	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}
}
