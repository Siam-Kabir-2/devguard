package com.devguard.web;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Form fields for the registration page. The POST /register handler and account creation
 * belong to the authentication feature (#3); it can bind this form with
 * {@code @Valid @ModelAttribute("registration")} and re-render {@code auth/register} on errors.
 */
public class RegistrationForm {

	@NotBlank(message = "Enter your email address.")
	@Email(message = "Enter a valid email address.")
	@Size(max = 254, message = "Use 254 characters or fewer.")
	private String email;

	@NotBlank(message = "Choose a password.")
	@Size(min = 8, max = 72, message = "Use 8 to 72 characters.")
	private String password;

	@NotBlank(message = "Repeat your password.")
	private String confirmPassword;

	@AssertTrue(message = "Passwords must match.")
	public boolean isPasswordsMatch() {
		return password == null || confirmPassword == null || password.equals(confirmPassword);
	}

	public String getEmail() {
		return email;
	}

	public void setEmail(String email) {
		this.email = email;
	}

	public String getPassword() {
		return password;
	}

	public void setPassword(String password) {
		this.password = password;
	}

	public String getConfirmPassword() {
		return confirmPassword;
	}

	public void setConfirmPassword(String confirmPassword) {
		this.confirmPassword = confirmPassword;
	}
}
