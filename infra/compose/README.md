# PhoenixSeal Local Infrastructure (Podman Compose)

Local dependencies for PhoenixSeal development.

## Services

| Service | Default URL/Port | Notes |
|---|---:|---|
| Postgres | `localhost:5432` | Creates `phoenixseal`, `keycloak`, and per-service DBs |
| Redis | `localhost:6379` | Presence/cache support |
| Redpanda (Kafka API) | `localhost:9092` | Kafka-compatible event broker |
| Redpanda (PandaProxy) | `localhost:18082` | REST proxy; moved off 8082 to keep it free for user-service |
| Redpanda Admin | `localhost:9644` | Admin/health endpoint |
| Redpanda Console | `http://localhost:8089` | Topic/message UI (`--profile console`) |
| Keycloak | `http://localhost:8088` | Admin: `admin/admin` (dev default) |
| MinIO API | `http://localhost:9000` | S3-compatible object storage |
| MinIO Console | `http://localhost:9001` | `minioadmin/minioadmin` (dev default) |
| **Gateway** | `http://localhost:8080` | API Gateway (routes to all services) |
| **Key Service** | `http://localhost:8081` | Public key bundles and pre-keys |
| **User Service** | `http://localhost:8082` | User/device/contact management |
| **Presence Service** | `http://localhost:8083` | Device heartbeats, presence queries |
| **Message Service** | `http://localhost:8084` | Send/history/receipts |
| **Conversation Service** | `http://localhost:8085` | Conversations, participants, record requests |
| **Retention Worker** | `http://localhost:8087` | Admin retention triggers |
| **Media Service** | `http://localhost:8090` | Presigned media URLs, metadata, blob deletion |
| Jaeger UI | `http://localhost:16686` | Distributed traces (OTLP HTTP on `localhost:4318`) |
| Loki | `http://localhost:3100` | Log aggregation backend for the `docker` profile |
| Prometheus | `http://localhost:9090` | Metrics scraping, B-1/B-5 alert rules (`/rules`) |
| Grafana | `http://localhost:3000` | Overview dashboard (`admin/admin` dev default) |

## Observability

All eight compose services run with the OpenTelemetry Java agent (`OTEL_SERVICE_NAME`
set per service, OTLP HTTP traces exported to `http://jaeger:4318`), emit JSON logs to
stdout, and ship logs to Loki through the `docker` Spring profile (`SPRING_PROFILES_ACTIVE=docker`).
Only `health,info,metrics,prometheus` are exposed under `/actuator`; `/actuator/health`
shows no component details, liveness is `livenessState`, and readiness includes `db` for
DB-backed services.

- Prometheus scrapes every service's `/actuator/prometheus` endpoint and loads
  `infra/observability/prometheus/alerts.yml` (B-1 send p95 > 300 ms, B-5 outbox publish
  lag p95 > 2 s).
- Grafana provisions the Prometheus and Loki datasources and the
  `PhoenixSeal Overview` dashboard with send p95, publish p95, error rate, and
  saturation panels.
- Each log line carries `timestamp`, `level`, `logger`, `message`, `traceId`, `spanId`,
  and `correlationId`; request logs use the templated route path and never include
  query strings, headers, or bodies.

Verify the full observability stack (starts compose when `--start-stack` is passed):

```powershell
python scripts/verify-observability.py --start-stack
```

Validate the B-1/B-5 alert rules offline with synthetic series:

```powershell
podman run --rm --entrypoint promtool -v "${PWD}/infra/observability/prometheus:/etc/prometheus:ro" prom/prometheus:v3.17.0 test rules /etc/prometheus/alerts.test.yml
```

## Keycloak Configuration

Keycloak runs with a pre-configured realm (`phoenixseal`) imported from `keycloak/realm-export.json` on startup.

### Realm Details
- **Realm**: `phoenixseal`
- **Admin Console**: `http://localhost:8088/admin` (admin/admin)
- **Token Endpoint**: `http://localhost:8088/realms/phoenixseal/protocol/openid-connect/token`
- **JWKS Endpoint**: `http://localhost:8088/realms/phoenixseal/protocol/openid-connect/certs`
- **Issuer URI**: `http://localhost:8088/realms/phoenixseal`

