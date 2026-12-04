# Budget Tracker

> **One line:** A multi-user personal-finance REST API in Java 21 / Spring Boot 4 with stateless JWT auth (access + rotating refresh tokens), Flyway-owned PostgreSQL schema, and an authenticated income-creation endpoint.

---

## Table of Contents

- [Start Here](#start-here-if-you-only-read-three-things)
- [Five-Minute Explanation](#five-minute-explanation)
- [Getting Started](#getting-started)
- [Repository Map](#repository-map)
- [Architecture & Boundaries](#architecture--boundaries)
- [Code Paths (Evidence, Not Inference)](#code-paths-evidence-not-inference)
- [API Reference](#api-reference)
- [Error Contract](#error-contract)
- [Security Design Decisions](#security-design-decisions)
- [Income Feature: Decisions & Justifications](#income-feature-decisions--justifications)
- [Database Schema](#database-schema)
- [Testing](#testing)
- [Roadmap](#roadmap)
- [Project Metadata](#project-metadata)

---

## Start Here (if you only read three things)

| Order | File | Why it matters |
|---|---|---|
| 1 | [`BudgetTrackerApplication.java`](src/main/java/com/olawale/budgettracker/BudgetTrackerApplication.java) | The single Spring Boot entry point |
| 2 | [`SecurityConfig.java`](src/main/java/com/olawale/budgettracker/config/SecurityConfig.java) | The **only** "who may enter" rule set + filter chain order |
| 3 | [`AuthService.java`](src/main/java/com/olawale/budgettracker/service/AuthService.java) | All authentication business logic (including token minting) |

For the income feature specifically, add [`IncomeService.java`](src/main/java/com/olawale/budgettracker/service/IncomeService.java) — it is where the authenticated user becomes the record owner.

---

## Five-Minute Explanation

- **Primary tasks in code:** register / login / refresh users; create income records owned by the authenticated user.
- **Primary inputs:** HTTP JSON requests; `Authorization: Bearer <access_token>` headers; PostgreSQL rows.
- **Primary outputs:** JSON DTO responses; writes to `users`, `refresh_tokens`, `incomes`; `401/400/409/429` JSON errors.
- **Runtime:** Java 21, Spring Boot 4.0.9, PostgreSQL, Flyway, jjwt 0.12.6 (HS256), BCrypt, Bucket4j 8.10.1, Lombok.
- **Layer rule:** controller (HTTP only) → service (business rules + transaction) → repository (persistence only) → database. DTOs are the only API boundary; JPA entities never cross it.
- **Main code path (income):**
  `POST /api/v1/incomes` → `RateLimitFilter` → `JwtAuthenticationFilter` (sets principal = JWT subject = user id) → `IncomeController` (`@Valid`) → `IncomeService` (principal → `findById` → save) → `IncomeResponse`.
- **No frontend exists** in this repository: `src/main/resources/static/` and `templates/` are empty. API-only project.

---

## Getting Started

### Prerequisites

- Java 21+
- Docker (for PostgreSQL) — or any reachable PostgreSQL instance
- Maven (or the included `./mvnw` wrapper)

### 1. Start the database

```bash
docker compose up -d
```

Database `budget_tracker` on `localhost:5432` (see `application.properties` for credentials used locally).

### 2. JWT secret (env wins; dev fallback exists)

```bash
export APP_JWT_SECRET="$(openssl rand -base64 32)"   # or: source .env.local
./mvnw spring-boot:run
```

`application.properties` declares
`app.jwt.secret=${APP_JWT_SECRET:<dev-only fallback>}`. The environment variable
**always wins**; the fallback exists so a fresh terminal still boots during
development. **Production must inject a real secret** — the fallback is a
committed, public key and is not safe beyond local use.

### 3. Verify

```bash
curl http://localhost:8080/actuator/health     # {"status":"UP"} — public endpoint
```

Flyway applies `V1`, `V2`, `V3` on boot; Hibernate then **validates** entities
against that schema (`ddl-auto=validate`) and never mutates it.

---

## Repository Map

```
src/main/java/com/olawale/budgettracker/
├── BudgetTrackerApplication.java       Spring Boot entry point
├── config/
│   └── SecurityConfig.java             filter chain, URL rules, 401 entry point, PasswordEncoder bean
├── controller/
│   ├── RegisterController.java         POST /api/v1/auth/register → 201
│   ├── LoginController.java            POST /api/v1/auth/login, /refresh → 200
│   └── IncomeController.java           POST /api/v1/incomes → 201
├── dto/
│   ├── auth/AuthResponse.java          single token-pair contract for all three auth endpoints
│   ├── login/                          LoginRequest, RefreshRequest
│   ├── register/RegisterRequest.java
│   └── income/
│       ├── CreateIncomeRequest.java    amount only — no userId, no timestamps
│       └── IncomeResponse.java         id, amount, createdAt only
├── entity/                             User, RefreshToken, Income (never serialized directly)
├── exception/                          domain exceptions + one GlobalExceptionHandler
├── repository/                         UserRepository, RefreshTokenRepository, IncomeRepository
├── security/
│   ├── JwtAuthenticationFilter.java    Bearer token → SecurityContext (principal = user id)
│   └── RateLimitFilter.java            per-IP bucket on auth paths only
└── service/
    ├── AuthService.java                register/login/refresh + one issueTokenPair mint point
    ├── JwtService.java                 HS256 issue/verify; type, fid, jti claims
    └── IncomeService.java              authenticated-user resolution + income creation
src/main/resources/
├── application.properties
└── db/migration/V1…V3                  Flyway-owned schema
src/test/java/com/olawale/budgettracker/
├── BudgetTrackerApplicationTests.java  context load
├── service/IncomeServiceTest.java      5 Mockito unit tests
└── income/IncomeApiIntegrationTest.java 10 MockMvc + real-PostgreSQL tests
```

**Structural choices visible in the code:**
- Filters are deliberately **not** `@Component`s — `SecurityConfig` constructs them manually so Boot doesn't also register them as global servlet filters (double execution).
- All three auth endpoints return the same `AuthResponse` record — clients write token handling once.
- `AuthService.issueTokenPair(...)` is the single mint point; auth flows cannot drift.

---

## Architecture & Boundaries

```
HTTP request
   │
   ▼
RateLimitFilter ───────── 429 if IP exceeded its auth budget (auth paths only)
   │
   ▼
JwtAuthenticationFilter ─ verifies "access" token, sets principal = user id
   │
   ▼
SecurityConfig ────────── single enforcement point: who may enter (401/403)
   │
   ▼
Controller (@RestController, @Valid, @RequestBody) ─ thin: HTTP ⇄ DTO
   │
   ▼
Service (@Transactional) ─ business rules, ownership, hashing, rotation
   │
   ▼
Repository (Spring Data JPA) ─ persistence only
   │
   ▼
PostgreSQL (Flyway-versioned schema, DB constraints active)
```

| Boundary | Owned by | Never crosses |
|---|---|---|
| Presentation | controllers + `dto/*` | entities, SQL, security internals |
| Business logic | `service/*` | HTTP types (`ResponseEntity`) |
| Persistence | `repository/*`, `entity/*` | validation rules, token handling |
| Cross-cutting | `config`, `security`, `exception` | business rules |

---

## Code Paths (Evidence, Not Inference)

### Income creation — request to row

1. `JwtAuthenticationFilter.doFilterInternal` verifies the token via
   `JwtService.verify(token, "access")` and sets a
   `UsernamePasswordAuthenticationToken` whose **principal is `claims.getSubject()`** — the user id string.
2. `SecurityConfig.authorizeHttpRequests` requires authentication for
   `/api/v1/incomes/**`; missing/invalid token ⇒ the custom entry point writes `401`.
3. `IncomeController.createIncome` (`@PostMapping`, `@Valid @RequestBody
   CreateIncomeRequest`) delegates to `incomeService.createIncome(request)`.
4. `IncomeService.resolveAuthenticatedUser` reads the principal from
   `SecurityContextHolder`, parses it to `Long`, calls `userRepository.findById` —
   an indexed PK lookup. An unresolvable identity throws
   `AuthenticatedUserNotFoundException` → `401`.
5. `IncomeService` saves `Income.builder().user(owner).amount(...).build()` inside
   `@Transactional`; `@PrePersist` stamps `createdAt`.
6. `IncomeResponse.from(saved)` maps **only** `id`, `amount`, `createdAt` to JSON.

### Refresh — the security-critical path

`LoginController.refresh` → `AuthService.refresh` →
`JwtService.verify(token, "refresh")` (type claim enforced) →
`RefreshTokenRepository.findByTokenHash(SHA-256)` →
`spendToken` (atomic conditional UPDATE; `0` rows = concurrent double-spend) →
`revokeAllInFamily` on reuse → `issueTokenPair` (new pair, same family).
The method is `@Transactional(noRollbackFor = InvalidTokenException.class)` so
the family burn **commits even though the method throws**.

---

## API Reference

Base URL: `http://localhost:8080`. All bodies `application/json`.
Error timestamps are UTC (`Instant`).

### Auth endpoints (unchanged by the income feature)

| Endpoint | Method | Auth | Success |
|---|---|---|---|
| `/api/v1/auth/register` | POST | public | `201` + `AuthResponse` (auto sign-in) |
| `/api/v1/auth/login` | POST | public | `200` + `AuthResponse` |
| `/api/v1/auth/refresh` | POST | public | `200` + rotated `AuthResponse` |
| `/actuator/health` | GET | public | `200` `{"status":"UP"}` |

`AuthResponse` shape (all three auth endpoints):

```json
{
  "accessToken": "eyJ...", "refreshToken": "eyJ...", "tokenType": "Bearer",
  "accessTokenExpiresInSeconds": 900,
  "user": { "id": 1, "fullName": "Jane Doe", "email": "jane@example.com" }
}
```

Access token TTL 15 min (stateless); refresh TTL 7 days (DB-backed, rotating,
single-use, family-revocable). Full rules: [`AuthService.java`](src/main/java/com/olawale/budgettracker/service/AuthService.java).

### `POST /api/v1/incomes` (new)

**Headers:** `Authorization: Bearer <access_token>`, `Content-Type: application/json`

**Request body** — the only accepted field:

```json
{ "amount": 50000.00 }
```

| Field | Type | Constraints |
|---|---|---|
| `amount` | JSON number | `@NotNull`, `@DecimalMin("1.00")`, `@Digits(15,2)` |

`userId`, `createdAt`, ids and entity relationships are **absent by design** —
unknown properties are ignored, and ownership always comes from the token.

**Response — `201 Created`:**

```json
{ "id": 1, "amount": 50000.0, "createdAt": "2026-12-01T22:00:00.123456789Z" }
```

`createdAt` is an `Instant` mapped to PostgreSQL `TIMESTAMPTZ` — the repository's
established timestamp convention (see [decisions](#income-feature-decisions--justifications)).

**Errors:**

| Status | When |
|---|---|
| `400` | Missing amount, `< 1.00`, negative, zero, > 2 fractional digits, malformed JSON |
| `401` | Missing / invalid / expired / wrong-type access token, or unresolvable user |
| `400` | Rare DB constraint breach — fixed generic message, no SQL leaked |
| `500` | Unexpected error — generic message; full trace logged server-side only |

**Postman quick check:**

```bash
# 1. login → copy accessToken from the response
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"jane@example.com","password":"s3cret-pass"}'

# 2. create income
curl -X POST http://localhost:8080/api/v1/incomes \
  -H 'Content-Type: application/json' -H 'Authorization: Bearer <accessToken>' \
  -d '{"amount":50000.00}'
```

---

## Error Contract

One shape, produced by the single `@RestControllerAdvice`
([`GlobalExceptionHandler.java`](src/main/java/com/olawale/budgettracker/exception/GlobalExceptionHandler.java)):

```json
{
  "status": 400,
  "message": "Validation failed",
  "fieldErrors": { "amount": "Income must be at least 1.00" },
  "timestamp": "2026-12-01T21:30:00Z"
}
```

| Exception | Status | Message policy |
|---|---|---|
| `MethodArgumentNotValidException` | `400` | Per-field messages |
| `HttpMessageNotReadableException` | `400` | `Malformed request body` (added with the income feature — was a raw 500) |
| `EmailAlreadyExistsException` | `409` | Names the email the caller just supplied |
| `InvalidCredentialsException` | `401` | Generic — never says which half failed |
| `InvalidTokenException` | `401` | Generic — never distinguishes why the token died |
| `AuthenticatedUserNotFoundException` | `401` | Generic; client should re-authenticate |
| `DataIntegrityViolationException` | `400` | Fixed generic text; SQL/table/constraint names never serialized |
| Any `Exception` | `500` | `An unexpected error occurred`; full trace logged server-side |
| Unauthenticated request | `401` | `Authentication required` + `WWW-Authenticate: Bearer` |
| Rate limited | `429` | `Too many requests` + `Retry-After: 60` |

---

## Security Design Decisions

Each decision below is a response to a concrete failure mode visible in the code.

1. **Refresh hashes, never raw tokens.** `refresh_tokens.token_hash` = SHA-256 hex. A DB leak yields zero API-usable credentials.
2. **Rotate + families + reuse detection.** A spent token presented twice is indistinguishable from theft → `revokeAllInFamily` burns every descendant; logged at `ERROR`.
3. **Atomic compare-and-spend.** `spendToken` is one conditional `UPDATE ... WHERE revoked = false`; concurrent double-spend can't both win.
4. **`noRollbackFor` on the failure path.** Security-critical writes (family burn) must commit even though the method throws.
5. **Timing equalization on login.** Unknown emails still run BCrypt against a dummy hash; response time can't enumerate accounts.
6. **One indistinguishable `401`** for wrong email/password. Register's `409` is a deliberate UX trade-off (signup existence is public).
7. **Per-IP Bucket4j on auth endpoints only**, before JWT verification. Known limit: in-JVM buckets — move to gateway/shared store for multi-instance.
8. **Truly stateless chain.** `STATELESS` sessions, CSRF disabled (tokens live in the header), no `httpBasic`/`formLogin`; a custom entry point restores correct `401 + WWW-Authenticate` after removing Spring's default door.
9. **The JWT filter never rejects on its own.** It leaves bad requests anonymous; `SecurityConfig` is the single place to audit "who may enter".
10. **Type-claim separation.** `type=access` vs `type=refresh` asserted on every verification — tokens cannot cross endpoints.
11. **`JwtService.verify` returns `Optional.empty()`** for every JWT failure — no `500` that reveals why.
12. **One email normalization rule** (`trim().toLowerCase(Locale.ROOT)`) in `AuthService`, applied at every entry point.
13. **Flyway owns schema; Hibernate validates.** `CHECK`/FK constraints are real database truth, never application-only assumptions.
14. **`DispatcherType.ERROR` permitted** — otherwise Tomcat's internal `/error` forward would turn every 404 on a protected route into a 401.
15. **`@ManyToOne(LAZY)` from `RefreshToken` to `User`** — the user row is re-fetched deliberately after the bulk spend clears the persistence context (otherwise `LazyInitializationException`).

---

## Income Feature: Decisions & Justifications

The income implementation had a written design brief with specific suggestions. The choices actually made — and why they differ where they do — are recorded here so a reviewer can follow the reasoning.

| Decision made | Brief suggested | Justification |
|---|---|---|
| **`TIMESTAMPTZ` + `Instant`** for `incomes.created_at`; response `createdAt` carries `Z` | `TIMESTAMP` + `LocalDateTime`; example showed an offset-less string | The repo already maps `users.created_at` and `refresh_tokens.expires_at` as `TIMESTAMPTZ`↔`Instant` with `@PrePersist`. Introducing a second time convention would make the API inconsistent and lose timezone correctness. Brief §3 explicitly permits following established project conventions over its example. |
| **`NUMERIC(17,2)`** for income amount | Exactly that — adopted | `@Digits(integer=15, fraction=2)` fits precisely inside 17/2, so no valid request can ever be truncated or rejected by the DB scale. Contrast: V1 transactions use `NUMERIC(15,2)` — a *different* table with a different historical decision; the income brief's wider type was followed deliberately. |
| **`CHECK (amount >= 1.00)`** | Adopted | Database enforces the floor independently of `@DecimalMin`. Java validation can change; the DB invariant cannot be bypassed by a future code path, a script, or a bug. |
| **Owner from `SecurityContextHolder` principal** → `findById` | Same — adopted | The existing `JwtAuthenticationFilter` already puts the user id string in the principal. Parsing that and doing one indexed PK lookup is the shortest correct path; no second auth abstraction was invented. |
| **Request DTO has exactly one field** (`amount`) | Same — adopted | Structurally prevents the client from choosing an owner or a timestamp. Unknown `userId` is ignored by Jackson and the test suite proves the persisted owner is the token's user. |
| **`@PrePersist` for `createdAt`** | Lifecycle callback or service assignment — callback chosen | Matches `User`/`RefreshToken`. Service-level assignment would duplicate a working convention and let a second call site forget it. |
| **`IncomeRepository.countByUser_Id` added** | "Standard save only" for creation | Satisfies §9's "never retrieve all incomes when only one user's data is required" as the ready primitive for a future listing endpoint; it adds no custom SQL. |
| **4 new handlers added to the existing advice class** | Integrate with existing `@RestControllerAdvice` | Malformed JSON previously escaped as 500 and there was no 500 catch-all — both violate this feature's error contract. The change is confined to the one existing handler class; no competing handler was created. |
| **No rate limiting on `/incomes`** | Do not introduce a dependency | Per §17. Existing `RateLimitFilter` guards auth paths only; frontend duplicate-submission prevention is *not* server-side protection — recorded as future hardening. |
| **No frontend work** | Implement if present | `static/` and `templates/` are empty — no framework, API client, or token store exists to integrate with. Report: cannot be performed here. |
| **No locking / idempotency / totals cache** | Out of scope | Independent inserts need no locking; a derived sum must not be stored (race-prone). Both are documented as future considerations, not invented implementations. |

---

## Database Schema

Flyway migrations live in `src/main/resources/db/migration/`. Never edit an
applied migration — add the next sequential version.

### V1 — core tables

```
users
├── id            BIGINT identity PK
├── full_name     VARCHAR(100) NOT NULL
├── email         VARCHAR(255) NOT NULL UNIQUE
├── password_hash VARCHAR(255) NOT NULL          -- BCrypt
└── created_at    TIMESTAMPTZ NOT NULL

categories                                       -- reserved for a later phase
├── id        BIGINT identity PK
├── user_id   BIGINT → users(id)
├── name      VARCHAR(100) NOT NULL
├── type      VARCHAR(20) CHECK IN ('INCOME','EXPENSE')
├── UNIQUE (user_id, name, type)
└── UNIQUE (id, type)      -- target of the transaction type-lock FK

transactions                                     -- reserved for a later phase
├── id               BIGINT identity PK
├── user_id          BIGINT → users(id)
├── category_id      BIGINT, (category_id,type) → categories(id,type)
├── type             VARCHAR(20) CHECK IN ('INCOME','EXPENSE')
├── amount           NUMERIC(15,2) CHECK (amount > 0)
├── description      TEXT
├── transaction_date DATE NOT NULL
└── indexes on user_id, category_id, transaction_date
```

### V2 — refresh token registry

```
refresh_tokens
├── id         BIGINT identity PK
├── user_id    BIGINT → users(id)
├── token_hash VARCHAR(64) NOT NULL UNIQUE        -- SHA-256 hex
├── family_id  UUID NOT NULL                      -- rotation lineage
├── expires_at TIMESTAMPTZ NOT NULL
├── revoked    BOOLEAN NOT NULL DEFAULT FALSE
└── indexes on family_id, user_id
```

### V3 — incomes (new)

```
incomes
├── id         BIGINT identity PK
├── user_id    BIGINT NOT NULL → users(id)        -- fk_incomes_user
├── amount     NUMERIC(17,2) NOT NULL             -- chk_income_amount: >= 1.00
├── created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
└── index on user_id                              -- idx_incomes_user_id
```

---

## Testing

### Commands

```bash
./mvnw test                                          # everything (16 tests)
./mvnw test -Dtest='IncomeServiceTest,IncomeApiIntegrationTest'   # income only
```

Results: `target/surefire-reports/*.txt`. Current state: **16/16 pass, BUILD SUCCESS**.

### What each suite proves

| Suite | Mechanism | Coverage |
|---|---|---|
| `IncomeServiceTest` (5) | Mockito unit tests, no DB/HTTP | amount persistence, ownership from principal, DTO mapping, unresolvable user, missing context |
| `IncomeApiIntegrationTest` (10) | `@SpringBootTest` + MockMvc against the configured PostgreSQL | Flyway schema, 201 contract, all 400 cases, 401 (missing/forged/expired), `userId` injection ignored, DB CHECK and FK rejection, independent inserts |
| `BudgetTrackerApplicationTests` (1) | Original context-load test | whole application context boots (auth untouched) |

Integration tests create timestamp-suffixed users and delete their rows in `@AfterEach`;
no Testcontainers dependency exists — the project's own configured PostgreSQL
is the integration target, matching the pre-existing convention.

### Manual (Postman / curl)

Register → login → copy `accessToken` → `POST /api/v1/incomes` with
`{"amount": 50000.00}`. Verify rejections with `0`, `-5`, `0.99`, `10.999`,
`{}`, malformed JSON, and a request without/with a tampered Bearer token.
If port 8080 is occupied by another local process, run with
`-Dspring-boot.run.arguments=--server.port=8081`.

---

## Roadmap

- [x] Authentication layer: register / login / refresh with rotation & reuse detection
- [x] Income creation endpoint with DB-enforced amount floor and ownership
- [ ] Income listing / summary endpoints (`countByUser_Id` primitive already present)
- [ ] Categories CRUD API (schema already migrated and FK-locked)
- [ ] Transactions CRUD API with pagination and date-range queries
- [ ] Frontend (none exists in this repository) with amount form, loading state, and 401→refresh→retry
- [ ] Rate limiting on `/incomes` and shared-store limiting for multi-instance
- [ ] Scheduled purge of expired/revoked `refresh_tokens`
- [ ] Testcontainers-based DB tests (current integration tests use configured PostgreSQL)

---

## Project Metadata

- Group / artifact: `com.olawale:budget-tracker`
- Base package: `com.olawale.budgettracker`
- Build: `./mvnw clean verify`
- Spring Boot 4.0.9 · Java 21 · PostgreSQL · Flyway
- **Evidence note:** every behavior in this document is grounded in the files linked above; no frontend, scheduler, or additional service exists in the inspected repository.
