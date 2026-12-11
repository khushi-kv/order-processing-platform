# PROJECT.md: Order Processing Platform

The working reference for this project: what is being built, the rules every service follows, and
where things stand. The source plan is *Order Processing Platform: Final Plan* (24 Oct 2026); this
file records where the build deliberately differs from it.

**Current state:** infrastructure, 5 service skeletons and the User Service (register, login, JWT,
`/api/users/me`, admin seed, Swagger) are done (Day 1). Day 2, Product Service, is done
(catalogue, stock reserve/release, concurrency test). Next is Day 3, Order Service. The auth hardening in section 8 moved to after the finish. Target finish:
**Fri 25 Dec 2026**, working weekdays and weekends, 3–5 hrs a day (section 7). Sections 3 to 5 describe the target design.

## 1. Goal

A customer places an order through Kong. The order is **confirmed** only after Product reserves stock
and Payment succeeds; any failure **cancels** it and releases stock. Planned as 10 days: 8 build
days, 1 deployment day, 1 docs and interview-prep day.

## 2. Stack

| Area | Choice | Plan said |
|---|---|---|
| Language / framework | Java 25, Spring Boot 4.1.x | Java 21, Boot 3 |
| Database | PostgreSQL 18, one database per service | PostgreSQL 16 |
| Messaging | Apache Kafka 4.4, KRaft mode (no Zookeeper) | Kafka (KRaft) |
| Gateway | Kong 3.9, DB-less, `infra/kong/kong.yml` | Kong 3 |
| Auth | Spring Security + JWT (HS256) | same |
| Migrations | Flyway, `ddl-auto: validate` | Flyway |
| Quality | JUnit 5, Mockito, Testcontainers, JaCoCo, SonarQube (80% new-code gate) | same |
| Errors | Inventory API format: `timestamp`, `status`, `error`, `message`, `details[]` | same format as inventory API |

## 3. Services

| Service | Port | DB | Publishes | Consumes |
|---|---|---|---|---|
| user | 8081 | `user_db` | none | none |
| product | 8082 | `product_db` | `stock-reserved`, `stock-failed` | `order-created`, `order-cancelled` |
| order | 8083 | `order_db` | `order-created`, `order-confirmed`, `order-cancelled` | `stock-reserved`, `stock-failed`, `payment-success`, `payment-failed` |
| payment | 8084 | `payment_db` | `payment-success`, `payment-failed` | `stock-reserved` |
| notification | 8085 | none | none | `order-confirmed`, `order-cancelled` |

Services never call each other over REST. Clients only call Kong on `:8000`.

## 4. Conventions (every service)

**Layout.** `controller → service → repository`, plus `dto`, `entity`, `event`, `kafka`,
`exception`, `config` under `com.orderplatform.<service>`. A service only has the packages it
needs (User has no Kafka; Notification has no database or HTTP API).

**Auth.**
- User Service signs the JWT with claims `iss=order-platform`, `sub=<userId>`, `email`, `role`
  (`CUSTOMER` | `ADMIN`).
- Kong checks the signature and issuer.
- Each service reads `userId`, `email` and `role` from the token and enforces roles itself with
  `@PreAuthorize` (Kong only checks that the token is valid).
- Registration always creates `CUSTOMER`. The first admin is seeded from `ADMIN_EMAIL` and
  `ADMIN_PASSWORD`.
- Product: browsing (`GET /api/products/**`) is public; creating, updating and deleting products
  is `ADMIN` only.

**Errors.** One `@RestControllerAdvice` per service, every error (security ones included) in the
inventory API format:

```json
{ "timestamp": "...", "status": 400, "error": "Bad Request", "message": "Validation failed",
  "details": ["email: must be a well-formed email address"] }
```

Statuses: 400 (validation, malformed JSON, bad parameter), 401 (missing/invalid token, bad login),
403 (wrong role), 404, 405, 409 (duplicate), 415, 500 (generic message; details only logged).
No stack traces or SQL in responses.

**Events.**
- Every event carries `eventId`, `orderId`, `correlationId`, `occurredAt` plus its payload.
- The Kafka key is `orderId`, so all events for one order stay in sequence.
- Topics have 3 partitions; each service has one consumer group named after the service.
- Every consumer is idempotent: it stores processed `eventId`s and skips repeats.
- Consumers retry with backoff, then send the message to `<topic>.DLT`.

**Database.** Each service owns its schema through Flyway (`db/migration/V<n>__*.sql`). There are no
shared tables and no cross-service joins.

**Config and secrets.** Secrets come from environment variables or a git-ignored `.env`, with a
`.env.example` beside it. Profiles are `dev` (infrastructure in Docker, services in the IDE) and
`prod` (everything in Docker).

**Observability.** Kong sets a correlation ID, which every service passes on in Kafka headers and
logs. Actuator health runs on every service.

## 5. Saga

- **Success:** Order saves `CREATED` → `order-created` → Product reserves stock → `stock-reserved`
  (with unit prices and total) → Payment charges → `payment-success` → Order marks `CONFIRMED` →
  `order-confirmed` → Notification.
- **Out of stock:** `stock-failed` → Order marks `CANCELLED` → Notification.
- **Payment fails:** `payment-failed` → Order marks `CANCELLED` → `order-cancelled` → Product
  releases the stock and Notification tells the customer.
