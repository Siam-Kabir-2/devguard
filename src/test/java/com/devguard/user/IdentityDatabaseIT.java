package com.devguard.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devguard.DevguardApplication;
import com.devguard.project.Project;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectService;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class IdentityDatabaseIT {

	private static final Instant CREATED = Instant.parse("2026-01-10T12:00:00Z");
	private static final Instant GRANTED = CREATED.plusSeconds(60);
	private static final String HASH_FIXTURE = "opaque-hash-fixture";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private PostgresSchema fresh;
	private ConfigurableApplicationContext app;

	@BeforeAll
	void startOnFreshDatabase() {
		fresh = new PostgresSchema();
		assertThat(fresh.appliedVersions()).isEmpty();
		app = fresh.startApplication();
	}

	@AfterAll
	void stopApplication() {
		if (app != null) {
			app.close();
		}
	}

	@Test
	void migratesAnEmptyDatabaseAndStartsTheDefaultProfile() throws IOException, InterruptedException {
		assertThat(fresh.appliedVersions()).startsWith("1", "2", "3");
		assertThat(fresh.jdbc.queryForList("SELECT code FROM roles ORDER BY code", String.class))
			.containsExactly("ADMIN", "BUYER", "SELLER");
		assertThat(fresh.jdbc.queryForList("""
				SELECT table_name FROM information_schema.tables
				WHERE table_schema = current_schema()
				""", String.class)).contains("roles", "users", "user_roles", "projects", "project_reviewers");
		app.getBean(Flyway.class).validate();
		assertHealthy(app);
	}

	@Test
	void upgradesV1AndRestartsWithoutChangingAppliedMigrations() throws IOException, InterruptedException {
		PostgresSchema existing = new PostgresSchema();
		assertThat(existing.appliedVersions()).isEmpty();
		Flyway.configure().dataSource(existing.dataSource).defaultSchema(existing.name).createSchemas(false)
			.target(MigrationVersion.fromVersion("1")).load().migrate();
		assertThat(existing.appliedVersions()).containsExactly("1");
		Long existingSellerId = existing.jdbc.queryForObject("SELECT id FROM roles WHERE code = 'SELLER'", Long.class);
		List<String> migratedVersions;
		try (ConfigurableApplicationContext upgraded = existing.startApplication()) {
			upgraded.getBean(Flyway.class).validate();
			migratedVersions = existing.appliedVersions();
			assertThat(migratedVersions).startsWith("1", "2", "3");
			assertThat(upgraded.getBean(RoleRepository.class).findByCode(RoleCode.SELLER).orElseThrow().getId())
				.isEqualTo(existingSellerId);
		}
		try (ConfigurableApplicationContext restarted = existing.startApplication()) {
			restarted.getBean(Flyway.class).validate();
			assertThat(existing.appliedVersions()).isEqualTo(migratedVersions);
			assertHealthy(restarted);
		}
	}

	@Test
	void persistsAccountsAndRolesWithUtcTimestampsAndKeepsHashesPrivate() {
		Long id = transaction().execute(status -> {
			UserAccount account = new UserAccount("  Maintainer@EXAMPLE.ORG  ", HASH_FIXTURE, "Maintainer", CREATED);
			account.grantRole(role(RoleCode.SELLER), GRANTED);
			account.grantRole(role(RoleCode.BUYER), GRANTED);
			account.grantRole(role(RoleCode.SELLER), GRANTED.plusSeconds(1));
			return users().saveAndFlush(account).getId();
		});
		transaction().executeWithoutResult(status -> {
			UserAccount account = users().lookupByEmail(" MAINTAINER@example.org ").orElseThrow();
			assertThat(account.getId()).isEqualTo(id);
			assertThat(account.getEmail()).isEqualTo("maintainer@example.org");
			assertThat(account.getDisplayName()).isEqualTo("Maintainer");
			assertThat(account.isEnabled()).isTrue();
			assertThat(account.getCreatedAt()).isEqualTo(CREATED);
			assertThat(account.getUpdatedAt()).isEqualTo(GRANTED);
			assertThat(account.getRoles()).extracting(Role::getCode).containsExactlyInAnyOrder(RoleCode.SELLER, RoleCode.BUYER);
			assertThat(account.passwordHash()).isEqualTo(HASH_FIXTURE);
			assertThat(JSON.writeValueAsString(account)).doesNotContain("passwordHash", HASH_FIXTURE);
			assertThat(account.toString()).doesNotContain(HASH_FIXTURE);
		});
	}

	@Test
	void databaseRejectsDuplicateCanonicalEmailAndNoncanonicalWrites() {
		createUser("unique@example.org");
		assertThatThrownBy(() -> createUser(" UNIQUE@EXAMPLE.ORG "))
			.isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_users_email");
		String insert = "INSERT INTO users (email, password_hash) VALUES (?, ?)";
		assertThatThrownBy(() -> fresh.jdbc.update(insert, "MIXED@example.org", HASH_FIXTURE))
			.isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_users_normalized_email");
		assertThatThrownBy(() -> fresh.jdbc.update(insert, "\tspaced@example.org", HASH_FIXTURE))
			.isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_users_normalized_email");
	}

	@Test
	@ExtendWith(OutputCaptureExtension.class)
	void rejectedWritesKeepPasswordHashesOutOfExceptionsAndLogs(CapturedOutput output) {
		assertThatThrownBy(() -> createUser("invalid email@example.org"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("ck_users_normalized_email")
			.hasMessageNotContaining(HASH_FIXTURE)
			.satisfies(failure -> assertThat(failure.getCause()).hasMessageNotContaining(HASH_FIXTURE));
		assertThat(output.getAll()).doesNotContain(HASH_FIXTURE);
	}

	@Test
	void databaseRejectsDuplicateRoleGrantsAndInvalidRoleReferences() {
		Long userId = createUser("role-user@example.org");
		Long roleId = role(RoleCode.SELLER).getId();
		String insert = "INSERT INTO user_roles (user_id, role_id) VALUES (?, ?)";
		assertThat(fresh.jdbc.update(insert, userId, roleId)).isEqualTo(1);
		assertThatThrownBy(() -> fresh.jdbc.update(insert, userId, roleId)).isInstanceOf(DuplicateKeyException.class);
		assertThatThrownBy(() -> fresh.jdbc.update(insert, -1L, roleId)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> fresh.jdbc.update(insert, userId, -1L)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void projectModulePersistsOwnersAndReviewerGrants() {
		ProjectActor owner = new ProjectActor(createUser("owner@example.org"), Set.of("SELLER"));
		ProjectActor reviewer = new ProjectActor(createUser("reviewer@example.org"), Set.of("BUYER"));
		ProjectService projects = app.getBean(ProjectService.class);
		Project project = projects.create(owner, "https://github.com/example/owned-project", "Owned", null);
		projects.grantReviewer(owner, project.getId(), reviewer.userId());
		assertThat(projects.resolveAccess(owner, project.getId()).canManage()).isTrue();
		assertThat(projects.resolveAccess(reviewer, project.getId()).canManage()).isFalse();
		assertThat(projects.get(reviewer, project.getId()).getOwnerId()).isEqualTo(owner.userId());
	}

	@Test
	void databaseRejectsUnknownProjectOwnersAndReviewers() {
		ProjectService projects = app.getBean(ProjectService.class);
		ProjectActor owner = new ProjectActor(createUser("fk-owner@example.org"), Set.of("SELLER"));
		Project project = projects.create(owner, "https://github.com/example/foreign-keys", "Foreign keys", null);
		assertThatThrownBy(() -> fresh.jdbc.update("""
				INSERT INTO projects (owner_id, repository_owner, repository_name, display_name, created_at, updated_at)
				VALUES (?, 'example', 'unknown-owner', 'Unknown owner', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
				""", -1L)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> fresh.jdbc.update("""
				INSERT INTO project_reviewers (project_id, user_id, granted_at) VALUES (?, ?, CURRENT_TIMESTAMP)
				""", project.getId(), -1L)).isInstanceOf(DataIntegrityViolationException.class);
	}

	private Long createUser(String email) {
		return users().saveAndFlush(new UserAccount(email, HASH_FIXTURE, null, CREATED)).getId();
	}

	private Role role(RoleCode code) {
		return app.getBean(RoleRepository.class).findByCode(code).orElseThrow();
	}

	private UserAccountRepository users() {
		return app.getBean(UserAccountRepository.class);
	}

	private TransactionTemplate transaction() {
		return new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
	}

	private static void assertHealthy(ConfigurableApplicationContext context) throws IOException, InterruptedException {
		int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/health"))
			.timeout(Duration.ofSeconds(10)).GET().build();
		try (HttpClient client = HttpClient.newHttpClient()) {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			assertThat(response.statusCode()).isEqualTo(200);
			assertThat(JSON.readTree(response.body()).get("status").asString()).isEqualTo("UP");
		}
	}

	private static final class PostgresSchema {

		private final String name = "devguard_it_" + UUID.randomUUID().toString().replace("-", "");
		private final DriverManagerDataSource dataSource;
		private final JdbcTemplate jdbc;

		private PostgresSchema() {
			String url = System.getenv("DEVGUARD_TEST_DB_URL");
			String user = System.getenv("DEVGUARD_TEST_DB_USER");
			String password = System.getenv().getOrDefault("DEVGUARD_TEST_DB_PASSWORD", "");
			if (url == null || !url.matches("jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost):[0-9]+/devguard_test")
					|| user == null || user.isBlank()) {
				throw new IllegalStateException("Set DEVGUARD_TEST_DB_URL and DEVGUARD_TEST_DB_USER for a disposable loopback PostgreSQL database named devguard_test.");
			}
			dataSource = new DriverManagerDataSource(url, user, password);
			jdbc = new JdbcTemplate(dataSource);
			jdbc.execute("CREATE SCHEMA " + name);
			dataSource.setSchema(name);
		}

		List<String> appliedVersions() {
			if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT to_regclass('flyway_schema_history') IS NOT NULL", Boolean.class))) {
				return List.of();
			}
			return jdbc.queryForList("""
					SELECT version FROM flyway_schema_history
					WHERE version IS NOT NULL AND success ORDER BY installed_rank
					""", String.class);
		}

		ConfigurableApplicationContext startApplication() {
			return new SpringApplicationBuilder(DevguardApplication.class).run(
					"--spring.profiles.active=default", "--server.address=127.0.0.1", "--server.port=0",
					"--spring.datasource.url=" + dataSource.getUrl(),
					"--spring.datasource.username=" + dataSource.getUsername(),
					"--spring.datasource.password=" + dataSource.getPassword(),
					"--spring.datasource.hikari.schema=" + name,
					"--spring.flyway.default-schema=" + name,
					"--spring.jpa.properties.hibernate.default_schema=" + name);
		}
	}
}
