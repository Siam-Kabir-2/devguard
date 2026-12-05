package com.devguard.pipeline;

import com.devguard.pipeline.PipelineException.FailureCode;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Low-level HTTP transport for read-only GitHub REST API requests and commit archive downloads.
 * Redirects are handled manually so authorization headers are never forwarded to redirect targets
 * and only allowlisted GitHub hosts are contacted.
 */
final class GitHubHttpTransport {

	static final URI PRODUCTION_API_ORIGIN = URI.create("https://api.github.com");

	private static final String API_VERSION = "2022-11-28";
	private static final String USER_AGENT = "DevGuard/1.0";
	private static final int MAX_JSON_BYTES = 1024 * 1024;
	private static final int MAX_REDIRECTS = 3;
	private static final Set<String> ALLOWED_ARCHIVE_HOSTS = Set.of(
			"api.github.com",
			"codeload.github.com",
			"github.com");
	private static final JsonMapper JSON = JsonMapper.builder(JsonFactory.builder()
			.streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(32).build())
			.build())
			.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
					DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
			.build();

	private final URI apiOrigin;
	private final GitHubProperties properties;
	private final HttpClient http;

	GitHubHttpTransport(GitHubProperties properties) {
		this(PRODUCTION_API_ORIGIN, properties);
	}

	GitHubHttpTransport(URI apiOrigin, GitHubProperties properties) {
		if (!PRODUCTION_API_ORIGIN.equals(apiOrigin) && !isLoopbackOrigin(apiOrigin)) {
			throw new IllegalArgumentException("Invalid GitHub API origin.");
		}
		this.apiOrigin = apiOrigin;
		this.properties = properties;
		this.http = HttpClient.newBuilder()
				.connectTimeout(properties.connectTimeout())
				.followRedirects(HttpClient.Redirect.NEVER)
				.build();
	}

	JsonNode getJson(String relativePath, FailureCode notFoundCode) {
		URI uri = apiOrigin.resolve(relativePath);
		HttpRequest request = apiRequest(uri, properties.requestTimeout()).build();
		HttpResponse<InputStream> response = send(request);
		try (InputStream body = response.body()) {
			int status = response.statusCode();
			if (status == 200) {
				byte[] bytes = readBounded(body, MAX_JSON_BYTES, FailureCode.INVALID_RESPONSE,
						"GitHub API response exceeded size limit.");
				return parseJson(bytes);
			}
			throw mapErrorStatus(status, response, notFoundCode);
		}
		catch (IOException ex) {
			throw new PipelineException(FailureCode.UPSTREAM_UNAVAILABLE, "Failed to read GitHub API response.", ex);
		}
	}

	void downloadArchive(String relativePath, Path destinationFile) {
		URI current = apiOrigin.resolve(relativePath);
		boolean sendAuth = true;
		for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
			HttpRequest.Builder builder = HttpRequest.newBuilder(current)
					.GET()
					.timeout(properties.archiveTimeout())
					.header("Accept", "application/vnd.github+json")
					.header("User-Agent", USER_AGENT);
			if (sendAuth) {
				applyAuthAndApiHeaders(builder);
			}
			HttpResponse<InputStream> response = send(builder.build());
			int status = response.statusCode();
			if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
				drainQuietly(response.body());
				String location = response.headers().firstValue("Location").orElse(null);
				current = validateRedirectTarget(current, location);
				sendAuth = current.getHost().equalsIgnoreCase(apiOrigin.getHost())
						&& current.getPort() == apiOrigin.getPort();
				continue;
			}
			try (InputStream body = response.body()) {
				if (status == 200) {
					copyBoundedToFile(body, destinationFile, properties.maxArchiveBytes());
					return;
				}
				throw mapErrorStatus(status, response, FailureCode.REPO_NOT_FOUND);
			}
			catch (IOException ex) {
				throw new PipelineException(FailureCode.UPSTREAM_UNAVAILABLE,
						"Failed while downloading repository archive.", ex);
			}
		}
		throw new PipelineException(FailureCode.UPSTREAM_UNAVAILABLE, "Too many redirects from GitHub archive API.");
	}

	static String encodePathSegment(String segment) {
		return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
	}

	private HttpRequest.Builder apiRequest(URI uri, Duration timeout) {
		HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
				.GET()
				.timeout(timeout)
				.header("Accept", "application/vnd.github+json")
				.header("User-Agent", USER_AGENT);
		applyAuthAndApiHeaders(builder);
		return builder;
	}

	private void applyAuthAndApiHeaders(HttpRequest.Builder builder) {
		builder.header("X-GitHub-Api-Version", API_VERSION);
		String token = properties.token();
		if (token != null && !token.isBlank()) {
			builder.header("Authorization", "Bearer " + token.trim());
		}
	}

	private HttpResponse<InputStream> send(HttpRequest request) {
		try {
			return http.send(request, HttpResponse.BodyHandlers.ofInputStream());
		}
		catch (HttpTimeoutException ex) {
			throw new PipelineException(FailureCode.UPSTREAM_TIMEOUT, "GitHub request timed out.", ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new PipelineException(FailureCode.INTERRUPTED, "GitHub request was interrupted.", ex);
		}
		catch (IOException ex) {
			throw new PipelineException(FailureCode.UPSTREAM_UNAVAILABLE, "GitHub API could not be reached.", ex);
		}
	}

	private URI validateRedirectTarget(URI current, String location) {
		if (location == null || location.isBlank()) {
			throw new PipelineException(FailureCode.INVALID_RESPONSE, "GitHub redirect missing Location header.");
		}
		URI target;
		try {
			target = current.resolve(location);
		}
		catch (IllegalArgumentException ex) {
			throw new PipelineException(FailureCode.INVALID_RESPONSE, "GitHub returned an invalid redirect URL.", ex);
		}
		String host = target.getHost();
		if (host == null) {
			throw new PipelineException(FailureCode.INVALID_RESPONSE, "GitHub redirect missing host.");
		}
		String lowerHost = host.toLowerCase(Locale.ROOT);
		if (isLoopbackOrigin(apiOrigin)) {
			if (!isLoopbackOrigin(target)) {
				throw new PipelineException(FailureCode.INVALID_RESPONSE, "Test archive redirect escaped loopback.");
			}
			return target;
		}
		if (!"https".equalsIgnoreCase(target.getScheme()) || target.getUserInfo() != null
				|| target.getPort() != -1 || !ALLOWED_ARCHIVE_HOSTS.contains(lowerHost)) {
			throw new PipelineException(FailureCode.INVALID_RESPONSE,
					"Rejected untrusted archive redirect host from GitHub.");
		}
		return target;
	}

	private static PipelineException mapErrorStatus(int status, HttpResponse<?> response, FailureCode notFoundCode) {
		if (status == 404 || status == 422) {
			return new PipelineException(notFoundCode, "Requested GitHub repository or ref was not found.");
		}
		if (status == 429) {
			return new PipelineException(FailureCode.RATE_LIMITED, "GitHub API rate limit exceeded.");
		}
		if (status == 403) {
			boolean rateLimited = response.headers().firstValue("X-RateLimit-Remaining")
					.map("0"::equals)
					.orElse(false) || response.headers().firstValue("Retry-After").isPresent();
			return new PipelineException(rateLimited ? FailureCode.RATE_LIMITED : FailureCode.REPO_PRIVATE,
					rateLimited ? "GitHub API rate limit exceeded." : "GitHub repository is inaccessible.");
		}
		if (status == 401) {
			return new PipelineException(FailureCode.UPSTREAM_UNAVAILABLE, "GitHub authentication failed.");
		}
		return new PipelineException(FailureCode.UPSTREAM_UNAVAILABLE,
				"GitHub API returned status " + status + ".");
	}

	private static byte[] readBounded(InputStream in, int maxBytes, FailureCode limitCode, String message)
			throws IOException {
		byte[] buffer = in.readNBytes(maxBytes + 1);
		if (buffer.length > maxBytes) {
			throw new PipelineException(limitCode, message);
		}
		return buffer;
	}

	private static void copyBoundedToFile(InputStream in, Path destination, long maxBytes) throws IOException {
		byte[] buffer = new byte[8192];
		long total = 0;
		try (var out = Files.newOutputStream(destination)) {
			int read;
			while ((read = in.read(buffer)) != -1) {
				total += read;
				if (total > maxBytes) {
					throw new PipelineException(FailureCode.ARCHIVE_LIMIT_EXCEEDED,
							"Repository archive exceeds configured download limit.");
				}
				out.write(buffer, 0, read);
			}
		}
	}

	private static JsonNode parseJson(byte[] bytes) {
		try {
			return JSON.readTree(bytes);
		}
		catch (JacksonException ex) {
			throw new PipelineException(FailureCode.INVALID_RESPONSE, "GitHub API returned malformed JSON.", ex);
		}
	}

	private static void drainQuietly(InputStream body) {
		if (body == null) {
			return;
		}
		try {
			body.close();
		}
		catch (IOException ignored) {
		}
	}

	private static boolean isLoopbackOrigin(URI uri) {
		if (uri == null || uri.getHost() == null || uri.getPort() <= 0) {
			return false;
		}
		return "http".equals(uri.getScheme())
				&& ("127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost()));
	}
}
