# GitHub Snapshot and Workflow Monitoring (issue #7)

`com.devguard.pipeline` resolves public GitHub repositories to an immutable 40-character commit SHA, downloads a bounded source archive into a private scan workspace, and gathers GitHub Actions workflow evidence for that exact commit.

## Ports and Adapters

- `RepositorySnapshotProvider` (`GitHubSnapshotProvider`)
  - `fetchMetadata(GitHubRepository)`: queries `GET /repos/{owner}/{repo}`, rejects private or missing repositories, and returns canonical lowercase owner/repo identity and `defaultBranch`.
  - `fetchSnapshot(GitHubRepository, requestedBranch)`: resolves the requested or default branch via `GET /repos/{owner}/{repo}/commits/{ref}` to an exact 40-character `commitSha`, downloads `/repos/{owner}/{repo}/zipball/{sha}`, and extracts the archive into a unique directory strictly below `QualityProperties.effectiveAllowedRoot()` (`DEVGUARD_QUALITY_ALLOWED_ROOT`).
  - `RepositorySnapshot` implements `AutoCloseable` and deletes the temporary workspace without following symbolic links when closed.
- `PipelineStatusProvider` (`GitHubActionsAdapter`)
  - Queries `GET /repos/{owner}/{repo}/actions/runs?head_sha={sha}&per_page={max}`.
  - Filters returned runs strictly by `head_sha` so runs for other commits never satisfy the current scan.
  - Never throws on expected upstream errors or missing runs; maps results to `PipelineOutcome`:
    - `SUCCESS`: workflow evidence retrieved and all matching runs reached `completed` status (individual conclusions such as `success` or `failure` are preserved for the release policy gate).
    - `UNKNOWN`: no workflow runs exist for `commitSha`, or one or more runs are still queued/in progress (`NO_WORKFLOW_RUNS`, `WORKFLOW_IN_PROGRESS`).
    - `PARTIAL`: truncated beyond configured cap or mixed completed-failure and in-progress runs.
    - `FAILED`: invalid SHA, rate limit (`RATE_LIMITED`), timeout (`UPSTREAM_TIMEOUT`), or upstream failure (`UPSTREAM_UNAVAILABLE`, `INVALID_RESPONSE`).

## Untrusted Repository Safety Bounds

- Fixed upstream API origin `https://api.github.com`. Redirects are handled manually and only allow `https` to `api.github.com`, `codeload.github.com`, or `github.com`. Optional `GITHUB_TOKEN` (`devguard.github.token`) is sent only to `api.github.com` and never forwarded on redirects or logged.
- `BoundedZipExtractor` rejects path traversal (`..`, `.`), backslashes, null bytes, leading slashes, Windows drive prefixes, symbolic-link directories, excessive depth, excessive file count, and decompressed size limits.
- Neither repository source nor build scripts are executed.

## Configuration

| Property | Environment variable | Default |
|---|---|---|
| `devguard.github.token` | `GITHUB_TOKEN` (or `DEVGUARD_GITHUB_TOKEN`) | unset |
| `devguard.github.connect-timeout` | `DEVGUARD_GITHUB_CONNECT_TIMEOUT` | `5s` |
| `devguard.github.request-timeout` | `DEVGUARD_GITHUB_REQUEST_TIMEOUT` | `15s` |
| `devguard.github.archive-timeout` | `DEVGUARD_GITHUB_ARCHIVE_TIMEOUT` | `45s` |
| `devguard.github.max-archive-bytes` | `DEVGUARD_GITHUB_MAX_ARCHIVE_BYTES` | `26214400` (25 MiB) |
| `devguard.github.max-extracted-bytes` | `DEVGUARD_GITHUB_MAX_EXTRACTED_BYTES` | `52428800` (50 MiB) |
| `devguard.github.max-extracted-files` | `DEVGUARD_GITHUB_MAX_EXTRACTED_FILES` | `5000` |
| `devguard.github.max-path-depth` | `DEVGUARD_GITHUB_MAX_PATH_DEPTH` | `30` |
| `devguard.github.max-workflow-runs` | `DEVGUARD_GITHUB_MAX_WORKFLOW_RUNS` | `20` |

## Handoff for Analysis Orchestration (#9)

- Acquire one `RepositorySnapshot` per analysis run outside any database transaction, then pass `snapshot.workspaceRoot()` and `snapshot.commitSha()` to `#8` (`DependencyScanner.scan(...)`) and `snapshot.workspaceRoot()` to `#6` (`CodeQualityProvider.analyze(...)`).
- Pass the same `snapshot.commitSha()` to `PipelineStatusProvider.fetchWorkflowEvidence(...)`.
- Close the `RepositorySnapshot` in a `finally` block (or `try`-with-resources) so temporary files are always removed.
- Persist `PipelineEvidence` runs and outcomes against the analysis run in `V5`; treat `UNKNOWN`, `PARTIAL`, and `FAILED` conservatively when evaluating required CI gates.
