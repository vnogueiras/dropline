# 0004. Build the backend as a Maven multi-module monorepo

- **Status:** Accepted
- **Date:** 2026-12-02
- **Phase / card:** P1-19 (implemented in P1-01, extended in P1-18)

## Context
Dropline will have seven Spring Boot services plus shared plain-Java code (the `algorithms` module with the AVL tree,
later shared event contracts). They are built by one person, released together, and live next to the Angular app and
the infrastructure code.

Every service needs the same toolchain: Java 25, the same Spring Boot version, MapStruct and Lombok annotation
processing, Surefire/Failsafe split, JaCoCo, Spotless, and (since P1-18) the same Jib image config.

Options considered:

- **A. One repository per service:** the "pure" microservice layout, but seven copies of the build config, shared code
  published as artifacts to a registry, and cross-service changes spread over several pull requests.
- **B. Gradle multi-project build:** equally capable, with a faster incremental build, but a second build language to
  maintain, and Maven is still what most Java teams (and their CI templates) use.
- **C. One Maven reactor:** `backend/pom.xml` is both the aggregator (`<modules>`) and the parent
  (`<pluginManagement>`, `<dependencyManagement>`, version properties); each service is a module.

## Decision
We will keep the backend in **one Git repository** (with the frontend and infra) as **one Maven reactor**.
`backend/pom.xml` inherits `spring-boot-starter-parent`, imports the Testcontainers and springdoc BOMs, and configures
every plugin once in `<pluginManagement>`. A module declares only its dependencies and opts in to plugins (for
example `jib.skip=false` for deployable services). Plain-Java modules such as `algorithms` have no Spring dependency.

## Consequences
- ✅ One place to upgrade Java, Spring Boot or a plugin; every service gets it in the same commit.
- ✅ A change that spans modules (a DTO plus its consumer) is one pull request and one CI run;
  `./mvnw -pl catalog-service -am` builds a service together with exactly the modules it depends on.
- ✅ Shared code is a normal module dependency (`${project.version}`), not a published artifact.
- ⚠️ Services are versioned together, and CI builds the whole reactor. Fine for one developer; a large team would want
  per-module CI paths and independent versions.
- ⚠️ Module boundaries are a convention, not a wall: nothing stops one service from depending on another's module.
  For now code review keeps `*-service` modules from depending on each other; an ArchUnit rule can enforce it later.
- 🔁 Revisit when services need independent release cycles or different teams own them; split along module
  boundaries, which are already clean.
