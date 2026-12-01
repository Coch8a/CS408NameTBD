# Trench Crusade Roster Builder

A web application for browsing Trench Crusade units and equipment and managing saved rosters. Built with React, Bootstrap, Spring Boot, and PostgreSQL.

The catalogue covers base New Antioch units and equipment with search, filters, and sorting. Signed-in users can manage saved rosters, choose a warband variant, equip and name units, and share or print their lists.

## Progress by checkpoint

### Checkpoint 1 — Application foundation

- React frontend, Spring Boot API, and PostgreSQL schema with seven tables.
- New Antioch catalogue with search, filters, and sorting.
- Startup, testing, EC2 setup, nginx configuration, and systemd deployment scripts.

### Checkpoint 2 — Accounts and authentication

- Registration with validation, duplicate-account checks, and BCrypt password hashing.
- Login, session restoration, account details, and logout.
- CSRF protection, session ID rotation, and protected account access.
- Tests for registration, authentication, separate sessions, and account persistence after restart.

### Checkpoint 3 — Roster management

- Saved roster dashboard with creation, viewing, settings updates, and deletion.
- Roster names, faction selection, and ducat limits.
- Searchable unit selection with separate entries for each added unit.
- Unit removal, automatic unit saving, and updated dashboard counts.
- Backend ownership checks for all roster and unit operations.
- Tests for access permissions, duplicate units, failed requests, migration safety, and roster persistence after restart.


### Checkpoint 4 — Roster builder and equipment

- Main roster editor with individual unit selection and equipment controls.
- Saved loadouts with armour selection, quantity controls, and compatibility checks.
- Server-calculated unit and roster costs, remaining ducats, and over-budget warnings.
- Recruitment discounts and included armour pricing without duplicate charges.
- Tests for cost calculations, equipment restrictions, ownership, concurrent changes, failed saves, and persistence after restart.

### Checkpoint 5 — Profiles, validation, and catalogue filters

- Expand **Rules** to view unit and equipment stats, keywords, and source references. The roster editor shows equipped items and updates unit stats when the loadout changes.
- Base New Antioch requires one Lieutenant. Missing leaders and over-budget totals show warnings, and drafts stay editable. New additions that exceed a unit cap or break an equipment restriction are blocked.
- The public catalogue supports case-insensitive name search and combined filters for type, maximum cost, and unit equipment eligibility.
- Tests cover required units, unit caps, ducat limits, combined filters, and empty results.

### Checkpoint 6 — Roster sharing and New Antioch

- Added validated JSON import and export, Compendium text export for Tabletop Simulator, and a printable roster that can be saved as a PDF.
- Completed the base New Antioch roster: 8 units and 41 armoury items, including the Trench Mole upgrade, starting gear, and equipment restrictions.
- Sorted the editor and print view by Leader, Elite, other units, then Mercenaries.
- Added separate Ducat and Glory budgets with over-budget warnings. Glory costs carry through print and exports.

### Checkpoint 7 — Warband variants and editing

- Standard New Antioch and five variants: Papal States, Éire, Alba, Prussia, and Abyssinia.
- Expandable faction rules, variant units, equipment, upgrades, restrictions, costs, and profiles.
- Independent roster and unit copies, custom unit names, and validated warband switching.
- JSON, Compendium text, and print output retain variants, names, and upgrades; print output includes faction rules.

## Prerequisites

Use Ubuntu 24.04 or Ubuntu through WSL. Run scripts in Bash as a normal Linux user. Required tools are JDK 21, Maven 3.6.3+, Node.js 24, and PostgreSQL 16+. Internet access is required to download dependencies.

```bash
sudo apt update
sudo apt install -y openjdk-21-jdk-headless maven postgresql postgresql-client git curl rsync openssh-client ca-certificates xz-utils unzip
```

Clone this repository using the GitHub **Code** menu. From the repository root, install Node.js:

```bash
sudo bash deploy/install-node.sh
```

`java`, `javac`, and Maven must use Java 21. On Windows, use an Ubuntu terminal and open VS Code through WSL.

## Run locally

From the repository root:

```bash
./start.sh
```

The script checks prerequisites, starts a private PostgreSQL instance, installs dependencies, builds the application, and applies database migrations. No `.env` file or manual SQL setup is required.

