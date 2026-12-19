# Private AWS demo provisioning

Use this runbook for the temporary private EC2 and RDS hackathon deployment. The stack binds to EC2 loopback and uses mock AI explicitly. The production profiles still require Bedrock. Keep the service behind an authenticated SSH or SSM tunnel. Do not open port 8081 in the EC2 security group.

## Build and load the images

From the repository root on a Linux/amd64 build host with Docker, run:

~~~bash
docker build --platform linux/amd64 -t sheltertrust/backend:phase9b .
docker build --platform linux/amd64 -t sheltertrust/frontend:phase9b ./frontend
docker save sheltertrust/backend:phase9b sheltertrust/frontend:phase9b | gzip > sheltertrust-phase9b.tar.gz
~~~

Transfer the archive and checkout to EC2 through your approved channel. On EC2, run `gzip -dc sheltertrust-phase9b.tar.gz | docker load`. Build off-instance to avoid compiler and bundler memory bursts on the t3.micro. The commands below use Compose v2.24.4 or newer for the loopback port override.

## One-time account and fixture provisioning

Run from the repository root on EC2. Use your RDS endpoint hostname, the dedicated ShelterTrust database, and the AWS RDS CA bundle for the deployment region. Set the CA bundle to be readable by the non-root container user and mount it read-only. The URL uses exactly one host and the options shown below. pgJDBC verifies both the certificate chain and the RDS hostname. [RDS PostgreSQL TLS](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/PostgreSQL.Concepts.General.SSL.html)

Create a private provisioning environment file. Never enter actual passwords in command arguments or shell history. Use a terminal editor with protected backup settings or populate it from a private secret store.

~~~bash
umask 077
touch .env.provision
chmod 600 .env.provision
vi .env.provision
~~~

Supply the following values. Use four different generated passwords of at least 16 characters, for example four independent values from `openssl rand -base64 24`. Use literal values without quotes in this file, which is parsed by `docker run --env-file`. Use verified coordinates and addresses for three **public fictional demo sites**. Avoid real shelter addresses or personal data.

~~~dotenv
SHELTERTRUST_PROVISION_DEMO=true
DB_URL=jdbc:postgresql://YOUR_RDS_ENDPOINT:5432/sheltertrust?sslmode=verify-full&sslrootcert=/run/rds/ca.pem
DB_USERNAME=YOUR_DB_ROLE
DB_PASSWORD=YOUR_PRIVATE_DB_PASSWORD
DEMO_OUTREACH_PASSWORD=YOUR_UNIQUE_PASSWORD
DEMO_SHELTER_A_PASSWORD=YOUR_UNIQUE_PASSWORD
DEMO_SHELTER_B_PASSWORD=YOUR_UNIQUE_PASSWORD
DEMO_SHELTER_C_PASSWORD=YOUR_UNIQUE_PASSWORD
DEMO_SHELTER_A_ADDRESS=VERIFIED_PUBLIC_ADDRESS_A
DEMO_SHELTER_A_LATITUDE=VERIFIED_LATITUDE_A
DEMO_SHELTER_A_LONGITUDE=VERIFIED_LONGITUDE_A
DEMO_SHELTER_B_ADDRESS=VERIFIED_PUBLIC_ADDRESS_B
DEMO_SHELTER_B_LATITUDE=VERIFIED_LATITUDE_B
DEMO_SHELTER_B_LONGITUDE=VERIFIED_LONGITUDE_B
DEMO_SHELTER_C_ADDRESS=VERIFIED_PUBLIC_ADDRESS_C
DEMO_SHELTER_C_LATITUDE=VERIFIED_LATITUDE_C
DEMO_SHELTER_C_LONGITUDE=VERIFIED_LONGITUDE_C
~~~

Set the host path to the already verified CA bundle and run the command before starting the persistent services. It has no published ports or web server. The one-time container uses its own database connection, and Flyway applies the existing migrations. The RDS database role needs the same migration and application permissions as the normal backend.

~~~bash
read -r -p 'Absolute path of the EC2 RDS CA bundle: ' RDS_CA_BUNDLE
test -r "$RDS_CA_BUNDLE" && docker run --rm --log-driver=none \
  --memory=640m --memory-swap=1024m \
  --env-file .env.provision \
  -e 'JAVA_TOOL_OPTIONS=-Xms64m -Xmx256m -XX:ActiveProcessorCount=2' \
  --mount "type=bind,source=$RDS_CA_BUNDLE,target=/run/rds/ca.pem,readonly" \
  sheltertrust/backend:phase9b provision-demo
