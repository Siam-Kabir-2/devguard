# DevGuard

DevGuard is an integrated DevSecOps and software release readiness assessment platform for public Java and Maven repositories. Built for **CSE 3220 (Software Engineering Lab, KUET)** with Java 21, Spring Boot 4.2, PostgreSQL 17, Flyway, Docker, GitHub Actions, and Caddy on an Oracle Cloud VPS.

- **Live Deployment:** `https://devguard.shahidur.dev` (Health check: `/actuator/health`)
- **Course:** CSE 3220 — Software Engineering Lab (KUET)
- **Repository:** `https://github.com/Siam-Kabir-2/devguard`

---

## Key Capabilities & Roles

- **Role-Based Access Control (`ADMIN`, `SELLER`, `BUYER`):**
  - **Visitor:** Accesses `/`, `/login`, `/register`, `/actuator/health`.
  - **`SELLER` (Project Owner — default signup role):** Registers via `/register` or `POST /api/v1/auth/register`, creates/manages owned public GitHub projects, triggers scans, grants/revokes `BUYER` reviewer access, assigns policies on owned projects, and views owned reports.
  - **`BUYER` (Reviewer):** Read-only access restricted to projects explicitly shared in `project_reviewers`.
  - **`ADMIN`:** Manages accounts/roles (`/api/v1/users/**`), creates/updates/deactivates/assigns versioned release policies (`/api/v1/policies/**`), and oversees all projects/reports.
- **Pinned-Commit Scanning:** Resolves target branch heads to a 40-character SHA (`Accept: application/vnd.github.sha`), downloads a bounded archive (`BoundedZipExtractor`), and executes OSV dependency checks, embedded Java 21 PMD analysis, and GitHub Actions workflow correlation outside database transactions.
- **Policy-Driven Release Decisions:** Evaluates Critical CVEs, High CVEs, uncapped PMD Major/Total findings, and optional/required CI workflow evidence to persist immutable `ReleaseReport` verdicts (`READY`, `NOT_READY`, `INCOMPLETE`).

---

## Architecture Diagram

DevGuard follows a modular monolith layout under `com.devguard` with strict package-by-feature boundaries and external I/O kept outside database transactions.

```mermaid
flowchart TB
    Client["Browser (Thymeleaf + Bootstrap 5.3) & REST Clients"] --> Sec["Spring Security Filter Chain (SessionAccountFilter, CSRF, BCrypt, RBAC)"]
    Sec --> Web["Controllers: 7 MVC + 6 REST + 5 @RestControllerAdvice"]
    Web --> Auth["auth / user"]
    Web --> Proj["project"]
    Web --> Eng["analysis / policy (AnalysisFacade, ReleasePolicyEvaluator)"]
    Web --> Rep["report / reportview (DatabaseReportViewSource)"]
    Eng --> Pipe["pipeline (GitHubHttpTransport, BoundedZipExtractor, GitHubActionsAdapter)"]
    Eng --> SecScan["securityscan (MavenPomDependencyReader, OsvHttpAdapter)"]
    Eng --> QualScan["qualityscan (WorkspaceInspector, EmbeddedPmdRunner)"]
    Auth --> DB[("PostgreSQL 17 + Flyway V1-V5 (15 Tables)")]
    Proj --> DB
    Eng --> DB
    Rep --> DB
```

---

## Entity-Relationship (ER) Diagram

Schema migrations live under `src/main/resources/db/migration/` (`V1`–`V5`) and are validated at runtime with `spring.jpa.hibernate.ddl-auto=validate`.

```mermaid
erDiagram
    users ||--o{ user_roles : has
    roles ||--o{ user_roles : grants
    users ||--o{ projects : owns
    projects ||--o{ project_reviewers : shares
    users ||--o{ project_reviewers : reviews
    projects ||--o| project_policy_assignments : uses
    release_policies ||--o{ project_policy_assignments : assigned_to
    projects ||--o{ analysis_runs : runs
    users ||--o{ analysis_runs : requests
    release_policies ||--o{ analysis_runs : snapshot_of
    analysis_runs ||--o{ scan_results : produces
    scan_results ||--o{ vulnerability_findings : records
    scan_results ||--o{ quality_findings : records
    scan_results ||--o{ pipeline_runs : records
    analysis_runs ||--o| release_reports : generates
    release_reports ||--o{ release_gate_results : details
    users ||--o{ audit_events : triggers
    projects ||--o{ audit_events : scoped_to
    analysis_runs ||--o{ audit_events : logs
```

---

## Design Patterns Implemented

