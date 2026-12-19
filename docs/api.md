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

All routes use JSON. Actor IDs come from the authenticated principal. Administrators register outreach workers and coordinators through protected endpoints. The [Admin guide](admin-provisioning.md) describes first-time provisioning, registration, and required password changes.

| Method and path | Caller | Success and response |
| --- | --- | --- |
| POST `/api/auth/login` | Public | 200 access token, token type, expiration, user ID, display name, role |
| GET `/api/auth/me` | Any authenticated role | 200 caller’s safe profile |
| GET `/api/shelters` | Outreach worker | 200 eligible shelter availability summaries |
| GET `/api/admin/shelters` | Admin | 200 shelter details, coordinator name and inventory status |
| GET `/api/admin/shelters/available-coordinators` | Admin | 200 IDs and names of unassigned coordinators |
| POST `/api/admin/shelters` | Admin | 201 registered shelter assigned to the selected coordinator |
| GET `/api/shelters/me` | Coordinator | 200 caller’s assigned shelter |
| GET `/api/shelters/{id}` | Assigned coordinator | 200 shelter details |
| PUT `/api/shelters/{id}` | Assigned coordinator | 200 updated shelter details |
| POST `/api/shelters/{shelterId}/inventory` | Assigned coordinator | 201 inventory with calculated availability |
| GET `/api/shelters/{shelterId}/inventory` | Assigned coordinator | 200 current inventory and commitments |
| PUT `/api/shelters/{shelterId}/inventory` | Assigned coordinator | 200 updated bed and blanket totals |
| POST `/api/assistance-requests` | Outreach worker | 201 created request |
| POST `/api/assistance-requests/extract` | Outreach worker | 200 review-only assistance draft |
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

## Admin monitoring

The Admin dashboard uses the same record definitions as its filtered lists. The monitoring endpoints are read-only and require an Admin account that has completed its initial password change.

| GET path | Result |
| --- | --- |
| `/api/admin/dashboard` | Counts for users by role, shelters, requests and transfers, plus tracked bed commitments |
| `/api/admin/records/users` and `/users/{id}` under the same prefix | Search by name or email with optional `role`, and account details |
| `/api/admin/records/shelters` and `/shelters/{id}` | Search by shelter name or location, and facility, assignment and inventory details |
| `/api/admin/records/requests` and `/requests/{id}` | Assistance history, filterable by `workerId` and current plan `status` |
| `/api/admin/records/plans?requestId=...` | Proposal and confirmation history for the request |
| `/api/admin/records/accommodations` and `/accommodations/{id}` | Allocation history, filterable by `shelterId`, `planId` and plan `status` |
| `/api/admin/records/transfers` and `/transfers/{id}` | Transfer history, filterable by `shelterId`, `planId`, `direction` and `status` |

Record lists take a zero-based `page` from 0 through 1000 and return at most 25 items in `records`, with `page` and `hasNext`. Search uses `q` for a case-insensitive substring. Transfer directions are `INCOMING` and `OUTGOING` for the selected shelter.

Completed transfers are `DELIVERED`. Active transfers have a nonterminal transfer status and belong to a proposed or approved plan. Superseded proposals remain in total history. Requests with no current plan appear as awaiting a plan. Resource-backed and pending figures describe committed accommodation. The application does not record arrivals, so actual occupied beds are returned as `null`. The dashboard displays dates in UTC and identifies unavailable timestamps. Transfers expose their approval times and recorded last update.

### Example request bodies

```text
POST /api/auth/login
{"email":"outreach@demo.example.test","password":"<provisioned password>"}

POST /api/admin/shelters
{"name":"Shelter A","location":"Verified site address","latitude":-33.8,"longitude":151.2,"coordinatesVerified":true,"hasWater":true,"hasToilets":true,"wheelchairAccessible":false,"coordinatorId":"<registered-coordinator-uuid>"}

POST /api/shelters/{shelterId}/inventory
{"beds":15,"blankets":5}

POST /api/assistance-requests
{"location":"Winter outreach site","totalPeople":25,"elderlyCount":5,"wheelchairUsers":2}

POST /api/resource-transfers/{transferId}/accept-outgoing
{"transportationAvailable":true}
```