~~~

On success, save the four `UUID email` pairs from stdout for the next step. The outreach address is `outreach@demo.example.test` and the coordinator addresses are `shelter-a@demo.example.test`, `shelter-b@demo.example.test`, and `shelter-c@demo.example.test`. Give each authorized tester their password through a private channel. Keep the source values in your secret store and run `rm -f .env.provision` after successful provisioning.

Repeat the command with the same fixture locations to recover the UUIDs or resume an interrupted run. Successful individual service operations may already have committed. A repeat preserves passwords, shelter details and inventory already present. An existing account with a conflicting role or a coordinator assigned to a different shelter requires operator review. The command reports a sanitized failure and emits the mappings only after successful completion. Restrict Docker and file access to authorized operators because Docker inspection can reveal runtime environment variables.

## Configure SNS and start the normal application

Create `.env.private-demo` with permissions `0600`. Generate the JWT key once using `openssl rand -base64 32` and keep it private and stable. For values containing Compose interpolation characters, use single-quoted literal values in this file. Use the **same** RDS JDBC URL, database role, and CA bundle as above.

~~~bash
umask 077
touch .env.private-demo
chmod 600 .env.private-demo
vi .env.private-demo
~~~

~~~dotenv
DB_URL='jdbc:postgresql://YOUR_RDS_ENDPOINT:5432/sheltertrust?sslmode=verify-full&sslrootcert=/run/rds/ca.pem'
DB_USERNAME=YOUR_DB_ROLE
DB_PASSWORD='YOUR_PRIVATE_DB_PASSWORD'
JWT_SIGNING_SECRET=YOUR_GENERATED_BASE64_KEY
RDS_CA_BUNDLE=/absolute/path/to/rds-ca-bundle.pem
FRONTEND_PORT=8081
FRONTEND_ALLOWED_ORIGINS=http://localhost:8081,http://127.0.0.1:8081
AWS_REGION=ap-southeast-2
SNS_REGION=ap-southeast-2
SNS_TOPIC_MAPPINGS=OUTREACH_UUID=OUTREACH_TOPIC_ARN,A_UUID=A_TOPIC_ARN,B_UUID=B_TOPIC_ARN,C_UUID=C_TOPIC_ARN
~~~

Replace each UUID and ARN placeholder using the account email and the corresponding confirmed SNS subscription. Use full Standard topic ARNs in `ap-southeast-2` and no extra spaces. Use the EC2 instance profile for Location and SNS credentials. Keep the opt-in and all four plaintext demo passwords out of the normal environment file. The overlay selects mock AI, AWS Location and SNS, disables Swagger, and retains normal JWT authentication.

~~~bash
compose=(docker compose --env-file .env.private-demo -p sheltertrust-private \
  -f compose.yaml -f compose.private-demo.yaml)
"${compose[@]}" config --quiet
"${compose[@]}" up --no-build -d --wait --wait-timeout 180
"${compose[@]}" ps
curl -i http://127.0.0.1:8081/api/auth/me
~~~

The last request returns HTTP `401` before login. From a trusted workstation with SSH access to the instance, set `EC2_SSH_TARGET` to your approved SSH destination, then run `ssh -N -L 8081:127.0.0.1:8081 "$EC2_SSH_TARGET"` and open [http://localhost:8081](http://localhost:8081). Use the actual accessible SSH path, such as an approved bastion or SSH-over-SSM configuration. The local HTTP connection travels inside that authenticated tunnel.

## Memory on t3.micro

The 1 GiB host also runs Amazon Linux, Docker, Nginx and the logging agent. The 256 MiB JVM heap cap leaves space within the 640 MiB backend container limit for metaspace, threads, JIT and direct buffers. The 1,024 MiB combined limit permits up to 384 MiB of backend swap. Treat host swap as a buffer for spikes. Run either the one-time provisioner or the steady-state backend during startup. Keep PostgreSQL on RDS.

Check host headroom, restarts and memory use on EC2 with `free -m`, `swapon --show`, `docker stats --no-stream` and the Compose `ps` command above. If sustained swap, OOM kills, or startup delays occur, move to a larger instance before increasing the JVM heap or container limit. These are starting limits for a small private demo. [Docker memory and swap limits](https://docs.docker.com/engine/containers/resource_constraints/#--memory-swap-details)

For least-privilege permissions and service troubleshooting, see [Location](location-smoke.md), [SNS](sns-smoke.md), and [general deployment](deployment.md).
