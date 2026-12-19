# ShelterTrust frontend

ShelterTrust helps outreach workers request winter shelter and lets shelter coordinators manage commitments and redistribute blankets.

## Stack and structure

- React, TypeScript, Vite, Tailwind CSS, Axios, React Router, Recharts and Lucide.
- `src/api/` contains the typed transport and shared error handling.
- `src/context/` holds authentication. `src/layouts/` and `src/App.tsx` provide role-based navigation and routes.
- `src/pages/` contains the Admin, outreach and coordinator workspaces. `src/components/` contains shared fields, location verification, transfer tracking, and confirmation dialogs.
- `src/test/` contains Vitest and Testing Library regressions. Mock network responses are limited to tests.

## Start the backend

You need a JDK supporting the project's Java 21 target, PostgreSQL, and the existing backend configuration. In PowerShell from the repository root, set `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` for a dedicated local PostgreSQL database. Supply the JWT signing key at startup. For a new development session, the following generates a temporary key and selects the local provider modes.

```powershell
$env:JWT_SIGNING_SECRET = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
$env:AI_PROVIDER = 'mock'
$env:LOCATION_PROVIDER = 'simulated'
.\mvnw.cmd spring-boot:run
```

For the seeded demonstration, set `SPRING_PROFILES_ACTIVE=demo` and `DEMO_SEED_ENABLED=true` before starting. Supply `DEMO_OUTREACH_PASSWORD`, `DEMO_SHELTER_A_PASSWORD`, `DEMO_SHELTER_B_PASSWORD`, and `DEMO_SHELTER_C_PASSWORD` in that backend shell. The accounts and safeguards are documented in the [API guide](../docs/api.md#demo).

## Start the frontend

Use Node.js 20.19+ on the 20.x line or Node.js 22.12+. From another PowerShell terminal in the repository root:

```powershell
Set-Location frontend
npm.cmd ci
Copy-Item .env.example .env.local
npm.cmd run dev
```

Open [http://localhost:5173](http://localhost:5173). `VITE_API_BASE_URL` defaults to the relative `/api`. Vite proxies development requests to `DEV_BACKEND_URL`, which defaults to `http://127.0.0.1:8080`. Use a separate API origin only if the backend explicitly allows the frontend origin. Vite client variables are public configuration.

The project provides no account signup. Sign in with a provisioned account. The frontend reads the role from `GET /api/auth/me` and stores the access token in memory only. A reload signs the browser out. Expiration and an authenticated 401 clear the session. Opening another browser profile or separate private window lets you keep each demo role signed in independently.

## Register a shelter

As Admin, open **Register shelter**. Search the address, review the candidates, and select the matching result. Confirm both coordinates with **Verify coordinates**, record the facilities, and choose an unassigned coordinator. When lookup is unavailable, enter coordinates you have independently verified before confirming. The registered shelters list shows the assigned coordinator and whether inventory is initialized. The assigned coordinator sets up inventory from their own workspace.

## Run the demo

1. Sign in as `outreach@demo.example.test`. Open **New assistance request**, choose **AI-assisted entry**, and enter `I found 25 homeless people near New Delhi Railway Station, including 5 elderly people and 2 wheelchair users.`
2. Extract the draft. **Simulated extraction** means mock mode. Review and correct the counts. Address search and reverse geocoding require AWS Location mode. For the simulated demo, enter the address manually. If you have known coordinates, enter the pair and click **Verify coordinates**. Address-only submission is supported by the simulated backend.
3. Check the review confirmation, create the request, and generate the recommendation. The demo shows 15 baseline places, 25 projected places, 60% baseline coverage, 100% projected coverage, and 10 blankets from B to A. Both wheelchair users are placed at B. These figures come from the backend.
4. Sign in as `shelter-a@demo.example.test` and `shelter-b@demo.example.test`. In **Allocation requests**, accept each placement. In **Resource transfers**, A accepts the incoming transfer and B accepts the outgoing one with transportation confirmed.
5. Refresh the outreach plan to see 15 resource-backed and 10 pending. B dispatches and A confirms delivery. Refresh the outreach plan again to see 25 resource-backed and zero pending. The confirmed state describes commitments, since the backend does not track people arriving.

For the reverse order, start with a fresh demonstration database. Accept both sides of the transfer with transportation confirmed, dispatch and record delivery before accepting either placement. The plan remains proposed with zero backed and pending places. A’s 15 blankets are protected. Accepting A then B brings the backed count to 15 then 25 and confirms the plan.

Browser location is requested only after **Use my location** is pressed. Use localhost or HTTPS. When reverse lookup is available, review the suggested address and verify the original GPS coordinates before saving. If permission is denied or lookup is unavailable, enter a site description manually. On an existing request, **Correct location** saves only a verified coordinate pair and address through the location correction endpoint. An affected proposal may require regeneration.

## Checks and production build

```powershell
npm.cmd run typecheck
npm.cmd run lint
npm.cmd test
npm.cmd run build
```

The production output is `frontend/dist/`. Serve it with a history fallback to `index.html` for frontend routes and forward `/api` to Spring Boot. Use HTTPS and keep backend secrets on the server. Vite's development proxy is not part of the built assets.

The coordinator API does not expose other shelters’ display names. The coordinator transfer view shows the assigned shelter's name, with a short identifier for the other shelter. Workers see both names in the allocation recommendation. The shelter availability page shows the eligible rows and metrics returned by the backend. Historical AWS road distances can be unavailable, and freshly generated AWS distances only live in the current plan view. Plan metrics reflect the proposal’s demand snapshot. Backend conflicts require a refresh and review, and the client never retries writes automatically.
