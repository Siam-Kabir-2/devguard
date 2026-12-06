package com.devguard.report;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devguard.DevguardApplication;
import com.devguard.analysis.AnalysisPersistenceService;
import com.devguard.analysis.AnalysisResult;
import com.devguard.analysis.AnalysisResult.VulnerabilityItem;
import com.devguard.analysis.AnalysisRun;
import com.devguard.analysis.ScanOutcome;
import com.devguard.analysis.ScanType;
import com.devguard.pipeline.WorkflowRunEvidence;
import com.devguard.policy.PolicySnapshot;
import com.devguard.policy.ReleaseAssessment;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectService;
import com.devguard.qualityscan.QualityFinding;
import com.devguard.reportview.Decision;
import com.devguard.reportview.GateResult;
import com.devguard.reportview.GateStatus;
import com.devguard.user.AccountRegistration;
import com.devguard.user.Role;
import com.devguard.user.RoleCode;
import com.devguard.user.RoleRepository;
import com.devguard.user.UserAccount;
import com.devguard.user.UserAccountRepository;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReportRestControllerIT {

	private static final String SHA = "abcdefabcdefabcdefabcdefabcdefabcdefabcd";

	private ConfigurableApplicationContext app;
	private MockMvc mvc;
	private long sellerId;
	private long otherSellerId;
	private long buyerId;
	private long analysisId;
	private long reportId;

	@BeforeAll
	void startApplication() {
		String url = System.getenv("DEVGUARD_TEST_DB_URL");
		String user = System.getenv("DEVGUARD_TEST_DB_USER");
		String password = System.getenv().getOrDefault("DEVGUARD_TEST_DB_PASSWORD", "");
		if (url == null || !url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/devguard_test")
				|| user == null || user.isBlank()) {
			throw new IllegalStateException("Set DEVGUARD_TEST_DB_URL and DEVGUARD_TEST_DB_USER.");
		}
		String schema = "devguard_report_it_" + UUID.randomUUID().toString().replace("-", "");
		DriverManagerDataSource ds = new DriverManagerDataSource(url, user, password);
		new JdbcTemplate(ds).execute("CREATE SCHEMA " + schema);
		app = new SpringApplicationBuilder(DevguardApplication.class).run(
				"--spring.profiles.active=default", "--server.address=127.0.0.1", "--server.port=0",
				"--spring.datasource.url=" + url,
				"--spring.datasource.username=" + user,
				"--spring.datasource.password=" + password,
				"--spring.datasource.hikari.schema=" + schema,
				"--spring.flyway.default-schema=" + schema,
				"--spring.jpa.properties.hibernate.default_schema=" + schema);
		mvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) app).apply(springSecurity()).build();

		AccountRegistration registration = app.getBean(AccountRegistration.class);
		sellerId = registration.register("report-seller@example.test", "secret-pass-1");
		otherSellerId = registration.register("report-other@example.test", "secret-pass-1");
		buyerId = registration.register("report-buyer@example.test", "secret-pass-1");
		new TransactionTemplate(app.getBean(PlatformTransactionManager.class)).executeWithoutResult(ignored -> {
			UserAccount account = app.getBean(UserAccountRepository.class).findById(buyerId).orElseThrow();
			Role role = app.getBean(RoleRepository.class).findByCode(RoleCode.BUYER).orElseThrow();
			account.grantRole(role, Instant.now());
		});

		ProjectService projects = app.getBean(ProjectService.class);
		long projectId = projects.create(new ProjectActor(sellerId, Set.of("SELLER")),
				"https://github.com/octo/report-demo", "Report Demo", null).getId();
		projects.grantReviewer(new ProjectActor(sellerId, Set.of("SELLER")), projectId, buyerId);

		AnalysisPersistenceService persistence = app.getBean(AnalysisPersistenceService.class);
		PolicySnapshot policy = new PolicySnapshot(1L, "Default Release Policy v1", 0, 2, 5, 10, true);
		AnalysisRun run = persistence.createQueuedRun(projectId, sellerId, policy);
		analysisId = run.getId();
		persistence.markRunning(analysisId);
		persistence.recordCommitSha(analysisId, SHA);
		Instant now = Instant.now();
		List<AnalysisResult> results = List.of(
				new AnalysisResult(ScanType.DEPENDENCY, ScanOutcome.SUCCESS, "OSV", "v1", 1, "1 match", "checked 1", null,
						now, now,
						List.of(new VulnerabilityItem("org.example:lib", "1.0", "GHSA-1234", "HIGH", 7.5,
								"High advisory", "1.0.1", "https://osv.dev/vuln/GHSA-1234")),
						List.of(), List.of()),
				new AnalysisResult(ScanType.QUALITY, ScanOutcome.SUCCESS, "PMD", "7.29.0", 1, "1 issue", "1 file", null,
						now, now, List.of(),
						List.of(new QualityFinding("src/Main.java", "EmptyCatchBlock", 12, 2, "Empty catch")),
						List.of()),
				new AnalysisResult(ScanType.PIPELINE, ScanOutcome.SUCCESS, "GitHub Actions", "v2022", 1, "ok", "1 run", null,
						now, now, List.of(), List.of(),
						List.of(new WorkflowRunEvidence(44L, "CI", SHA, "completed", "success",
								"https://github.com/octo/report-demo/actions/runs/44", now, now))));
		ReleaseAssessment assessment = new ReleaseAssessment(Decision.READY, List.of(
				new GateResult("critical-vulnerabilities", "Critical advisories", GateStatus.PASS, "0 <= 0"),
				new GateResult("high-vulnerabilities", "High advisories", GateStatus.PASS, "1 <= 2"),
				new GateResult("code-quality", "Code quality (PMD)", GateStatus.PASS, "1 <= 5"),
				new GateResult("ci-workflow", "CI workflow evidence", GateStatus.PASS, "1 succeeded")));
		persistence.completeRun(analysisId, results, assessment);
		reportId = app.getBean(ReleaseReportRepository.class).findByAnalysisRunId(analysisId).orElseThrow().getId();
	}

	@AfterAll
	void closeApplication() {
		if (app != null) {
			app.close();
		}
	}

	@Test
	void servesReportByIdAndAnalysisIdAndPagedFindingsWithIdorProtection() throws Exception {
		mvc.perform(get("/api/v1/reports/" + reportId)).andExpect(status().isUnauthorized());

		mvc.perform(get("/api/v1/reports/" + reportId)
				.with(principal(buyerId, "BUYER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(reportId))
				.andExpect(jsonPath("$.analysisId").value(analysisId))
				.andExpect(jsonPath("$.decision").value("READY"))
				.andExpect(jsonPath("$.coverage.length()").value(3));

		mvc.perform(get("/api/v1/analyses/" + analysisId + "/workflows")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].workflowName").value("CI"));

		mvc.perform(get("/api/v1/reports/" + reportId)
				.with(principal(otherSellerId, "SELLER")))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("PROJECT_NOT_FOUND"));

		mvc.perform(get("/api/v1/reports/999999")
				.with(principal(sellerId, "SELLER")))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("REPORT_NOT_FOUND"));
	}

	private static org.springframework.test.web.servlet.request.RequestPostProcessor principal(long id, String role) {
		return user(new User(String.valueOf(id), "x", Set.of(new SimpleGrantedAuthority("ROLE_" + role))));
	}
}
