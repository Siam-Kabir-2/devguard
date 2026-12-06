package com.devguard.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import com.devguard.project.GitHubRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GitHubActionsAdapterTest {

	private static final String SHA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
	private static final String OTHER_SHA = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
	private static final GitHubRepository REPO = new GitHubRepository("octo", "demo");
	private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-06T00:00:00Z"), ZoneOffset.UTC);

	private final Queue<StubReply> replies = new ConcurrentLinkedQueue<>();
	private ExecutorService executor;
	private HttpServer server;
	private URI origin;

	@BeforeEach
	void startStub() throws IOException {
		executor = Executors.newVirtualThreadPerTaskExecutor();
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.setExecutor(executor);
		server.createContext("/", this::serve);
		server.start();
		origin = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
	}

	@AfterEach
	void stopStub() {
		server.stop(0);
		executor.close();
	}

	@Test
	void returnsSuccessForCompletedRunsMatchingPinnedShaAndSanitizesLinks() {
		replies.add(reply(200, """
				{
				  "total_count": 2,
				  "workflow_runs": [
				    {
				      "id": 101,
				      "name": "CI",
				      "head_sha": "%s",
				      "status": "completed",
				      "conclusion": "success",
				      "html_url": "https://github.com/octo/demo/actions/runs/101",
				      "run_started_at": "2026-12-06T00:01:00Z",
				      "updated_at": "2026-12-06T00:02:00Z"
				    },
				    {
				      "id": 102,
				      "name": "Other Commit Run",
				      "head_sha": "%s",
				      "status": "completed",
				      "conclusion": "failure",
				      "html_url": "http://evil.example.com/phish"
				    }
				  ]
				}
				""".formatted(SHA, OTHER_SHA)));

		PipelineEvidence evidence = adapter(Duration.ofSeconds(2)).fetchWorkflowEvidence(REPO, SHA);

		assertThat(evidence.outcome()).isEqualTo(PipelineOutcome.SUCCESS);
		assertThat(evidence.failureCode()).isNull();
		assertThat(evidence.runs()).hasSize(1);
		WorkflowRunEvidence run = evidence.runs().get(0);
		assertThat(run.providerRunId()).isEqualTo(101L);
		assertThat(run.workflowName()).isEqualTo("CI");
		assertThat(run.conclusion()).isEqualTo("success");
		assertThat(run.runUrl()).isEqualTo("https://github.com/octo/demo/actions/runs/101");
	}

	@Test
	void returnsUnknownWhenNoRunsOrOnlyMismatchedShaExist() {
		replies.add(reply(200, "{\"total_count\":0,\"workflow_runs\":[]}"));
		PipelineEvidence empty = adapter(Duration.ofSeconds(2)).fetchWorkflowEvidence(REPO, SHA);
		assertThat(empty.outcome()).isEqualTo(PipelineOutcome.UNKNOWN);
		assertThat(empty.failureCode()).isEqualTo("NO_WORKFLOW_RUNS");

		replies.add(reply(200, """
				{
				  "total_count": 1,
				  "workflow_runs": [
				    { "id": 55, "name": "CI", "head_sha": "%s", "status": "completed", "conclusion": "success" }
				  ]
				}
				""".formatted(OTHER_SHA)));
		PipelineEvidence mismatch = adapter(Duration.ofSeconds(2)).fetchWorkflowEvidence(REPO, SHA);
		assertThat(mismatch.outcome()).isEqualTo(PipelineOutcome.UNKNOWN);
		assertThat(mismatch.failureCode()).isEqualTo("NO_WORKFLOW_RUNS");
		assertThat(mismatch.runs()).isEmpty();
	}

	@Test
	void distinguishesInProgressFromPartialFailureAndHandlesUpstreamErrorsWithoutThrowing() {
		replies.add(reply(200, """
				{
				  "total_count": 1,
				  "workflow_runs": [
				    { "id": 11, "name": "CI", "head_sha": "%s", "status": "in_progress", "conclusion": null }
				  ]
				}
				""".formatted(SHA)));
		PipelineEvidence pending = adapter(Duration.ofSeconds(2)).fetchWorkflowEvidence(REPO, SHA);
		assertThat(pending.outcome()).isEqualTo(PipelineOutcome.UNKNOWN);
		assertThat(pending.failureCode()).isEqualTo("WORKFLOW_IN_PROGRESS");

		replies.add(reply(200, """
				{
				  "total_count": 2,
				  "workflow_runs": [
				    { "id": 12, "name": "Build", "head_sha": "%s", "status": "completed", "conclusion": "failure" },
				    { "id": 13, "name": "Verify", "head_sha": "%s", "status": "queued", "conclusion": null }
				  ]
				}
				""".formatted(SHA, SHA)));
		PipelineEvidence partial = adapter(Duration.ofSeconds(2)).fetchWorkflowEvidence(REPO, SHA);
		assertThat(partial.outcome()).isEqualTo(PipelineOutcome.PARTIAL);

		replies.add(new StubReply(429, "{}".getBytes(StandardCharsets.UTF_8), 0));
		PipelineEvidence rateLimited = adapter(Duration.ofSeconds(2)).fetchWorkflowEvidence(REPO, SHA);
		assertThat(rateLimited.outcome()).isEqualTo(PipelineOutcome.FAILED);
		assertThat(rateLimited.failureCode()).isEqualTo("RATE_LIMITED");

		replies.add(new StubReply(200, "{}".getBytes(StandardCharsets.UTF_8), 400));
		PipelineEvidence timedOut = adapter(Duration.ofMillis(100)).fetchWorkflowEvidence(REPO, SHA);
		assertThat(timedOut.outcome()).isEqualTo(PipelineOutcome.FAILED);
		assertThat(timedOut.failureCode()).isEqualTo("UPSTREAM_TIMEOUT");
	}

	@Test
	void mapsStalledWorkflowResponseBodyAfterHeadersToUpstreamTimeout() {
		replies.add(new StubReply(
				200,
				"{\"total_count\":1,".getBytes(StandardCharsets.UTF_8),
				"\"workflow_runs\":[]}".getBytes(StandardCharsets.UTF_8),
				0,
				700));

		PipelineEvidence stalled = adapter(Duration.ofMillis(150)).fetchWorkflowEvidence(REPO, SHA);
		assertThat(stalled.outcome()).isEqualTo(PipelineOutcome.FAILED);
		assertThat(stalled.failureCode()).isEqualTo("UPSTREAM_TIMEOUT");
	}

	private GitHubActionsAdapter adapter(Duration timeout) {
		GitHubProperties properties = new GitHubProperties(null, timeout, timeout, timeout,
				1024 * 1024, 1024 * 1024, 100, 10, 20);
		return new GitHubActionsAdapter(new GitHubHttpTransport(origin, properties), 20, FIXED_CLOCK);
	}

	private void serve(HttpExchange exchange) throws IOException {
		StubReply reply = replies.poll();
		try {
			if (reply == null) {
				exchange.sendResponseHeaders(500, -1);
				return;
			}
			sleepQuietly(reply.delayMs());
			byte[] body = reply.body();
			byte[] tail = reply.tail() != null ? reply.tail() : new byte[0];
			exchange.sendResponseHeaders(reply.status(), body.length + tail.length);
			OutputStream out = exchange.getResponseBody();
			out.write(body);
			out.flush();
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

	private static StubReply reply(int status, String json) {
		return new StubReply(status, json.getBytes(StandardCharsets.UTF_8), 0);
	}

	private record StubReply(int status, byte[] body, byte[] tail, long delayMs, long bodyDelayMs) {
		StubReply(int status, byte[] body, long delayMs) {
			this(status, body, null, delayMs, 0);
		}
	}
}