### Clients
| Client ID | Type | Purpose | Secret (dev) |
|---|---|---|---|
| `phoenixseal-gateway` | Confidential | Gateway token validation, user login | `gateway-secret-change-in-production` |
| `user-service` | Confidential (service account) | Service-to-service calls | `user-service-secret-change-in-production` |
| `conversation-service` | Confidential (service account) | Service-to-service calls | `conversation-service-secret-change-in-production` |
| `message-service` | Confidential (service account) | Service-to-service calls | `message-service-secret-change-in-production` |
| `notification-service` | Confidential (service account) | Service-to-service calls | `notification-service-secret-change-in-production` |
| `presence-service` | Confidential (service account) | Service-to-service calls | `presence-service-secret-change-in-production` |

### Roles
- `user` — Default role for end users
- `service` — Role for service-to-service clients (assigned to service accounts)

### Test User
- **Username**: `alice`
- **Password**: `password`
- **Roles**: `user`, `offline_access`

### Obtaining a User Token (Password Grant)
```bash
curl -X POST http://localhost:8088/realms/phoenixseal/protocol/openid-connect/token \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "grant_type=password" \
  -d "client_id=phoenixseal-gateway" \
  -d "client_secret=gateway-secret-change-in-production" \
  -d "username=alice" \
  -d "password=password"
```

### Obtaining a Service Token (Client Credentials Grant)
```bash
curl -X POST http://localhost:8088/realms/phoenixseal/protocol/openid-connect/token \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "grant_type=client_credentials" \
  -d "client_id=user-service" \
  -d "client_secret=user-service-secret-change-in-production"
```

## Prerequisites

- Podman Desktop / Podman CLI installed
- `podman compose` works (this machine has Docker Compose v5 provider via Podman)
- WSL2 enabled if required by your Podman machine setup

## Start

From repo root:

```powershell
Copy-Item infra/compose/.env.example infra/compose/.env -ErrorAction SilentlyContinue
podman compose -f infra/compose/docker-compose.yml up -d
podman compose -f infra/compose/docker-compose.yml ps
```

## Stop

```powershell
podman compose -f infra/compose/docker-compose.yml down
```

Remove volumes (destructive):

```powershell
podman compose -f infra/compose/docker-compose.yml down -v
```

## Notes

- Defaults are for local dev only; change passwords in `.env`.
- `initdb` scripts run only on first Postgres volume initialization.
- If ports conflict, update `infra/compose/.env`.
- Redpanda is used as a Kafka-compatible broker for local development.
- Keycloak realm is imported on first startup; subsequent startups use the persisted database.
- **Maven Central 429s during image builds**: repeated cold builds can get rate-limited
  (`status code: 429`). Set `MAVEN_CENTRAL_MIRROR=https://maven-central.storage-download.googleapis.com/maven2`
  in `infra/compose/.env` (or the environment) to build through Google's Central mirror.
  `COMPOSE_PARALLEL_LIMIT=1` serializes image builds to reduce the request burst.

## Service Endpoints (via Gateway)

All user-facing endpoints are accessed through the Gateway at `http://localhost:8080`.
More-specific routes are matched before general ones (e.g. presence heartbeat wins over
the key-service `/api/v1/users/**` route):

| Service | Path | Description |
|---|---|---|
| Presence Service | `PUT /api/v1/devices/{deviceId}/heartbeat` | Device heartbeat |
| Presence Service | `GET /api/v1/users/{userId}/presence` | User presence (self/ACCEPTED contacts) |
| Presence Service | `GET /api/v1/contacts/presence` | Paginated contacts presence |
| User Service | `/api/v1/me/**` | Current user identity, profile, contact settings |
| User Service | `/api/v1/contacts/**` | Contact requests (add/accept/decline/remove) |
| User Service | `/api/v1/blocks/**` | Block list management |
| User Service | `/api/v1/devices/**` | Device registration |
| Key Service | `/api/v1/users/{userId}/devices/**` | Key bundle publish/fetch |
| Message Service | `POST /api/v1/messages` | Send (idempotent, per-device envelopes) |
| Message Service | `GET /api/v1/conversations/{id}/messages` | Keyset history + long-poll |
| Message Service | `/api/v1/receipts` + `/api/v1/messages/{id}/{seq}/status` | Delivery/read receipts, status |
| Conversation Service | `/api/v1/conversations/**` | Conversations, participants, retention policy, record requests |
| Media Service | `/api/v1/media/**` | Presigned upload/confirm/download (blob bytes go direct to MinIO) |
| Gateway | `GET /ws` | Realtime WebSocket (bearer token in handshake) |

Internal/admin surfaces are deliberately NOT routed through the gateway:
`/internal/**` (user/key/message/media services, requires `X-Internal-Requester`) and
`/admin/retention/run` (retention-worker). See `e2e/bruno/README.md` for the runnable
end-to-end suite.
