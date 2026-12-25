# PhoenixSeal Local Infrastructure (Podman Compose)

Local dependencies for PhoenixSeal development.

## Services

| Service | Default URL/Port | Notes |
|---|---:|---|
| Postgres | `localhost:5432` | Creates `phoenixseal`, `keycloak`, and per-service DBs |
| Redis | `localhost:6379` | Presence/cache support |
| Redpanda (Kafka API) | `localhost:9092` | Kafka-compatible event broker |
| Redpanda Admin | `localhost:9644` | Admin/health endpoint |
| Redpanda Console | `http://localhost:8089` | Topic/message UI |
| Keycloak | `http://localhost:8088` | Admin: `admin/admin` (dev default) |
| MinIO API | `http://localhost:9000` | S3-compatible object storage |
| MinIO Console | `http://localhost:9001` | `minioadmin/minioadmin` (dev default) |
| **Gateway** | `http://localhost:8080` | API Gateway (routes to all services) |
| **User Service** | `http://localhost:8082` | User/device/contact management |
| **Presence Service** | `http://localhost:8083` | Device heartbeats, presence queries |
| **Media Service** | `http://localhost:8090` | Presigned media URLs, metadata, blob deletion |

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

## Service Endpoints (via Gateway)

All service endpoints are accessed through the Gateway at `http://localhost:8080`:

| Service | Base Path | Description |
|---|---|---|
| Key Service | `/api/v1/users/**` | Key bundles, pre-keys |
| User Service | `/api/v1/me/**` | Current user profile |
| Presence Service | `/api/v1/devices/**` | Device heartbeats |
| Presence Service | `/api/v1/users/**/presence` | User presence queries |
| Presence Service | `/api/v1/contacts/presence` | Contacts presence list |
| Message Service | `/api/v1/messages` | Send/receive messages |
| Message Service | `/api/v1/conversations/**` | Conversation management |
