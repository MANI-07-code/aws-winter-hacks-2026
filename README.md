# ShelterTrust — Intelligent Shelter Allocation and Resource Redistribution

**Move People or Move Resources?**

[Watch the recorded demonstration on YouTube](https://youtu.be/oA8BeS1GyVw) · [API guide](docs/api.md) · [Run locally](docs/deployment.md)

AWS Winter Hacks 2026 · Winter and the Festive Season · Solo project by **Manikandan A**

On a cold night, a nearby shelter may have empty beds but too few blankets. Another shelter may have more blankets than it needs. An outreach worker looking only at immediately usable places could turn people away even when the two sites together have enough supplies.

ShelterTrust plans where people can stay and which blankets could move between shelters. Coordinators approve their own commitments and record dispatch and delivery. Workers can see how many places are projected, how many still depend on a delivery and how many are backed by resources.

## Recorded demonstration

The example uses fictional shelters and a request for **25 people**, including five elderly people and two wheelchair users. Each place needs a bed and a blanket.

| Shelter | Beds | Blankets | Accommodation eligibility | Initially usable | Final placement |
| --- | ---: | ---: | --- | ---: | ---: |
| A | 15 | 5 | Eligible | 5 | 15 |
| B | 10 | 30 | Eligible and wheelchair accessible | 10 | 10 |
| C | 12 | 12 | Ineligible because functional toilets are unavailable | 0 | 0 |

Moving **10 blankets from B to A** covers A's shortage. B keeps 20 blankets for its 10 beds and accommodates both wheelchair users. C has no surplus because its 12 blankets cover its own 12 beds.

With accommodation approved first, 15 places are backed and 10 are pending delivery. Once delivery and all approvals are complete, the plan is **CONFIRMED** with **25 resource-backed places** and zero pending. Coverage rises from **60% to 100%**, a gain of **40 percentage points**, with **zero additional purchases**. These figures describe the demonstration only. They do not measure physical arrivals or real-world social impact.

**Release status.** The [donor eligibility fix](https://github.com/MANI-07-code/aws-winter-hacks-2026/commit/a7653ca369237afbfbd6ac51ead12a8b0bfb83ef) is on `main` and passed local tests. It preserves the recorded result. The private AWS demonstration predates this fix, which has yet to be deployed or verified against live AWS services.

## Who uses ShelterTrust?

| Role | Responsibilities |
| --- | --- |
| Admin | Register workers and coordinators, verify shelter locations, assign an unassigned coordinator and inspect dashboard records and histories. Operational approvals and inventory remain with coordinators. |
| Outreach worker | Review and correct an assisted request draft, confirm population and location, generate a plan and follow the progress of their requests. |
| Shelter coordinator | Maintain assigned shelter facilities and stock, approve accommodation, accept incoming or outgoing transfers, confirm transport availability and record dispatch or receipt. |

## How allocation works

The [allocation engine](src/main/java/com/mani/sheltertrust/allocation/AllocationEngine.java) uses deterministic **minimum-cost maximum-flow**. It calculates a baseline without transfers, then models local places and donor-to-recipient blanket routes as capacity-limited edges. Separate demand edges enforce wheelchair accessibility. The [flow solver](src/main/java/com/mani/sheltertrust/allocation/MinimumCostFlow.java) can reverse earlier choices as it finds better paths. Generative AI plays no part in allocation.

**Accommodation and donation have separate rules.** Accommodation needs initialized inventory, water and functional toilets. Wheelchair users also need accessible facilities. A shelter missing water or functional toilets can still donate. Its safe surplus is `max(0, blankets − beds − outgoing holds − protected surplus)`. Keeping one blanket per bed protects local capacity even at a donor that cannot currently host people.

The solver applies these priorities in order. A later preference cannot override an earlier one.

1. Maximize the total number of people accommodated.
2. Maximize wheelchair users placed in accessible shelters.
3. Minimize the number of blankets moved.
4. Prefer surplus from accommodation-ineligible donors.
5. Minimize total travel distance for people.
6. Minimize total blanket transport distance.
7. Resolve ties deterministically using stable candidate and edge order, including shelter UUIDs.

AWS mode uses road distances. Local simulation uses deterministic sample distances. The graph limit defaults to 10,000 elements, counting nodes and both directions of each edge. Set `ALLOCATION_MAX_GRAPH_ELEMENTS` or `sheltertrust.allocation.max-graph-elements` to adjust it. Oversized plans fail before graph construction without silently dropping shelters.

## Independent approvals and inventory safety

- **Proposal.** Planning checks request demand and records projected placements without changing stock. A single transfer signature remains conditional.
- **First commitment.** The first accommodation approval or fully approved transfer protects the whole plan, including unapproved beds and donor surplus. Competing plans cannot claim these resources. A protected plan cannot be superseded.
- **Accommodation first.** Only accepted allocations count toward backed reservations or pending beds. Dispatch requires both transfer approvals and donor confirmation of transportation. Delivery converts the corresponding pending places into backed reservations.
- **Transfer first.** A fully approved transfer can be dispatched and delivered before accommodation approval. Delivered blankets stay protected for the plan. Delivery alone cannot confirm an unapproved placement.

The donor records dispatch and the recipient records delivery. These are recorded events without live vehicle tracking. The plan reaches `CONFIRMED` only after all required approvals and deliveries, with accommodation backed by physical stock.

## Architecture and technology

```mermaid
flowchart LR
    Browser[Browser] -->|SSH tunnel| Web[React and Nginx on EC2]
    Web -->|REST API| API[Spring Boot on EC2]
    API --> Solver[In-process allocation engine]
    API -->|TLS| DB[(Amazon RDS PostgreSQL)]
    API --> Location[Amazon Location Service]
    API -->|After commit| SNS[Amazon SNS]
    SNS --> Email[Confirmed email subscriptions]
    API --> Draft[Mock draft provider]
    Role[EC2 IAM role] --> API
    Web --> Logs[Amazon CloudWatch Logs]
    API --> Logs
```

The diagram shows the **private demo**. Access is through an SSH tunnel to a loopback-bound frontend. There is no public application URL.

- **Frontend** — React 19, TypeScript, Vite, Tailwind CSS and Nginx. User-facing timestamps use IST.
- **Backend** — Java 21, Spring Boot, Spring Security, Spring Data JPA, Hibernate and Maven Wrapper. Local verification used Amazon Corretto 21. The [backend Dockerfile](Dockerfile) builds with Eclipse Temurin 21 JDK and runs on Eclipse Temurin 21 JRE Alpine.
- **Compute and storage** — Docker Compose runs the application on Amazon EC2. Private Amazon RDS for PostgreSQL uses TLS with certificate and hostname verification (`verify-full`). Flyway manages schema migrations. The local Compose stack uses PostgreSQL 18.
- **AWS integrations** — AWS SDK for Java 2.x uses the EC2 IAM instance role. Amazon Location Service supplies geocoding, reverse geocoding and road distances. AWS route results are transient and can be recalculated. Preserve [Amazon Location data attribution](https://docs.aws.amazon.com/location/latest/developerguide/data-attribution.html) in client displays. See the [Location guide](docs/location-smoke.md).
- **Notifications and logs** — Amazon SNS publishes workflow notifications asynchronously after commit for mapped recipients. Operators configure [topic mappings and confirmed subscriptions](docs/sns-smoke.md). Users without mappings can still work. Amazon CloudWatch Logs collects container logs through deployment configuration.
- **Draft assistance** — The demonstration uses `AI_PROVIDER=mock`. An [Amazon Bedrock provider](docs/bedrock-smoke.md) exists in the codebase but is inactive in the demo. Workers review draft values before submission.

## Database and access controls

The [Flyway migrations](src/main/resources/db/migration) define seven core entities.

| Relationship | Constraint or purpose |
| --- | --- |
| User → shelter → inventory | A coordinator manages at most one shelter. A shelter has at most one inventory row. |
| User → assistance requests → allocation plans | A worker can submit multiple requests. A request retains plan history with at most one active plan. |
| Plan → allocations → shelters | Each allocation records a placement at a shelter, including wheelchair demand and approval state. |
| Plan → resource transfers | Each transfer links a donor and recipient shelter with a blanket quantity and workflow status. |

Passwords are hashed with PBKDF2. Spring Security validates signed JWTs and checks the current database role and credential version. Newly registered accounts must change their initial password. Password changes invalidate earlier tokens. Services enforce request ownership and shelter assignments.

Restrict database writes to the backend and authorized operators. Workflow writes use Spring transactions and lock the request, plan, shelters and inventory in that order where applicable, with UUID ordering within groups. Composed operations that would reverse lock order are rejected. Inventory edits must preserve reservations, pending beds, holds and protected stock. Facility edits cannot invalidate committed placements or remove existing required facilities during active transfers.

## Run locally

### Docker Compose

Use Docker with Linux containers, BuildKit and Compose v2 supporting `--wait`. From the repository root, copy `.env.example` to a private `.env` if one does not already exist. Set a unique `DB_PASSWORD` and a separate `JWT_SIGNING_SECRET` containing at least 32 random bytes encoded as Base64. Keep `AI_PROVIDER=mock`, `LOCATION_PROVIDER=simulated` and `NOTIFICATION_PROVIDER=mock`. No AWS credentials are needed.

```sh
docker compose -p sheltertrust-local config --quiet
docker compose -p sheltertrust-local up --build -d --wait --wait-timeout 150
docker compose -p sheltertrust-local ps
```

Open [localhost:8081](http://localhost:8081). A fresh database has no accounts. Follow the [one-time local demo setup](docs/deployment.md#one-time-demo-on-a-dedicated-local-compose-database) on a dedicated local volume to create the fictional accounts and stock. The [initial Admin procedure](docs/admin-provisioning.md) is a separate operator-only command requiring verified database TLS. There is no public registration.

Stop with `docker compose -p sheltertrust-local down` to retain the database volume. Never commit environment files or credentials.

### Development without Docker

Use JDK 21, a dedicated local PostgreSQL database and Node.js 22.12+ with npm. Set `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` and `JWT_SIGNING_SECRET` in the backend process environment as described in the [API guide](docs/api.md). Start the backend with `./mvnw spring-boot:run` or `.\mvnw.cmd spring-boot:run` on Windows. In another terminal run `npm ci` and `npm run dev` from `frontend/`. Open [localhost:5173](http://localhost:5173). See the [frontend guide and walkthrough](frontend/README.md).

## Verification

Previously recorded local results are shown below. The documentation update did not rerun the suites.

| Verification | Result |
| --- | --- |
| Backend after donor fix | **182 passed**, 0 failures, 0 errors, 0 skipped |
| Targeted PostgreSQL service tests | **61 passed** within the 182 total. Allocation planning 11, accommodation workflows 37, shelter services 13. |
| Optimization cross-check | **150 seeded small scenarios** compared with exhaustive search inside one engine test. |
| Frontend IST release v2.0.1 | **27 passed** with Vitest. Lint and production build passed. |

[Engine tests](src/test/java/com/mani/sheltertrust/allocation/AllocationEngineTests.java) check accommodation, accessibility, transfer quantity and donor preference. [Service tests](src/test/java/com/mani/sheltertrust/service) cover the original 25-person example, both approval orders, competing reservations, surplus, facility removal, rollback and duplicate operations. [HTTP tests](src/test/java/com/mani/sheltertrust/web) cover authentication, authorization and account isolation.

To reproduce, point the backend environment at a **disposable local test database** and run `./mvnw test` from the root. In `frontend/` run `npm ci`, `npm test`, `npm run lint` and `npm run build`. Mocked AWS tests do not validate live integrations.

## Limitations and next steps

Capacity depends on coordinator-reported stock and workflow updates. The system does not verify physical arrivals. Notifications are best effort and require manual onboarding. Priorities for further work include live AWS verification of the merged donor change, field evaluation with shelter operators and more resilient notification delivery.

## Individual contribution and AI assistance

**Manikandan A** was the sole participant. He researched the winter shelter problem, designed the architecture and business rules, developed the backend and frontend, configured AWS, tested and debugged the system, managed deployment and recorded the demonstration.

AI-assisted development tools, including OpenAI Codex and Google Antigravity, supported implementation, debugging, test generation and documentation. Manikandan made the design decisions and reviewed and validated the resulting work.
