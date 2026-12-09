#!/usr/bin/env bash
# Prove each planted bug is caught by the test written for it: switch the bug on, run the
# suite, and require that exactly those tests fail. Needs Docker (Testcontainers) for the API
# bugs, and Postgres plus Chrome for the UI bug (UI_DB_URL, as in CI).
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

declare -A API_BUGS=(
  [zero-capacity]="zeroCapacityIsRejected anUpdateIsValidatedLikeACreate"
  [city-case]="citySearchIgnoresCase"
  [lost-update]="aStaleUpdateIsRejectedInsteadOfOverwritingANewerOne simultaneousEditsFromTheSameVersionGiveOneWinnerAndStaleAnswersNever500 anEditThatKeepsTheSameCapacityStillMovesTheVersionOn simultaneousEditsWhereSomeKeepTheCapacityStillGiveOneWinner"
  [missing-404]="anUnknownVenueIsNotFound"
)
UI_BUG=unescaped-name
# The accessibility tests catch it too: the escaping test's injected <img> becomes a real
# image with no alt text, which axe-core reports.
UI_TESTS="aNameIsShownAsTextNotRunAsHtml theListOfVenues aRefusedAddWithItsError"

failures=0
echo "| Bug | Result |"
echo "|---|---|"

for bug in zero-capacity city-case lost-update missing-404; do
  rm -rf service/target/surefire-reports
  if APP_BUGS=$bug scripts/mvn-retry.sh -q -pl service test -Dtest=VenueApiTest -Dsurefire.failIfNoSpecifiedTests=false > "/tmp/prove-$bug.log" 2>&1; then
    echo "| \`$bug\` | **missed**: every test passed |"
    failures=$((failures + 1))
    continue
  fi
  # shellcheck disable=SC2086
  if detail=$(python3 scripts/check_report.py service/target/surefire-reports ${API_BUGS[$bug]}); then
    echo "| \`$bug\` | caught${detail#*caught} |"
  else
    echo "| \`$bug\` | **wrong tests failed** |"
    echo "$detail" >&2
    failures=$((failures + 1))
  fi
done

# The UI bug: start a second copy of the service with the bug on, and run the Selenium suite.
jar=service/target/venue-service-1.0.0.jar
APP_BUGS=$UI_BUG DB_URL=${UI_DB_URL:-jdbc:postgresql://localhost:5432/venues} \
  java -jar "$jar" --server.port=8081 > /tmp/prove-ui-app.log 2>&1 &
app=$!
for _ in $(seq 1 60); do curl -sf localhost:8081/admin/venues > /dev/null && break; sleep 1; done
rm -rf ui-tests/target/surefire-reports
if scripts/mvn-retry.sh -q -pl ui-tests test -Dui=true -Dbase.url=http://localhost:8081 > /tmp/prove-ui.log 2>&1; then
  echo "| \`$UI_BUG\` | **missed**: every test passed |"
  failures=$((failures + 1))
# shellcheck disable=SC2086
elif detail=$(python3 scripts/check_report.py ui-tests/target/surefire-reports $UI_TESTS); then
  echo "| \`$UI_BUG\` | caught${detail#*caught} |"
else
  echo "| \`$UI_BUG\` | **wrong tests failed** |"
  echo "$detail" >&2
  failures=$((failures + 1))
fi
kill "$app"

exit $((failures > 0))
