# Terminal development and onboarding

Use Codex, PowerShell, JDK 21, the Maven Wrapper, Git and GitHub CLI. PostgreSQL is required for the default application profile and database integration tests. Docker Compose is an alternative runtime and remains a course delivery requirement.

See [Authentication and account administration](AUTHENTICATION.md) for browser and API flows, first-admin provisioning, and the HTTPS session setting.

## Clone and configure the tools

Run the clone commands on your first setup. In an existing clone, change to its root and check the remote before editing.

```powershell
Set-Location D:\SEPM
git clone https://github.com/Siam-Kabir-2/devguard.git
Set-Location .\devguard
git remote -v
git status --short --branch
git config user.name
git config user.email
gh auth status --hostname github.com
```

Use your own Git identity and GitHub account. If authentication is missing, run `gh auth login --hostname github.com` and complete GitHub's sign-in flow. Keep credentials in the configured credential store.

In a fresh PowerShell session, point the tool variables at directories on your development drive. In this example, extract a portable JDK 21 into `D:\DevGuardTools\jdk-21` or substitute the path to your existing JDK 21 installation.

```powershell
$devGuardTools = 'D:\DevGuardTools'
$env:JAVA_HOME = Join-Path $devGuardTools 'jdk-21'
$env:Path = "$(Join-Path $env:JAVA_HOME 'bin');$env:Path"
$env:MAVEN_USER_HOME = Join-Path $devGuardTools 'maven'
$devGuardMavenRepo = Join-Path $env:MAVEN_USER_HOME 'repository'
$devGuardTemp = Join-Path $devGuardTools 'tmp'
$devGuardJavaUser = Join-Path $devGuardTools 'java-user'
New-Item -ItemType Directory -Force -Path $env:MAVEN_USER_HOME,$devGuardTemp,$devGuardJavaUser | Out-Null
$env:TEMP = $devGuardTemp
$env:TMP = $devGuardTemp
$env:TMPDIR = $devGuardTemp
$env:MAVEN_OPTS = "-Dmaven.repo.local=$devGuardMavenRepo"
$env:JAVA_TOOL_OPTIONS = "-Djava.io.tmpdir=$devGuardTemp -Duser.home=$devGuardJavaUser"

java -version
javac -version
.\mvnw.cmd -v
```

Use an unspaced path for the example JVM flags, or quote paths with spaces appropriately. These settings apply to the current shell. Repeat them in any new build shell. The wrapper puts its distribution under `MAVEN_USER_HOME`, and Maven writes the project artifact and reports under the checkout's `target/`.

## Build, test and run

```powershell
.\mvnw.cmd clean test
.\mvnw.cmd '-Dtest=DevguardApplicationTests' test
.\mvnw.cmd '-Dspring-boot.run.profiles=starter' spring-boot:run
```

The starter covers the overview, stylesheets and health without PostgreSQL. From another PowerShell session, use `Invoke-RestMethod http://localhost:8080/actuator/health`. Stop the foreground application with Ctrl+C. After a build, you can also run `java -jar target/devguard-0.0.1-SNAPSHOT.jar --spring.profiles.active=starter`.

On macOS or Linux, use the same goals with `./mvnw`. `test` runs the Surefire suite, including the starter smoke tests. `verify` also runs the PostgreSQL integration suite described below. The course minimum is 20 meaningful unit tests and 10 controller integration tests. Count the database integration suite separately from controller tests.

## Local PostgreSQL from PowerShell

Use an existing PostgreSQL installation if available. To start a separate local instance from portable PostgreSQL binaries, set the binary path and choose a new data directory and unused loopback port. Run `initdb` once for a fresh directory. It prompts for a local password.

