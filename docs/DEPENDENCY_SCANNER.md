# Maven dependency scanning with OSV

## Scanner entry point

`DependencyScanner.scan(snapshotRoot, commitSha)` returns immutable `DependencyScanResult` evidence for a supplied commit. Construct it with `MavenPomDependencyReader` and a reusable `OsvHttpAdapter` through the `VulnerabilityProvider` interface. The caller supplies a finished, private snapshot and its full commit SHA. The scanner reads the root `pom.xml` and carries that SHA into its result. Snapshot creation, validation of the SHA against the source, and cleanup belong to the caller.

## Supported Maven declarations

- The parser reads direct root `project/dependencies/dependency` entries in the Maven 4.0.0 namespace or without a namespace. Supported entries use literal `groupId` and `artifactId`, an exact version, a default or explicit `jar` type, and compile, provided, runtime or test scope. Classifiers, custom artifact types, and system paths are unresolved.
- A declared dependency version takes precedence. When the version is omitted, the resolver looks for the matching entry in root `dependencyManagement`, then in supported Spring Boot parent metadata. The resolver expands bounded references to plain POM properties. Root properties override inherited Spring Boot properties.
- For an exact `org.springframework.boot:spring-boot-starter-parent` version with a default or empty `relativePath`, the reader can fetch the same-version `spring-boot-dependencies` POM from Maven Central's fixed HTTPS host. It makes at most one request per scan, disables redirects, and caps the response at 512 KiB with a five-second deadline. A BOM must declare the expected coordinates. Unavailable or unusable metadata leaves the affected versions unresolved.
- Arbitrary parents, local parent paths, imported BOMs, profile activation, Maven runtime expressions, ranges, dynamic versions and snapshots remain outside this resolver. Root BOM imports or expressions in managed artifact identities or scopes block fallback to inherited managed versions. Child modules and profile dependency declarations, management, or properties count as coverage exclusions. Transitive dependencies and inherited dependency declarations are outside the scan's defined scope.
- Declaration evidence retains the POM line, declared version, scope, type, classifier, and the unresolved reason when applicable. OSV queries use the resolved exact version. Duplicate coordinates share one lookup. Distinct versions of the same artifact remain distinct.
- The reader opens only a regular root POM inside the supplied snapshot. Each XML document has a 512 KiB and 32-level limit, with separate caps of 500 direct and 2,000 managed declarations. DTDs, external entities, external schemas and XInclude are disabled. The scanner evaluates this metadata subset without executing Maven, plugins, or repository code.

## OSV behavior and coverage

Production requests use `https://api.osv.dev` with redirects disabled. `POST /v1/querybatch` sends the Maven package name and version. Each result belongs to the input query at the same index. Follow-up pages carry their own query's opaque token. The adapter rejects malformed or repeated tokens, results that cannot be mapped to the batch, and inconsistent advisory revisions. `GET /v1/vulns/{id}` retrieves each uniquely seen advisory once per run, apart from retries. Published withdrawals are counted separately and omitted from active findings.

When a batch hit includes `modified`, the detail revision must match it exactly or match after truncating the detail to microseconds. For example, the batch revision `2026-09-10T03:50:19.619589Z` is compatible with the detail revision `2026-09-10T03:50:19.619589743Z`. An adjacent microsecond, a differing full-precision batch revision, or a missing detail revision still leaves the lookup incomplete with `OSV_INVALID_RESPONSE`.

The default adapter allows up to 40 coordinates per batch, eight pages per coordinate, 64 distinct advisory details, 96 HTTP attempts and 1,000 normalized findings per run. Responses are capped at 512 KiB each and 8 MiB in total. The connect timeout is three seconds, the deadline per request is five seconds including the response body, and each lookup run has a 30-second HTTP budget. It retries transient I/O, timeouts, 429 and selected 5xx responses up to three attempts, bounded by that budget. A valid `Retry-After` for 429 or 503 takes precedence when there is time to wait.

Findings include the matched Maven coordinate, advisory ID, aliases, summary when supplied, affected versions and ranges, published fixed version events for the matching package, and validated HTTPS references. Ancillary lists are bounded. Fixed versions are advisory data. Links are display data and never fetched by the scanner. The caller should escape all provider text when rendering it.

Severity prefers a valid matching-package CVSS base vector over an advisory-wide one. The pinned calculator scores CVSS 3.0, 3.1 and 4.0 base vectors. The normalized finding retains the selected vector, scoring version and source. An explicit GitHub Advisory Database severity label can supply a level without a numeric score. Unsupported or invalid vectors, including CVSS 2.0 and vectors with additional metric groups, cannot supply a calculated score. If there is no usable severity, the result is `UNKNOWN`.

| Outcome | Interpretation |
| --- | --- |
| `SUCCESS` | All eligible lookups were completed within the stated root POM scope. An empty findings list means no active known advisory matches were returned for those coordinates. |
| `PARTIAL` | At least one coordinate was completed or a finding was confirmed, and some coverage is missing. Retain confirmed findings for policy evaluation and reporting. |
| `UNSUPPORTED` | No root POM or no eligible dependency coordinate. |
| `FAILED` | A fatal input failure or no usable OSV lookup evidence. |

`directDeclarations` and `unresolvedDeclarations` count declarations, including duplicates. `supportedCoordinates` counts unique eligible package/version pairs. `checkedCoordinates` counts pairs whose pages and advisory lookups all completed. An unknown severity is independent of lookup coverage and should leave a severity-dependent gate unknown unless a known finding already breaches the threshold.

## Integration handoff

| Owner | Handoff |
| --- | --- |
| Shawon, #7 | Provide the immutable SHA and private bounded snapshot. Pass that root and SHA into the scanner without re-resolving the ref. |
| Shawon, #9 | Adapt `DependencyScanResult` to the shared `DEPENDENCY` strategy result after `AnalysisStrategy` and `ScanContext` land. Persist coverage, reason codes, and findings against the same run and SHA through the shared result service. Confirm the V5 finding columns and uniqueness by scan result, package, version and OSV ID before changing migrations. Evaluate known failures before incomplete evidence. Keep the lookup outside the transaction. |
| Fatema, #13 | Consume the shared paged finding DTO. Show coverage and exclusions with the commit SHA. Render unknown severity separately from zero, and show published fixes and links when available. |

The analysis and report modules own route authorization via `ProjectService.resolveAccess`. The remaining Issue #8 checks are persisting and reloading same-run evidence in PostgreSQL, exercising authorized analysis and report access, and displaying severity and coverage through the report UI. V1–V3, plus the reserved V4 and V5 sequence, are unchanged by the scanner.

Run **Maven verify** from the repository root. The scanner tests use deterministic fixtures and a local HTTP stub. The existing PostgreSQL suites still run through Failsafe. See the [development guide](DEVELOPMENT.md#verify-with-postgresql).
