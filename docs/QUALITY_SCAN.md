# PMD code quality scan (issue #6)

`com.devguard.qualityscan` analyses the Java files of a bounded source snapshot with a pinned, embedded PMD and the DevGuard-owned rule set. It is a static quality signal. It is not a security analysis and a clean result does not prove the code is good.

## How it works

1. `WorkspaceInspector` checks that the workspace is a real directory strictly below the allowed root, then walks it without following symbolic links and picks regular `.java` files within the limits.
2. `EmbeddedPmdRunner` runs PMD inside the application JVM (no CLI, no process, no shell) with `rulesets/devguard/java.xml`. Rules from the analysed repository are never loaded and nothing in it is compiled or executed.
3. `PmdCodeQualityProvider` runs PMD on a small bounded worker pool with a timeout, converts paths to workspace-relative form, cleans messages, sorts and bounds findings, and returns a `QualityScanResult`.

PMD pinned in `pom.xml` as `pmd.version` (7.29.0). If that version does not resolve, use a 7.x release that exists on Maven Central; only `EmbeddedPmdRunner` touches PMD types.

## Limits

Set with application properties or environment variables.

| Property | Environment variable | Default |
|---|---|---|
| `devguard.quality.allowed-root` | `DEVGUARD_QUALITY_ALLOWED_ROOT` | system temp directory |
| `devguard.quality.max-files` | `DEVGUARD_QUALITY_MAX_FILES` | 2000 |
| `devguard.quality.max-file-bytes` | `DEVGUARD_QUALITY_MAX_FILE_BYTES` | 524288 |
| `devguard.quality.max-total-bytes` | `DEVGUARD_QUALITY_MAX_TOTAL_BYTES` | 20971520 |
| `devguard.quality.max-depth` | `DEVGUARD_QUALITY_MAX_DEPTH` | 30 |
| `devguard.quality.timeout` | `DEVGUARD_QUALITY_TIMEOUT` | 60s |
| `devguard.quality.max-findings` | `DEVGUARD_QUALITY_MAX_FINDINGS` | 500 |
| `devguard.quality.worker.max-active` | `DEVGUARD_QUALITY_WORKER_MAX_ACTIVE` | 1 |
| `devguard.quality.worker.max-pending` | `DEVGUARD_QUALITY_WORKER_MAX_PENDING` | 2 |

At most 50,000 directory entries are visited. The workspace must be below the allowed root, and the root itself is rejected, so PMD never reads arbitrary local paths. The pipeline should create scan workspaces under that root.

## Outcomes

| Outcome | `failureCode` | Meaning |
|---|---|---|
| `SUCCESS` | none | Every Java file found was analysed. Zero findings is a real "no findings" |
| `PARTIAL` | `QUALITY_PARTIAL_COVERAGE` | Some files were skipped (size or count limits), failed to parse, or the tree was not fully visited. Findings are valid but coverage is incomplete |
| `UNSUPPORTED` | `QUALITY_NO_JAVA_SOURCE` | No `.java` files in the snapshot |
| `FAILED` | `QUALITY_WORKSPACE_INVALID` | Workspace missing, not a directory, or outside the allowed root |
| `FAILED` | `QUALITY_LIMITS_EXCEEDED` | Java files exist but none fit the limits |
| `FAILED` | `QUALITY_TIMEOUT` | The scan did not finish within the timeout (queue wait plus run time); its result is discarded even if the worker finishes later |
| `FAILED` | `QUALITY_BUSY` | All workers are occupied and the queue is full, or the service is shutting down. Nothing was run; try again later |
| `FAILED` | `QUALITY_INTERRUPTED` | The calling thread was interrupted |
| `FAILED` | `QUALITY_TOOL_ERROR` | PMD threw an error; the message is not returned because it may quote source |

Failure codes are safe to show and store. Tool output never appears in a result.

## Finding shape

`QualityFinding(path, ruleId, line, priority, message)`: `path` is relative to the workspace with `/` separators, `ruleId` is the PMD rule name, `priority` is PMD's 1 (highest) to 5, `message` is a single line of at most 300 characters. Messages are plain text and templates must render them with `th:text`. Whole source files are never stored.

