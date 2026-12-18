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
Project planning and initial setup.

## Database write rules

Limit write access to the backend application and authorized database operators. The service layer checks coordinator ownership and outreach worker roles.

The allocation service must enforce request demand in a single transaction when it is implemented. Lock the assistance request before writing a plan, reject a baseline above `totalPeople`, and reject plans whose allocations sum to more than `totalPeople`.

## Allocation graph limit

Set `sheltertrust.allocation.max-graph-elements` or the `ALLOCATION_MAX_GRAPH_ELEMENTS` environment variable to adjust the per-plan limit. The default is 10,000 graph elements, counting nodes and forward and reverse edges. Requests above the limit fail before graph construction. Every eligible shelter is included when a request fits the limit.

## Developer
Manikandan A
