# Goals

Yearly goals with day, week and month subgoals, progress and a journal. It runs on a home network, with no login and no paid services.

- **Today:** what is due today, this week and this month, missed subgoals, and check-ins.
- **Year:** all goals on one January to December axis. A bar that stops short of the Today line is behind.
- **Goal:** progress, subgoals (single or repeating) and a journal of daily and weekly comments.

Progress is a number (up or down to a target), completed subgoals, or a percentage. A number can also be read from the weight app.

> There is no login. Anyone on the network can see and change everything, so do not forward the port on the router.

## Run on the Raspberry Pi

You need a 64-bit OS, Docker with Compose, and a Postgres database.

```bash
git clone https://github.com/toto1010/totogoalsapp.git
cd totogoalsapp
cp .env.example .env    # then fill in the database details
docker compose pull     # or build on the Pi: docker compose build
docker compose up -d
```

Open `http://raspberrypi.local:8090`.

If `docker compose pull` is refused, the image is still private: make it public in the package settings on GitHub, or build on the Pi.

**Database.** The app creates and uses only the schema `goals`. Its user needs the right to create it:

```sql
grant create on database your_database to your_user;
```

Postgres on the Pi itself is reachable from the container as `host.docker.internal`, provided it listens on the Docker network (`listen_addresses`, `pg_hba.conf`). If Postgres runs in another container, use its published port the same way.

**Update:** `git pull && docker compose pull && docker compose up -d`

**Logs:** `docker compose logs -f goals`

## Settings (.env)

| Name | Meaning |
|---|---|
| `GOALS_DB_URL`, `GOALS_DB_USER`, `GOALS_DB_PASSWORD` | Postgres connection |
| `GOALS_PORT` | Port on the Pi, default 8090 |
| `GOALS_TIMEZONE` | Decides when a day starts, default Europe/Warsaw |
| `WEIGHT_APP_URL` | Address of the weight app; empty switches it off |

Use an address the container can resolve. `raspberrypi.local` usually does not work inside Docker.

## Develop

Needs Java 21 and Docker (the tests start their own Postgres).

```bash
docker compose -f compose.dev.yml up -d
./gradlew bootRun        # http://localhost:8080
./gradlew build          # tests; rendered pages land in build/pages
```

Kotlin, Spring Boot, JdbcClient, Flyway, Thymeleaf, htmx. Decisions are in [docs/design.md](docs/design.md).
