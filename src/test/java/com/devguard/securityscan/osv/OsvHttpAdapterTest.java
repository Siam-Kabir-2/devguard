package com.devguard.securityscan.osv;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devguard.securityscan.DependencyScanResult.Outcome;
import com.devguard.securityscan.DependencyScanner;
import com.devguard.securityscan.MavenCoordinate;
import com.devguard.securityscan.MavenPomDependencyReader;
import com.devguard.securityscan.VulnerabilityFinding;
import com.devguard.securityscan.VulnerabilityProvider.Problem;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class OsvHttpAdapterTest {

	private static final String LOOKUP_PATH = "/v1/querybatch";
	private static final String ID = "OSV-TEST-1";
	private static final String DETAIL_PATH = "/v1/vulns/" + ID;
	private static final MavenCoordinate FIRST = new MavenCoordinate("org.example", "first", "1.0");
	private static final MavenCoordinate SECOND = new MavenCoordinate("org.example", "second", "2.2");
	private static final MavenCoordinate THIRD = new MavenCoordinate("org.example", "third", "3.0");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final Queue<Request> observed = new ConcurrentLinkedQueue<>();
	private final Queue<Response> responses = new ConcurrentLinkedQueue<>();
	private ExecutorService executor;
	private HttpServer server;
	private URI origin;

	@BeforeEach
	void startStub() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		executor = Executors.newVirtualThreadPerTaskExecutor();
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
	void preservesBatchOrderPaginatesOnlyPendingQueriesAndFetchesSharedDetailOnce() {
		reply(200, """
				{"results":[{"vulns":[{"id":"OSV-TEST-1"}],"next_page_token":"left-page"},
				            {"vulns":[{"id":"OSV-TEST-1"}],"next_page_token":"right-page"},{}]}
				""");
		reply(200, detail("OSV-TEST-1", "first", "second"));
		reply(200, """
				{"results":[{"vulns":[{"id":"OSV-TEST-1"}],"next_page_token":"left-end"},{"vulns":[]}]}
				""");
		reply(200, """
				{"results":[{}]}
				""");
		var result = adapter().lookup(ordered(FIRST, SECOND, THIRD));
		assertThat(result.checked()).containsExactlyInAnyOrder(FIRST, SECOND, THIRD);
		assertThat(result.problems()).isEmpty();
		assertThat(result.findings()).extracting(VulnerabilityFinding::coordinate).containsExactly(FIRST, SECOND);
		assertThat(observed).extracting(Request::path).containsExactly(LOOKUP_PATH, DETAIL_PATH, LOOKUP_PATH, LOOKUP_PATH);
		var pages = observed.stream().filter(request -> LOOKUP_PATH.equals(request.path())).map(Request::body).toList();
		assertThat(pages.get(0)).isEqualTo(JSON.readTree("""
				{"queries":[{"package":{"name":"org.example:first","ecosystem":"Maven"},"version":"1.0"},
				            {"package":{"name":"org.example:second","ecosystem":"Maven"},"version":"2.2"},
				            {"package":{"name":"org.example:third","ecosystem":"Maven"},"version":"3.0"}]}
				"""));
		assertThat(pages.get(1).path("queries").valueStream().map(query -> query.path("page_token").asString()).toList())
			.containsExactly("left-page", "right-page");
		assertThat(pages.get(2).path("queries").valueStream().map(query -> query.path("page_token").asString()).toList())
			.containsExactly("left-end");
		assertThat(observed).extracting(Request::method).containsExactly("POST", "GET", "POST", "POST");
	}

	@Test
	void batchesAtTheConfiguredSizeAndKeepsSeparateVersions() {
		reply(200, "{\"results\":[{},{}]}");
		reply(200, "{\"results\":[{}]}");
		MavenCoordinate otherVersion = new MavenCoordinate(FIRST.groupId(), FIRST.artifactId(), "1.1");
		var result = adapter(2, 96, 64).lookup(ordered(FIRST, otherVersion, SECOND));
		assertThat(result.checked()).containsExactlyInAnyOrder(FIRST, otherVersion, SECOND);
		assertThat(result.findings()).isEmpty();
		assertThat(observed).extracting(request -> request.body().path("queries").size()).containsExactly(2, 1);
	}

	@Test
	void scansAPomThroughTheMockedProviderAndReturnsFindingsWithCommitProvenance(@TempDir Path workspace) throws Exception {
		Files.writeString(workspace.resolve("pom.xml"), """
				<project xmlns="http://maven.apache.org/POM/4.0.0"><dependencies>
				  <dependency><groupId>org.example</groupId><artifactId>first</artifactId><version>1.0</version></dependency>
				  <dependency><groupId>org.example</groupId><artifactId>second</artifactId><version>2.2</version></dependency>
				</dependencies></project>
				""");
		reply(200, "{\"results\":[{\"vulns\":[{\"id\":\"OSV-TEST-1\",\"modified\":\"2025-08-01T00:00:00Z\"}]},{}]}");
		reply(200, """
				{"id":"OSV-TEST-1","modified":"2025-08-01T00:00:00.000Z","affected":[
				 {"package":{"ecosystem":"Maven","name":"org.example:first"},
				  "ranges":[{"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"1.1"}]}]}]}
				""");
		String sha = "f".repeat(40);
		var result = new DependencyScanner(new MavenPomDependencyReader(), adapter()).scan(workspace, sha);
		assertThat(result.commitSha()).isEqualTo(sha);
		assertThat(result.outcome()).isEqualTo(Outcome.SUCCESS);
		assertThat(result.coverage().checkedCoordinates()).isEqualTo(2);
		assertThat(result.findings()).singleElement().satisfies(finding -> {
			assertThat(finding.coordinate()).isEqualTo(FIRST);
			assertThat(finding.fixedVersions()).containsExactly("1.1");
		});
	}

	@Test
	void repeatedTokenKeepsEarlierFindingsAndLeavesCoordinateIncomplete() {
		reply(200, "{\"results\":[{\"vulns\":[{\"id\":\"OSV-TEST-1\"}],\"next_page_token\":\"same\"},{}]}");
		reply(200, detail(ID, "first"));
		reply(200, "{\"results\":[{\"next_page_token\":\"same\"}]}");
		var result = adapter().lookup(ordered(FIRST, SECOND));
		assertThat(result.checked()).containsExactly(SECOND);
		assertThat(result.findings()).extracting(VulnerabilityFinding::advisoryId).containsExactly(ID);
		assertThat(result.problems()).containsExactly(Problem.OSV_INVALID_RESPONSE);
		assertThat(observed).hasSize(3);
	}

	@Test
	void withdrawsADeduplicatedAdvisoryFromEveryCoordinate() {
		reply(200, "{\"results\":[{\"vulns\":[{\"id\":\"OSV-TEST-1\"}]},{\"vulns\":[{\"id\":\"OSV-TEST-1\"}]}]}");
		reply(200, "{\"id\":\"OSV-TEST-1\",\"withdrawn\":\"2025-08-01T00:00:00Z\"}");
		var result = adapter().lookup(ordered(FIRST, SECOND));
		assertThat(result.checked()).containsExactlyInAnyOrder(FIRST, SECOND);
		assertThat(result.findings()).isEmpty();
		assertThat(result.withdrawnAdvisories()).isEqualTo(1);
		assertThat(result.problems()).isEmpty();
		assertThat(observed).hasSize(2);
	}

	@Test
	void failedAndMalformedDetailsKeepConfirmedFindingsWithoutMarkingLookupComplete() {
		reply(200, """
				{"results":[{"vulns":[{"id":"OSV-TEST-1"},{"id":"OSV-TEST-2"},{"id":"../../redirect"}]}]}
				""");
		reply(200, detail(ID, "first"));
		reply(404, "{}");
		var result = adapter().lookup(Set.of(FIRST));
		assertThat(result.findings()).extracting(VulnerabilityFinding::advisoryId).containsExactly(ID);
		assertThat(result.checked()).isEmpty();
		assertThat(result.problems()).containsExactlyInAnyOrder(Problem.OSV_HTTP_ERROR, Problem.OSV_INVALID_RESPONSE);
		assertThat(observed).extracting(Request::path).containsExactly(LOOKUP_PATH, DETAIL_PATH, "/v1/vulns/OSV-TEST-2");
	}

	@Test
	void mismatchedAdvisoryIdOrMalformedWithdrawalIsIncomplete() {
		reply(200, "{\"results\":[{\"vulns\":[{\"id\":\"OSV-TEST-1\"},{\"id\":\"OSV-TEST-2\"}]}]}");
		reply(200, detail("OTHER-ID", "first"));
		reply(200, "{\"id\":\"OSV-TEST-2\",\"withdrawn\":null}");
		var result = adapter().lookup(Set.of(FIRST));
		assertThat(result.problems()).containsExactly(Problem.OSV_INVALID_RESPONSE);
		assertThat(result.checked()).isEmpty();
		assertThat(result.withdrawnAdvisories()).isZero();
	}

	@ParameterizedTest
	@CsvSource({
		"2026-09-10T03:50:19.619589Z, 2026-09-10T03:50:19.619589743Z",
		"2026-09-10T03:50:19.619Z, 2026-09-10T03:50:19.619000743Z",
		"2026-09-10T03:50:19Z, 2026-09-10T03:50:19.000000743Z"
	})
	void acceptsCommonsIoAdvisoryWhenBatchTruncatesTheDetailRevisionToMicroseconds(
			String batchRevision, String detailRevision) {
		var coordinate = new MavenCoordinate("commons-io", "commons-io", "2.11.0");
		reply(200, """
				{"results":[{"vulns":[{"id":"GHSA-78wr-2p64-hpwj","modified":"%s"}]}]}
				""".formatted(batchRevision));
		reply(200, """
				{"id":"GHSA-78wr-2p64-hpwj","modified":"%s",
				 "aliases":["CVE-2024-47554"],
				 "severity":[{"type":"CVSS_V3","score":"CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:N/I:N/A:H"}],
				 "affected":[{"package":{"ecosystem":"Maven","name":"commons-io:commons-io"},
				              "ranges":[{"type":"ECOSYSTEM","events":[{"introduced":"2.0"},{"fixed":"2.14.0"}]}]}]}
				""".formatted(detailRevision));

		var result = adapter().lookup(Set.of(coordinate));

		assertThat(result.checked()).containsExactly(coordinate);
		assertThat(result.problems()).isEmpty();
		assertThat(result.findings()).singleElement().satisfies(finding -> {
			assertThat(finding.coordinate()).isEqualTo(coordinate);
			assertThat(finding.advisoryId()).isEqualTo("GHSA-78wr-2p64-hpwj");
			assertThat(finding.severity().level()).isEqualTo(VulnerabilityFinding.Level.HIGH);
			assertThat(finding.severity().score()).isEqualTo(7.5);
			assertThat(finding.fixedVersions()).containsExactly("2.14.0");
		});
	}

	@ParameterizedTest
	@CsvSource({
		"2025-08-01T00:00:00Z, 2025-08-02T00:00:00Z",
		"2026-09-10T03:50:19.619590Z, 2026-09-10T03:50:19.619589999Z",
		"2026-09-10T03:50:19.619589Z, 2026-09-10T03:50:19.619590Z",
		"2026-09-10T03:50:19.619589742Z, 2026-09-10T03:50:19.619589743Z",
		"2026-09-10T03:50:19.619589743Z, 2026-09-10T03:50:19.619589Z",
		"2026-09-10T03:50:19Z, 2026-09-10T03:50:19.619589743Z"
	})
	void inconsistentAdvisoryRevisionPreventsConflatingDifferentRecords(String batchRevision, String detailRevision) {
		reply(200, """
				{"results":[{"vulns":[{"id":"OSV-TEST-1","modified":"%s"}]}]}
				""".formatted(batchRevision));
		reply(200, """
				{"id":"OSV-TEST-1","modified":"%s",
				 "affected":[{"package":{"ecosystem":"Maven","name":"org.example:first"}}]}
				""".formatted(detailRevision));
		var result = adapter().lookup(Set.of(FIRST));
		assertThat(result.checked()).isEmpty();
		assertThat(result.findings()).isEmpty();
		assertThat(result.problems()).containsExactly(Problem.OSV_INVALID_RESPONSE);
	}

	@Test
	void rejectsAMissingDetailRevisionWhenTheBatchSuppliedOne() {
		reply(200, """
				{"results":[{"vulns":[{"id":"OSV-TEST-1","modified":"2026-09-10T03:50:19.619589Z"}]}]}
				""");
		reply(200, detail(ID, "first"));

		var result = adapter().lookup(Set.of(FIRST));

		assertThat(result.checked()).isEmpty();
		assertThat(result.findings()).isEmpty();
		assertThat(result.problems()).containsExactly(Problem.OSV_INVALID_RESPONSE);
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"{\"results\":[]}",
		"{\"results\":[null]}",
		"{\"results\":[{\"error\":\"upstream failure\"}]}",
		"{\"results\":[{\"vulns\":{}}]}",
		"{\"results\":[{\"next_page_token\":\"bad token\"}]}",
		"{\"results\":[{\"next_page_token\":7}]}",
		"{\"results\":[] ,\"results\":[{}]}",
		"{\"results\":[{}]} {\"extra\":\"payload\"}"
	})
	void rejectsMalformedBatchResponsesWithoutRetry(String response) {
		reply(200, response);
		var result = adapter().lookup(Set.of(FIRST));
		assertThat(result.checked()).isEmpty();
		assertThat(result.findings()).isEmpty();
		assertThat(result.problems()).containsExactly(Problem.OSV_INVALID_RESPONSE);
		assertThat(observed).hasSize(1);
	}

	@Test
	void retriesRateLimitAndTransientStatusButStopsAfterThreeAttempts() {
		reply(429, "{}", Map.of("Retry-After", "0"));
		reply(503, "{}", Map.of("Retry-After", "0"));
		reply(200, "{\"results\":[{}]}");
		assertThat(adapter().lookup(Set.of(FIRST)).checked()).containsExactly(FIRST);
		reply(429, "{}", Map.of("Retry-After", "0"));
		reply(429, "{}", Map.of("Retry-After", "0"));
		reply(429, "{}", Map.of("Retry-After", "0"));
		var failed = adapter().lookup(Set.of(FIRST));
		assertThat(failed.problems()).containsExactly(Problem.OSV_RATE_LIMITED);
		assertThat(observed).hasSize(6);
	}

	@Test
	void refusesRetryAfterBeyondDeadline() {
		reply(429, "{}", Map.of("Retry-After", "3600"));
		var result = adapter().lookup(Set.of(FIRST));
		assertThat(result.problems()).containsExactly(Problem.OSV_RATE_LIMITED);
		assertThat(observed).hasSize(1);
	}

	@Test
	void rejectsRedirectsAndArbitraryDestinations() {
		reply(302, "{}", Map.of("Location", origin + "/untrusted-destination"));
		assertThat(adapter().lookup(Set.of(FIRST)).problems()).containsExactly(Problem.OSV_HTTP_ERROR);
		assertThat(observed).extracting(Request::path).containsExactly(LOOKUP_PATH);
		assertThatThrownBy(() -> new OsvHttpAdapter(URI.create("https://example.test"),
				Duration.ofSeconds(1), Duration.ofSeconds(2), 2, 10, 10)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void enforcesResponseSizeWhileReading() {
		reply(200, " ".repeat(512 * 1024 + 1));
		var result = adapter().lookup(Set.of(FIRST));
		assertThat(result.checked()).isEmpty();
		assertThat(result.problems()).containsExactly(Problem.OSV_LIMIT);
		assertThat(observed).hasSize(1);
	}

	@Test
	void enforcesTheAggregateResponseBudgetAcrossSeveralBatches() {
		String small = "{\"results\":[{}]}";
		String full = small + " ".repeat(512 * 1024 - small.length());
		Set<MavenCoordinate> coordinates = new LinkedHashSet<>();
		for (int index = 0; index < 17; index++) {
			coordinates.add(new MavenCoordinate("org.example", "artifact-" + index, "1.0"));
			reply(200, full);
		}
		var result = adapter(1, 96, 64).lookup(coordinates);
		assertThat(result.checked()).hasSize(16);
		assertThat(result.problems()).containsExactly(Problem.OSV_LIMIT);
		assertThat(observed).hasSize(16);
	}

	@Test
	void capsPaginationEvenWhenEveryTokenIsNew() {
		for (int index = 0; index < 9; index++) {
			reply(200, "{\"results\":[{\"next_page_token\":\"page-" + index + "\"}]}");
		}
		var result = adapter().lookup(Set.of(FIRST));
		assertThat(result.checked()).isEmpty();
		assertThat(result.problems()).containsExactly(Problem.OSV_LIMIT);
		assertThat(observed).hasSize(8);
	}

	@Test
	void capsAdvisoryFetchesAndTheNumberOfRequests() {
		reply(200, "{\"results\":[{\"vulns\":[{\"id\":\"OSV-TEST-1\"},{\"id\":\"OSV-TEST-2\"}],\"next_page_token\":\"page\"}]}");
		reply(200, detail(ID, "first"));
		var result = adapter(1, 2, 1).lookup(Set.of(FIRST));
		assertThat(result.checked()).isEmpty();
		assertThat(result.findings()).extracting(VulnerabilityFinding::advisoryId).containsExactly(ID);
		assertThat(result.problems()).containsExactly(Problem.OSV_LIMIT);
		assertThat(observed).extracting(Request::path).containsExactly(LOOKUP_PATH, DETAIL_PATH);
	}

	@Test
	void boundsAStalledBodyEvenAfterResponseHeadersArrive() {
		CountDownLatch release = new CountDownLatch(1);
		responses.add(new Response(200, "{\"results\":[{}]}", Map.of(), release));
		try {
			var adapter = new OsvHttpAdapter(origin, Duration.ofSeconds(3), Duration.ofMillis(750), 2, 10, 10);
			var result = adapter.lookup(Set.of(FIRST));
			assertThat(result.problems()).containsExactly(Problem.OSV_TIMEOUT);
			assertThat(result.checked()).isEmpty();
			assertThat(observed).hasSize(1);
		}
		finally {
			release.countDown();
		}
	}

	private OsvHttpAdapter adapter() {
		return adapter(40, 96, 64);
	}

	private OsvHttpAdapter adapter(int batch, int requests, int advisories) {
		return new OsvHttpAdapter(origin, Duration.ofSeconds(2), Duration.ofSeconds(8), batch, requests, advisories);
	}

	private void reply(int status, String response) {
		reply(status, response, Map.of());
	}

	private void reply(int status, String response, Map<String, String> headers) {
		responses.add(new Response(status, response, headers, null));
	}

	private void serve(HttpExchange exchange) throws IOException {
		try (exchange) {
			byte[] requestBody = exchange.getRequestBody().readAllBytes();
			observed.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
					requestBody.length == 0 ? null : JSON.readTree(requestBody)));
			Response response = responses.poll();
			if (response == null) {
				exchange.sendResponseHeaders(418, -1);
				return;
			}
			response.headers().forEach(exchange.getResponseHeaders()::set);
			byte[] encoded = response.body().getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(response.status(), encoded.length);
			if (response.release() != null) {
				exchange.getResponseBody().write(encoded[0]);
				exchange.getResponseBody().flush();
				response.release().await(5, TimeUnit.SECONDS);
				exchange.getResponseBody().write(encoded, 1, encoded.length - 1);
			}
			else {
				exchange.getResponseBody().write(encoded);
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	private static Set<MavenCoordinate> ordered(MavenCoordinate... coordinates) {
		return new LinkedHashSet<>(List.of(coordinates));
	}

	private static String detail(String id, String... artifacts) {
		return JSON.writeValueAsString(Map.of("id", id, "affected", List.of(artifacts).stream()
			.map(artifact -> Map.of("package", Map.of("ecosystem", "Maven", "name", "org.example:" + artifact))).toList()));
	}

	private record Request(String method, String path, JsonNode body) {
	}

	private record Response(int status, String body, Map<String, String> headers, CountDownLatch release) {
	}
}