| Pattern | Concrete Classes / Interfaces | Role in DevGuard |
|---|---|---|
| **Facade** | `AnalysisFacade` | Coordinates access verification, policy snapshotting, async run creation, scan execution, and report persistence. |
| **Strategy** | `AnalysisStrategy` (`DependencyAnalysisStrategy`, `QualityAnalysisStrategy`, `PipelineAnalysisStrategy`) | Provides a uniform `ScanContext -> AnalysisResult` execution contract across OSV, PMD, and GitHub Actions scanners. |
| **Adapter** | `GitHubActionsAdapter`, `OsvHttpAdapter`, `PmdCodeQualityProvider` | Translates external GitHub REST, OSV batch JSON, and embedded PMD findings into normalized internal evidence. |
| **Chain of Responsibility** | `ReleaseGateRule` (`CriticalVulnerabilityGateRule`, `HighVulnerabilityGateRule`, `QualityGateRule`, `PipelineCiGateRule`) + `ReleasePolicyEvaluator` | Evaluates ordered policy gates independently and records per-gate pass/fail/unknown rationales. |
| **Observer** | `AnalysisCompletedEvent` + `AuditEventListener` | Persists `AuditEvent` records strictly `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`. |

---

## API Endpoints & Web Routes

Six REST controllers expose **29 JSON endpoints** backed by **5 scoped `@RestControllerAdvice` handlers**; seven Thymeleaf MVC controllers serve **14 web routes**.

| Area | Controller(s) | Primary Endpoints / Routes | Access |
|---|---|---|---|
| **Authentication & Auth Pages** | `AuthRestController`, `AuthPageController`, `RegistrationPageController` | `POST /api/v1/auth/register`, `GET /api/v1/auth/me`, `GET /login`, `GET/POST /register` | Public signup/login; authenticated `/me` |
| **User Administration** | `UserAdminController` | `GET/POST /api/v1/users`, `GET/PATCH/DELETE /api/v1/users/{id}` | `ADMIN` only |
| **Project Management** | `ProjectRestController`, `ProjectPageController` | `GET/POST /api/v1/projects`, `GET/PATCH/DELETE /api/v1/projects/{id}`, `PUT/DELETE /api/v1/projects/{id}/reviewers/{userId}`, `/projects/**` | Authenticated (`SELLER` owner / `BUYER` reviewer / `ADMIN`) |
| **Release Policies** | `PolicyRestController` | `GET/POST /api/v1/policies`, `GET/PATCH/DELETE /api/v1/policies/{id}`, `GET/PUT /api/v1/projects/{projectId}/policy` | Authenticated read; `ADMIN` policy CRUD; owner/`ADMIN` assignment |
| **Analysis Execution** | `AnalysisRestController` | `POST /api/v1/projects/{projectId}/analyses`, `GET /api/v1/projects/{projectId}/analyses`, `GET /api/v1/analyses/{analysisId}` | Owner/`ADMIN` trigger; authorized read |
| **Reports & Findings** | `ReportRestController`, `ReportPageController`, `ScanHistoryController` | `GET /api/v1/reports/{reportId}`, `GET /api/v1/analyses/{analysisId}/report`, `GET /api/v1/analyses/{analysisId}/{vulnerabilities,quality,workflows}`, `/analyses/{id}/report`, `/projects/{id}/analyses` | Authorized project viewers |
| **Overview & Dashboard** | `HomeController`, `DashboardController` | `GET /`, `GET /dashboard`, `GET /actuator/health` | `/` & health public; `/dashboard` authenticated |

---

## Run Instructions

### 1. Docker Compose (Recommended Full Runtime)

```bash
cp .env.example .env
# Set a strong POSTGRES_PASSWORD and runtime options in .env
docker compose up -d --build --wait
curl -fsS http://127.0.0.1:8080/actuator/health
```

### 2. Local PowerShell (Java 21 + Maven Wrapper)

Set `JAVA_HOME` to a JDK 21 installation and place its `bin` directory first on `PATH`:

```powershell
java -version
.\mvnw.cmd -v
.\mvnw.cmd clean test
.\mvnw.cmd '-Dspring-boot.run.profiles=starter' spring-boot:run
```

Verify the `starter` (database-free) profile in another PowerShell window:

```powershell
(Invoke-WebRequest http://localhost:8080/).StatusCode
Invoke-RestMethod http://localhost:8080/actuator/health
```

### 3. Full Verification Against PostgreSQL 17