Admin shelter registration requires a finite coordinate pair and explicit confirmation. The existing geocoding and reverse-geocoding endpoints are available to Admin, outreach worker and coordinator roles. In simulated mode or when lookup fails, supply coordinates verified independently. Registration does not initialize inventory. Only the assigned coordinator can initialize it, and allocation considers only shelters with inventory that meet the applicable facility and accessibility rules. A nonexistent coordinator returns 404, a non-coordinator returns 403, and a duplicate assignment returns 409.

The coordinator shelter update accepts the shelter details and coordinates, with assignment left to the registration operation. Inventory creation and update accept the same stock fields. Plan generation and the remaining workflow actions require no body. The optional assistance fields are `availableVehicles` and `additionalNotes`. Strict request decoding rejects unknown JSON fields, including client-supplied IDs and system-managed inventory/status fields.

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

### Assistance extraction draft

`POST /api/assistance-requests/extract` requires a Bearer JWT with the current `OUTREACH_WORKER` role. Send one nonblank description of at most 2,000 characters. Use aggregate counts and a public site description. Omit names, private contact information and medical or case details.

```json
{"description":"I found 25 homeless people near New Delhi Railway Station, including 5 elderly people and 2 wheelchair users."}
```

```json
{
  "totalPeople": 25,
  "elderlyCount": 5,
  "wheelchairUsers": 2,
  "location": "New Delhi Railway Station",
  "missingFields": [],
  "clarifications": [],
  "requiresReview": true,
  "provider": "MOCK"
}
```

The response is a transient draft and includes `Cache-Control: no-store`. `MOCK` indicates deterministic local simulation. `BEDROCK` indicates the real adapter. Absent or unusable values are null. An explicit zero subgroup count stays zero. `missingFields` lists each field that needs input. `clarifications` contains objects such as `{"field":"wheelchairUsers","code":"MISSING"}`. Other codes are `AMBIGUOUS`, `OUT_OF_RANGE`, `EXCEEDS_TOTAL`, and `UNVERIFIED`. Each subgroup is checked against the total independently. The extraction ceiling is 1,000,000 people. The manual API keeps its existing validation.

Confirm and edit the draft first. Use the location endpoints to obtain and verify a geographic point if needed. Submit the reviewed and verified information separately to `POST /api/assistance-requests`. Extraction creates no request, plan, reservation, or transfer. Manual entry stays available when extraction is unavailable.

| Status | Extraction error |
| --- | --- |
| 400 | Missing, blank, oversized or invalid input |
| 401 / 403 | Missing or invalid JWT / current role is forbidden |
| 422 | `AI_UNTRUSTED_INPUT` for recognizable instructions in the description |
| 429 | `AI_RATE_LIMITED` with `Retry-After`, or upstream `AI_THROTTLED` |
| 502 | `AI_INVALID_RESPONSE` for malformed, incomplete or unsupported model output |
| 503 | `AI_CONFIGURATION_ERROR` for unavailable model or access, or `AI_UNAVAILABLE` for a provider failure |
| 504 | `AI_TIMEOUT` |

See the [Bedrock configuration and opt-in smoke procedure](bedrock-smoke.md).

### Verified locations and routing

Shelter registration and update keep `location` as a required address or site label (up to 255 characters). Assistance requests keep a required `location` description (up to 500 characters). Both accept optional top-level `latitude` and `longitude` numbers in simulated mode. AWS mode requires a verified pair for new records and eligible shelters used by a plan. The ranges are inclusive, latitude −90 to 90 and longitude −180 to 180. Both values must be finite. Zero is a valid coordinate. Legacy records can have two null values. Inventory requests are unchanged.

