package com.devguard.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devguard.pipeline.PipelineException.FailureCode;
import com.devguard.project.GitHubRepository;
import com.devguard.qualityscan.QualityProperties;
import com.devguard.qualityscan.WorkspaceInspection;
import com.devguard.qualityscan.WorkspaceInspector;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitHubSnapshotProviderTest {

	private static final String SHA = "0123456789abcdef0123456789abcdef01234567";
	private static final GitHubRepository REPO = new GitHubRepository("octo", "demo");

	@TempDir
	Path allowedRoot;

	private final Queue<StubReply> replies = new ConcurrentLinkedQueue<>();
	private final Queue<CapturedRequest> requests = new ConcurrentLinkedQueue<>();
	private ExecutorService executor;
	private HttpServer apiServer;
	private HttpServer codeloadServer;
	private URI apiOrigin;
	private URI codeloadOrigin;

	@BeforeEach
	void startServers() throws IOException {
		executor = Executors.newVirtualThreadPerTaskExecutor();
		apiServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		apiServer.setExecutor(executor);
		apiServer.createContext("/", this::handleApi);
		apiServer.start();
		apiOrigin = URI.create("http://127.0.0.1:" + apiServer.getAddress().getPort());

		codeloadServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		codeloadServer.setExecutor(executor);
		codeloadServer.createContext("/", this::handleCodeload);
		codeloadServer.start();
		codeloadOrigin = URI.create("http://127.0.0.1:" + codeloadServer.getAddress().getPort());
	}

	@AfterEach
	void stopServers() {
		apiServer.stop(0);
		codeloadServer.stop(0);
		executor.close();
	}

	@Test
	void fetchesMetadataResolvesShaExtractsSnapshotForWorkspaceInspectorAndCleansUp() throws Exception {
		byte[] zipBytes = buildSampleZip();
		replies.add(jsonReply(200, """
				{"private":false,"archived":false,"default_branch":"main","name":"Demo","owner":{"login":"Octo"}}
				"""));
		replies.add(jsonReply(200, "{\"sha\":\"" + SHA.toUpperCase() + "\"}"));
		replies.add(redirectReply(codeloadOrigin + "/octo/demo/zip/" + SHA));
		replies.add(bytesReply(200, zipBytes));

		GitHubProperties properties = new GitHubProperties("secret-read-token",
				Duration.ofSeconds(2), Duration.ofSeconds(2), Duration.ofSeconds(5),
				1024 * 1024, 1024 * 1024, 100, 10, 20);
		GitHubSnapshotProvider provider = new GitHubSnapshotProvider(
				new GitHubHttpTransport(apiOrigin, properties),
				new BoundedZipExtractor(properties),
				allowedRoot);

		Path workspaceRoot;
		try (RepositorySnapshot snapshot = provider.fetchSnapshot(REPO, null)) {
			assertThat(snapshot.owner()).isEqualTo("octo");
			assertThat(snapshot.repository()).isEqualTo("demo");
			assertThat(snapshot.branch()).isEqualTo("main");
			assertThat(snapshot.commitSha()).isEqualTo(SHA);
			assertThat(snapshot.filesExtracted()).isEqualTo(2);
			workspaceRoot = snapshot.workspaceRoot();
			assertThat(workspaceRoot.getParent()).isEqualTo(allowedRoot.toRealPath());
			assertThat(Files.readString(workspaceRoot.resolve("pom.xml"))).contains("demo");

			// Confirm QualityScan's WorkspaceInspector accepts the extracted workspace directly.
			QualityProperties qualityProperties = new QualityProperties(
					allowedRoot, 100, 100_000, 1_000_000, 10, Duration.ofSeconds(5), 50);
			WorkspaceInspection inspection = new WorkspaceInspector(qualityProperties).inspect(workspaceRoot);
			assertThat(inspection.javaFilesFound()).isEqualTo(1);
		}
		assertThat(Files.exists(workspaceRoot)).isFalse();

		List<CapturedRequest> captured = List.copyOf(requests);
		assertThat(captured).hasSize(4);
		assertThat(captured.get(0).authHeader()).isEqualTo("Bearer secret-read-token");
		assertThat(captured.get(2).authHeader()).isEqualTo("Bearer secret-read-token");
		// Authorization header must NOT be forwarded across redirect to archive host.
		assertThat(captured.get(3).authHeader()).isNull();
	}

	@Test
	void rejectsPrivateMissingAndRateLimitedRepositories() {
		GitHubSnapshotProvider provider = provider(Duration.ofSeconds(2), 1024 * 1024);

		replies.add(jsonReply(200, """
				{"private":true,"archived":false,"default_branch":"main","name":"demo","owner":{"login":"octo"}}
				"""));
		assertThatThrownBy(() -> provider.fetchMetadata(REPO))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.REPO_PRIVATE);

		replies.add(jsonReply(404, "{\"message\":\"Not Found\"}"));
		assertThatThrownBy(() -> provider.fetchMetadata(REPO))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.REPO_NOT_FOUND);

		replies.add(new StubReply(403, "{\"message\":\"API rate limit exceeded\"}".getBytes(StandardCharsets.UTF_8),
				null, "0"));
		assertThatThrownBy(() -> provider.fetchMetadata(REPO))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.RATE_LIMITED);
	}

	@Test
	void rejectsInvalidCommitShaAndOversizedDownloadAndCleansUpTempArchive() {
		GitHubSnapshotProvider provider = provider(Duration.ofSeconds(2), 32);

		replies.add(jsonReply(200, """
				{"private":false,"archived":false,"default_branch":"main","name":"demo","owner":{"login":"octo"}}
				"""));
		replies.add(jsonReply(200, "{\"sha\":\"not-a-sha\"}"));
		assertThatThrownBy(() -> provider.fetchSnapshot(REPO, "main"))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.INVALID_RESPONSE);

		replies.add(jsonReply(200, """
				{"private":false,"archived":false,"default_branch":"main","name":"demo","owner":{"login":"octo"}}
				"""));
		replies.add(jsonReply(200, "{\"sha\":\"" + SHA + "\"}"));
		replies.add(bytesReply(200, new byte[128]));
		assertThatThrownBy(() -> provider.fetchSnapshot(REPO, "main"))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.ARCHIVE_LIMIT_EXCEEDED);
	}

	@Test
	void mapsUpstreamTimeoutToUpstreamTimeoutFailureCode() {
		GitHubSnapshotProvider provider = provider(Duration.ofMillis(150), 1024 * 1024);
		replies.add(new StubReply(200, "{}".getBytes(StandardCharsets.UTF_8), null, null, 500));

		assertThatThrownBy(() -> provider.fetchMetadata(REPO))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.UPSTREAM_TIMEOUT);
	}

	@Test
	void mapsStalledArchiveBodyToUpstreamTimeoutAndCleansUpTempArchive() throws IOException {
		GitHubSnapshotProvider provider = provider(Duration.ofMillis(150), 1024 * 1024);
		replies.add(jsonReply(200, """
				{"private":false,"archived":false,"default_branch":"main","name":"demo","owner":{"login":"octo"}}
				"""));
		replies.add(jsonReply(200, "{\"sha\":\"" + SHA + "\"}"));
		replies.add(new StubReply(
				200,
				new byte[] { 'P', 'K', 3, 4, 1, 2 },
				new byte[] { 3, 4, 5, 6 },
				null,
				null,
				0,
				700));

		assertThatThrownBy(() -> provider.fetchSnapshot(REPO, "main"))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.UPSTREAM_TIMEOUT);

		try (var entries = Files.list(allowedRoot)) {
			assertThat(entries).isEmpty();
		}
	}

	@Test
	void requestsShaAcceptHeaderAndAcceptsPlainTextCommitShaResponse() throws IOException {
		byte[] zipBytes = buildSampleZip();
		replies.add(jsonReply(200, """
				{"private":false,"archived":false,"default_branch":"main","name":"demo","owner":{"login":"octo"}}
				"""));
		replies.add(bytesReply(200, (SHA.toUpperCase() + "\n").getBytes(StandardCharsets.UTF_8)));
		replies.add(bytesReply(200, zipBytes));

		GitHubSnapshotProvider provider = provider(Duration.ofSeconds(2), 1024 * 1024);
		try (RepositorySnapshot snapshot = provider.fetchSnapshot(REPO, null)) {
			assertThat(snapshot.commitSha()).isEqualTo(SHA);
		}

		List<CapturedRequest> captured = List.copyOf(requests);
		assertThat(captured).hasSize(3);
		assertThat(captured.get(0).acceptHeader()).isEqualTo(GitHubHttpTransport.ACCEPT_JSON);
		assertThat(captured.get(1).acceptHeader()).isEqualTo(GitHubHttpTransport.ACCEPT_SHA);

		// Non-JSON / non-40-hex commit payload must still map to INVALID_RESPONSE
		replies.add(jsonReply(200, """
				{"private":false,"archived":false,"default_branch":"main","name":"demo","owner":{"login":"octo"}}
				"""));
		replies.add(bytesReply(200, "invalid-sha".getBytes(StandardCharsets.UTF_8)));
		assertThatThrownBy(() -> provider.fetchSnapshot(REPO, "main"))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.INVALID_RESPONSE);
	}

	private GitHubSnapshotProvider provider(Duration timeout, long maxArchiveBytes) {
		GitHubProperties properties = new GitHubProperties(null, timeout, timeout, timeout,
				maxArchiveBytes, 1024 * 1024, 100, 10, 20);
		return new GitHubSnapshotProvider(
				new GitHubHttpTransport(apiOrigin, properties),
				new BoundedZipExtractor(properties),
				allowedRoot);
	}

	private void handleApi(HttpExchange exchange) throws IOException {
		serve(exchange);
	}

	private void handleCodeload(HttpExchange exchange) throws IOException {
		serve(exchange);
	}

	private void serve(HttpExchange exchange) throws IOException {
		requests.add(new CapturedRequest(
				exchange.getRequestURI().toString(),
				exchange.getRequestHeaders().getFirst("Authorization"),
				exchange.getRequestHeaders().getFirst("Accept")));
		StubReply reply = replies.poll();
		try {
			if (reply == null) {
				exchange.sendResponseHeaders(500, -1);
				return;
			}
			sleepQuietly(reply.delayMs());
			if (reply.location() != null) {
				exchange.getResponseHeaders().add("Location", reply.location());
			}
			if (reply.rateLimitRemaining() != null) {
				exchange.getResponseHeaders().add("X-RateLimit-Remaining", reply.rateLimitRemaining());
			}
			byte[] body = reply.body() != null ? reply.body() : new byte[0];
			byte[] tail = reply.tail() != null ? reply.tail() : new byte[0];
			int totalLength = body.length + tail.length;
			exchange.sendResponseHeaders(reply.status(), totalLength == 0 ? -1 : totalLength);
			if (totalLength == 0) {
				return;
			}
			OutputStream out = exchange.getResponseBody();
			if (body.length > 0) {
				out.write(body);
				out.flush();
			}
			sleepQuietly(reply.bodyDelayMs());
			if (tail.length > 0) {
				try {
					out.write(tail);
					out.flush();
				}
				catch (IOException ignored) {
					// Client closed connection on body timeout.
				}
			}
		}
		finally {
			exchange.close();
		}
	}

	private static void sleepQuietly(long delayMs) {
		if (delayMs <= 0) {
			return;
		}
		try {
			Thread.sleep(delayMs);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	private static byte[] buildSampleZip() throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			zip.putNextEntry(new ZipEntry("octo-demo-0123456/pom.xml"));
			zip.write("<project><artifactId>demo</artifactId></project>".getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();

			zip.putNextEntry(new ZipEntry("octo-demo-0123456/src/main/java/Sample.java"));
			zip.write("public class Sample {}".getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		return out.toByteArray();
	}

	private static StubReply jsonReply(int status, String json) {
		return new StubReply(status, json.getBytes(StandardCharsets.UTF_8), null, null, 0);
	}

	private static StubReply bytesReply(int status, byte[] bytes) {
		return new StubReply(status, bytes, null, null, 0);
	}

	private static StubReply redirectReply(String location) {
		return new StubReply(302, null, location, null, 0);
	}

	private record CapturedRequest(String path, String authHeader, String acceptHeader) {
	}

	private record StubReply(
			int status,
			byte[] body,
			byte[] tail,
			String location,
			String rateLimitRemaining,
			long delayMs,
			long bodyDelayMs) {
		StubReply(int status, byte[] body, String location, String rateLimitRemaining) {
			this(status, body, null, location, rateLimitRemaining, 0, 0);
		}

		StubReply(int status, byte[] body, String location, String rateLimitRemaining, long delayMs) {
			this(status, body, null, location, rateLimitRemaining, delayMs, 0);
		}
	}
}
