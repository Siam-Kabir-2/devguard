# DevGuard

DevGuard evaluates release readiness for public Java and Maven repositories using dependency advisories, Java code quality findings, and GitHub Actions results for the same commit. The starter uses Java 21, Spring Boot, Thymeleaf, PostgreSQL, and Flyway.

## Run with PostgreSQL

With Docker and Compose available, copy `.env.example` to `.env`, set a local database password, and run this from the repository root:

```sh
docker compose up --build
```

Open [the app](http://localhost:8080/) and [the health endpoint](http://localhost:8080/actuator/health). Compose starts PostgreSQL, and Flyway applies migrations from `backend/src/main/resources/db/migration/`. `docker compose down` stops both services and keeps the database volume.

## Run the starter with Java 21

The `starter` profile serves the landing page and health endpoint without a database. From `backend/` on Windows, use PowerShell:

```powershell
.\mvnw.cmd "-Dspring-boot.run.profiles=starter" spring-boot:run
```

On macOS or Linux, run `./mvnw -Dspring-boot.run.profiles=starter spring-boot:run` from `backend/`. The default profile expects PostgreSQL and reads `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` from the environment.

## Verify and contribute

Run `./mvnw verify` from `backend/` (`.\mvnw.cmd verify` on Windows). The starter smoke tests exercise the Thymeleaf page and actuator health endpoint.

Start each feature branch from `develop`. Open a pull request into `develop`, link the issue, and request a teammate review. Release changes reach `main` through a reviewed pull request from `develop`.
