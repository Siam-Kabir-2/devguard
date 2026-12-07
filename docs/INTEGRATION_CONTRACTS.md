# DevGuard shared integration contracts

These are the V4.0 agreements for feature work after the foundation merges. The application provides the overview, health endpoint, starter profile, and Flyway migrations for identity and projects. Implement the remaining contracts in the owning issue and introduce interfaces, DTOs and tables when their first caller or consumer needs them.

## Module ownership

| Package under `com.devguard` | Owner and issue | Contract |
|---|---|---|
| `config`, `common`, `auth`, `user` | Siam, #1–#3 | Runtime configuration, shared errors, session identity, access control and user administration |
| `project` | Fatema, #5 | Canonical repository registration, project CRUD and access lookups |
| `pipeline` | Shawon, #7 | GitHub repository metadata, commit and source snapshots, and workflow evidence |
| `securityscan` | Siam, #8 | Supported Maven dependency evidence and OSV results |
| `qualityscan` | Fatema, #6 | PMD findings from the supplied Java source snapshot |
| `analysis`, `policy`, `report` | Shawon, #9 | Run lifecycle, evidence and report persistence, policy CRUD and assessment |
| Thymeleaf views and static assets | Fatema, #4 and #13 | Shared pages, projects, report and lifecycle views |
| Docker, CI and Oracle Cloud VPS | Shawon, #10 and #14 | Required build and test check, Compose verification and a separately implemented CI-gated VPS deployment |

Keep the existing `DevguardApplication` at the package root. Group controllers, services, repositories, DTOs and adapters within their owning feature. Use subpackages when a feature grows. MVC and REST call the same application services. A feature calls another feature's documented service or interface, with no direct access to its JPA repositories. Keep framework configuration and cross-cutting error handling small. Use constructor injection and concise transactions at the application service boundary. Upstream I/O and PMD run outside database transactions.

The identity service supplies an authenticated user ID and authorities. The project service resolves a project plus its ownership and reviewer grants for a given actor. Analysis consumes that authorization result before queueing a run. The report service rechecks the same project access when serving persisted runs and findings. Pass stable IDs and immutable values across these seams.

Use lower-case Java packages, PascalCase classes, camelCase methods, UPPER_SNAKE_CASE constants and snake_case database identifiers. Write direct code and extract abstractions for actual dependencies. Strategies normalize scanner results, adapters translate provider data, the analysis facade coordinates use cases, ordered rules evaluate policy, and after-commit events support audit where implemented.

## PostgreSQL and Flyway

Use PostgreSQL and Flyway with Hibernate schema validation. Use generated `BIGINT` identifiers for the core tables, Java `Long` at the persistence boundary and JSON numeric IDs. Store times as UTC instants. Use foreign keys and uniqueness to enforce identity, ownership and per-run cardinality.

| Table or group | Relationships and constraints |
|---|---|
| `roles`, `users`, `user_roles` | V1 seeds the unique role `code`. V2 stores a unique lowercase email without whitespace, an encoded password hash, an enabled flag, an optional display name, and UTC instants. `user_roles` joins users and roles many-to-many with a composite key and an index for role lookups. |
| `projects`, `project_reviewers` | A user owns many projects. Each project stores canonical GitHub owner/name and display metadata. A unique owner/canonical-repository pair prevents duplicates. A project and reviewer can be linked once. |
| `release_policies`, `project_policy_assignments` | Policies have explicit versions and validated thresholds. One active assignment per project references a policy. Each analysis captures the policy version and inputs when queued. |
| `analysis_runs`, `scan_results` | A project has many runs. Each run records requestor, status, commit SHA after resolution and timestamps. At most one active run per project, and one result per supported scan type per run. |
| `vulnerability_findings`, `quality_findings`, `pipeline_runs` | A scan result owns findings or workflow evidence. Store normalized evidence and a relative source path where relevant. |
| `release_reports`, `audit_events` | One immutable report per completed assessment. Audit events record actor, time, relevant IDs and safe details when implemented. |

Siam coordinates a single migration sequence under `src/main/resources/db/migration/`. V1 seeds roles, V2 adds users and their role grants under #2, and V3 adds projects and reviewer grants under #5. V3's foreign keys reference the identity rows from V2. Shawon owns V4 for policies and assignments and V5 for runs, evidence and reports. The five application tables through V3 leave the six-table criterion in #2 pending until the next feature migration is integrated.

