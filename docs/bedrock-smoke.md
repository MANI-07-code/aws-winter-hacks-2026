# Bedrock setup and opt-in smoke test

## Architecture

An authenticated outreach worker sends a description to the extraction endpoint. The selected provider supplies evidence for the four draft fields. The backend verifies evidence against the input, checks counts and returns a transient draft for worker review. There are no model tools, database writes or workflow calls in this path. The worker confirms the intended location using the existing Amazon Location workflow and submits a separate assistance request. The Java optimizer remains responsible for allocations and transfers.

## Mock startup and verification

Set `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, and `JWT_SIGNING_SECRET` in the local environment. Use a separate PostgreSQL database for automated verification. Run the following from the project root in PowerShell.

```powershell
$env:AI_PROVIDER = 'mock'
$env:LOCATION_PROVIDER = 'simulated'
.\mvnw.cmd spring-boot:run
```

Use a separate shell with the test database settings for the suite.

```powershell
$env:AI_PROVIDER = 'mock'
$env:LOCATION_PROVIDER = 'simulated'
.\mvnw.cmd clean verify
```

Mock mode needs no AWS credentials and returns `provider: "MOCK"`. It recognizes straightforward English phrases and site markers such as `near` or `at`. It does not simulate model reasoning and may miss paraphrases, multiple statements in one sentence or unfamiliar address formats. Both providers ground counts in recognized literal phrases with digits, an explicit zero, or English number words through ninety-nine. Unsupported or uncertain phrases require clarification. No inferred value is treated as confirmed.

## Configure the real provider

`prod` and `production` profiles require an explicit `AI_PROVIDER=bedrock`. The real provider never changes to mock mode after a failure. Configure a region and a permitted Converse model or inference profile. The SDK resolves credentials through its default chain. Use a configured shared profile, a supported credential process or temporary session credentials locally. Use a workload role for deployment.

| Setting | Value |
| --- | --- |
| `AI_PROVIDER` | `mock` locally or `bedrock` for real inference |
| `BEDROCK_REGION` | Bedrock Runtime source region. Defaults to `AWS_REGION` if omitted. |
| `BEDROCK_MODEL_ID` | Required for Bedrock. Foundation model ID or inference profile ID/ARN. |
| `BEDROCK_STRUCTURED_OUTPUT` | `true` by default. Choose `false` explicitly for a Converse model without native JSON Schema output. The same strict parser and evidence checks apply. |
| `BEDROCK_CALL_TIMEOUT_MS` / `BEDROCK_ATTEMPT_TIMEOUT_MS` | `15000` / `8000`. Total timeout is capped at 120 seconds. |
| `AI_REQUESTS_PER_USER` / `AI_REQUESTS_PER_INSTANCE` | `8` / `100` in each fixed one-minute window per instance |
| `AI_CONCURRENT_REQUESTS` | `4` in-flight calls per instance |

Choose a text model that supports non-streaming Converse, a system message, temperature, and native structured output if enabled. For instance, AWS lists Claude Haiku 4.5 with native structured output and documents a U.S. geographic inference profile. Check the source region, permitted destination regions, and account model access before selecting it. Complete any model-specific access or subscription steps with the account administrator. The application role does not need account setup permissions. [Model guidance](https://docs.aws.amazon.com/bedrock/latest/userguide/model-card-anthropic-claude-haiku-4-5.html) · [Regional availability](https://docs.aws.amazon.com/bedrock/latest/userguide/models-region-compatibility.html) · [Structured output](https://docs.aws.amazon.com/bedrock/latest/userguide/structured-output.html)

### IAM

Non-streaming `Converse` requires `bedrock:InvokeModel`. Scope it to the selected foundation model ARN for direct invocation. For an inference profile, scope it to the profile and its underlying foundation model ARNs in the allowed destination regions. An application profile may also require the underlying inference profile ARN. Where appropriate, use `bedrock:InferenceProfileArn` to require that the named profile be used for the foundation model permissions. Review organizational restrictions on all destination regions before using a cross-region profile. Streaming, resource creation, and broad administrator permissions are unnecessary for this endpoint. [Converse API](https://docs.aws.amazon.com/bedrock/latest/APIReference/API_runtime_Converse.html) · [Inference profile prerequisites](https://docs.aws.amazon.com/bedrock/latest/userguide/inference-profiles-prereq.html)

## Paid smoke test after AWS access is restored

Use a throwaway local database, an existing outreach-worker test account and synthetic descriptions. Start the application in a separate shell after configuring the authorized identity.

```powershell
$env:AI_PROVIDER = 'bedrock'
$env:LOCATION_PROVIDER = 'simulated'
$env:BEDROCK_REGION = '<approved Bedrock source region>'
$env:BEDROCK_MODEL_ID = '<approved model or inference profile>'
.\mvnw.cmd spring-boot:run
```

Log in through `POST /api/auth/login` and put the access token in a local PowerShell variable named `$workerToken`. Then run two small requests.

```powershell
$headers = @{ Authorization = "Bearer $workerToken" }
$reports = @(
    'I found 25 homeless people near New Delhi Railway Station, including 5 elderly people and 2 wheelchair users.',
    'I found a group near New Delhi Railway Station, with no wheelchair users.'
)
foreach ($description in $reports) {
    $body = @{ description = $description } | ConvertTo-Json -Compress
    Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:8080/api/assistance-requests/extract' -Headers $headers -ContentType 'application/json' -Body $body
}
```

For the first report, check for `BEDROCK`, `requiresReview: true`, counts 25/5/2, and the literal station location, with no missing fields. For the second, the total and elderly count should be null with clarifications, and the wheelchair count should be zero. Check that extraction adds no assistance request to `GET /api/assistance-requests`. To test a workflow, verify the site separately and submit the reviewed draft through the manual creation endpoint. See the [API contracts and error codes](api.md).

A first request with a new native schema may hit the default timeout while Bedrock compiles it. After authorization to run the smoke test, allow additional time within the configured bound and retry with the same schema. An access error maps to `503 AI_CONFIGURATION_ERROR`. Throttled, malformed, or timed-out responses have distinct error codes, and the worker can always use manual entry. No AWS account access, model permission or live invocation was verified during implementation. [Structured output compilation behavior](https://docs.aws.amazon.com/bedrock/latest/userguide/structured-output.html)

## Cost and privacy

The server allows at most 2,000 input characters, requests at most 600 output tokens, and accepts at most 4,096 output characters. The SDK allows at most two attempts for eligible failures, so a single application request can result in an additional billed attempt. Per-user and per-instance limits count attempts and reset each minute or at restart. Multi-instance deployments need a shared budget if they require an account-wide ceiling.

Keep descriptions limited to aggregate counts and site descriptions. The application does not log or persist raw descriptions, prompts or raw model responses. Review Bedrock’s regional invocation logging and the chosen model’s data-retention settings before using any real outreach text. The client must display the draft as unconfirmed, render all text as text, and let the worker correct it before submission. [Bedrock invocation logging](https://docs.aws.amazon.com/bedrock/latest/userguide/model-invocation-logging.html) · [Bedrock data retention](https://docs.aws.amazon.com/bedrock/latest/userguide/data-retention.html)
