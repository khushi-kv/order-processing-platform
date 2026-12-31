# Order Processing Platform

A Spring Boot microservices backend where a customer places an order and the order is confirmed or
cancelled through a Kafka-driven choreography saga. Kong is the only entry point; services talk to
each other only through Kafka events.

> **Status:** all 5 services and the gateway work together locally, with 185 automated tests.
> See [PROJECT.md](PROJECT.md) for the design and conventions.

## Architecture

```mermaid
flowchart LR
    client([Client]) --> kong[Kong :8000]
    kong --> user[User :8081]
    kong --> product[Product :8082]
    kong --> order[Order :8083]
    kong --> payment[Payment :8084]
    order <--> kafka{{Kafka}}
    product <--> kafka
    payment <--> kafka
    kafka --> notification[Notification :8085]
```

User, Product, Order and Payment each have their own PostgreSQL database. No service reads another
service's data or calls it over HTTP.

## How an order works

| Step | Service | What it does | Event it sends |
|---|---|---|---|
| 1 | Order | Saves the order as `CREATED` | `order-created` |
| 2 | Product | Holds the stock and adds the prices | `stock-reserved` |
| 3 | Payment | Charges the total | `payment-success` |
| 4 | Order | Marks the order `CONFIRMED` | `order-confirmed` |
| 5 | Notification | Tells the customer | none |

When something goes wrong, the order becomes `CANCELLED`, Order sends `order-cancelled`, Product gives
back any stock it holds and Notification tells the customer why:

| Problem | Event | Stock |
|---|---|---|
| Not enough stock | `stock-failed` | Nothing was held |
| Payment declined | `payment-failed` | Given back |
| Customer cancels before the order is confirmed | none, it is an API call | Given back |

## Design decisions

- **No overselling.** Stock uses optimistic locking (`@Version`). When orders race for the same
  product, the loser is retried after a short random wait, up to 10 tries. A test sends 10 orders for
  5 units at once: exactly 5 succeed.
- **Safe to repeat.** Kafka can deliver a message twice, so stock is held once and given back once per
  order, and an order is charged once. A double click with the same `Idempotency-Key` returns the
  first order.
- **The price is fixed when the stock is held.** It is saved with the order, so a later price change
  doesn't affect it.
- **Save first, then announce.** Order sends its events only after the database commit, so other
  services never hear about a change that was rolled back.
- **Independent services.** They share only JSON, never Java classes: each service keeps its own copy
  of the events it uses.
- **Security in each service.** Kong routes, limits and handles CORS; every service with an API checks
  the JWT itself.
- **Rate limits.** 100 requests a minute per client, 10 a minute for login and register, then 429.

### Known limits

- Payments are a mock that approves up to 1000 and declines anything above. There are no refunds, so an
  order cancelled while its payment is going through is still charged.
- Notifications are written to the log, not emailed.
- A message can be lost if a service or Kafka fails right after a save. An outbox would fix this.
- A message that keeps failing is dropped after a few tries. Dead-letter topics are the next step.

### What's next

- **Now:** retries with dead-letter topics, automated end-to-end tests, deployment
- **Later:** outbox for lost messages, refresh tokens and logout, refunds with Stripe test mode

## Stack

Java 25 · Spring Boot 4.1 · Spring Security + JWT · Spring Data JPA · Flyway · Spring Kafka ·
PostgreSQL 18 · Apache Kafka 4.4 (KRaft) · Kong 3.9 (DB-less) · JUnit 5 · Mockito · JaCoCo ·
SonarQube · Docker Compose

## Structure

```
order-processing-platform/
├── docker-compose.yml        Postgres, Kafka (KRaft), Kafka UI, Kong, SonarQube
├── infra/
│   ├── kong/kong.yml         Gateway routes, rate limits, CORS (DB-less)
│   └── postgres/             One database per service
├── user-service/             8081 · user_db
├── product-service/          8082 · product_db
├── order-service/            8083 · order_db
├── payment-service/          8084 · payment_db
└── notification-service/     8085 · no database
```

