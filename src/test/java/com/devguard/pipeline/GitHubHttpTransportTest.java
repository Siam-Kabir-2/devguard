package com.devguard.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devguard.pipeline.PipelineException.FailureCode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitHubHttpTransportTest {

	@TempDir
	Path tempDir;

	private final Queue<StubReply> replies = new ConcurrentLinkedQueue<>();
	private ExecutorService executor;
	private HttpServer apiServer;
	private HttpServer redirectServer;
	private URI apiOrigin;
	private URI redirectOrigin;

	@BeforeEach
	void startServers() throws IOException {
		executor = Executors.newVirtualThreadPerTaskExecutor();
		apiServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		apiServer.setExecutor(executor);
		apiServer.createContext("/", this::serve);
		apiServer.start();
		apiOrigin = URI.create("http://127.0.0.1:" + apiServer.getAddress().getPort());

		redirectServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		redirectServer.setExecutor(executor);
		redirectServer.createContext("/", this::serve);
		redirectServer.start();
		redirectOrigin = URI.create("http://127.0.0.1:" + redirectServer.getAddress().getPort());
	}

	@AfterEach
	void stopServers() {
		apiServer.stop(0);
		redirectServer.stop(0);
		executor.close();
	}

	@Test
	void timesOutWhenJsonBodyStallsAfterHeadersArrive() {
		byte[] partial = "{\"sha\":".getBytes(StandardCharsets.UTF_8);
		byte[] tail = "\"0123456789abcdef\"}".getBytes(StandardCharsets.UTF_8);
		replies.add(new StubReply(200, partial, tail, null, 0, 700));

		GitHubHttpTransport transport = transport(Duration.ofMillis(150), Duration.ofSeconds(2), 1024 * 1024);

		long startedNanos = System.nanoTime();
		assertThatThrownBy(() -> transport.getJson("/repos/octo/demo", FailureCode.REPO_NOT_FOUND))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.UPSTREAM_TIMEOUT);
		assertThat(Duration.ofNanos(System.nanoTime() - startedNanos)).isLessThan(Duration.ofMillis(600));
	}

	@Test
	void timesOutWhenArchiveStreamStallsMidBodyAndDeletesDestinationFile() throws IOException {
		byte[] partial = new byte[] { 'P', 'K', 3, 4, 1, 2 };
		byte[] tail = new byte[] { 3, 4, 5, 6 };
		replies.add(new StubReply(200, partial, tail, null, 0, 700));

		Path destination = Files.createTempFile(tempDir, "devguard-archive-", ".zip");
		GitHubHttpTransport transport = transport(Duration.ofSeconds(2), Duration.ofMillis(150), 1024 * 1024);

		long startedNanos = System.nanoTime();
		assertThatThrownBy(() -> transport.downloadArchive("/repos/octo/demo/zipball/main", destination))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.UPSTREAM_TIMEOUT);
		assertThat(Duration.ofNanos(System.nanoTime() - startedNanos)).isLessThan(Duration.ofMillis(600));
		assertThat(Files.exists(destination)).isFalse();
	}

	@Test
	void deletesDestinationWhenDeadlineExpiresBeforeArchiveHeaders() throws IOException {
		CountDownLatch received = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		stallArchiveHeaders(received, release);
		Path destination = Files.createTempFile(tempDir, "devguard-archive-", ".zip");
		GitHubHttpTransport transport = transport(Duration.ofSeconds(2), Duration.ofSeconds(1), 1024 * 1024);

		try {
			assertThatThrownBy(() -> transport.downloadArchive("/stalled-archive", destination))
					.isInstanceOf(PipelineException.class)
					.extracting("failureCode")
					.isEqualTo(FailureCode.UPSTREAM_TIMEOUT);
			assertThat(received.getCount()).isZero();
			assertThat(destination).doesNotExist();
		}
		finally {
			release.countDown();
		}
	}

	@Test
	void deletesDestinationAndPreservesInterruptWhileWaitingForArchiveHeaders() throws Exception {
		CountDownLatch received = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		stallArchiveHeaders(received, release);
		Path destination = Files.createTempFile(tempDir, "devguard-archive-", ".zip");
		GitHubHttpTransport transport = transport(Duration.ofSeconds(2), Duration.ofSeconds(10), 1024 * 1024);
		FutureTask<Boolean> download = new FutureTask<>(() -> {
			assertThatThrownBy(() -> transport.downloadArchive("/stalled-archive", destination))
					.isInstanceOf(PipelineException.class)
					.extracting("failureCode")
					.isEqualTo(FailureCode.INTERRUPTED);
			return Thread.currentThread().isInterrupted();
		});
		Thread caller = Thread.startVirtualThread(download);
		try {
			assertThat(received.await(5, TimeUnit.SECONDS)).isTrue();
			caller.interrupt();
			assertThat(download.get(5, TimeUnit.SECONDS)).isTrue();
			assertThat(destination).doesNotExist();
		}
		finally {
			release.countDown();
		}
	}

	@Test
	void keepsTheCompletedArchiveForExtraction() throws IOException {
		byte[] archive = new byte[] { 'P', 'K', 3, 4, 1, 2 };
		replies.add(new StubReply(302, new byte[0], new byte[0], redirectOrigin + "/archive.zip", 0, 0));
		replies.add(new StubReply(200, archive, new byte[0], null, 0, 0));
		Path destination = Files.createTempFile(tempDir, "devguard-archive-", ".zip");
		GitHubHttpTransport transport = transport(Duration.ofSeconds(2), Duration.ofSeconds(2), 1024 * 1024);

		transport.downloadArchive("/repos/octo/demo/zipball/main", destination);

		assertThat(Files.readAllBytes(destination)).containsExactly(archive);
	}

	@Test
	void timesOutAcrossRedirectAndSlowArchiveBodyWhenCombinedBudgetExpires() throws IOException {
		replies.add(new StubReply(302, new byte[0], new byte[0], redirectOrigin + "/archive.zip", 90, 0));
		replies.add(new StubReply(200, new byte[] { 'P', 'K', 3, 4 }, new byte[] { 5, 6 }, null, 0, 260));

		Path destination = Files.createTempFile(tempDir, "devguard-archive-", ".zip");
		GitHubHttpTransport transport = transport(Duration.ofSeconds(2), Duration.ofMillis(180), 1024 * 1024);

		assertThatThrownBy(() -> transport.downloadArchive("/repos/octo/demo/zipball/main", destination))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.UPSTREAM_TIMEOUT);
		assertThat(Files.exists(destination)).isFalse();
	}

	@Test
	void preservesJsonAndArchiveByteLimitsWhileEnforcingBodyDeadline() throws IOException {
		byte[] oversizedJson = ("{\"data\":\"" + "a".repeat(1024 * 1024 + 32) + "\"}")
				.getBytes(StandardCharsets.UTF_8);
		replies.add(new StubReply(200, oversizedJson, new byte[0], null, 0, 0));

		GitHubHttpTransport transport = transport(Duration.ofSeconds(2), Duration.ofSeconds(2), 32);
		assertThatThrownBy(() -> transport.getJson("/repos/octo/demo", FailureCode.REPO_NOT_FOUND))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.INVALID_RESPONSE);

		replies.add(new StubReply(200, new byte[64], new byte[0], null, 0, 0));
		Path destination = Files.createTempFile(tempDir, "devguard-archive-", ".zip");
		assertThatThrownBy(() -> transport.downloadArchive("/repos/octo/demo/zipball/main", destination))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.ARCHIVE_LIMIT_EXCEEDED);
		assertThat(Files.exists(destination)).isFalse();
	}

	private GitHubHttpTransport transport(Duration requestTimeout, Duration archiveTimeout, long maxArchiveBytes) {
		GitHubProperties properties = new GitHubProperties(
				null,
				Duration.ofSeconds(2),
				requestTimeout,
				archiveTimeout,
				maxArchiveBytes,
				1024 * 1024,
				100,
				10,
				20);
		return new GitHubHttpTransport(apiOrigin, properties);
	}

	private void stallArchiveHeaders(CountDownLatch received, CountDownLatch release) {
		apiServer.createContext("/stalled-archive", exchange -> {
			received.countDown();
			try {
				release.await();
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			finally {
				exchange.close();
			}
		});
	}

	private void serve(HttpExchange exchange) throws IOException {
		StubReply reply = replies.poll();
		try {
			if (reply == null) {
				exchange.sendResponseHeaders(500, -1);
				return;
			}
			sleepQuietly(reply.headerDelayMs());
			if (reply.location() != null) {
				exchange.getResponseHeaders().add("Location", reply.location());
			}
			byte[] first = reply.firstChunk();
			byte[] tail = reply.tailChunk();
			long totalLength = first.length + tail.length;
			exchange.sendResponseHeaders(reply.status(), totalLength == 0 ? -1 : totalLength);
			if (totalLength == 0) {
				return;
			}
			OutputStream out = exchange.getResponseBody();
			if (first.length > 0) {
				out.write(first);
				out.flush();
			}
			sleepQuietly(reply.bodyDelayMs());
			if (tail.length > 0) {
				try {
					out.write(tail);
					out.flush();
				}
				catch (IOException ignored) {
					// Client timed out and closed the connection before the stalled tail arrived.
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

	private record StubReply(
			int status,
			byte[] firstChunk,
			byte[] tailChunk,
			String location,
			long headerDelayMs,
			long bodyDelayMs) {
	}
}
