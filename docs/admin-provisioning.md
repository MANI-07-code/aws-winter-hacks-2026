# Initial administrator and user registration

## Provision the first administrator

Use a backend image containing Flyway V6. Run the command on a trusted operator host with access to the intended PostgreSQL database. The command requires TLS certificate and hostname verification. Use the real database hostname, a trusted CA bundle, and a database role authorized to run the existing Flyway migrations.

Create an owner-only `.env.admin` using a protected editor or secret store. The Docker env-file parser reads these as literal values.

~~~bash
umask 077
touch .env.admin
chmod 600 .env.admin
vi .env.admin
~~~

~~~dotenv
SHELTERTRUST_PROVISION_ADMIN=true
DB_URL=jdbc:postgresql://YOUR_DATABASE_HOST:5432/sheltertrust?sslmode=verify-full&sslrootcert=/run/rds/ca.pem
DB_USERNAME=YOUR_DATABASE_ROLE
DB_PASSWORD=YOUR_DATABASE_PASSWORD
ADMIN_FULL_NAME=YOUR_ADMIN_NAME
ADMIN_EMAIL=YOUR_ADMIN_EMAIL
ADMIN_INITIAL_PASSWORD=YOUR_UNIQUE_INITIAL_PASSWORD
~~~

Use a generated initial password of at least 15 characters, for example from `openssl rand -base64 24`. The database URL must use exactly one host and the options shown. Use the applicable RDS CA bundle for an RDS database. [PostgreSQL JDBC TLS documentation](https://jdbc.postgresql.org/documentation/use/)

Set the full host path to the CA bundle and the tag of the backend image you built or loaded. For an existing private demo Compose installation, rebuild its backend image tag before running the command when you have deployment approval.

~~~bash
read -r -p 'Absolute path of the PostgreSQL CA bundle: ' RDS_CA_BUNDLE
read -r -p 'Backend image tag containing V6: ' BACKEND_IMAGE
test -r "$RDS_CA_BUNDLE" && docker run --rm --log-driver=none \
  --memory=640m --memory-swap=1024m \
  --env-file .env.admin \
  -e 'JAVA_TOOL_OPTIONS=-Xms64m -Xmx256m -XX:ActiveProcessorCount=2' \
  --mount "type=bind,source=$RDS_CA_BUNDLE,target=/run/rds/ca.pem,readonly" \
  "$BACKEND_IMAGE" provision-admin
~~~

The command starts no HTTP server and emits the administrator UUID and email. A repeat for the same email returns the same UUID and preserves credentials and account state. A different email is refused once an administrator exists. Remove the temporary file after use and keep the password in a private secret store until first sign-in. Never pass it on the command line or add provisioning values to the normal backend environment. Limit Docker access to authorized operators.

## Sign-in and registration

Use the common login page. The Admin changes their initial password and signs in again to reach **Manage users**. Register each outreach worker or coordinator there and share the initial password privately. New users follow the same password-change sequence, then land in their role’s existing workspace. Existing accounts retain their current sign-in behavior. Manual SNS topic onboarding is independent of registration and sign-in.

| Method and path | Access and result |
| --- | --- |
| `GET /api/admin/users` | Active Admin only. Returns user profiles without credentials. |
| `POST /api/admin/users` | Active Admin only. Takes `fullName`, `email`, optional `phoneNumber`, `initialPassword`, `confirmPassword`, and `role`. Only `OUTREACH_WORKER` and `COORDINATOR` are allowed. Returns `201` or `409` for a duplicate email. |
| `GET /api/auth/me` | Authenticated account profile, including `passwordChangeRequired`. |
| `POST /api/auth/password` | Bearer identity supplies the account. Takes `currentPassword`, `newPassword`, and `confirmPassword`. Returns `204` on success. |

A restricted session can read its profile and change its password. Operational APIs return `403 PASSWORD_CHANGE_REQUIRED`. Password changes require a different password of 15–1,024 characters and current password verification. The update advances the account’s credential version atomically. Previously issued sessions then receive `401`. Concurrent changes against the same version allow one update. Failed guesses are limited per account and direct source by the existing bounded, single-instance limiter. Rate-limited requests receive `429` with `Retry-After`.

V6 extends the existing role constraint and adds `password_change_required` and `credential_version` to `app_user`. Legacy rows use `false` and version `0`. Legacy JWTs remain compatible at version zero until expiry or that account’s next password change.
