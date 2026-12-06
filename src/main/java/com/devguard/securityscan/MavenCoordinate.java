package com.devguard.securityscan;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public record MavenCoordinate(String groupId, String artifactId, String version) {

	private static final Pattern COMPONENT = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}");
	private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.+\\-]{0,127}");
	private static final Set<String> DYNAMIC = Set.of("LATEST", "RELEASE");

	public MavenCoordinate {
		if (!validComponent(groupId) || !validComponent(artifactId) || !exactVersion(version)) {
			throw new IllegalArgumentException("An exact Maven coordinate is required.");
		}
	}

	public String packageName() {
		return groupId + ":" + artifactId;
	}

	static boolean validComponent(String value) {
		return value != null && COMPONENT.matcher(value).matches();
	}

	static boolean exactVersion(String value) {
		if (value == null || !VERSION.matcher(value).matches() || value.endsWith("+")) {
			return false;
		}
		String upper = value.toUpperCase(Locale.ROOT);
		return !DYNAMIC.contains(upper) && !upper.equals("SNAPSHOT") && !upper.endsWith("-SNAPSHOT");
	}
}
