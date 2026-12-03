# Frontend conventions (issue #4)

Server-rendered Thymeleaf pages with Bootstrap 5.3.8 (WebJar), shared CSS and a small vanilla JavaScript file. There is no Node build.

## Files

| Path | Purpose |
|---|---|
| `templates/fragments/layout.html` | `page(title, content)` shell: head, CSRF meta tags, sidebar, collapsible mobile menu, sign-in / sign-out block |
| `templates/fragments/alerts.html` | `flash` fragment for `flashSuccess` / `flashError` redirect attributes |
| `static/css/devguard.css` | Design tokens (`--dg-*`) and the application shell |
| `static/css/components.css` | Reusable components: `.page-header`, `.panel`, `.empty-state`, `.status-badge`, `.data-table`, `.pager`, `.auth-card`, `.summary-grid` |
| `static/js/devguard.js` | `DevGuard.fetchJson` (CSRF header, 401 handling) and `data-confirm` / `needs-validation` form behaviour |

## Writing a page

```html
<!doctype html>
<html lang="en" xmlns:th="http://www.thymeleaf.org"
      th:replace="~{fragments/layout :: page('Projects', ~{::main})}">
<body>
    <main id="main-content" class="workspace" tabindex="-1">
        <div th:replace="~{fragments/alerts :: flash}"></div>
        ...
    </main>
</body>
</html>
```

The `title` argument also drives `aria-current` in the navigation, so use `Overview`, `Dashboard` or `Projects` for those pages.

## Rules

- Render text with `th:text`. Do not use `th:utext` or `innerHTML` for repository names, findings or any external text.
- Status is always a text label plus a symbol (`.status-badge status-ok|danger|warn|info|neutral`). Unknown or incomplete evidence uses `status-warn`, never green.
- Forms use `th:action` so Spring adds the CSRF token. `fetch` writes go through `DevGuard.fetchJson`, which sends the token from the meta tags.
- Destructive forms add `data-confirm="..."`. Client-side validation (`needs-validation`) is only a convenience; the server stays authoritative.
- Pages show empty states instead of placeholder numbers.

## Contract with authentication (issue #3)

| Item | Value |
|---|---|
| Sign-in page | `GET /login`, form posts to `POST /login` with fields `username` (the email) and `password` |
| Failure / sign-out | `/login?error` and `/login?logout` show generic messages |
| Registration page | `GET /register`; the form binds `RegistrationForm` (`email`, `password`, `confirmPassword`) as model attribute `registration`. `POST /register` and account creation are owned by #3, which should re-render `auth/register` on validation errors |
| Sign out | `POST /logout` from the sidebar form |
| Role field | Registration has no role field. New accounts get the default role server-side |
| Route protection | `SecurityConfig` requires a session for `/dashboard`, `/projects/**`, `/analyses/**` and `/api/v1/**`. Page requests redirect to `/login`; `/api/**` returns `401` |

Siam: if #3 replaces `SecurityConfig`, keep the permit list for `/css/**`, `/js/**`, `/webjars/**`, `/login`, `/register` and `/error`, and the `401` entry point for `/api/**`.

## Verification

```powershell
.\mvnw.cmd clean verify
.\mvnw.cmd '-Dspring-boot.run.profiles=starter' spring-boot:run
```

Open `http://localhost:8080/`, `/login`, `/register`, and resize below 992 px to check the collapsible menu. `/dashboard` redirects to `/login` until #3 provides sign-in.
