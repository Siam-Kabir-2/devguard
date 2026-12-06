package com.devguard.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Form for editing a project. The repository cannot be changed after the project is added. */
public class ProjectEditForm {

	@NotBlank(message = "Enter a project name.")
	@Size(max = 120, message = "Use 120 characters or fewer.")
	private String displayName;

	@Size(max = 500, message = "Use 500 characters or fewer.")
	private String description;

	public static ProjectEditForm from(Project project) {
		ProjectEditForm form = new ProjectEditForm();
		form.displayName = project.getDisplayName();
		form.description = project.getDescription();
		return form;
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
