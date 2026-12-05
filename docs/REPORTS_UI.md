# Reports UI (issue #13)

Read-only screens for scan results. They render data supplied through `ReportViewSource`; they never run scans or evaluate gates themselves.

## Routes

| Route | Purpose | Access |
|---|---|---|
| `GET /analyses/{id}/report` | One scan: status, commit SHA, decision, gate results, OSV / PMD / Actions tabs | signed in; the source decides visibility |
| `GET /projects/{id}/analyses?page=0` | Scan history of a project, 10 per page | signed in; unknown or hidden projects show 404 |
| `GET /dashboard` | Real project count, recent projects, recent scans and decision counts | signed in |

The JSON endpoints the UI calls are owned by the analysis feature (#9):

| Call | Used for | What the UI reads |
|---|---|---|
| `GET /api/v1/analyses/{id}` | polling while QUEUED or RUNNING | `status` (or `state`); `COMPLETED`, `PARTIAL` or `FAILED` stops polling and reloads the page |
| `POST /api/v1/projects/{id}/analyses` | "Run scan" buttons | `Location` header or `id` / `analysisId` in the body; errors via `code` (`ANALYSIS_ALREADY_ACTIVE` gives a friendly message) |

If your JSON uses different field names, change only `static/js/analysis-status.js`.

## What the page guarantees

- **Unknown is never green.** `ReportView` downgrades READY to INCOMPLETE unless the scan is COMPLETED, there is at least one gate, every gate is PASS, and all three scanner sections are COMPLETE. QUEUED, RUNNING and FAILED scans have no decision at all. Summaries (history, dashboard) never show READY for a PARTIAL scan.
- **Missing is not zero.** A scanner section is `COMPLETE`, `PARTIAL` or `UNAVAILABLE`. "No findings" is printed only for a COMPLETE section. An UNAVAILABLE section shows "was not evaluated", never a count.
- **Status is explicit.** QUEUED and RUNNING show a progress note and poll; PARTIAL shows a warning; FAILED shows a safe message and no tabs.
- **Text is escaped.** Every scanner string is rendered with `th:text`. External links go through `SafeLinks`: https only, no credentials or ports, and only github.com, osv.dev, nvd.nist.gov and cve.org (and their subdomains). Anything else is plain text.
- **Actions follow permission.** "Run scan" / "Run scan again" appear only when `canStartScan` is true and the scan is not active. Writes use `fetch` with the CSRF header from the page meta tags.

## What Shawon (#9) needs to provide

Implement `ReportViewSource` and mark the class `@Primary` (or delete `EmptyReportViewSource`):

```java
Optional<ReportView> findReport(ProjectActor actor, long analysisId);
Optional<ProjectScans> findProjectScans(ProjectActor actor, long projectId, int page, int size);
List<AnalysisSummary> recentAnalyses(ProjectActor actor, int limit);
```

- Check access with `ProjectService.resolveAccess(actor, projectId)`. Return `Optional.empty()` for anything the actor may not see.
- `canStartScan` = project manageable by the actor and not archived.
- Map the stored report onto the view models in `com.devguard.reportview`:
  - `ReportView`: ids, `repositoryUrl` (canonical `https://github.com/owner/repo`), `status`, requested `decision`, 40-character `commitSha`, `policyLabel`, times, `failureMessage` (safe text only), `gates`, and one `EvidenceSection` per scanner.
  - Gates: `GateResult(id, label, PASS|FAIL|UNKNOWN, reason)`.
  - OSV: `VulnerabilityView`. PMD: reuse `QualityFinding` from `qualityscan`, with `QualityScanResult.coverage` mapped to the section state (`SUCCESS` to COMPLETE, `PARTIAL` to PARTIAL, `UNSUPPORTED` / `FAILED` to UNAVAILABLE). Actions: `WorkflowRunView`.
- Findings lists are already bounded by the scanners. If you need paging inside a tab, add a findings endpoint and a source method; the tabs currently show up to the bounded list with "Showing X of Y".

## Sample data and running it

The `fixtures` profile adds `FixtureReportViewSource` with eight scans for project 1 (ready, not ready, incomplete, partial, running, queued, failed, and one with hostile text) and labels every page "Sample data". It has no authentication of its own, so run it with a database and a signed-in user, for example:

```powershell
.\mvnw.cmd '-Dspring-boot.run.profiles=fixtures' spring-boot:run
```

Then open `/projects/1/analyses` and `/analyses/1/report` to `/analyses/8/report`. The tests use the `starter,fixtures` profiles and need no database.

## Before the demo

Replace the fixtures with the real source, rerun `.\mvnw.cmd clean verify`, and take screenshots of one READY, one NOT_READY, one INCOMPLETE and one running scan for the README.