Check Flyway history before migrating an existing environment. Preserve the checksums of applied files and confirm the next unused version with Siam. Verify a fresh isolated database and an upgrade from the prior schema using PostgreSQL and Hibernate validation. For a database at V1, Flyway can apply V2 followed by V3 in order. Investigate unexpected history before any recovery. Project archival preserves analysis history. [PostgreSQL verification](DEVELOPMENT.md#verify-with-postgresql)

## Identity, authorization and HTTP

Use server-side Spring Security sessions, BCrypt and CSRF checks for state-changing requests. The existing V1 role codes are `ADMIN`, `SELLER` and `BUYER`. Spring Security uses the corresponding `ROLE_` authorities. UI and documentation may call `SELLER` a developer and `BUYER` a reviewer. Public registration creates only a `SELLER`. Account administration handles role grants. Project administration handles reviewer grants. Authorization comes from the server principal and database relationships.

Sign-in accepts the email field from the existing UI and uses `UserAccountRepository.lookupByEmail` for normalized lookup. The authenticated principal exposes the numeric `users.id` as its name for the existing project actor resolver. The session contains only the account ID, authorities and revision. Current enabled status, roles and revision are checked before serving session-authenticated requests. The application suppresses PostgreSQL exception details and Hibernate value traces so a rejected write can report the constraint without exposing its row values. [Authentication and account administration](AUTHENTICATION.md)

- `ADMIN` manages users and policies and may access the authorized administrative scope. `SELLER` creates and manages owned projects and requests analysis for them. `BUYER` has read access to explicitly granted projects and their reports.
- Apply project ownership and grants when resolving nested analysis, report and finding IDs. Return the same `404` for missing and hidden resources, with `ANALYSIS_NOT_FOUND` for analysis status and `REPORT_NOT_FOUND` for report and finding reads. Return `403` for disallowed operations on visible resources.
- Use MVC for `/login`, `/register`, `/projects` and report pages. Use POST for logout and protect form and Fetch writes with CSRF. REST endpoints use `/api/v1` and return JSON rather than an HTML login redirect. Unauthenticated protected REST reads return `401`, and expired-session and authenticated CSRF failure behavior must be covered by controller tests.
- The initial REST areas are auth (`/auth/me`), users, projects, analysis, policies and reports. For example, `POST /api/v1/projects/{id}/analyses` returns `202` with the run ID and its `Location`. Fetch status from `GET /api/v1/analyses/{id}` and the published report from `GET /api/v1/analyses/{id}/report`. Coordinate HTML links and JSON field names before wiring views.

Use immutable request/response DTOs with Jakarta validation at the HTTP boundary. Map JPA entities and provider response models explicitly. Creation uses `201` with a `Location`, reads and documented updates use `200`, and successful deletion uses `204`. Use bounded pagination for lists and findings. Serialize time values as ISO-8601 UTC strings. For validation and domain errors, return a Spring `ProblemDetail` with `application/problem+json`, a stable `code`, and optional `fieldErrors` and `correlationId`.

| HTTP response | Shared fields |
|---|---|
| Current identity | `userId`, `authorities` |
| Project summary | `id`, `displayName`, canonical `repositoryUrl`, `ownerId` |
| Analysis status | `id`, `projectId`, `status`, `commitSha` once resolved, `requestedAt`, and applicable `startedAt`, `finishedAt` and `failureCode` |
| Published report | `id`, `analysisId`, `projectId`, `decision`, `commitSha`, `policyVersion`, `ruleResults`, `coverage` and `createdAt` |
| Paginated collection | `items`, zero-based `page`, `size` and `totalElements` |

```json
{
  "type": "about:blank",
  "title": "Validation failed",
  "status": 400,
  "code": "VALIDATION_FAILED",
  "fieldErrors": {"repositoryUrl": "Use a public GitHub repository URL."},
  "correlationId": "example-request-id"
}
```

Central REST advice and MVC error views convert validation, forbidden, not found, conflict, capacity and upstream failures to safe responses. Use `409` for duplicate or state conflicts and `429` for capacity/rate policy. Use `502` or `503` for appropriate upstream failures. Keep raw provider payloads, source text, passwords, tokens and stack traces out of responses and logs. Escape displayed evidence and preserve useful failure messages.

## Snapshot, scan and assessment contracts

1. The analysis facade authorizes the caller, records the policy snapshot and queues a run. Work starts after that transaction commits. A run transitions through `QUEUED`, `RUNNING`, then `COMPLETED` or `FAILED`. Reject a duplicate active run with `409`. Retry creates a new run.
2. The GitHub snapshot provider accepts a canonical public repository and requested or default ref, resolves a full immutable commit SHA, and exposes one bounded source workspace for dependency and quality scanning. Transport DTOs stay in `pipeline`. The orchestrator owns cleanup. All strategies use the same SHA, including Actions evidence.
3. `ScanContext` carries the run and project IDs, caller, canonical repository, ref, SHA, bounded workspace, policy snapshot and correlation ID. `AnalysisStrategy` declares its kind (`DEPENDENCY`, `QUALITY`, `PIPELINE`) and returns an `AnalysisResult` for that context. Results carry outcome (`SUCCESS`, `PARTIAL`, `UNSUPPORTED`, `FAILED`), bounded findings, coverage counts, tool/provider metadata, time range and safe failure code where applicable.
4. The release engine takes the persisted policy snapshot and normalized evidence for the same run and SHA. Each rule returns `PASS`, `FAIL` or `UNKNOWN` and a reason. A known fail means `NOT_READY`. Otherwise required unknown or incomplete evidence means `INCOMPLETE`. All required gates passing means `READY`. Save the decision, reasons, coverage, SHA and policy version in the immutable report. An orchestration failure can leave a failed run with a safe error and no published report.
5. The report read model exposes authorized lifecycle, decision, rule reasons, SHA, policy version, scanner versions, coverage, paged findings and safe workflow URLs. Fatema and Shawon agree the DTO fields before connecting the UI. Reports and run history preserve earlier evidence when policy changes.

| Adapter | Input and output |
|---|---|
| OSV (#8) | Parse direct root Maven dependencies using a secure XML reader and resolve exact versions within the [supported Maven metadata scope](DEPENDENCY_SCANNER.md#supported-maven-declarations). Report normalized dependency identity, advisory IDs, severity if known, and total/supported/unresolved lookup counts. Network failure, unsupported versions and partial coverage are explicit. |
| PMD (#6) | Analyze permitted Java files in the bounded snapshot using a pinned PMD and DevGuard ruleset. Report relative paths, rule identifiers, lines, priorities and processing failures. Empty or unsupported source and tool failures are explicit. |
| GitHub (#7) | Use fixed GitHub upstream hosts, resolve the commit and return workflow status, conclusion, run ID and URL for the same SHA. Pending or missing workflow evidence is unknown for a required gate. |

The standalone [dependency scanner](DEPENDENCY_SCANNER.md) consumes a snapshot root and full commit SHA, then returns immutable findings, coverage, outcome and safe reason codes. The analysis module will map this evidence to the shared `DEPENDENCY` strategy result once the common interfaces land. The documented handoff covers persistence and the fields needed by the report UI.

Scanned repositories are input data. Validate URLs and archive paths, limit size/time/concurrency, and use trusted parsers and tooling. Keep external credentials server-side. Avoid executing input builds, repository scripts or workflow code. Mock providers in required CI.

## Work order and handoffs

1. Merge #1 into `develop`. Siam starts #2 and confirms V2 and authentication contracts before #3. Fatema can start the shared Thymeleaf work in #4 alongside #2. Shawon owns #10 delivery follow-up and can start #7 with a small agreed snapshot contract.
2. Fatema integrates #5 after identity and ownership are available. Once #7's SHA, workspace and evidence contracts are agreed, Siam and Fatema can work on #8 and #6 in parallel with fixture-based adapter tests.
3. Shawon integrates #9 after the project and scan contracts stabilize. Fatema can prepare #13 against agreed fixture DTOs, then connect real authorized reports after #9. Coordinate migrations and contract edits before either branch merges.
4. Everyone contributes to #11 and #12. Minimum test contributions are Siam 7 unit / 4 integration, Fatema 7 / 3, and Shawon 6 / 3. Shawon can complete #14 after the Compose and CI delivery path in #10 and a reviewed, tested release candidate. Capture actual results for the course demo.
