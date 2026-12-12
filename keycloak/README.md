# Local Keycloak for FleetPulse

1. Copy `.env.example` to `.env` and replace the development-only passwords with strong local values. Keep `.env` untracked.
2. Start Keycloak only: `docker compose up -d keycloak`.
3. Wait for the `keycloak` health check. Keycloak uses its own persistent `keycloak-data` volume and the import file in `keycloak/realm/fleetpulse-realm.json`; it does not depend on or modify FleetPulse PostgreSQL.
4. Provision the one development API administrator with `./keycloak/provision-dev-admin.ps1`. This uses the Keycloak bootstrap administrator credentials and assigns `platform:admin` only to the configured API account.
5. Start/restart the FleetPulse backend after changing its OpenAPI annotations/configuration. Open `http://localhost:8080/swagger-ui/index.html`, click **Authorize**, and sign in with the FleetPulse API administrator credentials from `.env`. Swagger uses the public `fleetpulse-swagger` client with PKCE S256.

Issuer: `http://localhost:8081/realms/fleetpulse`
Audience: `fleetpulse-api`

The API administrator initially has no `tenant_id`; it can create the first tenant because that route requires `platform:admin` but does not require tenant context. After creating a tenant, set the user's `tenant_id` attribute in the `fleetpulse` realm to the returned UUID before using tenant-scoped APIs. Set a driver's `driver_id` user attribute for tracking calls. The realm contains other API roles, but they must be granted explicitly by an administrator; they are not default roles.

This setup uses Keycloak's local development mode and embedded file database. It is for local development only, not a production deployment.