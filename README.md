# disa-returns-frontend-performance-tests

Performance test suite for the `disa-returns-frontend`, using [performance-test-runner](https://github.com/hmrc/performance-test-runner) under the hood.

## Pre-requisites

### Services

Start Mongo Docker container following instructions from the [MDTP Handbook](https://docs.tax.service.gov.uk/mdtp-handbook/documentation/developer-set-up/set-up-mongodb.html).

Start `DISA_RETURNS_ALL` services as follows:

```bash
sm2 --start DISA_RETURNS_ALL
```

The backend and submission must have their test-only routers enabled. Setup and teardown use
`DELETE /disa-returns-backend/test-only/monthly-returns/cleanup` to clear all backend returns and work items, and
`POST /disa-returns-submission/test-only/monthly-returns/cleanup` to clear submission returns and work items
only for the Z-references used by the run. The suite generates references in `Z800000`–`Z999999`, which cannot overlap
with the fixed four-digit stub fixtures. Use Returns Backend and Returns Submission builds that accept six-digit
references on their test-only endpoints.

### Logging

The default log level for all HTTP requests is set to `WARN`. Configure [logback.xml](src/test/resources/logback.xml) to update this if required.

### WARNING :warning:

Do **NOT** run a full performance test against staging from your local machine. Please [implement a new performance test job](https://docs.tax.service.gov.uk/mdtp-handbook/documentation/mdtp-test-approach/performance-testing/performance-test-a-microservice/index.html) and execute your job from the dashboard in [Performance Jenkins](https://performance.tools.staging.tax.service.gov.uk).

## Tests

Run a local smoke test with one user per journey:

```bash
./smoke-run-tests.sh
```

Run formatting checks and the full local performance test at the configured loads:

```bash
./local-run-tests.sh
```

Run smoke test (staging) as follows:

```bash
sbt -Dperftest.runSmokeTest=true -DrunLocal=false gatling:test
```

## Scalafmt

Check all project files are formatted as expected as follows:

```bash
sbt scalafmtCheckAll scalafmtCheck
```

Format `*.sbt` and `project/*.scala` files as follows:

```bash
sbt scalafmtSbt
```

Format all project files as follows:

```bash
sbt scalafmtAll
```

## License

This code is open source software licensed under the [Apache 2.0 License]("http://www.apache.org/licenses/LICENSE-2.0.html").
