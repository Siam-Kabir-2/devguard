package com.devguard.securityscan;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Reads published Spring Boot dependency metadata from Maven Central. */
final class SpringBootBomSource {

	private static final String BASE = "https://repo.maven.apache.org/maven2/org/springframework/boot/"
			+ "spring-boot-dependencies/";
	private static final Duration DEADLINE = Duration.ofSeconds(5);
	private static HttpClient client;

	static byte[] read(String version) {
		if (!MavenCoordinate.exactVersion(version)) {
			return null;
		}
		HttpClient transport;
		try {
			transport = client();
		}
		catch (UncheckedIOException ex) {
			return null;
		}
		URI uri = URI.create(BASE + version + "/spring-boot-dependencies-" + version + ".pom");
		HttpRequest request = HttpRequest.newBuilder(uri).timeout(DEADLINE).GET().build();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		var response = transport.sendAsync(request, info -> {
			if (info.statusCode() != 200) {
				throw new UncheckedIOException(new IOException("Maven Central POM unavailable."));
			}
			return HttpResponse.BodySubscribers.ofByteArrayConsumer(chunk -> chunk.ifPresent(data -> {
				if (data.length > MavenPomDependencyReader.MAX_BYTES - bytes.size()) {
					throw new UncheckedIOException(new IOException("Maven Central POM exceeds the size limit."));
				}
				bytes.writeBytes(data);
			}));
		});
		try {
			response.get(DEADLINE.toMillis(), TimeUnit.MILLISECONDS);
			return bytes.toByteArray();
		}
		catch (InterruptedException ex) {
			response.cancel(true);
			Thread.currentThread().interrupt();
			return null;
		}
		catch (ExecutionException | TimeoutException ex) {
			response.cancel(true);
			return null;
		}
	}

	private static synchronized HttpClient client() {
		if (client == null) {
			client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
				.followRedirects(HttpClient.Redirect.NEVER).build();
		}
		return client;
	}
}
