package com.devguard.qualityscan;

import java.util.regex.Pattern;

/**
 * One PMD violation in normalized form. The path is relative to the workspace, the priority is PMD's
 * (1 is highest, 5 lowest) and the message is short, single-line plain text. Templates must still
 * render it with {@code th:text}.
 */
public record QualityFinding(String path, String ruleId, int line, int priority, String message) {

	static final int MAX_MESSAGE_LENGTH = 300;

	private static final Pattern CONTROL_OR_SPACE = Pattern.compile("[\\p{Cntrl}\\s]+");

	public QualityFinding {
		path = path == null ? "" : path.replace('\\', '/');
		ruleId = ruleId == null ? "" : ruleId;
		line = Math.max(line, 0);
		priority = Math.min(Math.max(priority, 1), 5);
		message = clean(message);
	}

	static String clean(String value) {
		if (value == null) {
			return "";
		}
		String single = CONTROL_OR_SPACE.matcher(value).replaceAll(" ").trim();
		return single.length() <= MAX_MESSAGE_LENGTH ? single : single.substring(0, MAX_MESSAGE_LENGTH - 1) + "\u2026";
	}
}