Run `clean verify` against a disposable PostgreSQL 17 test database to execute both Surefire unit tests (**332**) and all 5 Failsafe PostgreSQL integration suites (**35** tests across `IdentityDatabaseIT`, `AuthenticationFlowIT`, `PolicyRestControllerIT`, `ReportRestControllerIT`, and `AnalysisWorkflowIT`, totaling **367 tests, 0 skipped**). See [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md#verify-with-postgresql).

---

## CI/CD Pipeline & Git Workflow

- **Protected Branches:** Both `main` and `develop` are protected by GitHub Repository Rulesets prohibiting direct pushes and requiring green `Foundation CI / build-and-test` checks plus teammate PR approval.
- **GitHub Actions (`.github/workflows/foundation-ci.yml`):**
  - `build-and-test` provisions a PostgreSQL 17 service container, executes `./mvnw --batch-mode --no-transfer-progress clean verify`, asserts all 5 Failsafe XML suites ran with zero failures or skips, validates `docker compose --env-file .env.example config -q`, and verifies `docker build -t devguard:ci .`.
  - `deploy-oracle-vps` runs automatically on pushes to `main` after `build-and-test` succeeds: validates pinned host key (`VPS_SSH_KNOWN_HOSTS`) with `StrictHostKeyChecking=yes` and required secrets (failing if missing when enabled, or skipping explicitly when `vars.ORACLE_VPS_DEPLOY_ENABLED=false`), passes `VPS_APP_DIR` and `github.sha` as data without `eval`, checks out the exact verified commit, runs `docker compose up -d --build --remove-orphans`, and polls `http://127.0.0.1:8080/actuator/health` until `"status":"UP"`.

---

## Oracle Cloud VPS Deployment & Configuration

DevGuard runs in production on an **Oracle Cloud Ubuntu ARM64 (`aarch64`) VPS** under `/opt/devguard` behind **Caddy** (`https://devguard.shahidur.dev` → `127.0.0.1:8080`, providing automatic Let's Encrypt HTTPS in place of the earlier Nginx draft in `#14`). All UI, REST API (`/api/v1/users/**`, `/api/v1/policies/**`, `/api/v1/projects/**`, `/api/v1/analyses/**`, `/api/v1/reports/**`) routes share one Spring Boot runtime and `HttpOnly` session cookie.

### Key `.env` Configuration Variables

| Variable | Purpose |
|---|---|
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | PostgreSQL 17 database credentials (loaded strictly from `.env`, never committed). |
| `DEVGUARD_HTTP_BIND` | Host port binding (`0.0.0.0:8080` locally, or `127.0.0.1:8080` behind Caddy TLS). |
| `DEVGUARD_SESSION_COOKIE_SECURE` | Set `true` behind HTTPS (`false` for plain HTTP testing). |
| `DEVGUARD_QUALITY_ALLOWED_ROOT` | Scan workspace root inside the container (`/var/lib/devguard/scans`, owned by non-root `10001:10001`). |
| `GITHUB_TOKEN` | Optional read-only GitHub PAT to increase GitHub REST API rate limits. |

### CI/CD Repository Secrets & First Admin Bootstrap

- **Required GitHub Secrets (`Settings -> Secrets and variables -> Actions`):** `VPS_HOST`, `VPS_USER`, `VPS_SSH_KEY`, `VPS_SSH_KNOWN_HOSTS` (verified from the VPS host public key), and `VPS_APP_DIR` (explicit absolute path such as `/opt/devguard`). Optional: `VPS_SSH_PORT` (default `22`) and repository variable `ORACLE_VPS_DEPLOY_ENABLED=false` to disable automatic `main` deployment explicitly.
- **First Admin Bootstrap:** After registering an initial user at `/register`, promote the account using [scripts/provision-first-admin.sql](scripts/provision-first-admin.sql).
- **Full Operations Guide:** See [docs/DEPLOYMENT_ORACLE_VPS.md](docs/DEPLOYMENT_ORACLE_VPS.md).

---

## Team Members & Module Ownership

| Member | Student ID | GitHub | Owned Modules & Issues |
|---|---|---|---|
| **Md. Siam Kabir** | `2207106` | `@Siam-Kabir-2` | Team Lead · `#1` Foundation, `#2` PostgreSQL/Flyway (`V1`–`V2`), `#3` Auth & RBAC, `#8` OSV Vulnerability Scanner |
| **Fatema Tuj Zohra** | `2207119` | `@kaberi-ftm` | `#4` Thymeleaf UI & Layout, `#5` Project CRUD & Reviewer Grants (`V3`), `#6` Embedded PMD Quality, `#13` Reports UI |
| **Md. Shahidur Rahman** | `2207103` | `@Shahidur8381` | `#7` GitHub REST & Snapshot Pipeline, `#9` Policy Engine & Report Persistence (`V4`–`V5`), `#10` Docker & CI/CD, `#14` Oracle VPS Deployment |

## Team Guides

- [Terminal setup and contribution workflow](docs/DEVELOPMENT.md)
- [Shared integration contracts](docs/INTEGRATION_CONTRACTS.md)
- [V4.0 engineering context](docs/DEVGUARD_CONTEXT.md)
- [Oracle VPS production deployment guide](docs/DEPLOYMENT_ORACLE_VPS.md)
