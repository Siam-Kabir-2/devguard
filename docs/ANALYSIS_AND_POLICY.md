# Release Policies, Analysis Orchestration, and Reports (issues #9 & #11)

## Database Migrations (`V4` & `V5`)

- `V4__create_release_policies.sql`:
  - `release_policies`: versioned release thresholds (`max_critical_vulnerabilities`, `max_high_vulnerabilities`, `max_major_quality_issues`, `max_total_quality_issues`, `require_successful_ci`) with non-negative `CHECK` constraints and a seeded `Default Release Policy v1`. Updates deactivate the prior active version and insert a new immutable version row so historical runs stay reproducible.
  - `project_policy_assignments`: maps each `projects(id)` to its assigned `release_policies(id)`.
- `V5__create_analysis_and_reports.sql`:
  - `analysis_runs`: captures the policy snapshot at queue time, lifecycle status (`QUEUED`, `RUNNING`, `COMPLETED`, `PARTIAL`, `FAILED`), pinned `commit_sha`, and enforces at most one active (`QUEUED`/`RUNNING`) scan per project via `uq_analysis_runs_active_project`.
  - `scan_results`, `vulnerability_findings`, `quality_findings`, `pipeline_runs`: stores normalized evidence from OSV (`#8`), PMD (`#6`), and GitHub Actions (`#7`).
  - `release_reports`, `release_gate_results`: stores immutable `READY` / `NOT_READY` / `INCOMPLETE` assessments and ordered gate reasons.
  - `audit_events`: records post-commit lifecycle audit entries.

## Design Patterns

- **Facade (`AnalysisFacade`)**: enforces `ProjectService.resolveAccess`, snapshots policy, creates the `QUEUED` run in a short transaction, executes external snapshot/scanners outside transactions on a bounded `ThreadPoolTaskExecutor`, cleans up workspaces in `try-with-resources`, and recovers interrupted runs on startup.
- **Strategy (`AnalysisStrategy`)**: `DependencyAnalysisStrategy` (`#8`), `QualityAnalysisStrategy` (`#6`), and `PipelineAnalysisStrategy` (`#7`) normalize scanner outputs into `AnalysisResult` against a shared `ScanContext`.
- **Chain of Responsibility (`ReleaseGateRule` / `ReleasePolicyEvaluator`)**: evaluates `CriticalVulnerabilityGateRule` -> `HighVulnerabilityGateRule` -> `QualityGateRule` -> `PipelineCiGateRule` without short-circuiting so all evidence remains visible. Any `FAIL` produces `NOT_READY`; otherwise any `UNKNOWN` or incomplete required scan produces `INCOMPLETE`; only all `PASS` with complete evidence produces `READY`.
- **Observer (`AnalysisCompletedEvent` / `AuditEventListener`)**: writes `audit_events` in `AFTER_COMMIT` (`REQUIRES_NEW`) and isolates listener failures from persisted assessment data.

## REST Endpoints (`/api/v1`)

| Endpoint | Roles / Access | Behavior |
|---|---|---|
| `GET /api/v1/policies` | Authenticated (`ADMIN` can include inactive) | Paged policy list |
| `POST /api/v1/policies` | `ADMIN` | `201 Created` + `Location` |
| `GET /api/v1/policies/{id}` | Authenticated | `200 OK` |
| `PATCH /api/v1/policies/{id}` | `ADMIN` | Creates immutable next version |
| `DELETE /api/v1/policies/{id}` | `ADMIN` | `204 No Content` (deactivates non-default policy) |
| `GET /api/v1/projects/{id}/policy` | Visible project actor | Effective or explicit policy |
| `PUT /api/v1/projects/{id}/policy` | `ADMIN` or owner `SELLER` | Assigns active policy (`409` if archived) |
| `POST /api/v1/projects/{id}/analyses` | `ADMIN` or owner `SELLER` | `202 Accepted` + `Location` (`409` if active) |
| `GET /api/v1/projects/{id}/analyses` | Visible project actor | Paged scan history |
| `GET /api/v1/analyses/{id}` | Visible project actor | Run lifecycle status |
| `GET /api/v1/analyses/{id}/report` & `GET /api/v1/reports/{id}` | Visible project actor | Immutable release assessment |
| `GET /api/v1/analyses/{id}/{vulnerabilities,quality,workflows}` | Visible project actor | Paged normalized findings |

### Effective policy and revisions

An explicit project assignment follows the latest active revision of the assigned policy name. The assignment retains its original revision ID and assignment timestamp. Project policy reads and new scans share the same effective revision. When the assigned policy has no active revision, both requests return `409 ASSIGNED_POLICY_INACTIVE` until an active policy is assigned or the policy has an active revision again. Only projects without an explicit assignment use the default policy. To replace the current default, designate another active policy as default. A queued run keeps its captured policy ID and thresholds, and later revisions leave historical decisions and reports intact.

## UI Wiring (`DatabaseReportViewSource`)

`DatabaseReportViewSource` is the `@Primary` `ReportViewSource` (`!starter & !fixtures`). It checks project access for report and history reads and joins visible projects when selecting recent runs for the dashboard.

The dashboard shows OSV and PMD evidence for each authorized recent run. A complete OSV scan displays its saved finding count. Partial, unsupported, failed and pending results retain separate labels so coverage gaps cannot appear as clean scans. Follow the run link to see detailed evidence and coverage.
