# venue-service

[![CI](https://github.com/Kurtis-H/venue-service/actions/workflows/ci.yml/badge.svg)](https://github.com/Kurtis-H/venue-service/actions/workflows/ci.yml)

The Java stack, on a real service: a Spring Boot venue service for the booking platform (where events happen, and how many people each holds), tested at every layer with the tools Java teams use:

| Layer | Tools | What it covers |
|---|---|---|
| Unit | JUnit 5, AssertJ | Every validation boundary, on both sides of each edge ([`VenueRulesTest`](service/src/test/java/dev/kurtis/venues/VenueRulesTest.java)) |
| API | REST Assured, Spring Boot, Testcontainers | The HTTP API over a real server and a real Postgres in Docker ([`VenueApiTest`](service/src/test/java/dev/kurtis/venues/VenueApiTest.java)) |
| UI | Selenium WebDriver, TestNG, headless Chrome | The admin page against the started service ([`AdminPageTest`](ui-tests/src/test/java/dev/kurtis/venues/ui/AdminPageTest.java)) |

Spring Boot 4.2, Java 21, Postgres 16 with Flyway migrations, Hibernate 7, Thymeleaf.

## The service

| Endpoint | What it does |
|---|---|
| `POST /venues` | Adds a venue: name (up to 120 characters), city, capacity 1 to 100,000. `201` with `Location` and `ETag` |
| `GET /venues/{id}` | One venue, with its version as the `ETag` |
| `GET /venues?city=` | Venues in a city, ignoring case |
| `PUT /venues/{id}/capacity` | Changes the capacity. Needs `If-Match` with the venue's `ETag`: a stale copy gets `412`, and no `If-Match` gets `428` |
| `GET /admin/venues` | A server-rendered admin page to list and add venues |

Errors are [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem details (`application/problem+json`).

The `If-Match` rule is the interesting one. Two admins open the same venue; Alice saves a new capacity, then Bob saves from his stale copy. Without the check, Bob's save silently overwrites Alice's: a lost update. With it, Bob gets `412` and has to reload. The test plays out exactly that.

## Planted bugs, each proven caught

Each bug is a mistake real services make, switched on with `APP_BUGS` ([`Bugs.java`](service/src/main/java/dev/kurtis/venues/Bugs.java)). CI turns each one on, runs the suite, and requires that **exactly** the tests written for it fail, and every other test passes ([`scripts/prove-bugs.sh`](scripts/prove-bugs.sh), [`check_report.py`](scripts/check_report.py)). A bug caught by the wrong test doesn't count.

| Bug | The mistake | Caught by |
|---|---|---|
| `zero-capacity` | Off by one: a capacity of 0 is accepted | `zeroCapacityIsRejected`, `anUpdateIsValidatedLikeACreate` |
| `city-case` | City search is case-sensitive | `citySearchIgnoresCase` |
| `lost-update` | `If-Match` is ignored, so a stale save overwrites a newer one | the stale-update test and the three simultaneous-edit tests |
| `missing-404` | An unknown id dereferences null: `500` instead of `404` | `anUnknownVenueIsNotFound` |
| `unescaped-name` | The admin page renders names as HTML (stored XSS) | `aNameIsShownAsTextNotRunAsHtml` (Selenium) |

From the latest CI run: 35 unit and API tests and 3 UI tests pass, and each bug fails exactly its own tests:

| Bug | Failed | Still passed |
|---|---|---:|
| `zero-capacity` | `anUpdateIsValidatedLikeACreate`, `zeroCapacityIsRejected` | 10 of 12 API tests |
| `city-case` | `citySearchIgnoresCase` | 11 of 12 |
| `lost-update` | `aStaleUpdateIsRejectedInsteadOfOverwritingANewerOne`, `anEditThatKeepsTheSameCapacityStillMovesTheVersionOn`, and both simultaneous-edit tests | 8 of 12 |
| `missing-404` | `anUnknownVenueIsNotFound` | 11 of 12 |
| `unescaped-name` | `aNameIsShownAsTextNotRunAsHtml` | 2 of 3 UI tests |

The database deliberately has no `CHECK` on capacity, so the service is the only guard, as with a real off-by-one that reaches production.

## Load test, and the lost update it found

[`perf/venues.js`](perf/venues.js) runs in CI against the started service, using three k6 scenarios at once:

- browsing: 60 a second, reading one venue and listing a city;
- editing: 10 a second, read then write with `If-Match`;
- contention: four users, each reading one venue's `ETag` and sending ten edits with it in parallel.

Every contention batch is checked: only 200 or 412 may come back, and at most one edit may win.

**The first run failed.** Latency was well inside budget and nothing returned a 500, but 70% of contention batches had more than one winner (5,739 of 8,205). The API test for simultaneous edits had passed every time, because each of its editors sent a new capacity. The load test repeated values, so some edits set the capacity the venue already had. That kind of edit passed the version check in Java, then JPA wrote nothing for it, so nothing collided with the real edit, and both clients got 200.

The fix followed the usual order:

1. Two tests that fail on the bug went in first, on their own commit, and CI went red. CI's first round had four winners: `[200, 200, 200, 412, 200, 412, 412, 412]`.
2. The fix is a single conditional `UPDATE ... SET capacity = ?, version = version + 1 WHERE id = ? AND version = ?`. Zero rows means the edit is stale and gets a 412, and the version moves on even when nothing else changes.

| Run | Batches with two or more winners | p95 browse / edit / contention |
|---|---:|---|
| Before the fix | 5,739 of 8,205 (70%) | 21 / 22 / 16 ms |
| After the fix | 0 (11,390 batches, one winner each) | 18 / 22 / 12 ms |

The second run made about 131,000 requests in 40 seconds, with no failed requests.

## Mutation testing

The planted bugs prove the tests catch the bugs I thought of. [PIT](https://pitest.org/) checks the rest: it makes small changes to the service, such as flipping a `>` or returning null, and requires a test to fail for each one. CI fails below 85%; today 60 of 65 mutants are killed (92%).

The first run found a gap. The city length test checked 81 characters but never 80, so the limit could change from `>` to `>=` with every test still passing. The test now checks the boundary itself.

The 5 survivors are known:
- three are inside planted-bug branches, which only run with a bug switched on;
- one is the venue list behind the admin page, which the Selenium tests in `ui-tests/` cover (PIT runs only the service's own tests);
- one is the handler for two edits committing at the same instant, which the k6 contention test reaches but a unit test can't do reliably.

```bash
cd service && mvn test-compile org.pitest:pitest-maven:mutationCoverage   # report in target/pit-reports
```

## Run it

Needs Java 21, Maven, and Docker (for Testcontainers).

```bash
mvn verify                                   # unit and API tests; Testcontainers starts Postgres

# The UI suite needs the service running against a Postgres:
docker run -d -p 5432:5432 -e POSTGRES_DB=venues -e POSTGRES_USER=venues -e POSTGRES_PASSWORD=venues postgres:16-alpine
java -jar service/target/venue-service-1.0.0.jar &
mvn -pl ui-tests test -Dui=true -Dbase.url=http://localhost:8080

scripts/prove-bugs.sh                        # every planted bug, caught by its own test
```

CI ([workflow](.github/workflows/ci.yml)) runs all of it on every pull request and weekly. Maven calls go through [`scripts/mvn-retry.sh`](scripts/mvn-retry.sh), which retries only failed downloads (Maven Central rate-limits shared runners), never a failed test.