Each service is its own Maven project with the same package layout under
`com.orderplatform.<service>`: `controller`, `service`, `repository`, `dto`, `entity`, `event`,
`kafka`, `exception`, `config` (only the packages the service needs), and Flyway migrations in
`src/main/resources/db/migration`.

## Run locally

Prerequisites: JDK 25, Docker Desktop.

**1. Create the `.env` files.** User, Product, Order and Payment each read a git-ignored `.env` in their
own folder. `JWT_SECRET` must be the same in all four.

```bash
cp -n user-service/.env.example user-service/.env      # then fill in real values
for s in product order payment; do cp -n user-service/.env $s-service/.env; done
```

**2. Start the infrastructure:** PostgreSQL, Kafka, Kafka UI and Kong.

```bash
docker compose up -d
```

**3. Start the five services,** each in its own terminal, Order first because it creates the order topics.

```bash
cd order-service && ./mvnw spring-boot:run      # then product, payment, user, notification
```

| URL | What |
|---|---|
| http://localhost:8000 | Kong gateway (all API calls go here) |
| http://localhost:8090 | Kafka UI |
| http://localhost:9000 | SonarQube (`docker compose --profile sonar up -d sonarqube`) |

Swagger UI, directly on each service: [User](http://localhost:8081/swagger-ui.html) ·
[Product](http://localhost:8082/swagger-ui.html) · [Order](http://localhost:8083/swagger-ui.html) ·
[Payment](http://localhost:8084/swagger-ui.html)

### Try it

1. Log in as the admin and create a product with some stock (`POST /api/products`).
2. Register a customer, log in, and place an order (`POST /api/orders`) with a total up to 1000. It
   becomes `CONFIRMED`.
3. Place one with a total above 1000. It becomes `CANCELLED` and the stock comes back.
4. Follow the messages in Kafka UI and the customer's line in the Notification log.

## API

| Method | Path | Who | What |
|---|---|---|---|
| GET | `/api/products`, `/api/products/{id}` | anyone | Browse products |
| POST | `/api/products` | admin | Add a product |
| PUT, DELETE | `/api/products/{id}` | admin | Change or remove a product |
| POST | `/api/orders` | logged in | Place an order; needs an `Idempotency-Key` header |
| GET | `/api/orders`, `/api/orders/{id}` | logged in | Your own orders |
| POST | `/api/orders/{id}/cancel` | logged in | Cancel your own order |
| GET | `/api/payments/order/{orderId}` | admin | The payment of an order |

### Users and login

Registration, login and profiles. Login returns an HS256 JWT (1 hour) with the claims `iss`, `sub`
(user id), `email` and `role`. Registration always creates a `CUSTOMER`; the first `ADMIN` is
seeded at startup from `ADMIN_EMAIL` and `ADMIN_PASSWORD`.

| Method | Path | Auth | What |
|---|---|---|---|
| POST | `/api/auth/register` | none | Create a customer account (201) |
| POST | `/api/auth/login` | none | Returns `accessToken`, `tokenType`, `expiresIn` |
| GET | `/api/users/me` | Bearer | Current user's profile |
| PUT | `/api/users/me` | Bearer | Update the current user's name |

In Swagger, log in, then paste the `accessToken` into
**Authorize** to call the protected endpoints.

Required in `user-service/.env`: `JWT_SECRET` (at least 32 characters; the service will not start
without it), plus `ADMIN_EMAIL` and `ADMIN_PASSWORD` to seed the admin.

## Build and test

```bash
cd <service> && ./mvnw verify    # tests + JaCoCo report in target/site/jacoco
```

Docker must be running: the tests use a real, temporary PostgreSQL (Testcontainers) and an in-memory
Kafka, so they never touch your local data.

SonarQube analysis (quality gate `order-platform`: 80% coverage on new code, no new issues). Put a
global analysis token in the root `.env` as `SONAR_TOKEN`, then from a service folder:

```bash
./mvnw clean verify sonar:sonar -Dsonar.token=$SONAR_TOKEN
```
