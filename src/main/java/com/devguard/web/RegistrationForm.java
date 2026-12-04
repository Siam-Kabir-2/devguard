package com.devguard.web;

import com.devguard.user.PasswordRules;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The public signup fields shared by the browser form and JSON endpoint. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RegistrationForm {

	@NotBlank(message = "Enter your email address.")
	@Email(message = "Enter a valid email address.")
	@Pattern(regexp = "(?U)\\S+", message = "Enter an email address without spaces.")
	@Size(max = 254, message = "Use 254 characters or fewer.")
	private String email;

	@NotBlank(message = "Choose a password.")
	@JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
	private String password;

	@NotBlank(message = "Repeat your password.")
	@JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
	private String confirmPassword;

	@AssertTrue(message = PasswordRules.LENGTH_MESSAGE)
	public boolean isPasswordLengthValid() {
		return password == null || password.isBlank() || PasswordRules.isValidNewPassword(password);
	}

	@AssertTrue(message = "Passwords must match.")
	public boolean isPasswordsMatch() {
		return password == null || confirmPassword == null || password.equals(confirmPassword);
	}

	public String getEmail() {
		return email;
	}

	public void setEmail(String email) {
		this.email = email == null ? null : email.strip();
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
