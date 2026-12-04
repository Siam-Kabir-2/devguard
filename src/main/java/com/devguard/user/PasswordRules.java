package com.devguard.user;

import java.nio.charset.StandardCharsets;

public final class PasswordRules {

	public static final String LENGTH_MESSAGE = "Use at least 8 characters and no more than 72 UTF-8 bytes.";

	private PasswordRules() {
	}

	public static boolean isValidNewPassword(String password) {
		return password != null && !password.isBlank() && password.codePointCount(0, password.length()) >= 8
				&& fitsBcrypt(password);
	}

	public static boolean fitsBcrypt(String password) {
		return password != null && password.length() <= 72 && StandardCharsets.UTF_8.newEncoder().canEncode(password)
				&& password.getBytes(StandardCharsets.UTF_8).length <= 72;
	}
}
