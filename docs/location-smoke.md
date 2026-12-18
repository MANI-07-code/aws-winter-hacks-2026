# Amazon Location setup and opt-in smoke test

## Start locally

Set `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, and `JWT_SIGNING_SECRET` through your local environment. Use a dedicated PostgreSQL database. For the simulated mode and offline development, run the following in PowerShell from the project root.

```powershell
$env:LOCATION_PROVIDER = 'simulated'
.\mvnw.cmd spring-boot:run
```

Run automated verification on a separate empty PostgreSQL database with the test database environment set.

```powershell
$env:LOCATION_PROVIDER = 'simulated'
.\mvnw.cmd clean verify
```

The AWS tests supply mock SDK clients and use no AWS credentials. To opt in to real calls, use the SDK default credentials provider chain with an AWS shared credentials profile, a CLI credential process, environment-supplied temporary credentials, or an EC2 instance role. For an AWS CLI SSO profile, use the CLI to authenticate and export short-lived credentials into the shell environment without printing or saving them, or configure a credential process using a separate AWS CLI profile. Start with a supported region. Mumbai is suitable for the India demonstration.

```powershell
$env:LOCATION_PROVIDER = 'aws'
$env:AWS_REGION = 'ap-south-1'
$env:AWS_PROFILE = '<your configured profile>'
.\mvnw.cmd spring-boot:run
```

The application validates AWS region and timeout settings at startup. Credentials are resolved when the SDK needs them. Successful startup alone does not establish that the role has the required permissions.

| Environment variable | Default |
| --- | --- |
| `LOCATION_CALL_TIMEOUT_MS` | `5000` |
| `LOCATION_ATTEMPT_TIMEOUT_MS` | `2000` |
| `LOCATION_PLAN_TIMEOUT_MS` | `12000` |
| `LOCATION_MAX_PLAN_PAIRS` | `400` distinct billable directional pairs per plan |
| `LOCATION_MAX_PLAN_REQUESTS` | `24` SDK requests per plan before retry |
| `LOCATION_MAX_UNITS_PER_MINUTE` | `1000` request units per application instance per minute, where a lookup costs one unit and a matrix costs one unit per pair |
| `LOCATION_MAX_CONCURRENT_CALLS` | `4` SDK calls per instance |

The SDK makes up to two attempts per logical call. Matrix requests use at most 15 origins and 100 pairs per call. Identical coordinate pairs share a result within the proposal. Limits are per instance and do not replace account budgets or public ingress controls. Deployment should use the [AWS region and coverage information](https://docs.aws.amazon.com/general/latest/gr/location.html) and the [Amazon Location pricing information](https://docs.aws.amazon.com/location/latest/developerguide/routes-pricing.html).

## IAM

Grant only these actions to the application identity. Replace `ap-south-1` with the configured AWS region, and use the partition appropriate to the account.

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["geo-places:Geocode", "geo-places:ReverseGeocode"],
      "Resource": "arn:aws:geo-places:ap-south-1::provider/default"
    },
    {
      "Effect": "Allow",
      "Action": ["geo-routes:CalculateRoutes", "geo-routes:CalculateRouteMatrix"],
      "Resource": "arn:aws:geo-routes:ap-south-1::provider/default"
    }
  ]
}
```

The V2 APIs need no place index, route calculator, API key, tracker, or map resource. [Places IAM reference](https://docs.aws.amazon.com/service-authorization/latest/reference/list_geo-places.html) · [Routes IAM reference](https://docs.aws.amazon.com/service-authorization/latest/reference/list_geo-routes.html)

## Run the paid smoke test only when authorized

1. Use a throwaway loopback database and the existing `demo` profile plus `DEMO_SEED_ENABLED=true` and the four provisioned demo password variables described in [the API guide](api.md). Start in simulated mode to provision users for authenticated geocoding if needed, or use the AWS CLI to obtain the locations before first AWS startup. Use a fresh database when switching an already seeded simulated demo to AWS demo mode.
2. Forward-geocode a real landmark with the authenticated API or the example below. Confirm the correct candidate with a human before using its coordinates. Reverse-geocode the selected point using the API and check that the response preserves the exact input point.
3. Repeat geocoding for a nearby verified location. Set `$origin` and `$destination` to PowerShell arrays `@($confirmedLongitude, $confirmedLatitude)` built from the two selected candidates. Run the route and matrix calls below. Expect positive values in meters for distinct routable points. Compare the API plan's emitted placement distances in kilometers rather than treating CLI distances as precomputed fixtures.
4. To seed the AWS demo on a fresh local database, set `DEMO_SHELTER_A_ADDRESS`, `DEMO_SHELTER_A_LATITUDE`, `DEMO_SHELTER_A_LONGITUDE`, and the corresponding B and C values from verified locations in the same routable area. The seeded sites are labeled `Fictional Shelter A`, `Fictional Shelter B`, and `Fictional Shelter C`. They are demonstration records. Once started in AWS mode, log in as the demo worker and submit the 25-person request with a separately verified intake location. Generate the plan using the authenticated API.
5. Check `distanceSource=AWS_ROAD`, baseline 15, projected accommodation 25, two wheelchair users at B, and ten blankets from B to A. The actual road distances come from AWS. The normal coordinator workflow can then demonstrate pending and physically backed reservations. Keep these route measurements transient, and pass through the attribution link in client displays.

```powershell
aws geo-places geocode --region $env:AWS_REGION --query-text 'New Delhi Railway Station, Delhi, India' --intended-use Storage --max-results 5
aws geo-places reverse-geocode --region $env:AWS_REGION --query-position $origin[0] $origin[1] --intended-use Storage --max-results 5

$route = @{ Origin = $origin; Destination = $destination; TravelMode = 'Car'; OptimizeRoutingFor = 'ShortestRoute'; LegAdditionalFeatures = @('Summary') }
$matrix = @{ Origins = @(@{ Position = $origin }); Destinations = @(@{ Position = $destination }); RoutingBoundary = @{ Unbounded = $true }; TravelMode = 'Car'; OptimizeRoutingFor = 'ShortestRoute' }
$routeJson = Join-Path $env:TEMP 'sheltertrust-smoke-route.json'
$matrixJson = Join-Path $env:TEMP 'sheltertrust-smoke-matrix.json'
try {
    $route | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $routeJson
    $matrix | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $matrixJson
    aws geo-routes calculate-routes --region $env:AWS_REGION --cli-input-json "file://$routeJson" --query 'Routes[].Summary.Distance'
    aws geo-routes calculate-route-matrix --region $env:AWS_REGION --cli-input-json "file://$matrixJson" --query 'RouteMatrix'
} finally {
    Remove-Item -LiteralPath $routeJson, $matrixJson -ErrorAction SilentlyContinue
}
```

[Route matrix units](https://docs.aws.amazon.com/location/latest/developerguide/calculate-route-matrix-distance.html) · [Places intended use](https://docs.aws.amazon.com/location/latest/developerguide/places-intended-use.html) · [Amazon Location data attribution](https://docs.aws.amazon.com/location/latest/developerguide/data-attribution.html)
