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
| `lost-update` | `If-Match` is ignored, so a stale save overwrites a newer one | `aStaleUpdateIsRejectedInsteadOfOverwritingANewerOne` |
| `missing-404` | An unknown id dereferences null: `500` instead of `404` | `anUnknownVenueIsNotFound` |
| `unescaped-name` | The admin page renders names as HTML (stored XSS) | `aNameIsShownAsTextNotRunAsHtml` (Selenium) |

From the first CI run: 32 unit and API tests and 3 UI tests pass, and each bug fails exactly its own tests:

| Bug | Failed | Still passed |
|---|---|---:|
| `zero-capacity` | `anUpdateIsValidatedLikeACreate`, `zeroCapacityIsRejected` | 7 of 9 API tests |
| `city-case` | `citySearchIgnoresCase` | 8 of 9 |
| `lost-update` | `aStaleUpdateIsRejectedInsteadOfOverwritingANewerOne` | 8 of 9 |
| `missing-404` | `anUnknownVenueIsNotFound` | 8 of 9 |
| `unescaped-name` | `aNameIsShownAsTextNotRunAsHtml` | 2 of 3 UI tests |

The database deliberately has no `CHECK` on capacity, so the service is the only guard, as with a real off-by-one that reaches production.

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
