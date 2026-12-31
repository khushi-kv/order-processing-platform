# PROJECT.md: Order Processing Platform

The working reference for this project: what is being built, the rules every service follows, and
where things stand. The source plan is *Order Processing Platform: Final Plan* (24 Oct 2026); this
file records where the build deliberately differs from it.

**Current state (1 Jan 2027):** all 5 services and the Kong gateway are built, merged and working
together locally. Left: retries with dead-letter topics, end-to-end saga tests and deployment, planned for
4–7 Jan 2027 (section 7).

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
- Each service with an API checks the token's signature and issuer itself, reads `userId` and `role`
  from it, and enforces roles with `@PreAuthorize`. Kong doesn't check tokens, so a service stays
  protected even if someone gets past the gateway.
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
- Consumers that change data are idempotent through what they already saved, not a list of
  `eventId`s: Product finds the order's reservation, Payment the order's payment, Order the order's
  status. Notification only logs, so a repeated message is logged again.
- Failed messages: Order tries 10 times, 1 second apart; the other services use Spring Kafka's default
  quick retries. After that the message is logged and dropped. **Planned:** one retry rule everywhere,
  then a dead-letter topic.

**Database.** Each service owns its schema through Flyway (`db/migration/V<n>__*.sql`). There are no
shared tables and no cross-service joins.

**Gateway.** Kong routes by path, allows 100 requests a minute per client (10 for `/api/auth`), and
handles CORS for a frontend on `http://localhost:5173`.

**Config and secrets.** Secrets come from environment variables or a git-ignored `.env`;
`user-service/.env.example` is the template. Infrastructure runs in Docker and the services on the
host. **Planned:** everything in Docker for deployment.

**Observability.** Actuator health runs on every service. Every event has a `correlationId`, but Order
creates a new one for each event it sends. **Planned:** one id for the order's whole journey.

## 5. Saga

- **Success:** Order saves `CREATED` → `order-created` → Product reserves stock → `stock-reserved`
  (with unit prices and total) → Payment charges → `payment-success` → Order marks `CONFIRMED` →
  `order-confirmed` → Notification.
- **Out of stock:** `stock-failed` → Order marks `CANCELLED` → `order-cancelled` → Notification.
  Product holds nothing for the order, so it releases nothing.
- **Payment fails:** `payment-failed` → Order marks `CANCELLED` → `order-cancelled` → Product
  releases the stock and Notification tells the customer.
- **Customer cancels before the order is confirmed:** same as a failed payment. If Product holds the
  stock only after it read the cancel, Order sees the late `stock-reserved` and sends
  `order-cancelled` again.
- **Known limits:** saving an order and publishing its event are two separate steps, so a crash or a
  Kafka failure in between loses the event and the order gets stuck; the outbox pattern would fix it
  (section 9). A payment that succeeds after a cancel is not refunded.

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

The plan was 10 days of work. The dates below are when each part was really done.

| Day | Scope | Dates | Status |
|---|---|---|---|
| 1 | Setup: infra, 5 skeletons, JaCoCo/Sonar, User Service with JWT | 25 Oct – 11 Nov | ✅ PR #1 |
| 2 | Product: CRUD, stock, `@Version`, `stock_reservations` | 23 Nov – 11 Dec | ✅ PR #2; 10 racing orders for 5 units sell exactly 5 |
| 3 | Order: place/view/cancel, `Idempotency-Key`; Product reserves stock through Kafka | 14 – 24 Dec | ✅ PR #3, PR #4 |
| 4 | Payment (mock behind a `PaymentGateway` interface) + success path | 24 – 28 Dec | ✅ PR #5; order reaches `CONFIRMED` |
| 5 | Failure paths, stock release | 29 – 30 Dec | ✅ PR #6; a cancelled order gives its stock back |
| 6 | Notification (log only); retries, dead-letter topics | 31 Dec | 🔄 Notification done, PR #7; retries and dead-letter topics left |
| 7 | Kong: routes, rate limits, CORS | 31 Dec | ✅ PR #8; spam gets 429 |
| 8 | 2 end-to-end saga tests, Sonar on all 5 | planned 4 – 7 Jan | ⬜ 185 tests pass inside the services |
| 9 | Deployment: Dockerfiles, prod compose, VM, GitHub Actions | planned 4 – 7 Jan | ⬜ |
| 10 | README with diagrams | 1 Jan | 🔄 Written, PR #9; live link after deployment |

**If time runs short,** cut in this order: GitHub Actions, then deploy with Docker Compose on the VM only.

**Changes to the plan:** Kong doesn't check the JWT (the services do); the shared correlation ID, auth
hardening (section 8) and the stuck-order timeout come later; 2 saga tests instead of 3; Notification
only logs.

**How each step is built:** plan → logic → what's missing → what can be improved, agreed before
any code; then one small step is coded, checked and committed on its own.

## 8. Auth hardening (added, not in the PDF; after deployment)

Already done: BCrypt (8–72 characters), Spring Resource Server with the algorithm pinned and the
issuer checked, a startup check on the secret, stateless sessions, no role in registration, the same
error for an unknown email and a wrong password, `@PreAuthorize` in each service, Swagger with JWT.

| # | Item | Estimate | Status |
|---|---|---|---|
| 1 | Login timing fix: run BCrypt against a dummy hash when the email is unknown | 15 min | 🔄 Built on `feature/auth-hardening`, not merged |
| 2 | Refresh tokens: 15-min access token, hashed refresh token in the database, replaced on each use, reuse detection, cleanup of expired rows | 2 hrs | 🔄 Built on `feature/auth-hardening`, not merged |
| 3 | Logout: delete the refresh token | 20 min | ⬜ |
| 4 | Account lockout: 5 failures lock the account for 15 min | 45 min | ⬜ |
| 5 | README, Sonar scan, Swagger check | 20 min | ⬜ |

About 2 hrs left. Not planned (future work, README only): RS256, password reset, change
password, cutting off sessions after a password or role change, email verification, MFA,
breach-password check, audit log, key rotation, OAuth login.

## 9. Later

Outbox pattern first. Then, if needed: refunds, stuck-order timeout, shared correlation ID, shipping
states, Redis cache, Prometheus + Grafana, Zipkin, Mailtrap email, demo video, and a real payment
gateway (Stripe test mode as a second `PaymentGateway` implementation, using `pm_card_visa` /
`pm_card_chargeDeclined`). Auth hardening has its own list in section 8.
