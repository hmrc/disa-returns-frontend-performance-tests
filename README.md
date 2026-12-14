# disa-returns-frontend-performance-tests

Happy-path UI-route returns for direct IMs and agents. Sign-in and agent-client selection are prepared before
measurement - the disa-account-frontend agent-login and client-search UI is not tested.

## Workload

At **100% (1.0 load)** the baseline is **240 clients and exactly 3 million rows**, split equally between
agents and direct IMs. Peak arrivals total **1 journey/sec** (0.5 per role): **1 minute ramp-up,
3 minutes steady, 1 minute ramp-down**, followed by completion of outstanding journeys.

The 238 uploads are **180 × 2k, 44 × 10k, 10 × 40k, 2 × 200k and 2 × 700k rows**, plus two nil returns.
CSV and XLSX each carry 1.5m rows overall. Sizes/weights are in `application.conf`; rates are in
`journeys.conf`. Changing load or duration changes client and row totals.

Based on historical data, at an 18m annual forecast, about 73% of organisations have fewer than 3k estimated April rows, while the five largest agent
clients carry about 73% of agent volume. The largest client is around 613k rows (681k at 20m).
The five file sizes correspond to that distribution, with 700k covering the upper case. The historical third party representation suggests about 48% agent-represented volume, rounded to 50% for testing. Applying 40% UI use
to the forecast gives roughly 2.6–2.9m April rows; 3m is a rounded baseline, not evidence
that a month's traffic arrives in five minutes. Subscription estimates are an assumed proxy for report rows.

For a full Jenkins run, set **load 100%, ramp-up 1, constant duration 3, ramp-down 1** and leave
`run_smoke_test` unchecked.

## Running

Start MongoDB and `sm2 --start DISA_RETURNS_ALL`. Use agent-enabled, six-digit-reference builds and the
backend/submission test-only routers.

```bash
./smoke-run-tests.sh
./local-run-tests.sh
sbt scalafmtCheckAll scalafmtSbtCheck test
```

Smoke covers **every size in both CSV and XLSX for each role, plus nil returns: 22 clients, 3.808m rows**.
Both scripts use the configured full-size files. POI generates standard XLSX workbooks with shared strings;
fixtures are regenerated under `target/volume-fixtures`, named by rows and format.

Reserved references start at `Z800000` for IMs and `Z900000` for agent clients.
Setup/teardown clear backend returns/work items and the selected submission references/overrides.
Data is for September 2026, using a submission clock override of 17 October 2026.
Uploads must validate, appear by name in the uploaded-files list and reach submission complete.
Polling is every two seconds for up to 15 minutes/file. Every client must complete; full runs also use
1% HTTP failure thresholds. No response-time acceptance threshold is configured.

### Logging

The default log level for all HTTP requests is set to `WARN`. Configure [logback.xml](src/test/resources/logback.xml) to update this if required.

### WARNING :warning:

Do **NOT** run a full performance test against staging from your local machine. Please [implement a new performance test job](https://docs.tax.service.gov.uk/mdtp-handbook/documentation/mdtp-test-approach/performance-testing/performance-test-a-microservice/index.html) and execute your job from the dashboard in [Performance Jenkins](https://performance.tools.staging.tax.service.gov.uk).

## License

This code is open source software licensed under the [Apache 2.0 License]("http://www.apache.org/licenses/LICENSE-2.0.html").