- **Stuck order:** a scheduled job cancels orders still `CREATED` after 5 minutes (moved to week 2).
- **Known limit:** saving an order and publishing its event are two separate steps. The outbox
  pattern is the first week-2 upgrade.

**Product stock rules.**
- Overselling is stopped with optimistic locking (`@Version`): a clashing update fails and is retried.
- Each reserved line is a `stock_reservations` row that keeps the price at reservation time
  (`unit_price`), so a later price change doesn't change the order.
- Releasing gives back only rows still `RESERVED`, then marks them `RELEASED`; repeating it does nothing.
- Products are soft-deleted (`deleted_at`): hidden from the catalogue and not reservable, but stock
  can still be released to them and their SKU is never reused.

## 6. Local environment

| Container | Port | Notes |
|---|---|---|
| postgres | 5432 | `infra/postgres/init-databases.sql` creates the 4 databases |
| kafka | 9092 | KRaft, single node |
| kafka-ui | 8090 | |
| kong | 8000 (admin 8001, localhost only) | Upstreams use `host.docker.internal` while services run in the IDE |
| sonarqube | 9000 | Only with `--profile sonar` |

## 7. Progress

Day 1 took about 4 working days (25–28 Oct, PR merged 11 Nov), so the PDF's 26 Oct – 4 Nov dates
are replaced by the schedule below: Mon–Thu only, 3–4 focused hours a day. No work happened
24–26 Nov, so the end moved from 15 Dec to Thu 17 Dec. Only a few sessions happened 2–9 Dec, so on
10 Dec the end moved again to **Fri 25 Dec**, now using weekends too.

| Day | Scope | Dates | Done when | Status |
|---|---|---|---|---|
| 1 | Setup: infra, 5 skeletons, JaCoCo/Sonar, User Service with JWT | 25 Oct – 11 Nov | Login returns a JWT | ✅ PR #1 merged; Sonar: 5 projects, `order-platform` gate, User Service 91.6% |
| 2 | Product: CRUD, stock, `@Version`, `stock_reservations` | 23 Nov – 11 Dec | Concurrent stock test passes | ✅ Catalogue API, reserve/release with `@Version` + 10 retries with random backoff; 10 racing orders for 5 units sell exactly 5; 49 tests |
| 3 | Order: place/view/cancel, `order-created`; Product reserves | 12–13 Dec | `stock-reserved` visible in Kafka UI | ⬜ |
| 4 | Payment (mock behind a `PaymentGateway` interface) + success path | 14–15 Dec | Order reaches `CONFIRMED` | ⬜ |
| 5 | Failure paths, stock release | 16 Dec | Failed payment restores stock | ⬜ |
| 6 | Idempotency, retries, DLTs; Notification (log only) | 17 Dec | Duplicate skipped, poison message in DLT | ⬜ |
| 7 | Kong: JWT, rate limit, CORS, correlation ID | 19 Dec | No token → 401, spam → 429 | ⬜ |
| 8 | 2 Testcontainers saga tests, Sonar on all 5 | 20–21 Dec | `mvn verify` green everywhere | ⬜ |
| 9 | Deployment: Dockerfiles, prod compose, VM, GitHub Actions | 22–23 Dec | Order flow works on the public URL | ⬜ |
| 10 | README with diagrams | 24 Dec | Fresh clone runs from README | ⬜ |

**Checkpoints:** Sun 13 Dec Order publishes events; Wed 16 Dec both failure paths work; Mon 21 Dec
`mvn verify` green. Fri 25 Dec is the buffer day. If a checkpoint is missed, cut in this order:
GitHub Actions, then deploy with Docker Compose on the VM only.

**Cuts to fit the dates:** auth hardening (section 8) and the stuck-order timeout move to after the
finish; no Postman polish; 2 saga tests instead of 3; Notification only logs (no
Mailtrap); Sonar runs at milestones (after Days 4, 7, 9), not daily; no domain/HTTPS; no demo video.

**How each step is built:** plan → logic → what's missing → what can be improved, agreed before
any code; then one small step is coded, checked and committed on its own.

## 8. Auth hardening (added, not in the PDF; moved to week 2)

Already done: BCrypt (8–72 characters), Spring Resource Server with the algorithm pinned and the
issuer checked, a startup check on the secret, stateless sessions, no role in registration, the same
error for an unknown email and a wrong password, `@PreAuthorize` in each service, Swagger with JWT.

| # | Item | Estimate | Status |
|---|---|---|---|
| 1 | Login timing fix: run BCrypt against a dummy hash when the email is unknown | 15 min | ⬜ |
| 2 | Refresh tokens: 15-min access token, hashed refresh token in the database, replaced on each use, reuse detection, cleanup of expired rows | 2 hrs | ⬜ |
| 3 | Logout: delete the refresh token | 20 min | ⬜ |
| 4 | Account lockout: 5 failures lock the account for 15 min | 45 min | ⬜ |
| 5 | README, Sonar scan, Swagger check | 20 min | ⬜ |

Total about 3.5 hrs. Not planned (future work, README only): RS256, password reset, change
password, cutting off sessions after a password or role change, email verification, MFA,
breach-password check, audit log, key rotation, OAuth login.

## 9. Out of scope (week 2)

Outbox pattern, refunds, shipping states, Redis cache, Prometheus + Grafana, Zipkin, auth hardening
(section 8), Mailtrap email, demo video, real payment gateway (Stripe test mode as a second
`PaymentGateway` implementation, using `pm_card_visa` / `pm_card_chargeDeclined`).
