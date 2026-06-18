# auth-service

A production-style authentication microservice built with **Java 21** and **Spring Boot 3**, following **Clean Architecture**. It issues stateless JWT access tokens, persists rotatable refresh tokens, exposes a token-introspection endpoint for other services, and protects login with per-IP rate limiting.

It is designed to sit in front of internal services (e.g. an `order-api` and a `payment-api`) that validate access by calling `POST /auth/introspect` rather than sharing a signing secret.

---

## Live Demo

**Base URL:** https://auth-service-81m6.onrender.com

> ⚠️ **Cold start:** hosted on Render's free tier, which spins the instance down after ~15 minutes of inactivity. The **first** request may take **30–60 seconds** while the service wakes up — just retry if it times out.

```bash
# Register a new user
curl -s -X POST https://auth-service-81m6.onrender.com/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"demo@example.com","password":"s3cret-pass"}'

# Login (returns a fresh access + refresh token pair)
curl -s -X POST https://auth-service-81m6.onrender.com/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"demo@example.com","password":"s3cret-pass"}'
```

---

## Stack

| Concern | Technology |
|---|---|
| Language | Java 21 (records, pattern-friendly domain) |
| Framework | Spring Boot 3.4 (Web, Security, Data JPA, Validation) |
| Auth tokens | [jjwt](https://github.com/jwtk/jjwt) 0.12 (HS384 JWT) |
| Password hashing | BCrypt (strength 12) |
| Database | PostgreSQL 16 |
| Migrations | Flyway |
| Build | Gradle (Kotlin DSL) + wrapper |
| Tests | JUnit 5 + Testcontainers (real Postgres) |
| Local infra | Docker Compose |

---

## Architecture

Clean Architecture in four layers. The dependency rule points **inward**: `domain` knows nothing about the framework, `application` depends only on `domain` and on its own **ports** (interfaces), and all framework/IO code lives in `infra`.

```
┌─────────────────────────────────────────────────────────────┐
│  api            Controllers · DTOs (records) · error handler │  HTTP boundary
│                 AuthController, RegisterRequest, ...          │
├─────────────────────────────────────────────────────────────┤
│  application    Use cases + ports (interfaces)               │  orchestration
│                 RegisterUseCase ... IntrospectUseCase        │
│                 ports: PasswordHasher, TokenService          │
├─────────────────────────────────────────────────────────────┤
│  domain         Pure business model — no Spring, no JPA      │  core rules
│                 User, RefreshToken, UserStatus               │
│                 repository interfaces, domain exceptions     │
├─────────────────────────────────────────────────────────────┤
│  infra          Adapters: implement the ports & repositories │  framework / IO
│                 JPA entities, Spring Data repos,             │
│                 JwtTokenProvider, BCryptPasswordHasher,      │
│                 LoginRateLimitFilter, SecurityConfig         │
└─────────────────────────────────────────────────────────────┘
          ▲ inward dependencies only — infra → application → domain
```

```
com.example.authservice
├── api
│   ├── controller   → AuthController
│   ├── dto          → *Request / *Response (Java records)
│   └── error        → ApiError, GlobalExceptionHandler
├── application
│   ├── port         → PasswordHasher, TokenService
│   └── usecase      → Register/Login/Refresh/Logout/Introspect + result records
├── domain
│   ├── model        → User, RefreshToken, UserStatus
│   ├── repository   → UserRepository, RefreshTokenRepository (interfaces)
│   └── exception    → AuthException + subtypes
└── infra
    ├── entity       → UserEntity, RefreshTokenEntity (JPA)
    ├── repository   → Spring Data repos + adapters implementing domain repos
    ├── security     → JwtTokenProvider, BCryptPasswordHasher, LoginRateLimitFilter
    └── config       → SecurityConfig, PropertiesConfig
```

---

## Endpoints

Base URL: `http://localhost:8080`. All request/response bodies are JSON.

### `POST /auth/register`
Creates an `ACTIVE` user and returns a fresh token pair.

**Request**
```json
{ "email": "alice@example.com", "password": "s3cret-pass" }
```
**Response** `201 Created`
```json
{
  "accessToken": "eyJhbGciOiJIUzM4NCJ9...",
  "refreshToken": "50405551-b472-4cfe-8221-a006b38d9a52",
  "tokenType": "Bearer"
}
```
Errors: `409 email_already_used`, `400 validation_error`.

### `POST /auth/login`
Authenticates credentials and issues a new token pair. Rate limited to **5 attempts/min per IP**.

**Request**
```json
{ "email": "alice@example.com", "password": "s3cret-pass" }
```
**Response** `200 OK` — same shape as register.

Errors: `401 invalid_credentials`, `403 user_not_active`, `429 too_many_requests`.

### `POST /auth/refresh`
Validates a stored refresh token (not revoked, not expired, owner still `ACTIVE`) and issues a new access token. The refresh token itself is returned unchanged.

**Request**
```json
{ "refreshToken": "50405551-b472-4cfe-8221-a006b38d9a52" }
```
**Response** `200 OK`
```json
{
  "accessToken": "eyJhbGciOiJIUzM4NCJ9...(new)",
  "refreshToken": "50405551-b472-4cfe-8221-a006b38d9a52",
  "tokenType": "Bearer"
}
```
Errors: `401 invalid_refresh_token`, `403 user_not_active`.

### `POST /auth/logout`
Revokes the refresh token of the current device (sets `revokedAt`). Idempotent — unknown/already-revoked tokens return the same status.

**Request**
```json
{ "refreshToken": "50405551-b472-4cfe-8221-a006b38d9a52" }
```
**Response** `204 No Content`

### `POST /auth/introspect`
Validates an access token's **signature + expiration** and confirms the user still exists and is `ACTIVE`. Intended for other services to verify tokens without holding the signing key.

**Request**
```json
{ "token": "eyJhbGciOiJIUzM4NCJ9..." }
```
**Response** `200 OK` (valid)
```json
{ "active": true, "userId": "d9ad13f7-5f6b-4750-b0a2-b49047d27020", "email": "alice@example.com" }
```
**Response** `200 OK` (invalid/expired/blocked)
```json
{ "active": false, "userId": null, "email": null }
```

---

## End-to-end flow

```
 Client                         auth-service                     Postgres
   │                                  │                              │
   │ 1. POST /auth/register           │                              │
   │─────────────────────────────────▶  create user (BCrypt hash)   │
   │                                  │  store refresh token ───────▶│
   │ ◀── 201 {access, refresh} ───────│                              │
   │                                  │                              │
   │ 2. POST /auth/login              │                              │
   │─────────────────────────────────▶  verify password             │
   │                                  │  issue new refresh token ───▶│
   │ ◀── 200 {access, refresh} ───────│                              │
   │                                  │                              │
   │ 3. call downstream service with  │     order-api / payment-api  │
   │    Authorization: Bearer <access>│        │                     │
   │                                  │        │ POST /auth/introspect│
   │                                  │ ◀──────┤ {token}              │
   │                                  │ ───────▶ {active,userId,email}│
   │                                  │                              │
   │ 4. POST /auth/refresh (access expired after 15 min)             │
   │─────────────────────────────────▶  validate refresh token ────▶│
   │ ◀── 200 {new access} ────────────│                              │
   │                                  │                              │
   │ 5. POST /auth/logout             │                              │
   │─────────────────────────────────▶  revoke refresh token ──────▶│
   │ ◀── 204 ─────────────────────────│   (access stays valid until  │
   │                                  │    it expires — see below)   │
```

---

## Technical decisions

### Stateless access token (15 min) vs stateful refresh token (30 days)
The **access token** is a self-contained JWT signed with HS384. Any service can validate it without a database round-trip, which keeps the hot path fast and lets the auth service scale independently. The trade-off of a self-contained token is that it cannot be revoked individually — so its lifetime is kept short (**15 minutes**) to bound the blast radius of a leaked token.

The **refresh token** is a random UUID stored in Postgres with `expiresAt` and `revokedAt`. Because it is stateful, it *can* be revoked at any time and lives long (**30 days**) so users stay signed in without re-entering credentials. Short-lived stateless + long-lived stateful is the standard way to get both performance and revocability.

### Why logout does not invalidate the access token
Logout revokes the **refresh token** only. The access token is stateless by design: nothing is stored server-side to flip off, so it remains valid until it expires (at most 15 minutes later). Making logout instant for access tokens would require checking a revocation list on every request — which would turn the stateless token back into a stateful one and defeat its purpose. The 15-minute TTL is the deliberate, bounded cost of that design. (For hard, immediate revocation, the introspection endpoint already re-checks user status — a `BLOCKED`/`SUSPENDED` user fails introspection immediately.)

### Why BCrypt strength 12
BCrypt is adaptive: the cost factor sets how many hashing rounds run, so it can be tuned to stay expensive as hardware improves. **Strength 12** (2¹² rounds) is a current, widely recommended balance — slow enough (tens of milliseconds per hash) to make offline brute-force attacks costly, fast enough not to hurt login latency or become a DoS vector.

### Why token introspection instead of sharing the signing secret
Downstream services (`order-api`, `payment-api`) verify tokens by calling `POST /auth/introspect` rather than holding the JWT signing key. This means:
- **The secret never leaves the auth service.** Fewer copies of the key = smaller attack surface; rotating the key touches one service.
- **Validation includes live user state.** Introspection re-checks that the user still exists and is `ACTIVE`, so a blocked/suspended user is rejected immediately — something static signature verification alone cannot do.
- **Central control.** Auth policy lives in one place instead of being duplicated (and drifting) across every consumer.

The cost is a network call per validation; for latency-sensitive paths a service may cache introspection results for a few seconds.

### Rate limiting (in-memory) — and its limitation
`POST /auth/login` is capped at **5 attempts per minute per IP** via a fixed-window in-memory filter (`LoginRateLimitFilter`). This is simple and dependency-free, and it works correctly for a single instance.

**Limitation:** the counters live in the JVM heap, so each instance has its own window. Behind a load balancer with N replicas the effective limit becomes ~`5 × N`. For production, back the limiter with **Redis** (shared counters / sliding window) so the limit is enforced cluster-wide.

---

## Run locally

Requirements: JDK 21, Docker.

```bash
# 1. start Postgres
docker compose up -d

# 2. run the service (Flyway applies migrations on boot)
./gradlew bootRun
```

The API is available at `http://localhost:8080`. Quick smoke test:

```bash
curl -s -X POST http://localhost:8080/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"alice@example.com","password":"s3cret-pass"}'
```

Configuration (overridable via environment variables):

| Variable | Default | Purpose |
|---|---|---|
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/authdb` | JDBC URL |
| `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | `auth` / `auth` | DB credentials |
| `PORT` | `8080` | HTTP port (Render injects this automatically) |
| `AUTH_JWT_SECRET` | dev key in `application.yml` | Base64 256-bit HMAC key — **set this in production** |
| `AUTH_JWT_ACCESS_TTL_MINUTES` | `15` | Access-token lifetime in minutes |

---

## Deploy (Docker / Render)

The service ships a multi-stage `Dockerfile` (Java 21, non-root, container-aware heap). Flyway runs migrations in a dedicated **`auth`** schema on startup.

```bash
docker build -t auth-service .
docker run -p 8080:8080 \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://<host>:5432/authdb \
  -e SPRING_DATASOURCE_USERNAME=... -e SPRING_DATASOURCE_PASSWORD=... \
  -e AUTH_JWT_SECRET=<base64-256-bit-key> \
  auth-service
```

On **Render**: create a *Web Service* from this repo (Docker runtime) plus a managed PostgreSQL instance, set the environment variables above (Render injects `PORT`), and point the health check at `/actuator/health`.

---

## Run the tests

```bash
./gradlew test
```

Tests use **Testcontainers** to spin up a real PostgreSQL container (Docker must be running). `AuthFlowIntegrationTest` covers the full lifecycle end-to-end:

1. Register → token pair
2. Login → token pair
3. Introspect a valid access token → `active: true`
4. Logout → refresh token revoked
5. Introspect after logout → **still `active: true`** (access token is stateless)
6. Refresh with the revoked token → `401`

…plus a rate-limit test asserting the 6th login within a minute returns `429`.

---

## Next steps

- **Redis-backed rate limiting** — replace the in-memory window with a shared Redis sliding window so the limit holds across instances.
- **OAuth2 social login** — add Google and GitHub sign-in, mapping external identities onto the existing `User` model.
- **Integration with `order-api` and `payment-api`** — wire those services to call `/auth/introspect` (with short-lived caching) so they validate access without the signing key.
