package com.devguard.reportview;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides which external addresses the UI may turn into links. Scanner output is untrusted, so only
 * plain https addresses on a short allow-list of hosts become links. Everything else is shown as text.
 */
public final class SafeLinks {

	private static final Set<String> ALLOWED_DOMAINS = Set.of("github.com", "osv.dev", "nvd.nist.gov", "cve.org");

	private static final Pattern UNSAFE_CHARACTERS = Pattern.compile("[\\p{Cntrl}\\s]");

	private static final Pattern REPOSITORY = Pattern
		.compile("^https://github\\.com/[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9._-]{1,100}$");

	private static final Pattern SHA = Pattern.compile("^[0-9a-f]{40}$");

	private static final int MAX_LENGTH = 500;

	private SafeLinks() {
	}

	/** Returns the address when it is safe to link to, otherwise {@code null}. */
	public static String https(String raw) {
		if (raw == null) {
			return null;
		}
		String value = raw.trim();
		if (value.isEmpty() || value.length() > MAX_LENGTH || UNSAFE_CHARACTERS.matcher(value).find()) {
			return null;
		}
		try {
			URI uri = new URI(value);
			String host = uri.getHost();
			if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || uri.getUserInfo() != null
					|| uri.getPort() != -1) {
				return null;
			}
			String lowerHost = host.toLowerCase(Locale.ROOT);
			boolean allowed = ALLOWED_DOMAINS.stream()
				.anyMatch(domain -> lowerHost.equals(domain) || lowerHost.endsWith("." + domain));
			return allowed ? uri.toString() : null;
		}
		catch (URISyntaxException ex) {
			return null;
		}
	}

	public static boolean isSha(String value) {
		return value != null && SHA.matcher(value).matches();
	}

	/** Link to a commit on GitHub, only for a canonical repository address and a full SHA. */
	public static String githubCommit(String repositoryUrl, String sha) {
		if (repositoryUrl == null || !REPOSITORY.matcher(repositoryUrl).matches() || !isSha(sha)) {
			return null;
		}
		return repositoryUrl + "/commit/" + sha;
	}
}
