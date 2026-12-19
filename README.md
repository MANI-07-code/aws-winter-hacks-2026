# AWS Winter Hacks 2026

An application being developed for AWS Winter Hacks 2026,
organized by WeMakeDevs and AWS Builder Center.

## Theme
Winter and the Festive Season

## Proposed Technology Stack
- Java
- Spring Boot
- React
- AWS Cloud Services

## Development Status
The Spring Boot backend includes authenticated REST APIs and the allocation, approval, and transfer workflow. See the [API contract](docs/api.md) for setup, roles, endpoints, and Swagger.

The React application is in [frontend/](frontend/README.md), with local setup, verification commands, and the demo walkthrough.

Run the complete local stack with mock AWS providers using the [Docker deployment guide](docs/deployment.md).

## Database write rules

Limit write access to the backend application and authorized database operators. The service layer checks coordinator ownership and outreach worker roles.

The allocation service must enforce request demand in a single transaction when it is implemented. Lock the assistance request before writing a plan, reject a baseline above `totalPeople`, and reject plans whose allocations sum to more than `totalPeople`.

## Allocation graph limit

Set `sheltertrust.allocation.max-graph-elements` or the `ALLOCATION_MAX_GRAPH_ELEMENTS` environment variable to adjust the per-plan limit. The default is 10,000 graph elements, counting nodes and forward and reverse edges. Requests above the limit fail before graph construction. Every eligible shelter is included when a request fits the limit.

## Workflow transactions

Workflow service calls start or join a writable Spring transaction. They acquire request, plan, shelter, then inventory locks. Within each group, existing rows are locked in UUID order. Calls in a shared transaction may reuse locks they already hold, but an attempt to acquire an earlier lock fails before waiting on that row. Run operations that need a different lock order in separate transactions. Use the services for workflow writes so the lock order can be enforced.

## Developer
Manikandan A
