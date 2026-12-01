# PhoenixSeal Local Infrastructure (Podman Compose)

Local dependencies for PhoenixSeal development.

## Services

| Service | Default URL/Port | Notes |
|---|---:|---|
| Postgres | `localhost:5432` | Creates `phoenixseal`, `keycloak`, and per-service DBs |
| Redis | `localhost:6379` | Presence/cache/idempotency support |
| Redpanda (Kafka API) | `localhost:9092` | Kafka-compatible event broker |
| Redpanda Admin | `localhost:9644` | Admin/health endpoint |
| Redpanda Console | `http://localhost:8089` | Topic/message UI |
| Keycloak | `http://localhost:8088` | Admin: `admin/admin` (dev default) |
| MinIO API | `http://localhost:9000` | S3-compatible object storage |
| MinIO Console | `http://localhost:9001` | `minioadmin/minioadmin` (dev default) |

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
