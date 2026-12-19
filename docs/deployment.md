# ShelterTrust deployment

## Local Docker setup

Use Docker Engine with a running Linux daemon, Docker Compose v2 with BuildKit and support for `--wait`, and an unused loopback port. The first build downloads base images, Maven dependencies, and locked npm dependencies. Java and Node are supplied by the build images.

The browser connects to Nginx on `127.0.0.1:8081`. Nginx serves React and proxies `/api/` to Spring Boot over the private Compose network. Spring Boot connects to PostgreSQL 18 and applies Flyway migrations at startup. PostgreSQL and Spring Boot publish no host ports. Nginx serves the SPA entry page for client-side routes and forwards API errors as API responses.

From the repository root, copy the environment template. Generate the values below in a trusted PowerShell 7 terminal and place them in your private `.env` file. Generate separate values for the database password and JWT signing secret. On a shell with OpenSSL, run `openssl rand -base64 32` twice as an alternative.

~~~powershell
Copy-Item .env.example .env
# DB_PASSWORD
[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
# JWT_SIGNING_SECRET
[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
~~~

The application requires at least 32 random bytes encoded in Base64 for JWT signing. Keep the signing key stable across restarts. Rotating it invalidates outstanding tokens. The local `DB_URL` and `DB_USERNAME` from the template match the bundled database. Keep `AI_PROVIDER=mock`, `LOCATION_PROVIDER=simulated`, and `NOTIFICATION_PROVIDER=mock` for local use. The mock stack requires no AWS credentials. When changing `FRONTEND_PORT`, update `FRONTEND_ALLOWED_ORIGINS` to match.

~~~powershell
docker compose -p sheltertrust-local config --quiet
docker compose -p sheltertrust-local up --build -d --wait --wait-timeout 150
docker compose -p sheltertrust-local ps
~~~

Open [http://localhost:8081](http://localhost:8081). The database starts with the Flyway schema and no accounts. Run the one-time local setup below for the demo. The React client stores authentication in memory, so refreshing a protected page loads the frontend shell and sends you to sign in again.

### Health, logs, and lifecycle

~~~powershell
docker compose -p sheltertrust-local ps
docker compose -p sheltertrust-local logs --tail 100 db backend frontend
docker compose -p sheltertrust-local exec db pg_isready -h 127.0.0.1
curl.exe -i http://localhost:8081/api/auth/me
docker compose -p sheltertrust-local restart backend frontend
docker compose -p sheltertrust-local up -d --wait --wait-timeout 150
docker compose -p sheltertrust-local down
~~~

An unauthenticated `/api/auth/me` request returns a JSON `401` through Nginx. The backend container uses that response as its HTTP startup check. The check doesn't query PostgreSQL after startup. For database-dependent readiness, check the database container separately and make an authenticated request. Use `config --quiet` for validation because the full resolved configuration contains secrets.

`down` keeps the named PostgreSQL volume, including requests, inventory, and Flyway history. Reuse the same project name to reopen it. Changing `POSTGRES_PASSWORD` through `DB_PASSWORD` after PostgreSQL initializes the volume doesn't change the database role password. Coordinate password rotation in PostgreSQL and the application configuration. Back up the volume or database before maintenance. Volume removal permanently removes its database.

If Docker reports an engine or named-pipe error, check that Docker Desktop is running in Linux container mode and that your terminal can query `docker version`. For registry download failures, check Docker's network and proxy settings. For a port conflict, change `FRONTEND_PORT` and its allowed origins. When startup fails, inspect database and backend logs for credential mismatches, migration errors, and JWT key format. A `502` at an API route can occur while the backend restarts. Check `docker compose -p sheltertrust-local ps` and wait for the backend to become healthy.

## One-time demo on a dedicated local Compose database

Use a fresh Compose project and volume reserved for demonstration data. The normal backend container keeps demo seeding disabled. The seed runs without a web server, joins **only the dedicated database container's network namespace**, and connects through that PostgreSQL server's actual loopback interface. No database port is published and the initializer's production and loopback checks remain in effect.

Create a private, Git-ignored `.env.demo` in the project root. Use the same database username and password as your local `.env` and choose four distinct demo passwords. Keep provider modes local.

~~~dotenv
DB_URL=jdbc:postgresql://127.0.0.1:5432/sheltertrust
DB_USERNAME=sheltertrust
DB_PASSWORD=<password from the dedicated Compose .env>
SPRING_PROFILES_ACTIVE=demo
DEMO_SEED_ENABLED=true
AI_PROVIDER=mock
LOCATION_PROVIDER=simulated
NOTIFICATION_PROVIDER=mock
DEMO_OUTREACH_PASSWORD=<unique password>
DEMO_SHELTER_A_PASSWORD=<unique password>
DEMO_SHELTER_B_PASSWORD=<unique password>
DEMO_SHELTER_C_PASSWORD=<unique password>
~~~

After the local Compose services are healthy, run this from the same directory and with the same project name.

~~~powershell
$dbContainer = docker compose -p sheltertrust-local ps -q db
$backendContainer = docker compose -p sheltertrust-local ps -q backend
if (-not $dbContainer -or -not $backendContainer) { throw 'Start the dedicated local Compose stack first.' }
$backendImage = docker inspect --format '{{.Image}}' $backendContainer
if (-not $backendImage) { throw 'Could not identify the backend image.' }
docker run --rm --network "container:$dbContainer" --memory 1g --env-file .env.demo $backendImage --spring.main.web-application-type=none
if ($LASTEXITCODE -ne 0) { throw 'Demo initialization failed. Inspect the seed output.' }
~~~

The initializer creates missing demo accounts and shelters and leaves existing passwords and inventory in place. Sign in with `outreach@demo.example.test`, `shelter-a@demo.example.test`, or `shelter-b@demo.example.test` and follow the [demo walkthrough](../frontend/README.md#run-the-demo). The fourth seeded login is `shelter-c@demo.example.test`. Keep the passwords in your local secret store and remove the temporary seed env file when finished.

## Temporary private AWS demo

For the loopback-only EC2/RDS deployment with explicit mock AI, see [private AWS demo provisioning](private-aws-demo.md).

## Future AWS deployment

The backend and frontend images are reusable on EC2 with a compatible Linux architecture. Deploy the tested image versions through a private registry or approved image transfer. Keep runtime secrets outside the images and source control. Limit access to Docker and the environment file because operators with container inspection privileges can see runtime variables. Scope application log access as well.

- **EC2 with private RDS PostgreSQL.** Use `compose.yaml` alone, with a separate production environment file and an explicit RDS JDBC URL. Put RDS in private database subnets, disable public accessibility, and allow inbound PostgreSQL traffic only from the EC2 application security group. Use the RDS endpoint hostname and `sslmode=verify-full` with the applicable AWS RDS CA bundle mounted read-only. For example, set `DB_URL=jdbc:postgresql://<rds-endpoint>:5432/sheltertrust?sslmode=verify-full&sslrootcert=/run/rds/ca.pem`. Create the database and an application role with the permissions necessary to run Flyway. Plan backups, migration rollout, and CA rotation. [AWS RDS PostgreSQL TLS documentation](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/PostgreSQL.Concepts.General.SSL.html)
- **EC2 with containerized PostgreSQL.** Use both Compose files as you would locally and keep PostgreSQL internal. Put the Docker data directory on persistent storage with sufficient capacity. Schedule database backups off-instance and test restoration. This topology has a single host and database failure domain.
- **Ingress.** Keep Nginx bound to loopback when a TLS reverse proxy on the host serves it. A load balancer can instead reach a private EC2 interface secured so only its security group can reach the frontend port. Terminate HTTPS with a trusted certificate, redirect public HTTP to HTTPS, and set `FRONTEND_ALLOWED_ORIGINS` to the exact HTTPS application origin. Restrict host administration and keep backend and database ports closed to clients. Leave Swagger and demo seeding disabled.
- **Login rate limiting.** The backend uses the direct peer IP and ignores forwarding headers. Behind Nginx, all clients of that backend normally share the same source bucket, default 30 failed or in-flight attempts per 60 seconds. The per-account bucket remains in effect. Before public exposure, configure ingress limits on `POST /api/auth/login` keyed by trusted connection source, alongside a global abuse limit. Account and source counters are in-process and reset when the backend restarts.
- **AWS providers and credentials.** Set `SPRING_PROFILES_ACTIVE=prod`, `AI_PROVIDER=bedrock`, `LOCATION_PROVIDER=aws`, and `NOTIFICATION_PROVIDER=sns` and configure the model, regions, and topic mappings. Use the SDK default credentials provider chain with a least-privilege EC2 instance profile. Scope access to the permitted model or inference profile and SNS topics, and grant only the required Location actions. Require IMDSv2 and use a response hop limit of 2 if the bridged backend needs it. Restrict metadata access from containers that don't need AWS credentials. [Bedrock guide](bedrock-smoke.md) · [Location guide](location-smoke.md) · [SNS guide](sns-smoke.md) · [AWS IMDSv2 options](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/configuring-IMDS-new-instances.html)
- **Provision production accounts privately.** Arrange a reviewed operator-only bootstrap invoking the existing `AppUsersService.createUser` with approved roles, through a controlled administrative session and the production database's verified TLS connection. Supply initial passwords from a secret store and distribute them privately. The private demo command provisions only fictional demo fixtures. Production account provisioning requires its own controlled procedure. Use [initial Admin provisioning](admin-provisioning.md) for the first operational administrator and the protected user registration workspace. Do not use the demo initializer against RDS or a production database.
- **Operations and costs.** Configure Docker log rotation and controlled delivery of container stdout/stderr to CloudWatch. Pre-create approved log groups, set retention, and give the logging agent permissions for those groups. Keep request bodies, tokens, and DB URLs out of published logs. Set budgets and review EC2, database, storage/backup, data transfer, logs, and AWS API charges. After a temporary deployment, remove idle resources only after confirming retention and backup requirements.

Example external database overlay `compose.rds.yaml` (operator-owned):

~~~yaml
services:
  backend:
    volumes:
      - ./secrets/rds-ca.pem:/run/rds/ca.pem:ro
~~~

Keep the CA bundle outside the image and readable to the non-root JVM. Keep production environment files private. Validate the resolved service list contains only `backend` and `frontend`.

~~~powershell
docker compose --env-file .env.production -p sheltertrust -f compose.yaml -f compose.rds.yaml config --services
docker compose --env-file .env.production -p sheltertrust -f compose.yaml -f compose.rds.yaml up -d --wait --wait-timeout 150
~~~

Use a separate `DB_URL` and provisioning plan for the chosen external database. Start the external topology only after its networking, TLS, credentials, and operational controls are ready.
