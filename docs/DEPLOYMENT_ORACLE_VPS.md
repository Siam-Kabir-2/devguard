# DevGuard Oracle VPS Deployment Guide

This guide covers deploying DevGuard with Docker Compose and PostgreSQL 17 on an Oracle Cloud Infrastructure (OCI) Ubuntu VPS, wired to the `deploy-oracle-vps` job in `.github/workflows/foundation-ci.yml`.

## 1. Server Prerequisites (Oracle Ubuntu VPS)

1. Open ingress ports `22` (SSH) and `80`/`443` (or `8080` if testing without a reverse proxy) in both the OCI VCN Security List / NSG and Ubuntu firewall (`ufw` or `iptables`).
2. Install Docker Engine and the Docker Compose plugin:
   ```bash
   sudo apt-get update
   sudo apt-get install -y ca-certificates curl git
   curl -fsSL https://get.docker.com | sudo sh
   sudo usermod -aG docker "$USER"
   ```
   Log out and back in so the Docker group membership applies.

## 2. Repository & Environment Setup

Clone the repository onto the VPS (for example `/opt/devguard` or `~/devguard`):

```bash
git clone https://github.com/Siam-Kabir-2/devguard.git ~/devguard
cd ~/devguard
git checkout main
cp .env.example .env
```

Edit `.env` with production values (never commit `.env`):

```dotenv
POSTGRES_DB=devguard
POSTGRES_USER=devguard
POSTGRES_PASSWORD=<strong-random-password>
# Use 127.0.0.1:8080 behind Nginx/Caddy TLS, or 0.0.0.0:8080 for direct HTTP access
DEVGUARD_HTTP_BIND=127.0.0.1:8080
# Set true when serving behind HTTPS
DEVGUARD_SESSION_COOKIE_SECURE=true
# Optional read-only GitHub PAT to raise API rate limits
GITHUB_TOKEN=
```

Start the stack and verify health:

```bash
docker compose up -d --build
curl -fsS http://127.0.0.1:8080/actuator/health
```

## 3. First Admin Bootstrap

Follow [scripts/provision-first-admin.sql](../scripts/provision-first-admin.sql) against the running `db` container once the first user registers or via `docker compose exec db psql`.

## 4. GitHub Actions Auto-Deploy (`main`)

In GitHub repository **Settings → Secrets and variables → Actions**, add:

| Secret | Value |
|---|---|
| `VPS_HOST` | Public IP or hostname of the Oracle VPS |
| `VPS_USER` | SSH username (e.g. `ubuntu`) |
| `VPS_SSH_KEY` | Private SSH key matching `~/.ssh/authorized_keys` on the VPS |
| `VPS_SSH_PORT` | Optional SSH port (defaults to `22`) |
| `VPS_APP_DIR` | Optional repo path on the VPS (defaults to `~/devguard`) |

When a PR merges into `main`, `Foundation CI / build-and-test` runs first; once it passes, `deploy-oracle-vps` checks out the exact tested `github.sha`, rebuilds with `docker compose up -d --build --remove-orphans`, and verifies `/actuator/health` returns `"status":"UP"`.
