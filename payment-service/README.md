# Payment Service

Quarkus microservice that processes payments for orders. It owns its own PostgreSQL database and publishes every outcome through the **Transactional Outbox Pattern**: the outbox row is written in the same transaction as the business change, and a Debezium connector captures it via CDC and routes it to Kafka.

This module is the scaffold. It carries the outbox plumbing, Flyway migrations, health, metrics and tracing. The payment domain (processing commands and publishing `PaymentApproved` or `PaymentDeclined`) is added on top of it.

## What it provides

- **Outbox** table, `OutboxWriter`, and a scheduled cleanup of rows older than 7 days
- **Idempotency ledger** (`processed_event`) for consumers that must not apply a message twice
- **OutboxDevPublisher** that stands in for Debezium outside `%prod`, so the flow works in `quarkus:dev` and in tests
- **Flyway** migrations as the only source of schema; Hibernate only validates it
- **Observability**: `/q/health`, `/q/metrics` (Prometheus), OpenTelemetry traces, JSON logs in `%prod`

## Running

```bash
./mvnw quarkus:dev
```

Dev Services start PostgreSQL and Kafka. In dev the service listens on `8083`; in compose it is published on `8085`.

Debezium is wired by `debezium-connector-config.json`, registered by the `kafka-connect-init` container as `payment-service-outbox-connector`, with its own replication slot and its own database (`postgres-payment`, host port `5434`).

## Configuration

| Variable | Purpose |
| :--- | :--- |
| `QUARKUS_DATASOURCE_JDBC_URL` / `_USERNAME` / `_PASSWORD` | PostgreSQL connection |
| `KAFKA_BOOTSTRAP_SERVERS` | Kafka brokers |

## Native build

The module joins the CI matrix and the native release build automatically through the root `pom.xml`. Build locally with:

```bash
./mvnw package -Dnative -Dquarkus.native.container-build=true
```
