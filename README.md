# DevGuard

DevGuard assesses release readiness for public Java and Maven repositories. The shared foundation provides a Java 21 Spring Boot application, a Thymeleaf and Bootstrap 5.3 overview, an Actuator health endpoint and a PostgreSQL/Flyway startup path.

## Start from PowerShell

Open the repository in Codex. Set `JAVA_HOME` to a JDK 21 installation, put its `bin` first on `PATH`, and run these commands from the repository root.

```powershell
java -version
.\mvnw.cmd -v
.\mvnw.cmd clean test
.\mvnw.cmd '-Dspring-boot.run.profiles=starter' spring-boot:run
```

In another PowerShell window, check the application.

```powershell
(Invoke-WebRequest http://localhost:8080/).StatusCode
Invoke-RestMethod http://localhost:8080/actuator/health
```

The `starter` profile runs without a database. The default profile uses PostgreSQL and applies Flyway migrations. The root POM remains compatible with IntelliJ IDEA and VS Code, which teammates can use if they already have them.

Run `clean verify` with a disposable PostgreSQL 17 test database to include the migration and persistence tests. The required CI job provisions this database automatically. [Full PostgreSQL verification](docs/DEVELOPMENT.md#verify-with-postgresql)

## Team guides

- [Terminal setup and contribution workflow](docs/DEVELOPMENT.md) covers cloning, Java 21 and D: storage, Maven, PostgreSQL, optional editors, testing and PRs.
- [Shared integration contracts](docs/INTEGRATION_CONTRACTS.md) defines module boundaries, schema ownership, HTTP and security contracts, and feature handoffs.
- [V4.0 engineering context](docs/DEVGUARD_CONTEXT.md) records the scope, teacher rubric, architecture, design patterns, responsibilities and deployment strategy.

Protected `main` and `develop` require a PR and the GitHub Actions `build-and-test` check. Contributors require one teammate approval. The repository administrator may use a PR-only exception on the separate review ruleset. See the [current repository rulesets](https://github.com/Siam-Kabir-2/devguard/rules) and the contribution guide.

The planned production target is an Oracle Cloud VPS with Nginx, HTTPS, and persistent PostgreSQL. GitHub Actions verifies the release build, and deployment is tracked separately in [Issue #14](https://github.com/Siam-Kabir-2/devguard/issues/14). See the [production deployment handoff](docs/DEVELOPMENT.md#production-deployment-handoff).
