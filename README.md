# Team Management

Independent, production-minded MVP application for teams that organize football
matches and other team-based games: team and player management, match
participation voting, balanced team proposals, results, player rankings, and a
simplified Man of the Match election.

Architectural sibling of the [Reservation System] — same technology stack,
module conventions (ADR-0001…0004 semantics), and engineering rules, but a
separate product, repository, database, and deployment.

## Stack

| Concern | Choice |
|---|---|
| Language / runtime | Java 26 |
| Framework | Spring Boot 4.1.1, Spring Modulith 2.1.1 |
| Architecture | Modular monolith — DDD + Hexagonal (see `docs/adr/`) |
| Database | PostgreSQL 17 + Flyway |
| Identity | Keycloak (realm `team-management`), OAuth2 login + JWT resource server |
| Tests | **Spock 2.5** (Groovy 5.1.3) for every layer, Testcontainers PostgreSQL |
| Build | Maven 3.9 (`./mvnw`), Spotless |

## Quick start

```bash
source ~/tools/env.sh          # JDK 26 + Maven 3.9.16
./mvnw verify                  # unit + integration tests (integration need Docker)
./mvnw test -Dtest=ModularitySpec           # module boundaries
./mvnw test -Dtest="!*IntegrationSpec,!ApplicationContextSmokeSpec,!PostgresMigrationSpec"  # unit only
./mvnw spotless:apply          # ALWAYS after editing Java (imports+format)

docker compose up -d           # postgres + keycloak (realm auto-imported, admin/admin)
./mvnw spring-boot:run         # app on :8080, swagger at /swagger-ui.html
```

Integration tests use Testcontainers and require a running Docker daemon
(Rancher Desktop locally; see the Reservation System README for the socket
setup). They never require a running Keycloak — mock JWTs are used instead.

## Module map

```
com.decoupledx.teammanagement
├── shared/          shared kernel (error contract, events, tx port, security) — no business logic
└── identity/        account provisioning, current-account resolution, directory (bootstrap scope)
```

Planned modules (bootstrap report §3): `team`, `match`, `teamassignment`,
`competition`, `voting`, `matchrecognition`, `notification`, plus a `webui`.

## Importing a legacy team (admin onboarding)

For onboarding an existing team from external records (e.g. a workbook),
admins get **two import endpoints + pages** (Team page → *Import* card). Do them
**in this order** — the UI shows the same stepper:

**1. Import players** (`POST /api/teams/{teamId}/members/import`, admin)

- JSON payload: `{"players": [{"fullName": "…", "phone": "+486001002003"}, …]}`
  (a bare array is accepted too; paste or upload, ≤100 players).
- **Phone is the unique identity** and must be canonical: `+<country code><digits>`,
  no spaces; `0048…` normalizes to `+48…`; numbers without a country code are
  rejected. The same rule applies to the single-add form and your own profile page.
- Every imported player becomes an active member with an **unclaimed profile** and
  a **one-time claim code** shown exactly once in the response (copy/share from the
  page). Lost or used-up code? Regenerate it from the member grid (*New claim
  link*) — a new code kills the previous one.
- Rows whose phone already exists are **skipped** (reported as `skippedCount`),
  never rejected. A phone matching a profile of another team **attaches the
  membership** to that profile instead of creating a duplicate. Re-importing the
  same batch is therefore safe.

**2. Import past matches** (`POST /api/teams/{teamId}/matches/import`, admin)

- JSON payload: `{"games": [{"label": "…", "kickOff": "2026-03-01T21:30:00+01:00",
  "scoreA": 3, "scoreB": 2, "sideA": ["…"], "sideB": ["…"], "guestsA": 0, "guestsB": 0}, …]}`
  (≤200 games). **The kick-off (date + start time) identifies a game within the
  team**: if some kick-offs already exist, the page lists the duplicates and you
  choose **Replace** (overwrite the imported row and re-run rankings) or **Skip**.
- Side names match current members by exact name; names nobody matches become
  **historical players** (their stats/tiers attach there, no membership).
- Tournament games are not accepted by this endpoint (a separate import may come
  later). Results stamp the team's **open season**; imported games appear in the
  member-facing **match history** with squads, score and season.

Both imports are all-or-nothing (a conflict rejects the batch naming the row) and
**serialized per team** — one import at a time, otherwise you get a friendly
"another import is running" response. Conflict responses carry a duplicates
payload that the UI renders as a warning; you explicitly accept the existing
profile (phone) or the replace/skip action (matches) before anything proceeds.

## Documentation

- `docs/tmp` — Phase 0 findings, version matrix, module plan.
- `docs/adr/` — architecture decision records.
- `AGENTS.md` — conventions and quirks for coding agents (read before changes).

[Reservation System]: https://github.com/efthymiosD/reservation-system

## Repos

- This application: https://github.com/efthymiosD/team-management
- Shared library (`decoupledx-common`): https://github.com/efthymiosD/decoupledx-common — CI resolves `com.decoupledx:decoupledx-common` from GitHub Packages.
