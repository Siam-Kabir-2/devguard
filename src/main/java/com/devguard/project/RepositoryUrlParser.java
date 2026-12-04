package com.devguard.project;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Accepts only {@code https://github.com/{owner}/{repo}} (optionally ending in {@code .git} or a
 * single slash). Everything else is rejected so no arbitrary URL is ever stored or fetched later.
 */
public final class RepositoryUrlParser {

	private static final int MAX_LENGTH = 200;

	private static final Pattern OWNER = Pattern.compile("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$");

	private static final Pattern NAME = Pattern.compile("^[A-Za-z0-9._-]{1,100}$");

	private RepositoryUrlParser() {
	}

	public static GitHubRepository parse(String raw) {
		String value = raw == null ? "" : raw.trim();
		if (value.isEmpty() || value.length() > MAX_LENGTH) {
			throw new InvalidRepositoryUrlException();
		}
		URI uri;
		try {
			uri = new URI(value);
		}
		catch (URISyntaxException ex) {
			throw new InvalidRepositoryUrlException();
		}
		if (!"https".equalsIgnoreCase(uri.getScheme())
				|| !"github.com".equalsIgnoreCase(uri.getHost())
				|| uri.getUserInfo() != null
				|| uri.getPort() != -1
				|| uri.getQuery() != null
				|| uri.getFragment() != null) {
			throw new InvalidRepositoryUrlException();
		}
		String path = uri.getRawPath();
		if (path == null || path.contains("%")) {
			throw new InvalidRepositoryUrlException();
		}
		if (path.endsWith("/")) {
			path = path.substring(0, path.length() - 1);
		}
		String[] parts = path.split("/", -1);
		if (parts.length != 3 || !parts[0].isEmpty()) {
			throw new InvalidRepositoryUrlException();
		}
		String owner = parts[1];
		String name = parts[2];
		if (name.endsWith(".git")) {
			name = name.substring(0, name.length() - 4);
		}
		if (!OWNER.matcher(owner).matches() || !NAME.matcher(name).matches()
				|| name.equals(".") || name.equals("..")) {
			throw new InvalidRepositoryUrlException();
		}
		return new GitHubRepository(owner.toLowerCase(Locale.ROOT), name.toLowerCase(Locale.ROOT));
	}
}
