# Order Processing E-commerce System

## What I built
- Four services for orders, inventory, payments, and notifications.
- An asynchronous order workflow using Kafka, Debezium, and the transactional outbox pattern.

## What I learned
- How an outbox and CDC help keep database changes and published events consistent.
- How event-driven services handle duplicate messages and coordinate saga workflows.

## Concepts and why
- **Transactional outbox** — save business data and its event atomically.
- **CDC with Debezium** — publish committed outbox events without dual-writing to Kafka.
- **Saga** — coordinate multi-service order processing through events and compensation.
- **Idempotency** — safely ignore duplicate event deliveries.

## Tech stack and why
- **Java 21 + Spring Boot** — build independent REST-based services.
- **PostgreSQL + Flyway** — persist service data and manage schema changes.
- **Kafka + Debezium** — exchange events asynchronously and publish committed outbox records.
- **Docker Compose** — run the local infrastructure.
