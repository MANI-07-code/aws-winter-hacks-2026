# ShelterTrust HTTP API

The backend uses stateless JWT Bearer authentication. Login verifies the existing PBKDF2 password hash. The token identifies the account by UUID. Spring Security reads the current database role for every authenticated request, and the workflow services check ownership before reading or changing protected data.

Use a dedicated PostgreSQL database for local development. Set the environment variables below and run `.\mvnw.cmd spring-boot:run`. Use HTTPS through your deployment’s TLS endpoint outside local development.

## Configuration

| Environment variable | Purpose |
| --- | --- |
| `DB_URL` | Required PostgreSQL JDBC URL |
| `DB_USERNAME`, `DB_PASSWORD` | Required database credentials |
| `LOGIN_ACCOUNT_LIMIT` | Failed or in-flight login attempts per normalized email per window, default `5` |
| `LOGIN_SOURCE_LIMIT` | Failed or in-flight login attempts per connection source per window, default `30` |
| `LOGIN_WINDOW_SECONDS` | Fixed login limit window, default `60` seconds |
| `JWT_SIGNING_SECRET` | Required Base64 of at least 32 cryptographically random bytes. The API refuses to start with a missing, invalid, or short key. |
| `JWT_ISSUER` | Token issuer. Defaults to `sheltertrust`. |
| `JWT_TTL_SECONDS` | Access-token lifetime. Defaults to 900 seconds. Valid range is 1 through 86400. |
| `FRONTEND_ALLOWED_ORIGINS` | Comma-separated concrete origins. Defaults to `http://localhost:5173`. Set an empty value to disable cross-origin access. |
| `SWAGGER_ENABLED` | Enables the Swagger UI and OpenAPI specification. Defaults to `false`. |
| `SPRING_PROFILES_ACTIVE=demo` and `DEMO_SEED_ENABLED=true` | Combined opt-in for demo provisioning. Requires loopback PostgreSQL and a non-production profile. |
| `DEMO_OUTREACH_PASSWORD`, `DEMO_SHELTER_A_PASSWORD`, `DEMO_SHELTER_B_PASSWORD`, `DEMO_SHELTER_C_PASSWORD` | Required only for demo provisioning. Supply separate development passwords through the environment. |

PowerShell can generate a runtime-only development signing value with:

```powershell
$env:JWT_SIGNING_SECRET = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
```

Supply development passwords through your local secret management or environment configuration. Exclude credentials and generated access tokens from source control and application logs.

## Swagger

1. Set `SWAGGER_ENABLED=true` and restart the app.
2. Open `http://localhost:8080/swagger-ui.html` or retrieve `/v3/api-docs` as JSON.
3. Call `POST /api/auth/login` with provisioned credentials.
4. Copy only `accessToken` into Swagger’s **Authorize** Bearer field. Swagger adds the `Bearer` prefix.

## Routes

All routes use JSON. Actor IDs come from the authenticated principal. The API has no account registration route. Use controlled provisioning through `AppUsersService.createUser`, or the opt-in demo setup.

| Method and path | Caller | Success and response |
| --- | --- | --- |
| POST `/api/auth/login` | Public | 200 access token, token type, expiration, user ID, display name, role |
| GET `/api/auth/me` | Either role | 200 caller’s safe profile |
| GET `/api/shelters` | Outreach worker | 200 eligible shelter availability summaries |
| POST `/api/shelters` | Coordinator | 201 registered shelter for the caller |
| GET `/api/shelters/me` | Coordinator | 200 caller’s assigned shelter |
| GET `/api/shelters/{id}` | Assigned coordinator | 200 shelter details |
| PUT `/api/shelters/{id}` | Assigned coordinator | 200 updated shelter details |
| POST `/api/shelters/{shelterId}/inventory` | Assigned coordinator | 201 inventory with calculated availability |
| GET `/api/shelters/{shelterId}/inventory` | Assigned coordinator | 200 current inventory and commitments |
| PUT `/api/shelters/{shelterId}/inventory` | Assigned coordinator | 200 updated bed and blanket totals |
| POST `/api/assistance-requests` | Outreach worker | 201 created request |
| GET `/api/assistance-requests` | Outreach worker | 200 caller’s requests |
| GET `/api/assistance-requests/{id}` | Owning outreach worker | 200 request |
| POST `/api/assistance-requests/{requestId}/plans` | Owning outreach worker | 201 generated proposal with projection, or replacement for a proposed plan |
| GET `/api/assistance-requests/{requestId}/plans` | Owning outreach worker | 200 plan history, including superseded plans |
| GET `/api/allocation-plans/{planId}` | Owning outreach worker | 200 projection, workflow, current demand, physically backed and pending accommodation |
| GET `/api/coordinator/allocations` | Coordinator | 200 active plan allocations for the caller’s shelter |
| GET `/api/coordinator/transfers` | Coordinator | 200 active plan transfers involving the caller’s shelter |
| POST `/api/allocations/{allocationId}/accept` | Allocation’s coordinator | 200 scoped allocation and plan status |
| POST `/api/resource-transfers/{transferId}/accept-incoming` | Recipient coordinator | 200 scoped transfer and plan status |
| POST `/api/resource-transfers/{transferId}/accept-outgoing` | Donor coordinator | 200 scoped transfer and plan status |
| POST `/api/resource-transfers/{transferId}/dispatch` | Donor coordinator | 200 scoped transfer and plan status |
| POST `/api/resource-transfers/{transferId}/deliver` | Recipient coordinator | 200 scoped transfer and plan status |

