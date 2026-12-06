package com.devguard.user;

import com.devguard.DevguardApplication;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** A new Flyway schema in the required disposable loopback PostgreSQL database. */
final class PostgresTestSchema {

	private final String name = "devguard_it_" + UUID.randomUUID().toString().replace("-", "");
	private final DriverManagerDataSource dataSource;
	final JdbcTemplate jdbc;

	PostgresTestSchema() {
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

	void migrateThroughV1() {
		Flyway.configure().dataSource(dataSource).defaultSchema(name).createSchemas(false)
			.target(MigrationVersion.fromVersion("1")).load().migrate();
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