Open [http://localhost:8080/](http://localhost:8080/) after Spring reports `Started`. Keep the terminal open. Ctrl+C stops the application and its private database while preserving saved data. Ctrl+Z suspends the process and can leave the checkout locked. Stop a running copy before starting another. Do not run the script with sudo.

If Windows cannot reach the app through WSL localhost forwarding, restart it with:

```bash
SERVER_ADDRESS=0.0.0.0 ./start.sh
```

Open the WSL address printed by the script. This setting listens on all network interfaces.

## Accounts and rosters

Register an account, then sign in. Usernames accept 3–50 letters, numbers, or underscores. Usernames and email addresses must be unique regardless of capitalization. Passwords require at least 12 characters and must fit within 72 UTF-8 bytes.

Use **New roster** to enter a name, warband, Ducat limit, and Glory limit. Open a saved roster to manage its units and equipment. Recruitment, equipment, and upgrade changes save automatically. Enter a custom **Unit name** and select **Save name**; clearing the field restores the default name. Unit types still determine rules and costs.

Use **Duplicate unit** to copy a selected unit's name, equipment, and upgrades, or **Duplicate roster** to copy the whole list and its settings. Copies have independent records. Limits are checked before saving.

The **Warband** selector updates recruitment choices, faction rules, profiles, and prices. Compatible changes preserve existing units and loadouts. Incompatible units, gear, or upgrades block the change and identify the conflict. Correct that conflict before retrying. Deleting a roster removes its units.

Each account can access only its own rosters. The backend checks ownership on every roster and unit request. Signing out removes private roster information from the page.

Refreshing the page restores an active session. Sessions expire after 30 minutes of inactivity. Restarting the application requires a new login; accounts, rosters, and units remain saved. Session cookies use HttpOnly and SameSite=Lax. The frontend does not store passwords or session tokens in browser storage.

## Sharing and printing

**Export JSON** saves a roster with its variant, custom names, equipment, upgrades, and budgets. **Import JSON** validates the file and creates an independent roster with recalculated costs.

**Export Compendium text** produces the text format used by the Trench Crusade Compendium Generator. **Print roster** opens a page with faction rules, unit names, equipment, upgrades, and totals; use **Print / Save as PDF** for browser printing.

## API

| Endpoint | Purpose |
| --- | --- |
| `GET /api/health` | Application and database health. |
| `GET /api/catalog` | Public catalogue. |
| `GET /api/schema` | Schema table counts without account details. |
| `GET /api/auth/csrf` | CSRF token. |
| `POST /api/auth/register` | Register with JSON fields `username`, `email`, `password`, and `confirmPassword`. |
| `POST /api/auth/login` | Sign in with form-encoded `username` and `password`. |
| `GET /api/auth/me` | Current account; 401 when signed out. |
| `POST /api/auth/logout` | End the session. |
| `GET /api/rosters` | List the current account's rosters. |
| `GET /api/rosters/factions` | List supported roster factions. |
| `POST /api/rosters` | Create with `rosterName`, `factionId`, `ducatLimit`, and optional `gloryLimit` and `variantCode`. |
| `GET /api/rosters/{id}` | Open an owned roster. |
| `PUT /api/rosters/{id}` | Update roster settings and validate warband changes. |
| `POST /api/rosters/{id}/duplicate` | Create an independent roster copy. |
| `DELETE /api/rosters/{id}` | Delete an owned roster. |
| `GET /api/rosters/{id}/units` | Roster details, saved unit entries, and available units. |
| `POST /api/rosters/{id}/units` | Add one unit with JSON field `unitId`. |
| `DELETE /api/rosters/{id}/units/{entryId}` | Remove one saved entry using its entry ID. |
| `PUT /api/rosters/{id}/units/warband` | Change the warband using `variantCode`. |
| `PUT /api/rosters/{id}/units/{entryId}/name` | Save `customName`; an empty string restores the default name. |
| `POST /api/rosters/{id}/units/{entryId}/duplicate` | Copy one unit and its loadout after validation. |
| `PUT /api/rosters/{id}/units/{entryId}/upgrades/{code}` | Set an upgrade using boolean `enabled`. |
| `GET /api/rosters/{id}/export` | JSON roster snapshot and calculated totals. |
| `POST /api/rosters/import` | Validate and import roster JSON. |
| `GET /api/rosters/{id}/units/{entryId}/equipment` | Saved equipment, compatible choices, and current costs. |
| `PUT /api/rosters/{id}/units/{entryId}/equipment/{equipmentId}` | Set the quantity using JSON field `quantity`; zero removes the item. |
| `DELETE /api/rosters/{id}/units/{entryId}/equipment/{equipmentId}` | Remove an equipment item when the remaining loadout is valid. |

Roster endpoints require login. API clients must retain cookies and send a CSRF token in `X-CSRF-TOKEN` for POST, PUT, and DELETE requests, including registration, login, and logout. Fetch a fresh token after login or logout. The interface handles this automatically. Missing rosters and rosters owned by another account return 404.

## Run tests

```bash
./test.sh
```

The script builds the frontend, runs React tests, and runs Java tests against a separate PostgreSQL database. A successful run ends with Maven `BUILD SUCCESS` and a `PASS` message.

Tests cover catalogue data, schema constraints, registration, authentication, CSRF protection, roster CRUD, ownership, variant restrictions, safe switching, custom names, copies, JSON round-trips, and saved data after application restart. Unit tests also check duplicate removal, failed requests, dashboard counts, and concurrent additions. Migration tests use isolated H2 databases to check upgrades without losing roster references or equipment.

Plain `mvn verify` after a frontend build uses H2 unless `TEST_DB_*` variables are set. Use `./test.sh` for PostgreSQL integration tests.

With the application running, check its health from another terminal:

```bash
curl -f http://127.0.0.1:8080/api/health
```

## Catalogue and database

Rules and costs use [Warbands of Trench Crusade 1.0.2](https://www.trenchcrusade.com/app/uploads/2026/09/Warbands-of-Trench-Crusade.pdf). Base New Antioch includes 8 units and 41 armoury items. Five variants add the Holy Warrior and 10 items, with variant-specific access, upgrades, costs, and limits. Mercenaries are not included.

Flyway applies migrations at startup:

- V1 creates the schema.
- V2 adds the original sample catalogue.
- V3 adds the New Antioch catalogue.
- V4 adds normalized account identities.
- V5 splits grouped roster units into individual entries and preserves existing equipment assignments.
- V6 adds equipment compatibility rules, recruitment prices, and default Heavy Infantry armour.
- V7 adds unit and equipment profiles and their rule references.
- V8 adds required unit counts and sets the Lieutenant minimum to one.
- V9 completes the base New Antioch unit roster.
- V10 completes the base armoury.
- V11 adds Glory currencies and roster budgets.
- V12 adds warband variants, rules, equipment, and upgrades.
- V13 adds custom unit names without resetting existing data.

SQL migrations are in `src/main/resources/db/migration/`. V5 is a Java migration in `src/main/java/db/migration/`. Add a new version for database changes; do not edit applied migrations. Older sample catalogue rows remain for existing references but are excluded from the public catalogue.

| Local storage | Default port | Purpose |
| --- | --- | --- |
| `.local/app/` | 55432 | Application database and generated credentials. |
| `.local/test/` | 55433 | Test database and generated credentials. |

Keep these ignored directories private. Do not delete them when updating the application. Never commit `.pem` keys or `.env` files. Use `APP_DB_PORT` and `TEST_DB_PORT` to override ports, or `PG_BIN` to select a PostgreSQL binary directory. PostgreSQL major-version upgrades require migrating the database.

## EC2 setup and deployment

Use Ubuntu 24.04. Allow inbound HTTP on TCP port 80 and SSH on TCP port 22 from the administrator's IP. Spring Boot and PostgreSQL stay on loopback.

From the repository root in a local Linux or WSL terminal:

```bash
read -r -p 'EC2 public IP or DNS hostname: ' EC2_HOST
read -r -p 'Absolute path to the private key: ' SSH_KEY
chmod 400 "$SSH_KEY"
scp -i "$SSH_KEY" -r deploy "ubuntu@$EC2_HOST:~/"
ssh -i "$SSH_KEY" "ubuntu@$EC2_HOST"
```

On EC2:

```bash
sudo bash ~/deploy/setup-ec2.sh
sudo nginx -t
sudo systemctl is-enabled nginx postgresql trench-roster
exit
```

Setup installs runtime tools, PostgreSQL, and nginx; creates the database; stores credentials in `/etc/trench-roster/environment`; and enables the application service on boot. Rerunning setup preserves data and credentials. The first deployment starts the application.

Back in the same local terminal:

```bash
./deploy/deploy.sh -h "$EC2_HOST" -i "$SSH_KEY"
curl -f "http://$EC2_HOST/api/health"
```

Deployment runs tests, copies source, builds on EC2, replaces the JAR, restarts the service, and checks health. Open `http://<EC2_HOST>/` using the instance's current address. Repeat deployment for code changes; rerun setup for runtime, nginx, or service changes. Database data stays outside the source directory.

For service logs:

```bash
ssh -i "$SSH_KEY" "ubuntu@$EC2_HOST" 'sudo journalctl -u trench-roster -n 60 --no-pager'
```

When HTTPS is configured, set `SESSION_COOKIE_SECURE=true` in the service environment and restart the application.
