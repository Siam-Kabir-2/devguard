# Projects (issue #5)

Project management is shared by the web pages and the JSON API. Both call `ProjectService`; neither contains ownership rules of its own.

## Data model

Migration `V3__create_projects.sql` adds two tables.

| Table | Purpose | Key constraints |
|---|---|---|
| `projects` | One registered public GitHub repository | `owner_id` references `users(id)`; unique `(owner_id, repository_owner, repository_name)`; owner and repository stored in lower case |
| `project_reviewers` | Many-to-many grant of read access to a reviewer | Composite primary key `(project_id, user_id)` |

V3 needs the `users` table from V2 (issue #2). Rebase on `develop` after Siam's V2 merges and confirm the number before pushing.

## Who can do what

| Action | ADMIN | SELLER (owner) | SELLER (not owner) | BUYER |
|---|---|---|---|---|
| Add project | yes | yes | yes (their own) | no (403) |
| List / view | all | own | only if granted as reviewer | only if granted as reviewer |
| Edit / archive / manage reviewers | any | own | no | no (403 if visible) |

A project the caller cannot see answers `404`. A visible project the caller may not change answers `403`. Archived projects can still be read but not edited (`409 PROJECT_ARCHIVED`).

## REST API (`/api/v1/projects`)

| Method and path | Result |
|---|---|
| `GET /api/v1/projects?q=&archived=false&page=0&size=10` | `200` `{items, page, size, totalElements}`; size is capped at 50 |
| `POST /api/v1/projects` | `201` with `Location`; body `{repositoryUrl, displayName?, description?}` |
| `GET /api/v1/projects/{id}` | `200` |
| `PATCH /api/v1/projects/{id}` | `200`; body `{displayName?, description?}`; a missing field is unchanged |
| `DELETE /api/v1/projects/{id}` | `204`; archives the project, history is kept |
| `PUT /api/v1/projects/{id}/reviewers/{userId}` | `204`; idempotent |
| `DELETE /api/v1/projects/{id}/reviewers/{userId}` | `204` |

Response fields: `id`, `displayName`, `repositoryUrl`, `ownerId`, `description`, `archived`, `createdAt`, `updatedAt`.

Errors use `application/problem+json` with a stable `code`:

| Status | `code` |
|---|---|
| 400 | `VALIDATION_FAILED` (with `fieldErrors`) |
| 403 | `PROJECT_FORBIDDEN` |
| 404 | `PROJECT_NOT_FOUND`, `REVIEWER_NOT_FOUND` |
| 409 | `PROJECT_ALREADY_EXISTS`, `PROJECT_ARCHIVED` |

Repository URLs must be `https://github.com/{owner}/{repo}` (a `.git` suffix or one trailing slash is accepted). Other hosts, credentials, ports, query strings, fragments, extra path segments and encoded characters are rejected.

## Pages

`/projects` (search, archived toggle, paging), `/projects/new`, `/projects/{id}`, `/projects/{id}/edit`, `POST /projects/{id}/archive`. Forms follow Post/Redirect/Get and use CSRF.

## Handoffs

- **Siam (#2, #3):** the principal name must be the numeric user ID and authorities `ROLE_ADMIN`, `ROLE_SELLER`, `ROLE_BUYER`. The only class that depends on this is `ProjectActorResolver`.
- **Shawon (#9):** call `ProjectService.resolveAccess(actor, projectId)` before queueing a scan or serving a report. It throws `ProjectNotFoundException` for hidden projects and returns `canManage` and the canonical repository URL. Do not read the project tables directly.
- **Starter profile:** project beans are disabled with `@Profile("!starter")` because they need PostgreSQL. The starter profile still serves the overview and sign-in pages.
- **Not done here:** the project detail page has an empty "Scan history" section until #9 and #13 provide data; no GitHub metadata is fetched, so nothing remote is invented.
