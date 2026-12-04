# PMD code quality scan (issue #6)

`com.devguard.qualityscan` analyses the Java files of a bounded source snapshot with a pinned, embedded PMD and the DevGuard-owned rule set. It is a static quality signal. It is not a security analysis and a clean result does not prove the code is good.

## How it works

1. `WorkspaceInspector` checks that the workspace is a real directory strictly below the allowed root, then walks it without following symbolic links and picks regular `.java` files within the limits.
2. `EmbeddedPmdRunner` runs PMD inside the application JVM (no CLI, no process, no shell) with `rulesets/devguard/java.xml`. Rules from the analysed repository are never loaded and nothing in it is compiled or executed.
3. `PmdCodeQualityProvider` applies a timeout, converts paths to workspace-relative form, cleans messages, sorts and bounds findings, and returns a `QualityScanResult`.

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

At most 50,000 directory entries are visited. The workspace must be below the allowed root, and the root itself is rejected, so PMD never reads arbitrary local paths. The pipeline should create scan workspaces under that root.

## Outcomes

| Outcome | `failureCode` | Meaning |
|---|---|---|
| `SUCCESS` | none | Every Java file found was analysed. Zero findings is a real "no findings" |
| `PARTIAL` | `QUALITY_PARTIAL_COVERAGE` | Some files were skipped (size or count limits), failed to parse, or the tree was not fully visited. Findings are valid but coverage is incomplete |
| `UNSUPPORTED` | `QUALITY_NO_JAVA_SOURCE` | No `.java` files in the snapshot |
| `FAILED` | `QUALITY_WORKSPACE_INVALID` | Workspace missing, not a directory, or outside the allowed root |
| `FAILED` | `QUALITY_LIMITS_EXCEEDED` | Java files exist but none fit the limits |
| `FAILED` | `QUALITY_TIMEOUT` | PMD exceeded the timeout; the run is abandoned |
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
- Run scans one at a time or with a small bound. A timed-out PMD thread cannot be force-killed, so the provider abandons it and starts a fresh worker.

## Docker and hosting

PMD is a normal Maven dependency, so no extra runtime is installed in the image. Embedded PMD shares the application heap, so keep the caps conservative on small hosts and set a JVM heap limit in the image. Test with a representative repository on the target plan.

## Verify locally

```powershell
.\mvnw.cmd -Dtest=PmdFixtureTest test
.\mvnw.cmd clean verify
```
