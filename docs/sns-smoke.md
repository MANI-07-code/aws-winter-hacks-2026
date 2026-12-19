# ShelterTrust SNS notifications

Notifications are captured from successful workflow transitions. The transaction hands an immutable batch to a bounded executor only after commit. Current database roles are checked before delivery. The application groups related events for the same recipient at the same transition, and email contains workflow references and relevant quantities. Confirmed accommodation describes resource-backed commitments.

| Event | Recipients |
| --- | --- |
| `ALLOCATION_PLAN_GENERATED` | Coordinators of participating shelters, including transfer participants |
| `RESOURCE_TRANSFER_PROPOSED` | Donor and receiving shelter coordinators |
| `ALLOCATION_PLAN_APPROVED` | The request’s outreach worker |
| `RESOURCE_TRANSFER_DISPATCHED` | The receiving shelter coordinator |
| `RESOURCE_TRANSFER_DELIVERED` | Donor and receiving shelter coordinators |
| `ACCOMMODATION_CONFIRMED` | The request’s outreach worker |

## Local mock verification

Set up the existing local demo using [the API guide](api.md#demo). Set `NOTIFICATION_PROVIDER=mock` or leave it unset, then start the backend. Use `AI_PROVIDER=mock` and `LOCATION_PROVIDER=simulated` for fully local use.

Run the 25-person demo. The application log records `notification event=...`, the plan or transfer reference, the recipient role, and `outcome=SIMULATED`. The generated plan and proposal are grouped into one delivery per coordinator. The approval goes to the outreach worker, dispatch goes to the recipient, and the delivery goes to both coordinators. Final accommodation confirmation goes to the worker. Repeating an already applied dispatch or receipt produces no additional notification. Mock mode sends no email. The automated suite uses mock mode and a mocked SNS SDK client.

## Manually onboard a ShelterTrust account

| Setting | Purpose |
| --- | --- |
| `NOTIFICATION_PROVIDER` | `mock` by default. Set `sns` explicitly for real publishing. The `prod` and `production` profiles require `sns`. |
| `SNS_REGION` | Region containing the SNS topics. Falls back to `AWS_REGION` if unset. |
| `SNS_TOPIC_MAPPINGS` | Comma-separated `<account UUID>=<SNS topic ARN>` pairs. Required in SNS mode. Each UUID and each topic must be unique. |

Use the EC2 instance profile for backend publishing and the authorized operator's own AWS identity for topic and subscription changes. Keep account-to-topic mappings in the private backend environment file. Individual accounts can register, sign in and use all workflows without a mapping. Their notifications are skipped with `UNMAPPED`. An SNS deployment still requires a valid mapping configuration with at least one entry.

1. In the SNS console for `SNS_REGION`, create a private **Standard** topic with a non-identifying name. Use one topic per ShelterTrust account.
2. Create an **Email** subscription for the account's authorized recipient. Have the recipient confirm the subscription and verify that the topic has only the intended confirmed subscription.
3. Obtain the account UUID from the Admin registration response, the protected Admin user list or the user's authenticated `GET /api/auth/me` response. Verify the account email and role against the intended subscriber before using the UUID. Use HTTPS or the approved private tunnel and keep Bearer tokens out of the mapping file, logs and shared messages.
4. Add `<account UUID>=<exact topic ARN>` to the comma-separated `SNS_TOPIC_MAPPINGS` value without removing other authorized mappings. The backend rejects duplicate UUIDs, reused topic ARNs and topics outside the configured region.
5. Update the EC2 instance role's `sns:Publish` resources with the exact ARN. Keep topic and subscription management permissions on the operator identity.
6. Recreate the backend container so it receives the updated environment. Run the smoke checks below and verify the recipient's actual email.

[Create a topic](https://docs.aws.amazon.com/sns/latest/dg/sns-create-topic.html) · [SNS email confirmation](https://docs.aws.amazon.com/sns/latest/dg/sns-email-notifications.html)

Give the application identity `sns:Publish` on the exact mapped topic ARNs. Replace the placeholders below with the real deployment values and list each topic separately. Keep topic creation and subscriptions under the operator’s identity. [SNS Publish API](https://docs.aws.amazon.com/sns/latest/api/API_Publish.html)

```json
{
  "Version": "2012-10-17",
  "Statement": [{
    "Effect": "Allow",
    "Action": "sns:Publish",
    "Resource": [
      "arn:aws:sns:<REGION>:<ACCOUNT_ID>:<RECIPIENT_TOPIC>"
    ]
  }]
}
```

For the existing private EC2 Compose deployment, update the protected environment file and use the same project and overlay as the running deployment. The command below recreates the backend without rebuilding its image.

~~~bash
compose=(docker compose --env-file .env.private-demo -p sheltertrust-private \
  -f compose.yaml -f compose.private-demo.yaml)
"${compose[@]}" config --quiet
"${compose[@]}" up -d --no-build --no-deps --force-recreate --wait --wait-timeout 180 backend
"${compose[@]}" ps backend
"${compose[@]}" logs --since 10m backend
~~~

## Reuse demo topics after an authorized database reset

Keep the existing Standard topics and confirmed subscriptions if the same people are still authorized recipients. After separately reprovisioning the demo accounts, use the new UUIDs from the operator provisioning output or authenticated account lookup. Match each account by verified email and role to its confirmed topic. Replace the old UUID keys in `SNS_TOPIC_MAPPINGS`. Do not keep both keys against the same ARN. Existing IAM publish grants remain valid when the topic ARNs are unchanged. If a recipient changed, verify or replace the subscription before reusing the ARN. Recreate the backend and verify both workflow orders before handing over the demo.

## Opt-in live smoke test

Use synthetic data on an isolated demo database with approved, confirmed topics. Start each workflow order with a fresh request and sufficient stock.

- **Accommodation first.** Approve both placements, then approve the transfer. The worker gets plan approval when the plan reaches `APPROVED`. Dispatch notifies the recipient. Delivery notifies both coordinators and the worker gets confirmation once the plan reaches `CONFIRMED`.
- **Transfer first.** Approve, dispatch and deliver the transfer before approving placements. Dispatch and delivery still notify the appropriate coordinators. The worker gets both plan approval and accommodation confirmation when the final placement approval confirms the fully backed plan.
- Repeat the approvals, dispatch and delivery. Check that the application generated no additional events. Verify a newly registered, unmapped account can still complete its workflow and only its own notifications are skipped.

Check the application log for `PUBLISHED` or `UNMAPPED` and verify receipt in the intended mailboxes. A publish acknowledgement indicates SNS accepted the message. Mailbox receipt is a separate check.

## Failure and delivery limits

The executor runs two workers and queues up to 32 committed batches. Excess batches are dropped with a sanitized `QUEUE_UNAVAILABLE` log. SDK publishing has a two-second attempt limit, five seconds per call, and at most two attempts. Publish errors produce a sanitized `FAILED` log and do not change the committed API response or workflow state. The adapter never switches to mock during an SNS failure.

Delivery is best effort. An application crash or shutdown can lose queued work, and Standard SNS or retrying a call with an unknown outcome can yield duplicate email. Emails may arrive out of order. The application does not replay failed or unmapped notifications. The authenticated workspace remains the source of current workflow status.
