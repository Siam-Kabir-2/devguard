package com.devguard.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devguard.DevguardApplication;
import com.devguard.pipeline.PipelineEvidence;
import com.devguard.pipeline.PipelineException;
import com.devguard.pipeline.PipelineException.FailureCode;
import com.devguard.pipeline.PipelineOutcome;
import com.devguard.pipeline.PipelineStatusProvider;
import com.devguard.pipeline.RepositoryMetadata;
import com.devguard.pipeline.RepositorySnapshot;
import com.devguard.pipeline.RepositorySnapshotProvider;
import com.devguard.pipeline.WorkflowRunEvidence;
import com.devguard.project.GitHubRepository;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectService;
import com.devguard.qualityscan.QualityProperties;
import com.devguard.securityscan.DependencyScanner;
import com.devguard.securityscan.MavenCoordinate;
import com.devguard.securityscan.MavenPomDependencyReader;
import com.devguard.securityscan.VulnerabilityFinding;
import com.devguard.securityscan.VulnerabilityProvider;
import com.devguard.user.AccountRegistration;
import com.devguard.user.Role;
import com.devguard.user.RoleCode;
import com.devguard.user.RoleRepository;
import com.devguard.user.UserAccount;
import com.devguard.user.UserAccountRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AnalysisWorkflowIT {

	private static final String SHA_1 = "1111111111111111111111111111111111111111";
	private static final String SHA_2 = "2222222222222222222222222222222222222222";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private ConfigurableApplicationContext app;
	private MockMvc mvc;
	private StubContext stubs;
	private long adminId;
	private long sellerId;
	private long otherSellerId;
	private long buyerId;
	private long projectId;

	@BeforeAll
	void startApplication() {
		String url = System.getenv("DEVGUARD_TEST_DB_URL");
		String user = System.getenv("DEVGUARD_TEST_DB_USER");
		String password = System.getenv().getOrDefault("DEVGUARD_TEST_DB_PASSWORD", "");
		if (url == null || !url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/devguard_test")
				|| user == null || user.isBlank()) {
			throw new IllegalStateException("Set DEVGUARD_TEST_DB_URL and DEVGUARD_TEST_DB_USER.");
		}
		String schema = "devguard_analysis_it_" + UUID.randomUUID().toString().replace("-", "");
		DriverManagerDataSource ds = new DriverManagerDataSource(url, user, password);
		new JdbcTemplate(ds).execute("CREATE SCHEMA " + schema);
		app = new SpringApplicationBuilder(DevguardApplication.class, StubProvidersConfig.class).run(
				"--spring.profiles.active=default", "--server.address=127.0.0.1", "--server.port=0",
				"--spring.datasource.url=" + url,
				"--spring.datasource.username=" + user,
				"--spring.datasource.password=" + password,
				"--spring.datasource.hikari.schema=" + schema,
				"--spring.flyway.default-schema=" + schema,
				"--spring.jpa.properties.hibernate.default_schema=" + schema);
		mvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) app).apply(springSecurity()).build();
		stubs = app.getBean(StubContext.class);

		AccountRegistration registration = app.getBean(AccountRegistration.class);
		adminId = registration.register("analysis-admin@example.test", "secret-pass-1");
		grantRole(adminId, RoleCode.ADMIN);
		sellerId = registration.register("analysis-seller@example.test", "secret-pass-1");
		otherSellerId = registration.register("analysis-other@example.test", "secret-pass-1");
		buyerId = registration.register("analysis-buyer@example.test", "secret-pass-1");
		grantRole(buyerId, RoleCode.BUYER);

		ProjectService projects = app.getBean(ProjectService.class);
		projectId = projects.create(new ProjectActor(sellerId, Set.of("SELLER")),
				"https://github.com/octo/scan-demo", "Scan Demo", null).getId();
		projects.grantReviewer(new ProjectActor(sellerId, Set.of("SELLER")), projectId, buyerId);
	}

	@AfterAll
	void closeApplication() {
		if (app != null) {
			app.close();
		}
	}

	@Test
	void executesCompleteReadyWorkflowRendersRealUiAndPreservesPolicySnapshot() throws Exception {
		stubs.configureClean(SHA_1);

		MvcResult queued = mvc.perform(post("/api/v1/projects/" + projectId + "/analyses")
				.with(csrf())
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isAccepted())
				.andExpect(header().exists("Location"))
				.andExpect(jsonPath("$.status").value("QUEUED"))
				.andReturn();
		long analysisId = JSON.readTree(queued.getResponse().getContentAsString()).path("id").asLong();

		awaitTerminalState(analysisId, "COMPLETED");

		mvc.perform(get("/api/v1/analyses/" + analysisId + "/report")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.decision").value("READY"))
				.andExpect(jsonPath("$.commitSha").value(SHA_1))
				.andExpect(jsonPath("$.policyLabel").value("Default Release Policy v1"))
				.andExpect(jsonPath("$.ruleResults.length()").value(4));

		// Real MVC report, history, and dashboard pages render live DB data (not fixture banner)
		mvc.perform(get("/analyses/" + analysisId + "/report")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("data-decision=\"READY\"")))
				.andExpect(content().string(containsString(SHA_1)))
				.andExpect(content().string(not(containsString("Sample data"))));

		mvc.perform(get("/projects/" + projectId + "/analyses")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Scan Demo")));

		mvc.perform(get("/dashboard")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Scan Demo")));

		// Observer audit record persisted after commit
		await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
				assertThat(app.getBean(AuditEventRepository.class).findAll())
						.anyMatch(e -> Long.valueOf(analysisId).equals(e.getAnalysisRunId())
								&& "ANALYSIS_COMPLETED".equals(e.getEventType())));

		// Create new policy & assign to project; historical report remains tied to v1
		MvcResult newPol = mvc.perform(post("/api/v1/policies")
				.with(csrf())
				.with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Zero Issues\",\"maxCriticalVulnerabilities\":0,\"maxHighVulnerabilities\":0,\"maxMajorQualityIssues\":0,\"maxTotalQualityIssues\":0}"))
				.andExpect(status().isCreated())
				.andReturn();
		long zeroPolId = JSON.readTree(newPol.getResponse().getContentAsString()).path("id").asLong();
		mvc.perform(patch("/api/v1/policies/" + zeroPolId)
				.with(csrf())
				.with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"maxTotalQualityIssues\":0}"))
				.andExpect(status().isOk());

		mvc.perform(get("/api/v1/analyses/" + analysisId + "/report")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.policyLabel").value("Default Release Policy v1"))
				.andExpect(jsonPath("$.decision").value("READY"));
	}

	@Test
	void assignedPolicyTracksActiveVersionAndRetainsHistoricalRunDecision() throws Exception {
		long project = app.getBean(ProjectService.class).create(new ProjectActor(sellerId, Set.of("SELLER")),
				"https://github.com/octo/version-demo", "Version Demo", null).getId();
		String assignment = "/api/v1/projects/" + project + "/policy";
		String analyses = "/api/v1/projects/" + project + "/analyses";
		MvcResult created = mvc.perform(post("/api/v1/policies").with(csrf()).with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"name":"Project thresholds","maxCriticalVulnerabilities":1,"maxHighVulnerabilities":2,
						 "maxMajorQualityIssues":5,"maxTotalQualityIssues":10,"requireSuccessfulCi":false}
						"""))
				.andExpect(status().isCreated()).andReturn();
		long v1 = JSON.readTree(created.getResponse().getContentAsString()).path("id").asLong();
		mvc.perform(put(assignment).with(csrf()).with(principal(sellerId, "SELLER"))
				.contentType(MediaType.APPLICATION_JSON).content("{\"policyId\":" + v1 + "}"))
				.andExpect(status().isOk());

		stubs.configureViolationsWithGate(SHA_2, new CountDownLatch(0), new CountDownLatch(0));
		MvcResult first = mvc.perform(post(analyses).with(csrf()).with(principal(sellerId, "SELLER")))
				.andExpect(status().isAccepted()).andExpect(jsonPath("$.policyLabel").value("Project thresholds v1"))
				.andReturn();
		long firstRun = JSON.readTree(first.getResponse().getContentAsString()).path("id").asLong();
		awaitTerminalState(firstRun, "COMPLETED");

		MvcResult updated = mvc.perform(patch("/api/v1/policies/" + v1)
				.with(csrf()).with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON).content("{\"maxCriticalVulnerabilities\":0}"))
				.andExpect(status().isOk()).andReturn();
		long v2 = JSON.readTree(updated.getResponse().getContentAsString()).path("id").asLong();
		mvc.perform(get(assignment).with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.explicitAssignment").value(true))
				.andExpect(jsonPath("$.policy.id").value(v2));
		mvc.perform(get(assignment).with(principal(otherSellerId, "SELLER"))).andExpect(status().isNotFound());

		MvcResult second = mvc.perform(post(analyses).with(csrf()).with(principal(sellerId, "SELLER")))
				.andExpect(status().isAccepted()).andExpect(jsonPath("$.policyLabel").value("Project thresholds v2"))
				.andReturn();
		long secondRun = JSON.readTree(second.getResponse().getContentAsString()).path("id").asLong();
		awaitTerminalState(secondRun, "COMPLETED");

		var runs = app.getBean(AnalysisRunRepository.class);
		assertThat(runs.findById(firstRun).orElseThrow()).satisfies(run -> {
			assertThat(run.getPolicyId()).isEqualTo(v1);
			assertThat(run.getMaxCriticalVulnerabilities()).isOne();
		});
		assertThat(runs.findById(secondRun).orElseThrow()).satisfies(run -> {
			assertThat(run.getPolicyId()).isEqualTo(v2);
			assertThat(run.getMaxCriticalVulnerabilities()).isZero();
		});
		mvc.perform(get("/api/v1/analyses/" + firstRun + "/report").with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("READY"));
		mvc.perform(get("/api/v1/analyses/" + secondRun + "/report").with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("NOT_READY"));
		mvc.perform(get("/analyses/" + secondRun + "/report").with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk()).andExpect(content().string(containsString("Project thresholds v2")))
				.andExpect(content().string(containsString("data-decision=\"NOT_READY\"")));

		mvc.perform(delete("/api/v1/policies/" + v2).with(csrf()).with(principal(adminId, "ADMIN")))
				.andExpect(status().isNoContent());
		mvc.perform(get(assignment).with(principal(sellerId, "SELLER"))).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ASSIGNED_POLICY_INACTIVE"));
		mvc.perform(post(analyses).with(csrf()).with(principal(sellerId, "SELLER")))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ASSIGNED_POLICY_INACTIVE"));
	}

	@Test
	void rejectsDuplicateActiveScanProducesNotReadyFindingsAndEnforcesRbacIdor() throws Exception {
		CountDownLatch entered = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		stubs.configureViolationsWithGate(SHA_2, entered, release);

		MvcResult first = mvc.perform(post("/api/v1/projects/" + projectId + "/analyses")
				.with(csrf())
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isAccepted())
				.andReturn();
		long analysisId = JSON.readTree(first.getResponse().getContentAsString()).path("id").asLong();

		assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
		try {
			mvc.perform(post("/api/v1/projects/" + projectId + "/analyses")
					.with(csrf())
					.with(principal(sellerId, "SELLER")))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("ANALYSIS_ALREADY_ACTIVE"));
		}
		finally {
			release.countDown();
		}

		awaitTerminalState(analysisId, "COMPLETED");

		mvc.perform(get("/api/v1/analyses/" + analysisId + "/report")
				.with(principal(buyerId, "BUYER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.decision").value("NOT_READY"));

		mvc.perform(get("/api/v1/analyses/" + analysisId + "/vulnerabilities")
				.with(principal(buyerId, "BUYER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.items[0].advisoryId").value("GHSA-crit-1111-2222"));

		mvc.perform(get("/api/v1/analyses/" + analysisId + "/quality")
				.with(principal(buyerId, "BUYER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].ruleId").value("EmptyCatchBlock"));

		// BUYER cannot trigger scans -> 403
		mvc.perform(post("/api/v1/projects/" + projectId + "/analyses")
				.with(csrf())
				.with(principal(buyerId, "BUYER")))
				.andExpect(status().isForbidden());

		// Unrelated SELLER cannot see project/analysis -> 404
		mvc.perform(get("/api/v1/analyses/" + analysisId)
				.with(principal(otherSellerId, "SELLER")))
				.andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/analyses/" + analysisId + "/report")
				.with(principal(otherSellerId, "SELLER")))
				.andExpect(status().isNotFound());
	}

	@Test
	void marksMissingCiAsIncompleteAndSnapshotFailureAsFailed() throws Exception {
		stubs.configureMissingCi(SHA_1);

		MvcResult partialRun = mvc.perform(post("/api/v1/projects/" + projectId + "/analyses")
				.with(csrf())
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isAccepted())
				.andReturn();
		long partialId = JSON.readTree(partialRun.getResponse().getContentAsString()).path("id").asLong();

		awaitTerminalState(partialId, "PARTIAL");

		mvc.perform(get("/api/v1/analyses/" + partialId + "/report")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.decision").value("INCOMPLETE"));

		stubs.configurePrivateRepoFailure();
		MvcResult failedRun = mvc.perform(post("/api/v1/projects/" + projectId + "/analyses")
				.with(csrf())
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isAccepted())
				.andReturn();
		long failedId = JSON.readTree(failedRun.getResponse().getContentAsString()).path("id").asLong();

		awaitTerminalState(failedId, "FAILED");

		mvc.perform(get("/api/v1/analyses/" + failedId)
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.failureCode").value("REPO_PRIVATE"));
		mvc.perform(get("/api/v1/analyses/" + failedId + "/report")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isNotFound());
	}

	@Test
	void keepsReadyConsistentAcrossApiReportUiHistoryAndDashboardWhenCiIsDisabled() throws Exception {
		ProjectService projects = app.getBean(ProjectService.class);
		long noCiProjectId = projects.create(new ProjectActor(sellerId, Set.of("SELLER")),
				"https://github.com/octo/no-ci-demo", "No CI Demo", null).getId();

		MvcResult pol = mvc.perform(post("/api/v1/policies")
				.with(csrf())
				.with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Optional CI\",\"maxCriticalVulnerabilities\":0,\"maxHighVulnerabilities\":2,\"maxMajorQualityIssues\":5,\"maxTotalQualityIssues\":10,\"requireSuccessfulCi\":false}"))
				.andExpect(status().isCreated())
				.andReturn();
		long policyId = JSON.readTree(pol.getResponse().getContentAsString()).path("id").asLong();

		mvc.perform(put("/api/v1/projects/" + noCiProjectId + "/policy")
				.with(csrf())
				.with(principal(sellerId, "SELLER"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"policyId\":" + policyId + "}"))
				.andExpect(status().isOk());

		stubs.configureMissingCi(SHA_1);

		MvcResult queued = mvc.perform(post("/api/v1/projects/" + noCiProjectId + "/analyses")
				.with(csrf())
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isAccepted())
				.andReturn();
		long runId = JSON.readTree(queued.getResponse().getContentAsString()).path("id").asLong();

		awaitTerminalState(runId, "COMPLETED");

		// REST API returns COMPLETED + READY
		mvc.perform(get("/api/v1/analyses/" + runId + "/report")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.decision").value("READY"));

		// Report UI renders the exact same READY decision without downgrading to INCOMPLETE
		mvc.perform(get("/analyses/" + runId + "/report")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("data-decision=\"READY\"")))
				.andExpect(content().string(containsString("Successful CI is not required by the assigned policy.")))
				.andExpect(content().string(not(containsString("Some evidence is missing."))));

		// History and Dashboard summaries agree with the API decision (READY, not Incomplete)
		mvc.perform(get("/projects/" + noCiProjectId + "/analyses")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Ready")))
				.andExpect(content().string(not(containsString("Incomplete"))));

		mvc.perform(get("/dashboard")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("No CI Demo")))
				.andExpect(content().string(containsString("Ready")));
	}

	private void awaitTerminalState(long analysisId, String expectedStatus) {
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			MvcResult res = mvc.perform(get("/api/v1/analyses/" + analysisId)
					.with(principal(sellerId, "SELLER")))
					.andExpect(status().isOk())
					.andReturn();
			JsonNode body = JSON.readTree(res.getResponse().getContentAsString());
			assertThat(body.path("status").stringValue()).isEqualTo(expectedStatus);
		});
	}

	private void grantRole(long userId, RoleCode code) {
		new TransactionTemplate(app.getBean(PlatformTransactionManager.class)).executeWithoutResult(ignored -> {
			UserAccount account = app.getBean(UserAccountRepository.class).findById(userId).orElseThrow();
			Role role = app.getBean(RoleRepository.class).findByCode(code).orElseThrow();
			account.grantRole(role, Instant.now());
		});
	}

	private static org.springframework.test.web.servlet.request.RequestPostProcessor principal(long id, String role) {
		return user(new User(String.valueOf(id), "x", Set.of(new SimpleGrantedAuthority("ROLE_" + role))));
	}

	@TestConfiguration
	static class StubProvidersConfig {

		@Bean
		StubContext stubContext() {
			return new StubContext();
		}

		@Bean
		@Primary
		RepositorySnapshotProvider stubSnapshotProvider(StubContext ctx, QualityProperties qualityProperties) {
			return new RepositorySnapshotProvider() {
				@Override
				public RepositoryMetadata fetchMetadata(GitHubRepository repository) {
					return new RepositoryMetadata(repository.owner(), repository.name(), "main",
							false, false, repository.canonicalUrl());
				}

				@Override
				public RepositorySnapshot fetchSnapshot(GitHubRepository repository, String requestedBranch) {
					return ctx.createSnapshot(repository, qualityProperties.effectiveAllowedRoot());
				}
			};
		}

		@Bean
		@Primary
		PipelineStatusProvider stubPipelineProvider(StubContext ctx) {
			return (repo, sha) -> ctx.pipelineEvidence.get();
		}

		@Bean
		@Primary
		DependencyScanner stubDependencyScanner(StubContext ctx) {
			return new DependencyScanner(new MavenPomDependencyReader(), coords -> ctx.lookup.get());
		}
	}

	static final class StubContext {

		private final AtomicReference<String> sha = new AtomicReference<>(SHA_1);
		private final AtomicReference<String> javaSource = new AtomicReference<>("public class Clean { public int ok() { return 1; } }\n");
		private final AtomicReference<VulnerabilityProvider.Lookup> lookup = new AtomicReference<>();
		private final AtomicReference<PipelineEvidence> pipelineEvidence = new AtomicReference<>();
		private final AtomicReference<PipelineException> snapshotFailure = new AtomicReference<>();
		private final AtomicReference<CountDownLatch> enteredLatch = new AtomicReference<>();
		private final AtomicReference<CountDownLatch> releaseLatch = new AtomicReference<>();

		void configureClean(String targetSha) {
			sha.set(targetSha);
			snapshotFailure.set(null);
			enteredLatch.set(null);
			releaseLatch.set(null);
			javaSource.set("public class Clean { public int ok() { return 1; } }\n");
			MavenCoordinate coord = new MavenCoordinate("org.example", "clean-lib", "1.0.0");
			lookup.set(new VulnerabilityProvider.Lookup(Set.of(coord), List.of(), Set.of(), 0));
			Instant now = Instant.now();
			pipelineEvidence.set(new PipelineEvidence(targetSha, PipelineOutcome.SUCCESS,
					List.of(new WorkflowRunEvidence(100L, "CI", targetSha, "completed", "success",
							"https://github.com/octo/scan-demo/actions/runs/100", now, now)),
					null, "CI passed", now));
		}

		void configureViolationsWithGate(String targetSha, CountDownLatch entered, CountDownLatch release) {
			sha.set(targetSha);
			snapshotFailure.set(null);
			enteredLatch.set(entered);
			releaseLatch.set(release);
			javaSource.set("public class Bad { void m() { try { } catch (Exception e) { } } }\n");
			MavenCoordinate coord = new MavenCoordinate("org.example", "clean-lib", "1.0.0");
			VulnerabilityFinding crit = new VulnerabilityFinding(
					coord, "GHSA-crit-1111-2222", List.of(), "Critical bug",
					new VulnerabilityFinding.Severity(VulnerabilityFinding.Level.CRITICAL, 9.8, "3.1", "vec", "OSV"),
					List.of("1.0.0"), List.of(), List.of("1.0.1"),
					List.of(new VulnerabilityFinding.Reference("ADVISORY",
							URI.create("https://osv.dev/vulnerability/GHSA-crit-1111-2222"))));
			lookup.set(new VulnerabilityProvider.Lookup(Set.of(coord), List.of(crit), Set.of(), 0));
			Instant now = Instant.now();
			pipelineEvidence.set(new PipelineEvidence(targetSha, PipelineOutcome.SUCCESS,
					List.of(new WorkflowRunEvidence(101L, "CI", targetSha, "completed", "success",
							"https://github.com/octo/scan-demo/actions/runs/101", now, now)),
					null, "CI passed", now));
		}

		void configureMissingCi(String targetSha) {
			configureClean(targetSha);
			pipelineEvidence.set(new PipelineEvidence(targetSha, PipelineOutcome.UNKNOWN, List.of(),
					"NO_WORKFLOW_RUNS", "No GitHub Actions runs recorded for commit.", Instant.now()));
		}

		void configurePrivateRepoFailure() {
			enteredLatch.set(null);
			releaseLatch.set(null);
			snapshotFailure.set(new PipelineException(FailureCode.REPO_PRIVATE, "Private repository rejected."));
		}

		RepositorySnapshot createSnapshot(GitHubRepository repo, Path allowedRoot) {
			CountDownLatch entered = enteredLatch.get();
			CountDownLatch release = releaseLatch.get();
			if (entered != null) {
				entered.countDown();
			}
			if (release != null) {
				try {
					release.await(10, TimeUnit.SECONDS);
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
			}
			PipelineException failure = snapshotFailure.get();
			if (failure != null) {
				throw failure;
			}
			try {
				Files.createDirectories(allowedRoot);
				Path dir = Files.createTempDirectory(allowedRoot, "devguard-it-snap-");
				Files.writeString(dir.resolve("pom.xml"), """
						<project>
						  <modelVersion>4.0.0</modelVersion>
						  <groupId>com.example</groupId>
						  <artifactId>scan-demo</artifactId>
						  <version>1.0.0</version>
						  <dependencies>
						    <dependency>
						      <groupId>org.example</groupId>
						      <artifactId>clean-lib</artifactId>
						      <version>1.0.0</version>
						    </dependency>
						  </dependencies>
						</project>
						""");
				Path src = dir.resolve("src/main/java");
				Files.createDirectories(src);
				Files.writeString(src.resolve("Sample.java"), javaSource.get());
				return new RepositorySnapshot(repo.owner(), repo.name(), "main", sha.get(), dir, 2, 512);
			}
			catch (IOException ex) {
				throw new UncheckedIOException(ex);
			}
		}
	}
}
