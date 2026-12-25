# Vox — Standalone Real-Time WebSocket Chat Service

Vox is a drop-in, standalone 1-on-1 messaging microservice built with **Java 21, Spring Boot 3.5, PostgreSQL 16, Flyway, REST, and STOMP over WebSocket (`/ws`)**.

It is designed to plug directly into **Authy** (or any HS256 JWT issuer) with zero database coupling: share the same `JWT_SECRET`, and any authenticated user can immediately open conversations, exchange text/image messages, and receive live typing and read receipts.

---

## Quick Start

```bash
cp .env.example .env
# Set JWT_SECRET to the exact same value as Authy (or your app's auth service)
docker compose up -d --build
```

- Web UI (Angular + Tailwind Cosmic UI): `http://localhost:4202`
- API Health check: `GET http://localhost:8082/actuator/health`
- Swagger UI (when `SPRINGDOC_ENABLED=true`): `http://localhost:8082/swagger-ui/index.html`

---

## Integrating with Authy (or Any App)

1. Set the same `JWT_SECRET` in both **Authy** (`.env`) and **Vox** (`.env`).
2. Add your frontend origin to `CORS_ORIGINS` in Vox's `.env` (required for `/ws`).
3. Send the user's Authy access token as `Authorization: Bearer <token>` on:
   - Every REST request under `/api/v1/**`
   - The STOMP `CONNECT` frame headers when opening `ws://<vox-host>:8082/ws`

---

## REST API (`/api/v1`)

| Method & Path | Auth | Description |
|---|---|---|
| `GET /api/v1/conversations` | JWT | List conversations sorted by latest message with unread counts |
| `GET /api/v1/unread-count` | JWT | Total unread messages for the current user |
| `GET /api/v1/messages/{partner}?page=1&limit=30` | JWT | Paginated message thread (chronological) |
| `POST /api/v1/messages` | JWT | Send a `TEXT` or `IMAGE` message (persists & pushes live via STOMP) |
| `POST /api/v1/messages/{partner}/read` | JWT | Mark all unread messages from `{partner}` as read |
| `DELETE /api/v1/messages/{id}` | JWT | Delete your own message |
| `POST /api/v1/media/upload` | JWT | Upload an image attachment (magic-byte validated JPEG/PNG/GIF/WebP) |

---

## STOMP WebSocket (`/ws`)

Connect to `ws://localhost:8082/ws` with native header `Authorization: Bearer <accessToken>`.

| Direction | Destination | Payload |
|---|---|---|
| **Subscribe** | `/user/queue/dm` | Incoming & echoed `MessageResponse` objects |
| **Subscribe** | `/user/queue/typing` | `{"sender": "<userId>", "typing": true\|false}` |
| **Subscribe** | `/user/queue/read` | `{"reader": "<userId>", "count": 3}` |
| **Subscribe** | `/user/queue/errors` | `{"message": "..."}` when a published message is refused |
| **Publish** | `/app/dm.send` | `{"receiverId": "<userId>", "type": "TEXT", "content": "Hello"}` |
| **Publish** | `/app/dm.typing` | `{"receiverId": "<userId>", "typing": true}` |
| **Publish** | `/app/dm.read` | `{"partner": "<userId>"}` |

Any other destination is refused and the connection is closed: the broker would otherwise let a client subscribe to `/queue/**` and read everyone's messages. The connection also closes once its token expires.

---

## Running Tests

```bash
cd backend
mvn test
```

Needs Docker: Testcontainers starts PostgreSQL for the integration tests.

---

## Known limits

- The in-memory STOMP broker and rate limiter work on one instance. Scaling out needs a broker relay (RabbitMQ) and a shared store.
- Vox verifies tokens locally, so an access token revoked by an Authy logout still works here until it expires (15 minutes at most).
- Uploaded images are public to anyone who has their random URL.