### Example request bodies

```text
POST /api/auth/login
{"email":"outreach@demo.example.test","password":"<provisioned password>"}

POST /api/shelters
{"name":"Shelter A","location":"Shelter A","hasWater":true,"hasToilets":true,"wheelchairAccessible":false}

POST /api/shelters/{shelterId}/inventory
{"beds":15,"blankets":5}

POST /api/assistance-requests
{"location":"Winter outreach site","totalPeople":25,"elderlyCount":5,"wheelchairUsers":2}

POST /api/resource-transfers/{transferId}/accept-outgoing
{"transportationAvailable":true}
```

The shelter and inventory update routes use the same bodies as their creation routes. Plan generation and the remaining workflow actions require no body. The optional assistance fields are `availableVehicles` and `additionalNotes`. Strict request decoding rejects unknown JSON fields, including client-supplied IDs and system-managed inventory/status fields.

### Error contract

```json
{
  "timestamp":"2026-01-01T00:00:00Z",
  "status":400,
  "code":"VALIDATION_FAILED",
  "message":"One or more fields are invalid",
  "path":"/api/assistance-requests",
  "fieldErrors":[{"field":"totalPeople","message":"must be greater than 0"}]
}
```

401 means invalid login or Bearer authentication. 403 means the role or ownership check failed. Requests and plans owned by someone else can return 404 so the API does not disclose their existence. 409 means duplicate resources or a business conflict such as insufficient stock or an illegal transition. A throttled login returns 429 with `Retry-After`. If the database role lookup for a valid Bearer token is unavailable, authentication fails closed with `503 AUTHENTICATION_UNAVAILABLE`. Unexpected failures return a generic 500.

### Historical plan demand

In plan detail and history, `projection.totalPeople`, coverage, and unmet counts use the proposal-time demand. `currentTotalPeople` and `currentWheelchairUsers` show the current request. Approval still validates allocations against current demand.

V4 flags pre-existing plans as `proposalDemandEstimated: true`. Those plans did not store original demand. Migration uses the request quantities at migration time and raises them where saved baseline or placements establish a higher lower bound. The exact original demand or percentage may be unrecoverable when the request was edited before migration. New plans save exact total and wheelchair demand and return `proposalDemandEstimated: false`.

### Demo

With both demo switches enabled, the provisioner creates missing accounts and shelters and leaves existing records and passwords intact. It never runs by default. The accounts are `outreach@demo.example.test`, `shelter-a@demo.example.test`, `shelter-b@demo.example.test`, and `shelter-c@demo.example.test`. Shelter A starts with 15 beds and 5 blankets, B with 10 beds and 30 blankets, and C with 12 beds and 12 blankets and unavailable toilets. Distances use the simulated provider.

Log in as the outreach worker, submit the sample request, and generate its proposal. Obtain item IDs from the plan detail or signed-in coordinator dashboard. Have A and B accept their allocations, A accept the incoming transfer and B accept the outgoing transfer with transportation confirmed. B then dispatches and A confirms receipt. The plan detail distinguishes projection, pending beds, and physically backed commitments. Confirmation secures resources without recording physical arrivals.

Tokens expire without refresh. The MVP has no account registration or session logout endpoint. Configure HTTPS and signing key rotation for deployments.

### Login throttling at deployment

Each instance limits `POST /api/auth/login` independently by normalized email and by the direct connection address. Successful authentication releases the attempt from both counters. Each counter tracks up to 10,000 distinct active keys per window. New keys beyond that bound receive 429 until the window resets. Counters reset on restart and can allow a burst across a fixed-window boundary.

Keep forwarded-header processing disabled unless the application is reachable only through trusted proxies that strip client-supplied forwarding headers and overwrite them. With the default configuration, a reverse proxy or NAT can share the source limit across users. For public ingress, enforce a rate rule scoped to `POST /api/auth/login` using the verified client IP and keep the origin private. Before running multiple application instances, enforce account-level limits through shared counters or an identity service so distributing attempts across instances cannot multiply the per-account budget.
