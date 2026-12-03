# DevGuard

DevGuard is a release readiness assessment project for public Java and Maven repositories. The current foundation provides a Spring Boot application, a shared Thymeleaf overview with Bootstrap 5.3, a health endpoint, and a PostgreSQL/Flyway startup path. See the [V4.0 engineering context](docs/DEVGUARD_CONTEXT.md) for planned features and ownership.

## Open in IntelliJ IDEA

1. Install a JDK 21 distribution, such as Eclipse Temurin. Set `JAVA_HOME` to its installation directory and put its `bin` directory first on `PATH` for command-line builds.
2. In IntelliJ IDEA, open the repository's root `pom.xml` as a Maven project. Set **Project SDK** to JDK 21 in **File → Project Structure**.
3. In **Settings → Build, Execution, Deployment → Build Tools → Maven**, select **Use Maven wrapper** for Maven home. Set **Importing → JDK for importer** and **Runner → JRE** to the Project SDK. Reload Maven and confirm that IntelliJ recognizes `src/main/java`, `src/main/resources` and `src/test/java`.
4. Run `com.devguard.DevguardApplication` with the repository root as the working directory. For the database-free overview, set `SPRING_PROFILES_ACTIVE=starter` in the run configuration. To exercise PostgreSQL and Flyway, use the default profile with the database variables below.

## Run the starter with Java 21

The `starter` profile serves the overview and health endpoint without a database. From the repository root on Windows, run:

```powershell
java -version
.\mvnw.cmd -v
.\mvnw.cmd '-Dspring-boot.run.profiles=starter' spring-boot:run
```

On macOS or Linux, run:

```sh
java -version
./mvnw -v
./mvnw -Dspring-boot.run.profiles=starter spring-boot:run
```

Both version commands should report Java 21. Open the [overview](http://localhost:8080/) and [health endpoint](http://localhost:8080/actuator/health).

## Run with PostgreSQL

With Docker and Compose available, copy `.env.example` to `.env` in the repository root, set a local database password, and run:

```sh
docker compose up --build
```

Compose starts PostgreSQL on its internal network. Flyway applies migrations from `src/main/resources/db/migration/`, and `docker compose down` stops both services while keeping the database volume.

For a host-run application, use a PostgreSQL instance reachable from the host. Set `SPRING_DATASOURCE_URL` to its JDBC URL (for example, `jdbc:postgresql://localhost:5432/devguard`), and set `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD` in the shell or IntelliJ run configuration. Leave `SPRING_PROFILES_ACTIVE` unset to use the default database-backed profile. IntelliJ run configurations and the application do not automatically load the Compose `.env` file.

## Shared interface

New Thymeleaf pages can use `fragments/layout :: page(title, content)` from `src/main/resources/templates/`. Pass a `<main id="main-content" class="workspace" tabindex="-1">` element as `content` so the page shares the navigation, keyboard skip link, and page spacing. Bootstrap 5.3 and `static/css/devguard.css` provide the shared styling.

## Verify and contribute

Run `./mvnw clean verify` from the repository root (`.\mvnw.cmd clean verify` on Windows). Maven enforces JDK 21. The starter smoke tests exercise the overview, stylesheets and Actuator health. Run the default profile against PostgreSQL to check the database connection and migrations.

The `build-and-test` job runs the same Maven Wrapper build on Linux for pull requests targeting `develop` or `main` and pushes to those branches. Shawon owns the Docker and CI/CD follow-up in [issue #10](https://github.com/Siam-Kabir-2/devguard/issues/10).

Start each feature branch from up-to-date `origin/develop`. Open a pull request into `develop`, reference the issue with `Refs #N`, and wait for green CI and at least one human teammate approval. Release changes reach `main` through a reviewed pull request from `develop`.
