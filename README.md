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
- [Oracle VPS deployment guide](docs/DEPLOYMENT_ORACLE_VPS.md) covers Docker Compose, Caddy reverse proxy (`devguard.shahidur.dev`), `.env` configuration, admin provisioning and automated SSH deployment.

## Deployment (Docker & Oracle VPS)

Run the containerized application with PostgreSQL 17 using Docker Compose:

```bash
cp .env.example .env
# Edit .env with strong PostgreSQL credentials and runtime flags
docker compose up -d --build --wait
curl -fsS http://127.0.0.1:8080/actuator/health
```

Key configuration variables in `.env`:
- `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`: PostgreSQL 17 database credentials.
- `DEVGUARD_HTTP_BIND`: Host bind address (`0.0.0.0:8080` for local/direct access, or `127.0.0.1:8080` behind Caddy/Nginx TLS).
- `DEVGUARD_SESSION_COOKIE_SECURE`: Set `true` when serving over HTTPS (`false` for plain HTTP).
- `GITHUB_TOKEN`: Optional read-only GitHub PAT to increase REST API rate limits.

Production runs on an Oracle Cloud Ubuntu VPS (`/opt/devguard`) behind Caddy (`https://devguard.shahidur.dev` → `127.0.0.1:8080`), serving all user, project, scan, report, and `/admin` routes from a single container. Pushes to `main` trigger `Foundation CI / build-and-test`, followed by `deploy-oracle-vps` (using `VPS_HOST`, `VPS_USER`, `VPS_SSH_KEY`, optional `VPS_SSH_PORT`, and `VPS_APP_DIR` repository secrets). See [docs/DEPLOYMENT_ORACLE_VPS.md](docs/DEPLOYMENT_ORACLE_VPS.md) for full details.

Protected `main` and `develop` require a PR and the GitHub Actions `build-and-test` check. Contributors require one teammate approval. The repository administrator may use a PR-only exception on the separate review ruleset. See the [current repository rulesets](https://github.com/Siam-Kabir-2/devguard/rules) and the contribution guide.

The planned production target is an Oracle Cloud VPS with Nginx, HTTPS, and persistent PostgreSQL. GitHub Actions verifies the release build, and deployment is tracked separately in [Issue #14](https://github.com/Siam-Kabir-2/devguard/issues/14). See the [production deployment handoff](docs/DEVELOPMENT.md#production-deployment-handoff).
