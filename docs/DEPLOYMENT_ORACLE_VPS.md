# DevGuard — Oracle VPS Production Deployment Guide

This document describes the production deployment architecture, configuration, and CI/CD automation for **DevGuard** on an Oracle Cloud Infrastructure (OCI) Ubuntu ARM64 VPS.

---

## 1. Deployment Architecture

| Component | Configuration |
|---|---|
| **Host Server** | Oracle Cloud Ubuntu (`aarch64`) |
| **Application Directory** | `/opt/devguard` |
| **Primary Domain** | `https://devguard.shahidur.dev` |
| **Reverse Proxy** | Caddy (`80`/`443` with automatic HTTPS) → `127.0.0.1:8080` |
| **Application Container** | `devguard-app-1` (Eclipse Temurin 21 JRE, non-root `10001:10001`, `-XX:MaxRAMPercentage=75.0`) |
| **Database Container** | `devguard-db-1` (PostgreSQL 17 on internal Docker network, Flyway migrations `V1`–`V5`) |
| **Scan Workspace Volume** | `devguard-scans` mounted at `/var/lib/devguard/scans` (`DEVGUARD_QUALITY_ALLOWED_ROOT`) |

> **Routing Note:** DevGuard serves all user, project, scan, report, and admin routes (`/dashboard`, `/projects`, `/analyses/...`, `/admin/...`) from a single Spring Boot + Thymeleaf application behind `https://devguard.shahidur.dev`, sharing one HTTP-only session cookie. A separate `admin.devguard.shahidur.dev` subdomain is not required.

---

## 2. DNS & Reverse Proxy (Caddy)

1. Point the DNS `A` record for **`devguard.shahidur.dev`** to the Oracle VPS public IP (`130.210.0.231`).
2. Caddy (`/etc/caddy/Caddyfile`) routes HTTPS traffic to the loopback-bound container:
   ```caddy
   devguard.shahidur.dev {
       reverse_proxy 127.0.0.1:8080
   }
   ```
3. Validate and reload Caddy after changes:
   ```bash
   sudo caddy validate --config /etc/caddy/Caddyfile
   sudo systemctl reload caddy
   ```

---

## 3. Server Setup & Environment (`/opt/devguard`)

1. Clone the repository and prepare `.env` (never commit `.env` to Git):
   ```bash
   sudo mkdir -p /opt/devguard && sudo chown "$USER:$USER" /opt/devguard
   git clone -b main https://github.com/Siam-Kabir-2/devguard.git /opt/devguard
   cd /opt/devguard
   cp .env.example .env
   chmod 600 .env
   ```
2. Configure `.env`:
   ```dotenv
   POSTGRES_DB=devguard
   POSTGRES_USER=devguard
   POSTGRES_PASSWORD=<strong-random-password>
   DEVGUARD_HTTP_BIND=127.0.0.1:8080
   # Set to true once DNS is active and HTTPS is served by Caddy
   DEVGUARD_SESSION_COOKIE_SECURE=true
   # Optional read-only GitHub PAT to increase GitHub REST API rate limits
   GITHUB_TOKEN=
   ```
3. Build and start the stack:
   ```bash
   docker compose up -d --build --wait
   curl -fsS http://127.0.0.1:8080/actuator/health
   ```
   Expected response:
   ```json
   {"groups":["liveness","readiness"],"status":"UP"}
   ```

---

## 4. First Admin Provisioning

After registering the initial user account through `/register`, promote it to `ADMIN` using [scripts/provision-first-admin.sql](../scripts/provision-first-admin.sql) against the `db` container.

---

## 5. Automated CI/CD (`Foundation CI` → `deploy-oracle-vps`)

In `.github/workflows/foundation-ci.yml`:
1. **`build-and-test`** runs Maven `clean verify` (Surefire unit tests + all 5 PostgreSQL 17 Failsafe integration test suites), checks `docker compose` config, and builds the Docker image.
2. **`deploy-oracle-vps`** runs on pushes to `main` after `build-and-test` succeeds:
   - Connects via SSH to the Oracle VPS,
   - Checks out the exact verified `github.sha`,
   - Runs `docker compose up -d --build --remove-orphans`,
   - Polls `http://127.0.0.1:8080/actuator/health` until `"status":"UP"`.

Configure these GitHub repository secrets (**Settings → Secrets and variables → Actions**):

| Secret | Description |
|---|---|
| `VPS_HOST` | Oracle VPS IP or hostname |
| `VPS_USER` | SSH username (e.g. `ubuntu`) |
| `VPS_SSH_KEY` | Private SSH key matching `~/.ssh/authorized_keys` on the VPS |
| `VPS_SSH_PORT` | Optional SSH port (defaults to `22`) |
| `VPS_APP_DIR` | `/opt/devguard` |

---

## 6. Operations & Troubleshooting

```bash
cd /opt/devguard
docker compose ps
docker compose logs -f --tail=100 app
docker compose exec -T app curl -fsS http://127.0.0.1:8080/actuator/health
```