A coordinator sets their own shelter location with `PUT /api/shelters/{id}`. A full shelter update with the same address and omitted coordinates keeps its existing pair. An address change in AWS mode requires a new verified pair. A worker can correct their own request with `PUT /api/assistance-requests/{id}/location` and `{"location":"Verified intake point","latitude":<number>,"longitude":<number>}`. Shelter and request responses include the stored pair. The client should submit a location only after the user confirms it. For browser geolocation, ask permission immediately before use, let the user verify that the point represents the assistance location, and submit only that point. Enter site addresses or landmarks and omit names or case details from geocoding requests.

Both location lookups require a Bearer JWT for an outreach worker or coordinator. The endpoints use JSON POST bodies so site locations and search text stay out of request URLs.

| Endpoint | Body | HTTP 200 response |
| --- | --- | --- |
| `POST /api/locations/geocode` | `{"address":"New Delhi Railway Station, Delhi, India"}` | `candidates` and `attributionUrl`. Each candidate has `formattedAddress`, `latitude`, `longitude`, and a provider `placeId` when present. |
| `POST /api/locations/reverse-geocode` | `{"latitude":<number>,"longitude":<number>}` | The original `latitude` and `longitude`, `candidates` with their own matched coordinates, and `attributionUrl`. |

Addresses must have 1–200 characters and contain no control characters. Up to five AWS candidates are returned. The API leaves selection to the caller. An empty `candidates` array means no match. Reverse geocoding preserves the input coordinates so a user can supply a verified description. A no-match forward response has this shape.

```json
{
  "candidates": [],
  "attributionUrl": "https://docs.aws.amazon.com/location/latest/developerguide/data-attribution.html"
}
```

