# ShelterTrust v2.0.0 private release

Use an authorized maintenance window. These are operator instructions. Stop on any failed check. The default path retains data. The optional reset requires separate explicit authorization for the named database and removes all application accounts and records.

## Build and transfer

From the approved project root in PowerShell, set EC2_SSH_TARGET to the existing SSH destination. Use Docker Desktop Linux containers and the EC2 amd64 platform. Check that the destination release directory is new. Use the approved release images already built or run the two builds below once.

~~~powershell
docker build --platform linux/amd64 -t sheltertrust/backend:v2.0.0 .
if ($LASTEXITCODE) { throw "Backend build failed" }
docker build --platform linux/amd64 -t sheltertrust/frontend:v2.0.0 ./frontend
if ($LASTEXITCODE) { throw "Frontend build failed" }
docker save -o "$env:TEMP/sheltertrust-v2.tar" sheltertrust/backend:v2.0.0 sheltertrust/frontend:v2.0.0
if ($LASTEXITCODE) { throw "Export failed" }
Get-FileHash "$env:TEMP/sheltertrust-v2.tar" -Algorithm SHA256
ssh $env:EC2_SSH_TARGET 'mkdir -m 700 ~/sheltertrust-v2'
if ($LASTEXITCODE) { throw "Check release directory" }
scp "$env:TEMP/sheltertrust-v2.tar" compose.yaml compose.private-demo.yaml compose.v2.yaml "$($env:EC2_SSH_TARGET):sheltertrust-v2/"
~~~

## Prepare EC2

Run in Bash as the deployment operator, starting in the current phase9b Compose directory. Keep the stable directory, environment and images for rollback. Use PostgreSQL 18 client tools, an authorized database role and an encrypted, access-controlled backup destination. Check free disk and memory including the existing 2 GiB swap.

~~~bash
set -euo pipefail
umask 077
stable=$PWD
release=$HOME/sheltertrust-v2
test -f "$stable/.env.private-demo"
cd "$release"
df -h .
free -m
swapon --show
sha256sum sheltertrust-v2.tar
read -rp 'Expected workstation SHA256: ' expected
printf '%s  sheltertrust-v2.tar\n' "$expected" | sha256sum -c -
docker load -i sheltertrust-v2.tar
docker image inspect --format '{{.Id}} {{.Architecture}}' sheltertrust/{backend,frontend}:{phase9b,v2.0.0}
install -m 600 "$stable/.env.private-demo" .env.private-demo
old=(docker compose --env-file "$stable/.env.private-demo" -p sheltertrust-private -f "$stable/compose.yaml" -f "$stable/compose.private-demo.yaml")
new=(docker compose --env-file .env.private-demo -p sheltertrust-private -f compose.yaml -f compose.private-demo.yaml -f compose.v2.yaml)
"${old[@]}" ps
"${new[@]}" config --quiet
"${new[@]}" config --images
~~~

Check the running project name and any site-specific logging overlays before stopping services. Include existing CloudWatch overrides last on both commands if used. Confirm the new image list shows v2.0.0 for both services. Keep the private environment outside Git. Preserve the JWT secret, RDS settings, CA mount, origin allowlist, region, SNS mappings and IAM instance profile. Avoid printing rendered Compose configuration. Verify the RDS hostname and JDBC suffix `?sslmode=verify-full&sslrootcert=/run/rds/ca.pem`. The private overlay selects mock AI, AWS Location, SNS, loopback port 8081 and a 256 MiB JVM heap within 640 MiB. The frontend limit is 64 MiB. Confirm the instance role allows Geocode, ReverseGeocode, CalculateRoutes and CalculateRouteMatrix in ap-southeast-2, SNS Publish on each exact mapped ARN and existing log ingestion. See [Location permissions](location-smoke.md) and [SNS onboarding](sns-smoke.md).

## Freeze writes and back up V5

Enter the exact RDS endpoint, database, application owner and absolute host CA path corresponding to the private environment. Use a protected libpq password file or interactive prompts. Keep the password out of command arguments. Confirm that the target and successful migration history match the approved V5 deployment.

~~~bash
read -rp 'RDS DNS endpoint: ' PGHOST
read -rp 'Database: ' PGDATABASE
read -rp 'Application owner: ' PGUSER
read -rp 'Host CA file: ' PGSSLROOTCERT
export PGHOST PGDATABASE PGUSER PGSSLROOTCERT PGPORT=5432 PGSSLMODE=verify-full
psql -X -v ON_ERROR_STOP=1 -c '\conninfo' -c 'SELECT version, success FROM public.flyway_schema_history ORDER BY installed_rank'
"${old[@]}" stop frontend backend
backup="$release/pre-v2-$(date -u +%Y%m%dT%H%M%SZ).dump"
pg_dump -Fc --file="$backup"
pg_restore --list "$backup" > "$backup.list"
grep flyway_schema_history "$backup.list"
sha256sum "$backup" > "$backup.sha256"
~~~

