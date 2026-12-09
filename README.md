# Multi-Tenant Personal Expense Tracker

One Spring Boot application (REST API + static HTML/CSS/vanilla-JS UI) with **database-per-tenant** isolation on MongoDB.

## 1. Overview & 2. Features

- Register with name, email and password. Each user automatically gets a private tenant (own database) named after them and becomes its `TENANT_ADMIN`. There is no workspace concept in the UI.
- JWT authentication (HttpOnly cookie for the browser, `Authorization: Bearer` for API clients).
- Add / view expenses, monthly filter, monthly total, previous-month history. **Nothing is ever removed from MongoDB**: Delete moves an expense to **Trash** (`isTrashed=true`); Trash groups items by month with a "N days left" chip; you can Restore, or Delete from Trash / wait 30 days (`isDeleted=true`, hidden but kept in the database). "Clear All" (admin) also just moves everything to Trash.
- Daily Expense is the default view; Diet Expense is a separate category with its own monthly list, summary, and Trash. The add-form toggle chooses which category receives a new expense.
- Expense date is assigned by the backend (`LocalDate.now(clock)` in `APP_TIMEZONE`, default `Asia/Kolkata`) - never by the client, even while viewing an old month.
- Responsive UI (desktop → mobile card rows), light/dark theme (persisted in `localStorage`; the only thing stored there).

## 3. Stack (exact versions)

Java 21 (LTS) · Spring Boot 3.5.16 · Spring Security 6 · Spring Data MongoDB 4.5 · MongoDB 7 · jjwt 0.12.6 · Maven 3.9 · Testcontainers (Mongo `mongo:7`) · plain HTML/CSS/JS.

## 4. Architecture

```
Browser ──► TenantFilter chain:  JwtAuthenticationFilter → TenantFilter → controllers → services → repositories
                                   (who are you?)           (may you use this tenant?)
expense_master (central)                      expense_tenant_<id> (one per tenant)
  tenants, users, tenant_memberships            expenses
```

- `config/MasterMongoConfig` – fixed `expense_master` factory + `masterMongoTemplate`; only `repository.master` binds to it.
- `config/TenantMongoConfig` – `TenantRoutingMongoDatabaseFactory` + `tenantMongoTemplate`; only `repository.tenant` binds to it. The factory resolves the database **per call** from `TenantContext` (no mutable shared state), throws without a context, and refuses any database other than the current tenant's (so the master DB is unreachable from tenant code).
- Mongo auto-configuration is excluded so nothing can silently bind to the wrong database.
- `TenantFilter` (for every `/api/**` except `/api/auth/**`): JWT identity → `X-Tenant-ID` present (else 400) → tenant exists **and** user has an ACTIVE membership (else 403, identical message for both so tenants cannot be enumerated) → tenant is `ACTIVE` (else 403) → database name read from the master registry → `TenantContext` set → **cleared in `finally`**.
- `TenantContext` is a plain `ThreadLocal` (not inheritable): async/child threads get no tenant and fail closed.
- Money = `BigDecimal` stored as `Decimal128`; dates = `LocalDate` stored as `"yyyy-MM-dd"` (timezone-proof, range-queryable); timestamps = UTC `Instant`.
- Tenant lifecycle: `PROVISIONING → ACTIVE | FAILED`, `FAILED → PROVISIONING` (retry), `ACTIVE ⇄ SUSPENDED`, `→ INACTIVE`. Only `ACTIVE` serves tenant APIs. A tenant DB is never dropped automatically.

Design notes: JWT carries identity only; tenant access is re-checked against the registry on **every** request (so suspension/removal is immediate). Tenant index set is `{expenseDate:-1, createdAt:-1}` (serves month range + newest-first in one scan) and `{createdBy:1}` – a compound index instead of separate `expenseDate`/`createdAt` indexes, to avoid redundant indexes.

## 5. Folder structure

```
pom.xml  docker-compose.yml  .env.example  .gitignore  README.md
src/main/java/com/expensetracker/
  config/ controller/ dto/ entity/ exception/ repository/{master,tenant}/ security/ service/ tenant/ util/
src/main/resources/application.properties
src/main/resources/static/{index,login,register}.html  css/{style,auth}.css  js/{api,auth,app}.js
src/test/java/com/expensetracker/{integration,tenant,security,support}/
```

