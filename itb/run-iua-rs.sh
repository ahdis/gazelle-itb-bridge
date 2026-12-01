#!/bin/bash
# Run the test case iuaRsAcceptsValidTokens over ITB's REST API: the ch-iua resource-server checker (D) mints
# access tokens and grades a Resource Server, sequence Accepts Valid Tokens. Twice, one after the other (the
# checker allows one live session per issuer name):
#
#   against the Resource Server at IUA_RS_BASE_URL    SUCCESS
#   against an address where nothing listens          FAILURE, at the step that checks (D)'s result: (D) reports
#                                                     UNDEFINED (NotGraded), not PASSED; key_wait_seconds is 5
#
# Exit 0 only if both results are the expected ones. The dialog's values come as inputs of the start call. By
# default the Resource Server is the ch-iua reference Resource Server, which trusts the checker's tenant
# "reference" and holds the reference fixture. Needs ITB set up, the adapter, (D) (8104) and the reference
# Resource Server (8105), in ch-iua-simulator (private); no realm:
#
#   java -jar resource-server-checker/target/quarkus-app/quarkus-run.jar   # (D), from the repository's root
#   reference-rs/start.sh                                                  # the reference Resource Server
#
#   IUA_RS_BASE_URL, IUA_RS_ISSUER_NAME, IUA_RS_FIXTURE_LOADED   another Resource Server: its FHIR base URL,
#                         the issuer name it trusts (<checker>/iua/<issuer name>), and whether it holds the fixture
#   IUA_RS_NOTHING        the base URL of the second run, default on 127.0.0.1:8109; NEGATIVE=0 leaves it out
#   SKIP_IUA=1            do nothing and say so: the ch-iua simulators are private
#   EXPECT_PROGRESS=1     require progress events of the first session (env.sh, expect_progress)
#   EXPECT="iuaRsAcceptsValidTokens=RESULT"   override the first expectation (to see the script fail)
#   IUA_RS_CHECKER_URL, ITB_URL, GAZELLE_SIM_ADAPTER, ITB_ORG_KEY, ITB_SYSTEM, ITB_ACTOR: env.sh
set -euo pipefail
. "$(dirname "$0")/env.sh"

TC=iuaRsAcceptsValidTokens
NOTHING=${IUA_RS_NOTHING:-http://127.0.0.1:8109/fhir}
if [ -n "${SKIP_IUA:-}" ]; then
  echo "skipped $TC (SKIP_IUA=1: it needs the ch-iua resource-server checker)"
  echo "skipped $TC [nothing listens] (SKIP_IUA=1: it needs the ch-iua resource-server checker)"
  exit 0
fi

require_adapter
require_simulator "ch-iua resource-server checker (D)" "$IUA_RS_CHECKER_URL" \
  "It is private; IUA_RS_CHECKER_URL sets its address, SKIP_IUA=1 leaves this run out."
require_url "Resource Server" "$IUA_RS_BASE_URL/metadata" \
  "IUA_RS_BASE_URL sets the FHIR base URL; the reference one is started with reference-rs/start.sh, in ch-iua-simulator."

failed=""
session=$(itb_start_with "$TC" 180000 "baseUrl=$IUA_RS_BASE_URL" "issuerName=$IUA_RS_ISSUER_NAME" "fixtureLoaded=$IUA_RS_FIXTURE_LOADED")
print_session "$TC" "$session" "$(expected_result "$TC" SUCCESS)" || failed="$failed $TC"
echo
[ -n "$failed" ] || expect_progress "$session"

if [ "${NEGATIVE:-1}" != 0 ]; then
  # the first session has ended: itb_start_with waits for it
  echo "-- against an address where nothing listens ($NOTHING)"
  session=$(itb_start_with "$TC" 180000 "baseUrl=$NOTHING" "issuerName=$IUA_RS_ISSUER_NAME" "fixtureLoaded=false" "keyWaitSeconds=5")
  print_session "$TC [nothing listens]" "$session" FAILURE "Check that (D) reported PASSED" || failed="$failed $TC [nothing listens]"
  echo
fi

[ -z "$failed" ] || { echo "NOT as expected:$failed" >&2; exit 1; }
