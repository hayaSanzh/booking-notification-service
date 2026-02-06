# Notification Service

Микросервис для отправки уведомлений, получаемых из RabbitMQ от Booking System.

## Технологии

- Java 17
- Spring Boot 3.2.2
- Spring AMQP (RabbitMQ)
- PostgreSQL 15
- Flyway (миграции)
- Swagger/OpenAPI 3
- Docker & Docker Compose
- Testcontainers

## Быстрый старт

### 1. Запуск инфраструктуры (БД + RabbitMQ + MailHog)

```bash
docker-compose up -d notification-db rabbitmq mailhog
```

### 2. Запуск приложения локально

```bash
./mvnw spring-boot:run
```

### 3. Запуск всего в Docker

```bash
docker-compose up --build
```

## Доступные сервисы

| Сервис | URL |
|--------|-----|
| Notification Service | http://localhost:8081 |
| Swagger UI | http://localhost:8081/swagger-ui.html |
| RabbitMQ Management | http://localhost:15672 (guest/guest) |
| MailHog UI | http://localhost:8025 |
| PostgreSQL | localhost:5433 |

## API Endpoints

- `GET /api/v1/health` — Health check
- `POST /api/v1/notifications/test` — Тестовая отправка
- `GET /api/v1/notifications` — История уведомлений (с пагинацией)
- `GET /api/v1/notifications/{id}` — Детали уведомления

## RabbitMQ Topology

### Exchanges
- `booking.events.x` — основной exchange (topic)
- `booking.events.dlx` — dead-letter exchange
- `booking.events.retry.x` — retry exchange

### Queues
- `booking.events.q` — основная очередь
- `booking.events.dlq` — dead-letter queue
- `booking.events.retry.{1-5}.q` — retry очереди с TTL

### Routing Keys
- `booking.created` — событие создания бронирования
- `booking.canceled` — событие отмены бронирования

## Конфигурация

Через переменные окружения:

| Переменная | Описание | Default |
|------------|----------|---------|
| `DB_URL` | JDBC URL | `jdbc:postgresql://localhost:5433/notification_db` |
| `DB_USERNAME` | DB username | `notification` |
| `DB_PASSWORD` | DB password | `notification123` |
| `RABBIT_HOST` | RabbitMQ host | `localhost` |
| `RABBIT_PORT` | RabbitMQ port | `5672` |
| `RABBIT_USERNAME` | RabbitMQ user | `guest` |
| `RABBIT_PASSWORD` | RabbitMQ password | `guest` |
| `SMTP_HOST` | SMTP host | `localhost` |
| `SMTP_PORT` | SMTP port | `1025` |
| `SMTP_FROM` | From email | `noreply@notification.local` |

## База данных

### Таблицы
- `notifications` — история уведомлений
- `notification_attempts` — попытки отправки

## Тесты

```bash
./mvnw test
```

Тесты используют Testcontainers (PostgreSQL + RabbitMQ).
