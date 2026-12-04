# Authentication and account administration

Use the default PostgreSQL profile for real accounts. The `starter` profile serves public login and registration previews. It has no credential provider, account write handlers, database-backed project routes, or default user.

## Browser and API

- Public registration creates an enabled account with the existing `SELLER` grant. The email is normalized using Issue #2's rules and PostgreSQL enforces uniqueness. Choose at least eight characters and up to 72 UTF-8 bytes. The service hashes the password with BCrypt before saving.
- The browser submits the email as the existing login form's username. Login rotates the session ID. The session holds the numeric user ID, authorities and account revision. Disabling an account or changing its roles invalidates earlier sessions on their next request, even if a later update restores the original roles or enabled state.
- The session cookie is HttpOnly and SameSite=Lax, with a 30-minute idle timeout. Set `DEVGUARD_SESSION_COOKIE_SECURE=true` for HTTPS deployments, including TLS termination at a reverse proxy. Leave it unset for localhost HTTP development. The application uses cookie-only session tracking.
- Keep row details and bind parameters out of PostgreSQL server logs. On PostgreSQL, the database operator can set `log_error_verbosity=terse` and `log_parameter_max_length_on_error=0` for that purpose. Application logging already suppresses database error detail and JDBC value traces.
- Include the CSRF token from the rendered form in browser submissions. Fetch calls that write data can use the CSRF header and token exposed by the shared layout. A POST to logout clears the session and expires the cookie.
- Protected MVC pages redirect to sign-in. Protected API reads without a valid session return a 401 ProblemDetail response. An authenticated caller without permission gets 403, as does a write rejected by CSRF. A write with an expired session and an old CSRF token may be rejected before authorization. A project hidden from the caller returns 404. A disallowed operation on a visible project returns 403.

| Method and path | Behavior |
| --- | --- |
| `GET/POST /register` | Render or submit the registration form |
| `GET/POST /login` | Render or submit sign-in |
| `POST /logout` | Invalidate the browser session |
| `POST /api/v1/auth/register` | Create a SELLER with `email`, `password` and `confirmPassword`. Returns 201 with the account's admin URL in `Location`. |
| `GET /api/v1/auth/me` | Return `userId` and `authorities` for the active session |
| `GET /api/v1/users` | List accounts with bounded `page` and `size` parameters |
| `POST /api/v1/users` | Create an account with `email`, `password`, an optional `displayName`, and explicit `roles` |
| `GET /api/v1/users/{id}` | Read account details |
| `PATCH /api/v1/users/{id}` | Change `displayName`, `enabled`, or `roles`. Omitted fields remain unchanged. A blank display name clears it. |
| `DELETE /api/v1/users/{id}` | Disable the account and retain ownership and reviewer references |

Every users endpoint requires `ADMIN`. Account responses contain no credential fields. The last enabled admin cannot be disabled or lose the `ADMIN` grant. Concurrent administrative writes acquire the seeded `ADMIN` row lock before checking the current grants. PostgreSQL holds the lock until commit.

## Provision the first administrator

1. Run the application against the intended PostgreSQL database with public traffic restricted during setup. Register the operator's account using the normal form and sign in. Confirm control of the account and record its numeric `userId` from `GET /api/v1/auth/me` in that browser session.
2. From the repo root, connect to the same database with a trusted PostgreSQL operator account. Let psql prompt for the database password. Use the database host, port, name and operator account for this deployment.

   ~~~powershell
   psql -X -W -h $devGuardPgHost -p $devGuardPgPort -U $devGuardPgUser -d $devGuardDb -f scripts/provision-first-admin.sql
   ~~~

3. Enter the verified user ID at the script prompt. The script locks the seeded `ADMIN` role and grants it only when it has no existing grants and the selected account is enabled. It also advances the account revision. An invalid ID, a disabled account, or an existing `ADMIN` grant causes the script to exit without a change. Sign in again and check `GET /api/v1/users`. Use the admin API to manage subsequent accounts.

Run the full suite using the [PostgreSQL verification instructions](DEVELOPMENT.md#verify-with-postgresql). `AuthenticationFlowIT` exercises the rendered forms over HTTP, the security filter chain, real PostgreSQL persistence, and concurrent account writes.
