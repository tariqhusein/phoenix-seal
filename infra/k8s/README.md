# PhoenixSeal Kubernetes deployment (Helm)

Helm chart for the nine PhoenixSeal services. It renders 9 Deployments,
9 ClusterIP Services, 9 ConfigMaps and one gateway Ingress (28 resources) into
the Helm release namespace. The chart does not create a Namespace resource and
does not create or contain any Secret resources or secret values.

## Prerequisites

- A Kubernetes cluster (for example OCI Always Free ARM + k3s).
- An NGINX ingress controller and cert-manager with a `ClusterIssuer`.
- Images pushed to `ghcr.io/tariqhusein/phoenix-seal-<service>:<tag>`
  (default tag `latest`) and a `ghcr-pull-secret` image pull Secret in the
  release namespace:

  ```sh
  kubectl create namespace phoenixseal --dry-run=client -o yaml | kubectl apply -f -
  kubectl create secret docker-registry ghcr-pull-secret \
    --namespace phoenixseal \
    --docker-server=ghcr.io \
    --docker-username=<github-user> \
    --docker-password=<github-token>
  ```

## Required per-service secrets

The chart references pre-created Secrets named `<service>-secret`. Values in
`values.yaml` and rendered ConfigMaps are non-sensitive only. Each service has
its own database URL and credentials (ADR-0001); do not share a Secret across
services.

| Secret | Required keys |
|---|---|
| `key-service-secret` | `POSTGRES_PASSWORD` |
| `user-service-secret` | `PHOENIXSEAL_DB_PASSWORD` |
| `presence-service-secret` | `PHOENIXSEAL_DB_PASSWORD` |
| `conversation-service-secret` | `SPRING_DATASOURCE_PASSWORD` |
| `message-service-secret` | `POSTGRES_PASSWORD` |
| `media-service-secret` | `POSTGRES_PASSWORD`, `PHOENIXSEAL_MINIO_ACCESS_KEY`, `PHOENIXSEAL_MINIO_SECRET_KEY` |

`gateway`, `retention-worker` and `notification-service` need no secret
material and reference no `<service>-secret`.

Create each Secret with `kubectl create secret generic <service>-secret
--namespace phoenixseal --from-literal=<KEY>=<value>`, for example:

```sh
kubectl create secret generic key-service-secret \
  --namespace phoenixseal \
  --from-literal=POSTGRES_PASSWORD='<key-db-password>'
```

## Required operator overrides

Two client-facing URLs default to public placeholders and must be overridden
for the target environment:

- **Gateway Keycloak issuer** - `PHOENIXSEAL_KEYCLOAK_ISSUER_URI` defaults to
  the public placeholder `https://keycloak.phoenixseal.example.com/realms/phoenixseal`.
  It must be overridden to the externally reachable Keycloak issuer URL that
  matches the `iss` claim of client tokens, for example via
  `--set services.gateway.env.PHOENIXSEAL_KEYCLOAK_ISSUER_URI=https://keycloak.<your-domain>/realms/phoenixseal`.
  The gateway's internal `PHOENIXSEAL_KEYCLOAK_JWKS_URI` remains in-cluster at
  `http://keycloak:8080/realms/phoenixseal/protocol/openid-connect/certs`.
- **Media MinIO public endpoint** - `PHOENIXSEAL_MINIO_PUBLIC_ENDPOINT`
  defaults to the public placeholder `https://minio.phoenixseal.example.com`.
  It must be overridden to the externally reachable MinIO endpoint used to
  sign client presigned URLs, for example via
  `--set services.media-service.env.PHOENIXSEAL_MINIO_PUBLIC_ENDPOINT=https://minio.<your-domain>`.
  The internal `PHOENIXSEAL_MINIO_ENDPOINT` remains in-cluster at
  `http://minio:9000`.

Also override the ingress host and certificate settings as needed:
`ingress.host` (default `phoenixseal.example.com`),
`ingress.className` (default `nginx`),
`ingress.certManagerClusterIssuer` (default `letsencrypt-prod`) and
`ingress.tlsSecretName` (default `phoenixseal-tls`).

Internal dependency hostnames (`postgres`, `redpanda`, `keycloak`, `minio`,
`jaeger`, `loki`, and the service DNS names) are in-cluster placeholders; adjust
the corresponding `services.<name>.env` values with `--set` if your cluster
uses different service names.

## Deploy

```sh
helm upgrade --install phoenix-seal infra/k8s \
  --namespace phoenixseal --create-namespace \
  --set ingress.host=phoenixseal.example.com \
  --set services.gateway.env.PHOENIXSEAL_KEYCLOAK_ISSUER_URI=https://keycloak.phoenixseal.example.com/realms/phoenixseal \
  --set services.media-service.env.PHOENIXSEAL_MINIO_PUBLIC_ENDPOINT=https://minio.phoenixseal.example.com
```

`--namespace` is authoritative: every rendered resource uses
`.Release.Namespace`, and `values.yaml` has no `namespace` key. The chart does
not create a Namespace; `--create-namespace` creates the target namespace when
it does not exist.

## Gateway-only external exposure

Only `gateway` has an Ingress. It is an NGINX regex route for
`/api/gateway/(.*)` with rewrite target `/$1` and TLS via cert-manager. The
other eight services are ClusterIP-only with no Ingress template so downstream
APIs and the retention-worker admin endpoint stay cluster-internal behind the
gateway authentication boundary (ADR-0002). Reach an internal admin endpoint
with `kubectl port-forward` when needed.

`notification-service` shares port 8085 with `conversation-service`; this is
harmless in-cluster because each Service has its own DNS name.

## Validate

```sh
helm lint infra/k8s
helm template phoenix-seal infra/k8s --namespace phoenixseal
python scripts/verify-k8s-manifests.py
```

If Helm is not on `PATH`, pass its path with
`python scripts/verify-k8s-manifests.py --helm /path/to/helm`.
