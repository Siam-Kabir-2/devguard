package com.devguard.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devguard.DevguardApplication;
import com.devguard.project.Project;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectService;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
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
class PolicyRestControllerIT {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private ConfigurableApplicationContext app;
	private MockMvc mvc;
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
		String schema = "devguard_policy_it_" + UUID.randomUUID().toString().replace("-", "");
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
		adminId = registration.register("policy-admin@example.test", "secret-pass-1");
		grantRole(adminId, RoleCode.ADMIN);
		sellerId = registration.register("policy-seller@example.test", "secret-pass-1");
		otherSellerId = registration.register("policy-other@example.test", "secret-pass-1");
		buyerId = registration.register("policy-buyer@example.test", "secret-pass-1");
		grantRole(buyerId, RoleCode.BUYER);

		ProjectService projects = app.getBean(ProjectService.class);
		Project project = projects.create(new ProjectActor(sellerId, Set.of("SELLER")),
				"https://github.com/octo/policy-demo", "Policy Demo", null);
		projectId = project.getId();
		projects.grantReviewer(new ProjectActor(sellerId, Set.of("SELLER")), projectId, buyerId);
	}

	@AfterAll
	void closeApplication() {
		if (app != null) {
			app.close();
		}
	}

	@Test
	void enforcesAuthCsrfAndAdminRoleOnPolicyLifecycle() throws Exception {
		mvc.perform(get("/api/v1/policies")).andExpect(status().isUnauthorized());

		mvc.perform(post("/api/v1/policies")
				.with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Missing Csrf\",\"maxCriticalVulnerabilities\":0,\"maxHighVulnerabilities\":0,\"maxMajorQualityIssues\":0,\"maxTotalQualityIssues\":0}"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("CSRF_REJECTED"));

		mvc.perform(post("/api/v1/policies")
				.with(csrf())
				.with(principal(sellerId, "SELLER"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Seller Attempt\",\"maxCriticalVulnerabilities\":0,\"maxHighVulnerabilities\":0,\"maxMajorQualityIssues\":0,\"maxTotalQualityIssues\":0}"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("POLICY_FORBIDDEN"));

		mvc.perform(post("/api/v1/policies")
				.with(csrf())
				.with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Invalid\",\"maxCriticalVulnerabilities\":-1,\"maxHighVulnerabilities\":0,\"maxMajorQualityIssues\":0,\"maxTotalQualityIssues\":0}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.fieldErrors.maxCriticalVulnerabilities").exists());

		MvcResult created = mvc.perform(post("/api/v1/policies")
				.with(csrf())
				.with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Strict Gate\",\"maxCriticalVulnerabilities\":0,\"maxHighVulnerabilities\":1,\"maxMajorQualityIssues\":2,\"maxTotalQualityIssues\":5,\"requireSuccessfulCi\":true,\"makeDefault\":false}"))
				.andExpect(status().isCreated())
				.andExpect(header().exists("Location"))
				.andExpect(jsonPath("$.version").value(1))
				.andReturn();
		long policyId = JSON.readTree(created.getResponse().getContentAsString()).path("id").asLong();

		// Duplicate active name -> 409
		mvc.perform(post("/api/v1/policies")
				.with(csrf())
				.with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Strict Gate\",\"maxCriticalVulnerabilities\":0,\"maxHighVulnerabilities\":1,\"maxMajorQualityIssues\":2,\"maxTotalQualityIssues\":5}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("POLICY_ALREADY_EXISTS"));

		// Update creates immutable version 2
		MvcResult updated = mvc.perform(patch("/api/v1/policies/" + policyId)
				.with(csrf())
				.with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"maxHighVulnerabilities\":0}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.version").value(2))
				.andExpect(jsonPath("$.maxHighVulnerabilities").value(0))
				.andReturn();
		JsonNode updatedNode = JSON.readTree(updated.getResponse().getContentAsString());
		long v2Id = updatedNode.path("id").asLong();
		assertThat(v2Id).isNotEqualTo(policyId);

		// Deactivate v2 -> 204
		mvc.perform(delete("/api/v1/policies/" + v2Id)
				.with(csrf())
				.with(principal(adminId, "ADMIN")))
				.andExpect(status().isNoContent());

		// Default policy cannot be deactivated -> 409
		mvc.perform(delete("/api/v1/policies/1")
				.with(csrf())
				.with(principal(adminId, "ADMIN")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("DEFAULT_POLICY_REQUIRED"));
	}

	@Test
	void concurrentUpdatesOfTheSamePolicyRevisionCreateOnlyOneSuccessor() throws Exception {
		MvcResult created = mvc.perform(post("/api/v1/policies")
				.with(csrf()).with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"name":"Concurrent thresholds","maxCriticalVulnerabilities":0,"maxHighVulnerabilities":2,
						 "maxMajorQualityIssues":5,"maxTotalQualityIssues":10}
						"""))
				.andExpect(status().isCreated()).andReturn();
		long policyId = JSON.readTree(created.getResponse().getContentAsString()).path("id").asLong();
		CountDownLatch start = new CountDownLatch(1);
		Callable<MvcResult> update = () -> {
			assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
			return mvc.perform(patch("/api/v1/policies/" + policyId)
					.with(csrf()).with(principal(adminId, "ADMIN"))
					.contentType(MediaType.APPLICATION_JSON).content("{\"maxHighVulnerabilities\":1}"))
					.andReturn();
		};
		try (var executor = Executors.newFixedThreadPool(2)) {
			var first = executor.submit(update);
			var second = executor.submit(update);
			start.countDown();
			var outcomes = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
			assertThat(outcomes).extracting(result -> result.getResponse().getStatus())
					.containsExactlyInAnyOrder(200, 409);
			MvcResult conflict = outcomes.stream().filter(result -> result.getResponse().getStatus() == 409)
					.findFirst().orElseThrow();
			assertThat(JSON.readTree(conflict.getResponse().getContentAsString()).path("code").asText())
					.isEqualTo("POLICY_INACTIVE");
		}
		assertThat(app.getBean(ReleasePolicyRepository.class).findByNameIgnoreCaseOrderByVersionDesc("Concurrent thresholds"))
				.extracting(ReleasePolicy::getVersion).containsExactly(2, 1);
	}

	@Test
	void enforcesProjectOwnershipAndReviewerBoundariesOnPolicyAssignment() throws Exception {
		MvcResult created = mvc.perform(post("/api/v1/policies")
				.with(csrf())
				.with(principal(adminId, "ADMIN"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Project Custom\",\"maxCriticalVulnerabilities\":0,\"maxHighVulnerabilities\":3,\"maxMajorQualityIssues\":5,\"maxTotalQualityIssues\":12,\"requireSuccessfulCi\":false}"))
				.andExpect(status().isCreated())
				.andReturn();
		long policyId = JSON.readTree(created.getResponse().getContentAsString()).path("id").asLong();

		// BUYER can read project's effective policy but cannot assign
		mvc.perform(get("/api/v1/projects/" + projectId + "/policy")
				.with(principal(buyerId, "BUYER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.explicitAssignment").value(false));

		mvc.perform(put("/api/v1/projects/" + projectId + "/policy")
				.with(csrf())
				.with(principal(buyerId, "BUYER"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"policyId\":" + policyId + "}"))
				.andExpect(status().isForbidden());

		// Hidden project -> 404 for unrelated SELLER
		mvc.perform(get("/api/v1/projects/" + projectId + "/policy")
				.with(principal(otherSellerId, "SELLER")))
				.andExpect(status().isNotFound());

		// Owner SELLER assigns custom policy -> 200
		mvc.perform(put("/api/v1/projects/" + projectId + "/policy")
				.with(csrf())
				.with(principal(sellerId, "SELLER"))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"policyId\":" + policyId + "}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.explicitAssignment").value(true))
				.andExpect(jsonPath("$.policy.id").value(policyId));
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
}