Plan generation returns `distanceSource` with `AWS_ROAD` or `SIMULATED`. Generated allocation `distanceKm` is in kilometers rounded to two decimals. AWS uses directional car routes optimized for shortest road distance. The engine still prioritizes maximum accommodation, wheelchair placement, fewer transferred blankets, shorter placement distance, then shorter transfer distance, with deterministic ordering. AWS measurements are returned on generation with `Cache-Control: no-store`. History retains the allocation, its source, and routing input fingerprints. AWS road measurements are transient, so historical AWS `distanceKm` is null. Simulated measurements remain stored. Display the provided attribution link wherever AWS location results are used. [AWS attribution and data sources](https://docs.aws.amazon.com/location/latest/developerguide/data-attribution.html) · [AWS Service Terms §82](https://aws.amazon.com/service-terms/)

Plan detail and history include `routingInputsCurrent`. A proposed plan with changed request or participating shelter locations must be regenerated before approvals can continue. V5 preserves old plans and labels their original distances `SIMULATED`. Legacy proposals without routing inputs also require regeneration. Previously approved and confirmed workflows retain their existing status. An approved workflow in progress blocks moves of participating shelters until the workflow no longer needs those locations.

| Status | Location error |
| --- | --- |
| 400 | Invalid or incomplete coordinate pair, missing address or format errors |
| 401 / 403 | Missing or invalid credentials / role or ownership denied |
| 409 | `LOCATION_STALE` when a proposal has stale inputs or planning state changed during routing |
| 422 | `COORDINATES_REQUIRED`, `ROUTE_UNREACHABLE`, or `LOCATION_LIMIT_EXCEEDED` |
| 429 | `LOCATION_THROTTLED`, including AWS throttling and local limits |
| 503 | `LOCATION_DISABLED` for geocoding in simulated mode or `LOCATION_UNAVAILABLE` for provider failures |
| 504 | `LOCATION_TIMEOUT` |

A required route that fails prevents proposal persistence. The service does not add a zero-distance route or use simulated inputs in AWS mode. Requests use AWS Places `IntendedUse=Storage` so the selected result can be persisted where AWS permits it. See the [AWS setup and opt-in smoke procedure](location-smoke.md) for region, permissions, operational limits, and the fictional demo.

### Historical plan demand

In plan detail and history, `projection.totalPeople`, coverage, and unmet counts use the proposal-time demand. `currentTotalPeople` and `currentWheelchairUsers` show the current request. Approval still validates allocations against current demand.

V4 flags pre-existing plans as `proposalDemandEstimated: true`. Those plans did not store original demand. Migration uses the request quantities at migration time and raises them where saved baseline or placements establish a higher lower bound. The exact original demand or percentage may be unrecoverable when the request was edited before migration. New plans save exact total and wheelchair demand and return `proposalDemandEstimated: false`.

### Demo

With both demo switches enabled, the provisioner creates missing accounts and shelters and leaves existing records and passwords intact. It never runs by default. The accounts are `outreach@demo.example.test`, `shelter-a@demo.example.test`, `shelter-b@demo.example.test`, and `shelter-c@demo.example.test`. Shelter A starts with 15 beds and 5 blankets, B with 10 beds and 30 blankets, and C with 12 beds and 12 blankets and unavailable toilets. The default demo uses the simulated provider. The optional AWS demo uses verified locations configured by the operator and labels the shelters fictional.

Log in as the outreach worker, submit the sample request, and generate its proposal. Obtain item IDs from the plan detail or signed-in coordinator dashboard. Have A and B accept their allocations, A accept the incoming transfer and B accept the outgoing transfer with transportation confirmed. B then dispatches and A confirms receipt. The plan detail distinguishes projection, pending beds, and physically backed commitments. Confirmation secures resources without recording physical arrivals.

### Independent approvals and inventory

The existing acceptance, dispatch and delivery URLs are unchanged. One transfer signature alone leaves the proposal replaceable. The first accommodation approval or fully signed transfer locks in the plan after validating demand, facilities, routing and inventory. A protected proposal cannot be regenerated or relocated while approvals remain outstanding.

- Inventory excludes `protectedBeds`, `protectedBlankets` and `protectedSurplus` from availability. These counts protect the rest of the plan while decisions are outstanding. They are separate from reservations, pending commitments and outgoing dispatch holds.
- Accommodation approval converts the shelter’s protected capacity to backed reservations and any shortage to pending beds. Delivery before approval protects incoming blankets for that placement. Delivery after approval converts its pending beds into backed reservations.
- Both transfer signatures, including donor transport confirmation, move a transfer to `INITIATED` and convert protected surplus to an outgoing hold. Dispatch consumes the hold and physical stock once. Receipt credits stock once.
- A plan stays `PROPOSED` while any approvals remain. Check `workflow.capacityProtected` and individual transfer states even on a proposal. All approvals produce `APPROVED`. Full backing and all deliveries produce `CONFIRMED`, possibly in that same transaction.
- V7 preserves existing approved and confirmed inventory. Earlier partial proposal signatures remain conditional until the next effective approval revalidates the plan. Unprotected proposals can still be replaced. Protected plans require completion by the participating coordinators. There is no cancellation or expiry.

Tokens expire without refresh. The HTTP API has no public signup or session logout endpoint. Password changes revoke existing tokens for that account. Configure HTTPS and signing key rotation for deployments.

### Login throttling at deployment

Each instance limits `POST /api/auth/login` independently by normalized email and by the direct connection address. Successful authentication releases the attempt from both counters. Each counter tracks up to 10,000 distinct active keys per window. New keys beyond that bound receive 429 until the window resets. Counters reset on restart and can allow a burst across a fixed-window boundary.

Keep forwarded-header processing disabled unless the application is reachable only through trusted proxies that strip client-supplied forwarding headers and overwrite them. With the default configuration, a reverse proxy or NAT can share the source limit across users. For public ingress, enforce a rate rule scoped to `POST /api/auth/login` using the verified client IP and keep the origin private. Before running multiple application instances, enforce account-level limits through shared counters or an identity service so distributing attempts across instances cannot multiply the per-account budget.
