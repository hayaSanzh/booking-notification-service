# Notification Service

> Notification microservice for Booking System with retry/DLQ support and idempotency,.

[![Java](https://img.shields.io/badge/Java-17-orange.svg)](https://openjdk.java.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.2-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![RabbitMQ](https://img.shields.io/badge/RabbitMQ-3.12-orange.svg)](https://www.rabbitmq.com/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-15-blue.svg)](https://www.postgresql.org/)

---

## Integration

This service is part of the Booking System ecosystem:

```
booking-management-system (port 8080)
        |
        | publishes booking.created / booking.canceled
        v
    [RabbitMQ] booking.events exchange
        |
        v
notification-service (port 8081)
        |
        v
    [MailHog/SMTP] -> email notifications
```

**Full stack is started from the parent directory:**
```bash
docker compose up -d
```

---

## Table of Contents

- [Architecture](#architecture)
- [Quick Start](#quick-start)
- [API Endpoints](#api-endpoints)
- [RabbitMQ Topology](#rabbitmq-topology)
- [Retry & DLQ Flow](#retry--dlq-flow)
- [Testing](#testing)
- [Configuration](#configuration)
- [Technologies](#technologies)

---

## Architecture

```
+---------------------+     +-----------------------------------------------------+
|   Booking System    |     |              Notification Service                   |
|                     |     |                                                     |
|  +---------------+  |     |  +-------------+   +-----------------------------+ |
|  | Event Publisher|--+---->| |   Consumer  |-->|  NotificationService        | |
|  +---------------+  |     |  | (RabbitMQ)  |   |  +-------------------------+| |
+---------------------+     |  +-------------+   |  | NotificationPersistence || |
                            |         |          |  | (idempotency + retry)   || |
                            |         v          |  +-------------------------+| |
                            |  +-------------+   |  +-------------------------+| |
                            |  | Retry Queue |   |  | NotificationSender      || |
                            |  | (1s->2s->5s |   |  | +- EmailSender          || |
                            |  |  ->10s->30s)|   |  | +- MockSender           || |
                            |  +-------------+   |  +-------------------------+| |
                            |         |          +-----------------------------+ |
                            |         v                        |                 |
                            |  +-------------+                 v                 |
                            |  |    DLQ      |          +-----------+            |
                            |  | (Dead msgs) |          | PostgreSQL|            |
                            |  +-------------+          +-----------+            |
                            +-----------------------------------------------------+
```

### Key Components

| Component | Description |
|-----------|-------------|
| **BookingEventConsumer** | RabbitMQ consumer, processes booking events |
| **NotificationService** | Coordinator for sending via all channels (EMAIL, MOCK) |
| **NotificationPersistenceService** | Manages persistence, idempotency, statuses |
| **NotificationSender** | Strategy pattern for different sending channels |
| **RabbitMQConfig** | Configuration for queues, exchanges, retry queues |

---

## Quick Start

### Start with a single command

```bash
docker-compose up -d
```

### Check status

```bash
docker-compose ps

docker-compose logs -f notification-service
```

### Available UIs

| Service | URL | Description |
|---------|-----|-------------|
| **Swagger UI** | http://localhost:8081/swagger-ui.html | API documentation |
| **RabbitMQ** | http://localhost:15672 | Management UI (guest/guest) |
| **MailHog** | http://localhost:8025 | View sent emails |

---

## API Endpoints

### Admin Controller

```bash
curl http://localhost:8081/api/v1/admin/simulation

curl -X POST "http://localhost:8081/api/v1/admin/simulation/enable?failCount=3"

curl -X POST http://localhost:8081/api/v1/admin/simulation/disable

curl http://localhost:8081/api/v1/admin/retry-config

curl -X POST "http://localhost:8081/api/v1/admin/retry-config?maxAttempts=5"
```

---

## RabbitMQ Topology

### Exchanges

| Exchange | Type | Description |
|----------|------|-------------|
| `booking.events.x` | topic | Main exchange for events |
| `booking.events.retry.x` | direct | Retry exchange |
| `booking.events.dlx` | topic | Dead Letter Exchange |

### Queues

| Queue | TTL | Description |
|-------|-----|-------------|
| `booking.events.q` | - | Main queue |
| `booking.events.retry.1.q` | 1s | Retry #1 |
| `booking.events.retry.2.q` | 2s | Retry #2 |
| `booking.events.retry.3.q` | 5s | Retry #3 |
| `booking.events.retry.4.q` | 10s | Retry #4 |
| `booking.events.retry.5.q` | 30s | Retry #5 |
| `booking.events.dlq` | - | Dead Letter Queue |

### Publishing a test message

**Via RabbitMQ Management UI:**
1. Open http://localhost:15672 (guest/guest)
2. Exchanges -> `booking.events.x` -> Publish message
3. Routing key: `booking.created`
4. Payload:

```json
{
  "eventId": "550e8400-e29b-41d4-a716-446655440000",
  "eventType": "BOOKING_CREATED",
  "occurredAt": "2026-02-07T10:00:00Z",
  "bookingId": "660e8400-e29b-41d4-a716-446655440001",
  "resourceId": "770e8400-e29b-41d4-a716-446655440002",
  "userId": "880e8400-e29b-41d4-a716-446655440003",
  "userEmail": "customer@example.com",
  "startAt": "2026-02-08T14:00:00Z",
  "endAt": "2026-02-08T15:00:00Z"
}
```

**Via curl:**

```bash
curl -X POST "http://localhost:15672/api/exchanges/%2F/booking.events.x/publish" \
  -u guest:guest \
  -H "Content-Type: application/json" \
  -d '{
    "properties": {"content_type": "application/json"},
    "routing_key": "booking.created",
    "payload": "{\"eventId\":\"550e8400-e29b-41d4-a716-446655440000\",\"eventType\":\"BOOKING_CREATED\",\"bookingId\":\"660e8400-e29b-41d4-a716-446655440001\",\"resourceId\":\"770e8400-e29b-41d4-a716-446655440002\",\"userId\":\"880e8400-e29b-41d4-a716-446655440003\",\"userEmail\":\"customer@example.com\",\"startAt\":\"2026-02-08T14:00:00Z\",\"endAt\":\"2026-02-08T15:00:00Z\"}",
    "payload_encoding": "string"
  }'
```

---

## Retry & DLQ Flow

### How retry works

```
Message -> Consumer -> FAIL -> Retry Queue 1 (1s) ->
        -> Consumer -> FAIL -> Retry Queue 2 (2s) ->
        -> Consumer -> FAIL -> Retry Queue 3 (5s) ->
        -> Consumer -> FAIL -> Max attempts exceeded -> DLQ + status=DEAD
```

### Retry/DLQ test scenario

**Step 1: Enable error simulation**
```bash
curl -X POST "http://localhost:8081/api/v1/admin/simulation/enable?failCount=0"
curl -X POST "http://localhost:8081/api/v1/admin/retry-config?maxAttempts=3"
```

**Step 2: Send a test message**
```bash
curl -X POST "http://localhost:15672/api/exchanges/%2F/booking.events.x/publish" \
  -u guest:guest \
  -H "Content-Type: application/json" \
  -d '{
    "properties": {"content_type": "application/json"},
    "routing_key": "booking.created",
    "payload": "{\"eventId\":\"11111111-1111-1111-1111-111111111111\",\"eventType\":\"BOOKING_CREATED\",\"bookingId\":\"22222222-2222-2222-2222-222222222222\",\"resourceId\":\"33333333-3333-3333-3333-333333333333\",\"userId\":\"44444444-4444-4444-4444-444444444444\",\"userEmail\":\"retry-test@example.com\"}",
    "payload_encoding": "string"
  }'
```

**Step 3: Watch the logs**
```bash
docker-compose logs -f notification-service | grep -E "(attempt|retry|DEAD|DLQ)"
```

**Step 4: Check status in DB**
```bash
docker exec notification-db psql -U notification -d notification_db \
  -c "SELECT event_id, status, attempt_count, last_error FROM notifications;"
```

**Step 5: Check DLQ**
```bash
curl -s -u guest:guest "http://localhost:15672/api/queues/%2F/booking.events.dlq" \
  | jq '{name: .name, messages: .messages}'
```

### Expected result
- Message goes through retry queues with exponential backoff
- After max attempts: status = `DEAD`, message in DLQ
- `notification_attempts` table contains records of all attempts

---

## Testing

### Unit tests
```bash
./mvnw test -Dtest="*Test" -DfailIfNoTests=false
```

### Integration tests (Testcontainers)
```bash
./mvnw test -Dtest="*IntegrationTest"
```

### All tests
```bash
./mvnw test
```

### Test structure

| Test | Description |
|------|-------------|
| `NotificationTemplateServiceTest` | Unit: template generation |
| `NotificationPersistenceServiceTest` | Unit: idempotency, statuses |
| `NotificationPropertiesTest` | Configuration: settings validation |
| `BookingEventConsumerIntegrationTest` | Integration: consumer flow |
| `RetryDlqIntegrationTest` | Integration: retry + DLQ |

---

## Configuration

### application.yml

```yaml
notification:
  retry:
    max-attempts: 5
    backoff-intervals: 1000,2000,5000,10000,30000  # ms
  
  simulation:
    fail-smtp: false
    fail-count: 0
  
  rabbitmq:
    exchange:
      name: booking.events.x
    queue:
      name: booking.events.q
    dlx:
      exchange-name: booking.events.dlx
      queue-name: booking.events.dlq
```

### Environment Variables

| Variable | Default | Description |
|----------|---------|-------------|
| `SPRING_DATASOURCE_URL` | - | PostgreSQL URL |
| `SPRING_RABBITMQ_HOST` | localhost | RabbitMQ host |
| `SPRING_MAIL_HOST` | localhost | SMTP host |
| `NOTIFICATION_RETRY_MAX_ATTEMPTS` | 5 | Max retry attempts |

---

## Technologies

| Category | Technology | Version |
|----------|------------|---------|
| **Runtime** | Java | 17 |
| **Framework** | Spring Boot | 3.2.2 |
| **Messaging** | Spring AMQP / RabbitMQ | 3.12 |
| **Database** | PostgreSQL | 15 |
| **ORM** | Spring Data JPA / Hibernate | - |
| **Migrations** | Flyway | 10.x |
| **Docs** | SpringDoc OpenAPI | 2.3.0 |
| **Testing** | Testcontainers, JUnit 5 | - |
| **Mail Testing** | MailHog | 1.0.1 |

---

## Project Structure

```
notification-service/
├── src/main/java/com/notification/
│   ├── config/           # Configuration classes
│   ├── consumer/         # RabbitMQ consumers
│   ├── controller/       # REST endpoints
│   ├── dto/              # Data transfer objects
│   ├── entity/           # JPA entities
│   ├── exception/        # Exception handlers
│   ├── repository/       # JPA repositories
│   └── service/          # Business logic
├── src/main/resources/
│   ├── application.yml
│   └── db/migration/     # Flyway migrations
├── src/test/             # Unit & Integration tests
├── docker-compose.yml
├── Dockerfile
└── README.md
```

---

## Event Contract

```json
{
  "eventId": "UUID (required)",
  "eventType": "BOOKING_CREATED | BOOKING_CANCELED",
  "occurredAt": "ISO-8601 timestamp",
  "bookingId": "UUID",
  "resourceId": "UUID",
  "userId": "UUID",
  "userEmail": "string (required)",
  "startAt": "ISO-8601 timestamp",
  "endAt": "ISO-8601 timestamp"
}
```

---

## Idempotency

The service guarantees idempotent processing:

1. **Event ID + Channel** = unique key
2. If notification is already `SENT` -> skip
3. On repeated receipt -> return existing notification

---

## License

MIT License
