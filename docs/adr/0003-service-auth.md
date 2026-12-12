# ADR-0003: Service-to-Service Authentication and Authorization

- Status: Accepted
- Date: 2026-12-08
- Deciders: Platform Team

## Context

PhoenixSeal is a microservices platform where services need to call each other (e.g., gateway → user-service, conversation-service → message-service). We need a secure, standard way for services to authenticate and authorize calls to other services, distinct from end-user authentication.

Requirements:
- Services must authenticate without user interaction (machine-to-machine)
- Services must be authorized based on their identity (not a user's identity)
- Downstream services must distinguish service calls from user calls
- Must work with the existing Keycloak-based JWT validation at the gateway
- Must follow OAuth 2.0 / OpenID Connect standards

## Decision

We adopt the OAuth 2.0 **Client Credentials Grant** for service-to-service authentication, with Keycloak as the authorization server.

### Token Acquisition

1. Each service is registered as a **confidential client** in Keycloak (realm: `phoenixseal`)
2. Service clients are assigned the **`service`** realm role
3. To call another service, a service obtains an access token via:
   ```
   POST /realms/phoenixseal/protocol/openid-connect/token
   grant_type=client_credentials
   client_id=<service-client-id>
   client_secret=<service-client-secret>
   ```
4. The returned access token is a JWT with:
   - `sub` = service client ID (e.g., `message-service`)
   - `realm_access.roles` = `["service", "offline_access", ...]`
   - `azp` = authorized party (the client ID)
   - Standard claims: `iss`, `exp`, `iat`, `aud`, `jti`

### Gateway Validation

The gateway validates service tokens **identically to user tokens**:
- Signature verification via Keycloak JWKS
- Issuer validation (`phoenixseal` realm)
- Expiry validation
- Audience validation (optional, can be configured per route)

No special gateway configuration is needed for service tokens.

### Identity Propagation

On successful validation, the gateway extracts the identity and sets the `X-User-Id` header for downstream services:

| Caller Type | Token `sub` | Token Roles | `X-User-Id` Header Value |
|-------------|-------------|-------------|--------------------------|
| End User | `user-uuid` | `["user", ...]` | `user-uuid` |
| Service | `service-client-id` | `["service", ...]` | `service:service-client-id` |

**Format**: `service:<clientId>` prefix distinguishes service calls from user calls.

### Downstream Service Authorization

Downstream services read `X-User-Id` via `UserContext` and authorize based on the prefix:

```java
String caller = UserContext.requireUserId();
if (caller.startsWith("service:")) {
  String serviceId = caller.substring("service:".length());
  // Authorize service-to-service call
} else {
  // Authorize end-user call
}
```

Services **must not** trust caller-supplied identifiers from request body/query parameters.

### Client Registration

Each service that makes outbound calls needs a Keycloak client:
- Client ID: `<service-name>` (e.g., `message-service`, `conversation-service`)
- Client Auth: Client ID + Secret
- Standard Flow: OFF
- Direct Access Grants: OFF
- Service Accounts: ON (enables client_credentials grant)
- Realm Roles: `service`

The gateway also needs a client (`phoenixseal-gateway`) for token introspection if needed, but JWKS validation is preferred.

### Token Caching

Services should cache access tokens until near expiry (e.g., refresh at 80% TTL) to avoid token endpoint overload.

## Consequences

### Positive
- Standard OAuth 2.0 flow, well-supported by Keycloak and Spring Security
- Single validation path at gateway for both user and service tokens
- Clear audit trail: `X-User-Id` shows exactly which service or user made the call
- Service identities are managed in Keycloak (revocation, rotation, audit)
- No shared secrets between services (only each service knows its own client secret)

### Negative
- Additional Keycloak client configuration per service
- Token endpoint adds latency on first call (mitigated by caching)
- Requires Keycloak availability for token issuance (gateway validation works offline via JWKS cache)

## Alternatives Considered

### Mutual TLS (mTLS)
- **Pros**: No token endpoint, strong identity, works offline
- **Cons**: Certificate management complexity, harder to rotate, not standard for HTTP APIs, Keycloak integration more complex
- **Verdict**: Rejected for now; revisit if zero-trust network requirements evolve

### Shared Secret / API Keys
- **Pros**: Simple, no external dependency
- **Cons**: No standard revocation/rotation, secret distribution risk, no audit trail of caller identity, doesn't integrate with Keycloak
- **Verdict**: Rejected; used only for Phase 0 walking skeleton (ADR-0001)

### JWT with Pre-shared Keys (HS256)
- **Pros**: No token endpoint call, self-contained
- **Cons**: Key distribution problem, no standard revocation, all services share signing key
- **Verdict**: Rejected; Phase 0 walking skeleton only

## References

- OAuth 2.0 Client Credentials Grant: RFC 6749 §4.4
- Keycloak Service Accounts: https://www.keycloak.org/docs/latest/server_admin/#service-accounts
- ADR-0001: Initial Architecture (service ownership, no shared DB)
- ADR-0002: API, Event, and Envelope Conventions (problem+json, correlation IDs)