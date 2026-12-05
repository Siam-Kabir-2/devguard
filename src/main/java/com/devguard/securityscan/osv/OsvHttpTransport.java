package com.devguard.securityscan.osv;

import com.devguard.securityscan.VulnerabilityProvider.Problem;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class OsvHttpTransport {

	static final URI PRODUCTION_ORIGIN = URI.create("https://api.osv.dev");
	private static final JsonMapper JSON = JsonMapper.builder(JsonFactory.builder()
		.streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(32).build()).build())
		.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
		.build();
	private static final int MAX_RESPONSE_BYTES = 512 * 1024;
	private static final int MAX_RUN_RESPONSE_BYTES = 8 * 1024 * 1024;
	private static final int MAX_ATTEMPTS = 3;

	private final URI origin;
	private final Duration requestTimeout;
	private final HttpClient http;

	OsvHttpTransport(URI origin, Duration requestTimeout) {
		if (!PRODUCTION_ORIGIN.equals(origin) && !loopbackTestOrigin(origin)) {
			throw new IllegalArgumentException("Invalid OSV origin.");
		}
		this.origin = origin;
		this.requestTimeout = requestTimeout;
		http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER)
			.build();
	}

	JsonNode exchange(String path, Object requestBody, Budget budget) throws LookupException {
		byte[] encoded = requestBody == null ? null : JSON.writeValueAsBytes(requestBody);
		for (int attempt = 1; ; attempt++) {
			Problem problem;
			Duration delay = Duration.ofMillis(100L * attempt);
			try {
				HttpResponse<byte[]> response = send(path, encoded, budget);
				int status = response.statusCode();
				if (status == 200) {
					return parse(response.body());
				}
				if (status == 429 || status == 503) {
					delay = retryAfter(response.headers().firstValue("Retry-After").orElse(""), delay);
				}
				if (status == 429) {
					problem = Problem.OSV_RATE_LIMITED;
				}
				else if (status == 500 || status == 502 || status == 503 || status == 504) {
					problem = Problem.OSV_UNAVAILABLE;
				}
				else {
					throw new LookupException(Problem.OSV_HTTP_ERROR);
				}
			}
			catch (TimeoutException ex) {
				problem = Problem.OSV_TIMEOUT;
			}
			catch (IOException ex) {
				problem = Problem.OSV_UNAVAILABLE;
			}
			if (attempt >= MAX_ATTEMPTS || !budget.hasTime(delay)) {
				throw new LookupException(problem);
			}
			try {
				Thread.sleep(delay);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				throw new LookupException(Problem.OSV_INTERRUPTED);
			}
		}
	}

	private HttpResponse<byte[]> send(String path, byte[] body, Budget budget)
			throws LookupException, IOException, TimeoutException {
		long remaining = budget.takeRequest();
		long timeout = Math.min(remaining, requestTimeout.toNanos());
		HttpRequest.Builder builder = HttpRequest.newBuilder(origin.resolve(path))
			.header("Accept", "application/json").timeout(Duration.ofNanos(timeout));
		if (body != null) {
			builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(body));
		}
		CompletableFuture<HttpResponse<byte[]>> future = http.sendAsync(builder.build(), ignored -> new LimitedBody(budget));
		try {
			// The future completes after the bounded subscriber has read the body.
			return future.get(timeout, TimeUnit.NANOSECONDS);
		}
		catch (InterruptedException ex) {
			future.cancel(true);
			Thread.currentThread().interrupt();
			throw new LookupException(Problem.OSV_INTERRUPTED);
		}
		catch (TimeoutException ex) {
			future.cancel(true);
			throw ex;
		}
		catch (ExecutionException ex) {
			Throwable cause = ex.getCause();
			if (cause instanceof BodyTooLarge) {
				throw new LookupException(Problem.OSV_LIMIT);
			}
			if (cause instanceof HttpTimeoutException) {
				throw new TimeoutException();
			}
			throw new IOException("OSV request failed.");
		}
	}

	private static JsonNode parse(byte[] body) throws LookupException {
		try {
			JsonNode value = JSON.readTree(body);
			if (value == null || !value.isObject()) {
				throw new LookupException(Problem.OSV_INVALID_RESPONSE);
			}
			return value;
		}
		catch (JacksonException ex) {
			throw new LookupException(Problem.OSV_INVALID_RESPONSE);
		}
	}

	private static Duration retryAfter(String header, Duration fallback) {
		try {
			long seconds = Long.parseLong(header);
			return seconds >= 0 ? Duration.ofSeconds(seconds) : fallback;
		}
		catch (NumberFormatException ex) {
			try {
				Duration delay = Duration.between(Instant.now(),
						ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
				return delay.isNegative() ? Duration.ZERO : delay;
			}
			catch (DateTimeParseException invalidDate) {
				return fallback;
			}
		}
	}

	private static boolean loopbackTestOrigin(URI uri) {
		return "http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost()) && uri.getPort() > 0
				&& uri.getUserInfo() == null && uri.getRawPath().isEmpty() && uri.getRawQuery() == null
				&& uri.getRawFragment() == null;
	}

	static final class Budget {

		private final long deadline;
		private final AtomicInteger bytesRemaining = new AtomicInteger(MAX_RUN_RESPONSE_BYTES);
		private int requestsRemaining;

		Budget(Duration scanTimeout, int maxRequests) {
			deadline = System.nanoTime() + scanTimeout.toNanos();
			requestsRemaining = maxRequests;
		}

		boolean hasTime(Duration delay) {
			long remaining = deadline - System.nanoTime();
			return remaining > 0 && delay.compareTo(Duration.ofNanos(remaining)) < 0;
		}

		long takeRequest() throws LookupException {
			if (Thread.currentThread().isInterrupted()) {
				throw new LookupException(Problem.OSV_INTERRUPTED);
			}
			long remaining = deadline - System.nanoTime();
			if (remaining <= 0) {
				throw new LookupException(Problem.OSV_TIMEOUT);
			}
			if (requestsRemaining <= 0 || bytesRemaining.get() <= 0) {
				throw new LookupException(Problem.OSV_LIMIT);
			}
			requestsRemaining--;
			return remaining;
		}

		boolean chargeBytes(int bytes) {
			return bytesRemaining.addAndGet(-bytes) >= 0;
		}
	}

	static final class LookupException extends Exception {

		private final Problem problem;

		LookupException(Problem problem) {
			super(problem.name());
			this.problem = problem;
		}

		Problem problem() {
			return problem;
		}
	}

	private static final class BodyTooLarge extends IOException {
	}

	private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {

		private final CompletableFuture<byte[]> completion = new CompletableFuture<>();
		private final ByteArrayOutputStream output = new ByteArrayOutputStream();
		private final Budget budget;
		private Flow.Subscription subscription;

		private LimitedBody(Budget budget) {
			this.budget = budget;
		}

		@Override
		public CompletionStage<byte[]> getBody() {
			return completion;
		}

		@Override
		public void onSubscribe(Flow.Subscription subscription) {
			this.subscription = subscription;
			subscription.request(1);
		}

		@Override
		public void onNext(List<ByteBuffer> buffers) {
			for (ByteBuffer buffer : buffers) {
				int size = buffer.remaining();
				if (!budget.chargeBytes(size) || size > MAX_RESPONSE_BYTES - output.size()) {
					subscription.cancel();
					completion.completeExceptionally(new BodyTooLarge());
					return;
				}
				byte[] chunk = new byte[size];
				buffer.get(chunk);
				output.writeBytes(chunk);
			}
			subscription.request(1);
		}

		@Override
		public void onError(Throwable failure) {
			completion.completeExceptionally(failure);
		}

		@Override
		public void onComplete() {
			completion.complete(output.toByteArray());
		}
	}
}