`QualityCoverage` has `javaFilesFound`, `filesAnalyzed`, `filesSkipped`, `processingErrors`, `totalFindings` and `findingsTruncated`. `totalFindings` always counts every violation. Findings are sorted by priority, then path, then line, so when the list is truncated the highest-priority findings are kept.

## Rule set

`rulesets/devguard/java.xml` (version 1): UnusedLocalVariable, UnusedPrivateField, UnusedPrivateMethod, UnusedFormalParameter, AvoidReassigningParameters, EmptyCatchBlock, AvoidBranchingStatementAsLastInLoop, ReturnEmptyCollectionRatherThanNull, SimplifyBooleanReturns, HardCodedCryptoKey. Changing the rules changes results, so bump the version in the file and in `PmdCodeQualityProvider.RULESET`.

## Handoff for the analysis owner (#9)

- Inject `CodeQualityProvider` and call `analyze(workspace)` from the quality strategy. It never throws for expected problems.
- Map `outcome`, `findings`, `coverage`, `tool` (name, version, ruleset), `startedAt`, `finishedAt` and `failureCode` onto the shared analysis result. Persist findings in `quality_findings` outside any database transaction.
- For the "major findings" gate count `priority <= 2` in `findings` and use `coverage.totalFindings` for the overall count. Because findings are sorted by priority, a truncated list still contains every high-priority finding unless there are more than `max-findings` of them, which already exceeds any sensible threshold.
- Treat `PARTIAL`, `UNSUPPORTED` and `FAILED` as incomplete evidence. They must never become a green gate.
- Treat `QUALITY_BUSY` as retryable. It also appears while a timed-out scan's thread is still running, because that thread still holds a worker slot (see below).

## Worker lifecycle and timeouts

PMD runs on a fixed pool of daemon threads (`worker.max-active`, default 1) behind a bounded queue (`worker.max-pending`, default 2). At most `max-active + max-pending` scans exist at once; any further scan is answered immediately with `QUALITY_BUSY`. No thread or executor is ever added to make room.

- **A timeout is not a stop.** Java cannot force a running thread to stop. The provider calls `interrupt()` on the worker as a request, and PMD may ignore it. A timed-out scan therefore keeps its worker slot until its thread really returns, and repeated timeouts cannot pile up background threads: the next scans wait in the bounded queue or get `QUALITY_BUSY`.
- **Admission before inspection.** A scan needs a permit before the workspace is read. A caller that would get `QUALITY_BUSY` never touches the filesystem, and at most `max-active + max-pending` callers walk workspaces at once. The permit is held during inspection, so slow inspection also counts against capacity. A workspace problem reported while the service is saturated therefore shows as `QUALITY_BUSY`, not `QUALITY_WORKSPACE_INVALID`.
- **No late results.** Each scan has a ticket that decides once whether its result is delivered. After a timeout the ticket is abandoned, so a result that arrives later is dropped (counted, never published) and cannot reach the same or a later caller.
- **Queued scans** that time out are removed from the queue and free their slot at once. At shutdown, queued scans are answered with `QUALITY_BUSY` and running workers are interrupted; a worker that ignores this is logged and left to finish (its thread is a daemon).
- **Workspaces.** The provider never deletes a workspace. After a timeout the pipeline may delete it; a still-running PMD thread then fails on missing files and its result is discarded anyway.
- If a hard stop is ever required (for example PMD running away on hostile input), the next step would be running PMD in a separate process that can be killed. That is deliberately not done now because the file, size and time bounds above keep the risk small.

## Not done yet (tracked in issue #6)

- Persisting `QualityScanResult` and its findings in PostgreSQL. The tables belong with the analysis migrations (#9); the provider only returns the result.
- Showing the stored findings on the dashboard. The report page already renders them once a `ReportViewSource` supplies them.

## Docker and hosting

PMD is a normal Maven dependency, so no extra runtime is installed in the image. Embedded PMD shares the application heap, so keep the caps conservative on small hosts and set a JVM heap limit in the image. Test with a representative repository on the target plan.

## Verify locally

```powershell
.\mvnw.cmd -Dtest=PmdFixtureTest test
.\mvnw.cmd clean verify
```
