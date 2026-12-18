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

## Configure SNS after AWS access is restored

| Setting | Purpose |
| --- | --- |
| `NOTIFICATION_PROVIDER` | `mock` by default. Set `sns` explicitly for real publishing. The `prod` and `production` profiles require `sns`. |
| `SNS_REGION` | Region containing the SNS topics. Falls back to `AWS_REGION` if unset. |
| `SNS_TOPIC_MAPPINGS` | Comma-separated `<account UUID>=<SNS topic ARN>` pairs. Required in SNS mode. Each UUID and each topic must be unique. |

Use the SDK default credentials provider chain with an authorized development profile or workload role. Supply mappings through the backend environment, outside source control. Configure a **private Standard topic per ShelterTrust account**. Retrieve each account UUID from its authenticated `GET /api/auth/me` response. Recheck the mapping when accounts are reprovisioned. Recipients come from the database’s request owner and shelter coordinator relationships. An unmapped account is skipped, and client requests cannot supply destinations.

In the SNS console for the configured region:

1. Under **Topics**, choose **Create topic** and select **Standard**. Create one topic for each participating test account.
2. Open that topic and choose **Create subscription**. Select **Email** and enter the authorized recipient’s address.
3. Have the recipient open the SNS confirmation email and choose **Confirm subscription**. Check that the subscription is confirmed.
4. Verify that each topic contains only that account’s authorized email subscription. ShelterTrust validates the mapping syntax and uniqueness locally. The deployment operator verifies the actual topic policy and subscriber list. The application does not list subscriptions or provision AWS resources.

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

## Opt-in live smoke test

After account access is restored, use a dedicated local demo database and the confirmed topics for the outreach worker and both coordinators. Set the variables above and start the backend. Run the linked demo with synthetic data. Confirm that the topic isolation matches the event table, that committed workflow responses still succeed, and that email arrives for the intended recipients. Check the log for `PUBLISHED` or `UNMAPPED`. A publish acknowledgement indicates SNS accepted the message, while email receipt must be verified in the mailbox. Live SNS calls and email delivery have not been verified.

## Failure and delivery limits

The executor runs two workers and queues up to 32 committed batches. Excess batches are dropped with a sanitized `QUEUE_UNAVAILABLE` log. SDK publishing has a two-second attempt limit, five seconds per call, and at most two attempts. Publish errors produce a sanitized `FAILED` log and do not change the committed API response or workflow state. The adapter never switches to mock during an SNS failure.

Delivery is best effort. An application crash or shutdown can lose queued work, and Standard SNS or retrying a call with an unknown outcome can yield duplicate email. Emails may arrive out of order. The application does not replay failed or unmapped notifications. The authenticated workspace remains the source of current workflow status.