(The older `index.html`/`script.js`/`style.css` at the repo root are an unrelated earlier prototype and were left untouched.)

## 6. MongoDB

```bash
docker compose up -d          # MongoDB 7, persistent volume, bound to 127.0.0.1:27017
# or: brew install mongodb-community@7.0 && brew services start mongodb-community@7.0
```

## 7. Environment variables

| Var                 | Default                             | Notes                                                         |
| ------------------- | ----------------------------------- | ------------------------------------------------------------- |
| `JWT_SECRET`      | – (**required**, ≥32 bytes) | `openssl rand -base64 48`. App refuses to start without it. |
| `JWT_EXPIRATION`  | `PT1H`                            | ISO-8601 duration                                             |
| `MONGODB_URI`     | `mongodb://localhost:27017`       |                                                               |
| `MASTER_DATABASE` | `expense_master`                  |                                                               |
| `SERVER_PORT`     | `8080`                            |                                                               |
| `COOKIE_SECURE`   | `false`                           | set `true` behind HTTPS                                     |
| `APP_TIMEZONE`    | `Asia/Kolkata`                    | zone that decides "today"                                     |

Spring Boot does not read `.env` itself: `cp .env.example .env`, edit, then `set -a; source .env; set +a`.

## 8. Run

```bash
docker compose up -d
export JWT_SECRET=$(openssl rand -base64 48)
mvn spring-boot:run          # → http://localhost:8080
```

## 9-10. First tenant & login

Open `http://localhost:8080/register.html`, enter name, email and password (8-72 chars). You are redirected to the login page; sign in. Your tenant is selected automatically. If database setup ever failed, the next login quietly retries it.

To try two tenants: register `alice@a.com` in one browser profile and `bob@b.com` in another (or a private window), add expenses in each, and observe that each only sees its own. See `smoke` curl example below.

## 11. API

All responses: `{success, message, data}`; errors: `{success:false, status, error, message, fieldErrors?, timestamp, path}` (never stack traces).

| Method & path                                   | Notes                                                                                                               |
| ----------------------------------------------- | ------------------------------------------------------------------------------------------------------------------- |
| `POST /api/auth/register`                     | `{fullName,email,password}` → 201; 503 if DB provisioning failed (tenant left `FAILED`, retried at next login) |
| `POST /api/auth/login`                        | sets `ET_AUTH` cookie; returns `accessToken`, `tenants`, `selectedTenant`                                   |
| `POST /api/auth/logout`                       | clears cookie                                                                                                       |
| `GET /api/auth/me`, `GET /api/auth/tenants` | databaseName is never returned                                                                                      |
| `POST /api/auth/select-tenant`                | `{tenantId}`; validated like any tenant request                                                                   |
| `POST /api/expenses`                          | `{description, amount, expenseType}`; `expenseType` is `DAILY` or `DIET`, defaults to `DAILY` (client date ignored) |
| `GET /api/expenses?type=DAILY&month=yyyy-MM`  | category defaults to `DAILY`; month defaults to current month; newest first                                         |
| `GET /api/expenses/summary?type=DIET&month=yyyy-MM` | category-specific `{month,totalAmount,totalTransactions}`                                                     |
| `GET /api/expenses/{id}?type=DAILY`            | active expenses of the requested category only                                                                     |
| `DELETE /api/expenses/{id}?type=DAILY`         | **move to category Trash** (admin: any; user: own only)                                                             |
| `DELETE /api/expenses?type=DIET`               | **move all Diet expenses to Trash**; `TENANT_ADMIN` only                                                             |
| `GET /api/expenses/trash?type=DIET`            | category Trash (newest first) with `daysRemaining`; expired items are never returned                                |
| `POST /api/expenses/{id}/restore?type=DIET`    | restore to the matching category list                                                                               |
| `DELETE /api/expenses/trash/{id}?type=DIET`   | delete from that category's Trash: sets `isDeleted=true` (row retained in MongoDB)                                  |

Tenant APIs need `Authorization: Bearer <jwt>` (or the cookie) **and** `X-Tenant-ID: tenant_xxxx`. Errors: 400 missing tenant header · 401 bad/expired JWT · 403 not a member / unknown tenant / inactive tenant / insufficient role.