```powershell
$devGuardPgBin = 'D:\DevGuardTools\postgresql\bin'
$devGuardPgRoot = 'D:\DevGuardTools\devguard-postgres'
$devGuardPgData = Join-Path $devGuardPgRoot 'data'
$devGuardPgPort = 55432
New-Item -ItemType Directory -Force -Path $devGuardPgRoot | Out-Null

& "$devGuardPgBin\initdb.exe" -D $devGuardPgData -U devguard -W --auth=scram-sha-256 --encoding=UTF8
& "$devGuardPgBin\pg_ctl.exe" -D $devGuardPgData -l (Join-Path $devGuardPgRoot 'postgres.log') -o "-h 127.0.0.1 -p $devGuardPgPort" -w start
& "$devGuardPgBin\createdb.exe" -h 127.0.0.1 -p $devGuardPgPort -U devguard -W devguard
```

On later sessions, run only the start command. Before starting the app against an existing database, check `SELECT to_regclass('public.flyway_schema_history')`. If the table exists, inspect installed versions, checksums and success flags. A database at V1 can migrate to V2 and V3 in order. Investigate unexpected history before startup. Keep applied SQL files immutable and use a new migration for a follow-up change. [Migration contract](INTEGRATION_CONTRACTS.md#postgresql-and-flyway)

Use the same local JDBC values for the default profile from the repository root. `Read-Host -MaskInput` requires PowerShell 7.2 or newer.

```powershell
$env:SPRING_PROFILES_ACTIVE = 'default'
$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://127.0.0.1:$devGuardPgPort/devguard"
$env:SPRING_DATASOURCE_USERNAME = 'devguard'
$env:SPRING_DATASOURCE_PASSWORD = Read-Host -MaskInput 'Local PostgreSQL password'

try {
  .\mvnw.cmd spring-boot:run
} finally {
  Remove-Item Env:SPRING_DATASOURCE_PASSWORD
}
```

While the app is running, check health in a second shell. Set `$devGuardPgBin` and `$devGuardPgPort` in that shell as above, then inspect the migration and seed data.

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
& "$devGuardPgBin\psql.exe" -h 127.0.0.1 -p $devGuardPgPort -U devguard -W -d devguard -c 'SELECT version, success FROM flyway_schema_history ORDER BY installed_rank;'
& "$devGuardPgBin\psql.exe" -h 127.0.0.1 -p $devGuardPgPort -U devguard -W -d devguard -c 'SELECT code FROM roles ORDER BY code;'
```

After stopping the application, stop your own local cluster from the shell where `$devGuardPgData` is set.

```powershell
& "$devGuardPgBin\pg_ctl.exe" -D $devGuardPgData -w -m fast stop
```

For Compose, copy `.env.example` to `.env` and set a private PostgreSQL password. Run `docker compose config --quiet`, then `docker compose up --build`, `docker compose ps`, and `docker compose down` when finished. Compose uses its own PostgreSQL volume and an internal database hostname. The host application uses the JDBC variables shown above. Configure Docker's storage separately if its images and volumes must live on D:. Preserve database volumes and take backups before any destructive migration or reset.

## Production deployment handoff

Shawon owns the Oracle Cloud VPS deployment in [Issue #14](https://github.com/Siam-Kabir-2/devguard/issues/14). The release workflow runs the required `build-and-test` check for PRs and pushes to `develop` and `main`. Deploy the specific release commit only after its `main` build passes.

- Terminate HTTPS at Nginx. Keep the app reachable only from the reverse proxy and keep PostgreSQL on a private interface or container network.
- Configure Nginx to set the original host and HTTPS scheme and replace client-supplied forwarding headers. Enable Spring Boot's forwarded-header processing in the VPS environment once the proxy boundary enforces this. Set `DEVGUARD_SESSION_COOKIE_SECURE=true` and verify login redirects and session cookies through the public URL.
- Run the default PostgreSQL-backed profile with credentials supplied by the VPS runtime. Keep PostgreSQL data in a persistent volume, back it up, and verify Flyway startup and data retention after a restart.

For deployment acceptance, record the deployed commit SHA, public HTTPS URL, health check, and a successful login, project scan, and stored report.

## Verify with PostgreSQL

Run full verification with a disposable PostgreSQL 17 instance on loopback. Use the local PostgreSQL steps above with a separate data directory and port, and create a database named `devguard_test` instead of `devguard`. The test user needs permission to create schemas. The test schemas live for the lifetime of the disposable database.

```powershell
$env:DEVGUARD_TEST_DB_URL = "jdbc:postgresql://127.0.0.1:$devGuardPgPort/devguard_test"
$env:DEVGUARD_TEST_DB_USER = 'devguard'
$env:DEVGUARD_TEST_DB_PASSWORD = Read-Host -MaskInput 'PostgreSQL test password'
try {
  .\mvnw.cmd clean verify
} finally {
  Remove-Item Env:DEVGUARD_TEST_DB_PASSWORD
}
```

Failsafe executes the PostgreSQL `*IT` suites during `verify` and fails when the test database is unavailable. The suites cover migrations, identity persistence, project relationships, real HTTP authentication flows, and concurrent account writes. Check `target/surefire-reports/` and `target/failsafe-reports/` for results. The required `build-and-test` job uses a disposable PostgreSQL service on loopback and checks that both suites executed with zero skips.

## Feature branches and pull requests

1. Check the live issue scope and acceptance criteria, and read the [shared contracts](INTEGRATION_CONTRACTS.md). Begin after the foundation is merged into `develop`. Keep branch changes focused on your issue.
2. Check for a clean tree, fetch, then update your local `develop` by fast-forward. From a fresh clone without local `develop`, use `git switch --track origin/develop`.

   ```powershell
   git status --short --branch
   git fetch origin
   git switch develop
   git merge --ff-only origin/develop
   git switch -c feature/8-osv-scanner
   ```

3. Run wrapper verification, then review, stage and commit exact paths. The paths and issue below are examples for Siam's OSV task. Use files that actually changed on your branch.

   ```powershell
   .\mvnw.cmd clean verify
   git diff --check
   git add -- src/main/java/com/devguard/securityscan src/test/java/com/devguard/securityscan
   git diff --cached --check
   git diff --cached
   git commit -m 'feat(securityscan): analyze supported Maven dependencies' -m 'Refs #8'
   git push -u origin feature/8-osv-scanner
   gh pr create --base develop --fill
   gh pr status
   ```

4. Include purpose, issue reference, tested commands and counts, schema or contract changes, and rollback notes in the PR. Use `Refs #N` on develop PRs. Use `Closes #N` only when the default-branch merge completes the issue. Run `gh pr checks <number> --watch` with the actual PR number. Reviewers check acceptance tests, authorization, schema compatibility and scope.
5. If `develop` advances, finish or safely preserve pending edits first, then run `git fetch origin` and `git merge origin/develop` from your feature branch. Use `git status` and `git diff --name-only --diff-filter=U` to locate conflicts. Coordinate shared changes with the owning teammate. Preserve both sides' intended behavior, verify before the merge commit, and push the feature branch. For a merge you need to abandon, `git merge --abort` is appropriate when the pre-merge worktree was clean.

Both protected branches require a PR, current base and a passing GitHub Actions `build-and-test`. Contributors need one approving teammate review. Repository administrators may merge through the PR-only review exception after the mandatory check passes. Record actual teammate reviews as course evidence. Use an ordinary merge for the foundation PR to preserve its individual commits. Release through a `develop` → `main` PR and CI-gated deployment when Shawon's delivery issues are complete.

## Optional IntelliJ IDEA or VS Code

If you already use IntelliJ IDEA, open the root `pom.xml` as a Maven project. Set the Project SDK and Maven importer/runner to Java 21 and select the Maven Wrapper. In VS Code, open the repository root. If Java tooling is already available, select JDK 21 for the project. The terminal wrapper commands work in both editors. Keep local IDE metadata and credentials out of Git.