Confirm all other writers are stopped. Keep a protected copy off the instance and verify a restore in an isolated empty database before destructive work. Record the backup path, hash, stable directory and original database name. [PostgreSQL backup](https://www.postgresql.org/docs/18/app-pgdump.html)

## Optional authorized data reset

Skip this section for an in-place upgrade. For a separately authorized fresh demo, perform this once on V5 before provisioning. Confirm the endpoint and database again. The transaction targets precisely the seven application tables, retaining schema and Flyway history. Abort if any unrelated tables depend on them. Never use Flyway clean.

~~~bash
read -rp 'Type RESET followed by a space and the exact database name: ' authorization
if [[ "$authorization" == "RESET $PGDATABASE" ]]; then
  sha256sum -c "$backup.sha256"
  psql -X -v ON_ERROR_STOP=1 --single-transaction <<'SQL'
SET LOCAL lock_timeout = '5s';
TRUNCATE TABLE public.resource_transfer, public.allocation, public.allocation_plan,
  public.assistance_request, public.shelter_inventory, public.shelter, public.app_user RESTRICT;
SELECT version,success FROM public.flyway_schema_history ORDER BY installed_rank;
SQL
fi
~~~

Keep access restricted during onboarding. Previous UUID mappings become obsolete after a reset. [TRUNCATE reference](https://www.postgresql.org/docs/18/sql-truncate.html)

## Apply V6–V8 and provision Admin

From the release directory use the non-web operator command. Flyway runs automatically before account creation. Use a unique private password of 15–1024 characters. Repeating with the same Admin email preserves the existing password. A failure may leave migrations applied. Inspect history before deciding how to recover.

~~~bash
(
  read -rp 'Admin name: ' ADMIN_FULL_NAME
  read -rp 'Admin email: ' ADMIN_EMAIL
  read -rsp 'Initial password: ' ADMIN_INITIAL_PASSWORD
  printf '\n'
  export ADMIN_FULL_NAME ADMIN_EMAIL ADMIN_INITIAL_PASSWORD
  "${new[@]}" run --rm --no-deps --pull never -e SHELTERTRUST_PROVISION_ADMIN=true \
    -e ADMIN_FULL_NAME -e ADMIN_EMAIL -e ADMIN_INITIAL_PASSWORD backend provision-admin
)
psql -X -v ON_ERROR_STOP=1 -c 'SELECT version,success FROM public.flyway_schema_history ORDER BY installed_rank' \
  -c 'SELECT role,count(*) FROM public.app_user GROUP BY role'
~~~

Require successful V1–V8 and the expected account counts. For an upgrade, compare inventory, allocations and transfers with the backup. For a reset, retain the previous valid mapping configuration during restricted registration only. One valid mapping is required to start SNS mode. Keep all workflow traffic paused until the new identities are mapped.

## Start and validate

~~~bash
"${new[@]}" up --no-build --pull never -d --wait --wait-timeout 180
"${new[@]}" ps
curl -fsS http://127.0.0.1:8081/ -o /dev/null
test "$(curl -sS -o /dev/null -w '%{http_code}' http://127.0.0.1:8081/api/auth/me)" = 401
docker stats --no-stream
~~~

From the workstation run `ssh -N -L 8081:127.0.0.1:8081 $env:EC2_SSH_TARGET` in PowerShell. Open http://localhost:8081. Rotate the initial Admin password and sign in again. For a fresh demo register one worker and three coordinators, deliver unique initial passwords privately, complete mandatory changes and assign the three verified shelters. Initialize A with 15 beds and 5 blankets, B with 10 and 30 plus wheelchair access, C with 12 and 12 and unavailable toilets. Keep water available and A and B toilets functional.

Replace stale UUIDs in .env.private-demo with the authenticated new account UUIDs, checking each confirmed subscription and exact topic permission. Follow [SNS onboarding](sns-smoke.md) using the **new** array above for every Compose command so the v2 overlay stays active.

~~~bash
vi .env.private-demo
"${new[@]}" config --quiet
"${new[@]}" up --no-build --pull never -d --no-deps --force-recreate --wait --wait-timeout 180 backend
"${new[@]}" ps
~~~

Repeat the HTTP checks. Verify fresh CloudWatch entries for both containers, loopback-only binding, Admin records, mock draft review, verified Location lookup and road recalculation. Use approved synthetic activity for confirmed recipients. Verify PUBLISHED plus mailbox receipt, with no unrelated deliveries. A completed 25-person run consumes the available capacity. Use an isolated rehearsal for both orders. Review memory, swap and restarts before opening access.

## Rollback

Stop writes and preserve evidence. Application rollback switches containers only. Use it directly when the database is still the intact V5 schema. A reset requires restoration to recover prior data. Treat phase9b as V5-only because it cannot enforce V7 capacity protection or the newer credential rules.

~~~bash
"${new[@]}" stop frontend backend
~~~

For database recovery after migration or reset, obtain explicit restoration authorization, preserve the current database for reconciliation and restore the verified backup into a **new empty database** on the approved RDS instance. Use a DBA-created database owned by the application role. Later writes require reconciliation. Keep the original DB intact.

~~~bash
sha256sum -c "$backup.sha256"
read -rp 'New empty restore database name: ' restored
test -n "$restored" && test "$restored" != "$PGDATABASE" || exit 1
pg_restore --exit-on-error --single-transaction --no-owner --no-acl --dbname="$restored" "$backup"
psql -X -d "$restored" -c 'SELECT version,success FROM public.flyway_schema_history ORDER BY installed_rank'
~~~

After checking V5, grants, users and stock, copy the stable environment to a protected rollback file. Point its JDBC database name to the restored database and retain verified TLS and the original SNS mappings. For application-only rollback use the original environment unchanged. Use the original signing setup and consider token invalidation if reversing credential changes.

~~~bash
install -m 600 "$stable/.env.private-demo" "$release/.env.rollback"
vi "$release/.env.rollback"
rollback=(docker compose --env-file "$release/.env.rollback" -p sheltertrust-private -f "$stable/compose.yaml" -f "$stable/compose.private-demo.yaml")
"${rollback[@]}" config --images
"${rollback[@]}" up --no-build --pull never -d --force-recreate --wait --wait-timeout 180
"${rollback[@]}" ps
~~~

Require both phase9b tags, repeat the health checks and validate the original accounts before reopening access. [PostgreSQL restore](https://www.postgresql.org/docs/18/app-pgrestore.html)

