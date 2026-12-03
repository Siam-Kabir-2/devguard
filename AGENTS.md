# AGENTS.md — DevGuard repository instructions

Read `docs/DEVGUARD_CONTEXT.md` before planning or editing any DevGuard task. It is the detailed V4.0 engineering specification. Use `README.md` and `docs/DEVELOPMENT.md` for terminal setup, and `docs/INTEGRATION_CONTRACTS.md` for shared feature contracts. If the specification conflicts with a teacher-approved requirement or working code, document and resolve the discrepancy deliberately.

## Non-negotiable project rules
- CSE 3220 Software Engineering Lab; exactly 3 members. Prioritize professional delivery, meaningful design patterns, SOLID, access control, test coverage, Git evidence and a working deployment over feature breadth.
- Java 21, Spring Boot, Maven Wrapper, Thymeleaf, Bootstrap 5.3, custom CSS, vanilla JavaScript, Spring Security/BCrypt, PostgreSQL/JPA/Flyway, OSV, PMD and GitHub REST API. No React, Vite, Tailwind, Node build, microservices, second frontend, or arbitrary framework replacement.
- Use Codex and PowerShell for development and verification, with Java 21, the Maven Wrapper, Git and GitHub CLI. Keep **one Maven application at the Git root** with `pom.xml`, both wrapper scripts, `.mvn/wrapper/`, and standard `src/main` and `src/test` directories under `com.devguard`. IntelliJ IDEA and VS Code are optional. Keep project files, JDKs, caches and build output on the selected development drive where possible.
- Package by feature; controllers use services, services use domain contracts/repositories/adapters. MVC and REST share services. DTOs at HTTP boundary; constructor injection, Jakarta validation, narrow transaction boundaries, centralized error handling. No unnecessary abstractions or empty placeholder classes.
- Mandatory: registration/login/logout, BCrypt, enforced roles + ownership, >=5 real REST controllers, CRUD for >=3 main entities, >=6 PostgreSQL tables with 1:M/M:1/M:M relationships, >=20 meaningful unit tests and >=10 integration tests, Docker Compose, CI build/test and automatic Render deploy from main. Teacher's exact required role names ADMIN/SELLER/BUYER conflict with proposed ADMIN/DEVELOPER/REVIEWER; seek documented approval before locking the role contract, default to teacher names with explicit semantic mapping if approval absent. Never loosen authorization to make tests pass.
- Analyze public Java/Maven repositories at a specific commit. Treat input source as untrusted data: never execute its code/build scripts; validate GitHub URLs, bounded downloads/extraction/scans, secure XML parsing, clean up temporary resources, fixed external hosts, timeouts; no arbitrary outbound URLs. Missing/failed/unsupported evidence is not a pass. Preserve evidence and policy snapshots.
- Never expose secrets, passwords, raw tokens, deployment hooks, user-specific config or raw external exceptions. No hardcoded credentials or fake scan/test/deployment results. Never transmit repository content to unauthorized services.

## Ownership (updated)
| Owner | Planned issue IDs | Scope |
|---|---|---|
| Siam | 1, 2, 3, 8 | Foundation, DB/Flyway, authentication/RBAC, OSV |
| Fatema | 4, 5, 6, 13 | UI, project CRUD, PMD, report UI |
| Shawon | 7, 9, 10, 14 | GitHub API, release engine, Docker/CI, Render |
| All | 11, 12 | Tests and documentation/demo |
These IDs are planning references, not guaranteed live GitHub numbers. Verify by title and body. Never guess teammate GitHub handles. Minimum test allocations: Siam 7 unit/4 integration, Fatema 7/3, Shawon 6/3. Each writes own tests.

## Before editing (every task)
1. Identify repository root, remote, current branch, status including untracked files, recent commits, actual Maven roots and existing code/tests. Check existing AGENTS and docs; inspect relevant issues/PRs using authorized GitHub tools when available. Report observed state vs desired state. Do not assume a prior scaffold is usable or unusable.
2. If there are unrelated or uncommitted user edits, preserve them. Do not reset, clean, stash, delete, overwrite, move, rebase or switch a dirty tree without resolving the risk with the user. If layout migration is needed, show exact path map, dependency/config effects, and rollback plan. No second `git init`, new repository, or blanket regeneration.
3. Pick a single scoped task. Use a feature branch from the latest `origin/develop` when safe, or continue the existing issue branch when the team has an open PR for the work. If develop is absent, propose a safe creation from main with permission. Preserve branch protection. Do not directly commit or push to main/develop or force-push. Do not change repository settings, remote visibility, credentials, assignees, issue bodies, board fields or deployment unless explicitly authorized. Read-only inspection is fine if access is available.
4. State intended files, contracts and acceptance criteria; implement small coherent changes. Do not edit another owner's module except a necessary shared contract after coordination. Do not create all features at once. Preserve useful existing work.
5. Build with `.\mvnw.cmd clean verify` on Windows or `./mvnw clean verify` on Linux/macOS. Inspect test counts and failures, and report exactly which checks the environment prevented. Verify database changes against isolated PostgreSQL. Report remote changes, reviews and deployment from actual evidence.
6. Review `git diff --check`, staged changes and secrets. Stage exact paths and use conventional commits. Open a feature PR into `develop` with `Refs #N`. `main` and `develop` require pull requests and green `build-and-test`. Contributors need one teammate approval. Repository administrators may bypass only the separate review rule through a PR. Record actual approvals and leave merges to the team unless explicitly authorized. Never self-approve. Production deployment follows a `develop` → `main` release PR and successful CI on main.
7. Report status, changed files, command outcomes, blockers and handoff. Use Todo / In Progress / Done on the board. Move to Done after the scoped acceptance criteria pass and the PR merges under repository policy. Preserve issue and project history.

## Foundation changes
For a foundation repair, compare the existing root POM, Maven Wrapper, source and test layout, entry point, database profiles, remote and feature PR before making changes. The foundation gate is a working terminal build, verified startup and documented integration contracts. Coordinate shared contract changes with the owners in the integration guide before implementing dependent features.