```bash
B=localhost:8080; H='Content-Type: application/json'
curl -s -XPOST $B/api/auth/register -H "$H" -d '{"fullName":"Alice","email":"alice@a.com","password":"Password123","tenantName":"Company A"}'
TOKEN=$(curl -s -XPOST $B/api/auth/login -H "$H" -d '{"email":"alice@a.com","password":"Password123"}' | python3 -c 'import sys,json;print(json.load(sys.stdin)["data"]["accessToken"])')
curl -s $B/api/expenses -H "Authorization: Bearer $TOKEN" -H "X-Tenant-ID: tenant_xxxx"
```

## 12. Tenant database architecture

Expenses store an `expenseType` of `DAILY` or `DIET`; category-specific lists, totals, and trash use the same tenant database. Existing documents without this field are treated as Daily expenses.

Master DB collections: `tenants` (unique `tenantId`), `users` (unique lower-cased `email`), `tenant_memberships` (unique `userId+tenantId`). Per tenant: DB `expense_tenant_<12 hex>` (generated server-side from a `SecureRandom` tenant id, validated against `^[a-z0-9_]{1,63}$`) with collection `expenses`. Each expense carries `isTrashed`/`trashedAt` and `isDeleted`/`deletedAt` (both flags start `false`). Auto-delete: a scheduled job (hourly) marks items trashed for more than 30 days as `isDeleted=true`; it binds each ACTIVE tenant's database explicitly and clears the context afterwards. Reads also hide expired items, so correctness doesn't depend on the job's timing. Provisioning explicitly creates the collection and indexes (Mongo would otherwise create the DB lazily). Registration creates registry records first (compensating cleanup if that fails), then provisions, then flips to `ACTIVE`.

## 13. Security implementation

BCrypt(12) passwords · HS256 JWT, secret from env, fails fast if weak · cookie `HttpOnly; SameSite=Strict; Secure(configurable)` · **CSRF** double-submit (`XSRF-TOKEN` cookie ↔ `X-XSRF-TOKEN` header) enforced for cookie-authenticated writes (Bearer requests and login/register are exempt) · CSP `script-src 'self'` (no inline JS/CSS), `X-Frame-Options: DENY`, no-referrer · generic login errors with constant-time-ish dummy hash · server text rendered via `textContent` only · no stack traces in responses.
Browser token trade-off: the JWT lives only in an HttpOnly cookie (unreadable by scripts); nothing sensitive is in `localStorage`. `tenantId`/name/role are kept in `sessionStorage` purely for UX and are re-validated by the server each time.

## 14. Tests

```bash
export DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock   # only if your Docker socket is non-standard (OrbStack)
mvn test        # Docker required: integration tests start mongo:7 via Testcontainers
```

`TenantIsolationIT` covers isolation tests 1-9, `TrashIT` (soft delete, restore, delete-from-trash, 30-day expiry/auto-purge, per-tenant and per-category trash), `ProvisioningFailureIT` covers test 10 (plus retry), `ExpenseApiIT` (category separation, month boundaries, auto-date, validation), `AuthApiIT` (registration, cookie flags, CSRF, multi-tenant selection), and unit tests for `TenantContext`, `TenantFilter`, routing factory, status machine, JWT, DB-name safety. Isolation tests also count documents directly in MongoDB, bypassing the app.

## 15. Common problems

- *"JWT_SECRET … missing"* → export it (see §7).
- *Connection refused / timeout on startup* → `docker compose up -d`; check `MONGODB_URI`.
- *Port 8080 busy* → `SERVER_PORT=8081`.
- *Testcontainers "Could not find a valid Docker environment"* → start Docker/OrbStack; set `DOCKER_HOST`.
- *403 on POST/DELETE from a custom client using the cookie* → send `X-XSRF-TOKEN` (value of the `XSRF-TOKEN` cookie), or use a Bearer token.
- *Registration says provisioning failed* → just sign in; the login retries the database setup.

## Known limitations

No "empty trash" button, no password reset/email verification, no login rate limiting/lockout, no member-invitation or tenant-suspension admin API (statuses can be changed in `expense_master.tenants`), logout is cookie-clearing only (JWTs are stateless until expiry), custom categories and budgets are not implemented, no HTTPS termination (run behind a TLS proxy and set `COOKIE_SECURE=true`).
