#!/bin/bash
# Run the test case iuaAsHcpBasicToken over ITB's REST API: the ch-iua client simulator (C) plays an
# Authorization Client and grades an Authorization Server, sequence HCP Basic Token. Twice:
#
#   against the Authorization Server at IUA_AS_METADATA_URL   SUCCESS
#   against an address where nothing listens                  FAILURE, at the step that checks (C)'s result:
#                                                             (C) reports UNDEFINED (NotGraded), not PASSED
#
# Exit 0 only if both results are the expected ones. The dialog's values come as inputs of the start call. By
# default the Authorization Server is the ch-iua reference Authorization Server (A), graded as (C)'s own
# reference (self_test). Needs ITB set up, the adapter, (C) (8103), the ch-oidc realm (8091) in the default
# mode, where (C) logs the test user in, and (A) started for a self-test (8101), in ch-iua-simulator (private):
#
#   java -jar client-simulator/target/quarkus-app/quarkus-run.jar    # (C); writes its keys on its first start
#   reference-as/start.sh --self-test                                # (A), after (C) and the realm
#
#   IUA_AS_METADATA_URL, IUA_AS_SELF_TEST, IUA_AS_RESOURCE   another Authorization Server: its metadata URL,
#                         false (nothing is filled in or excused for it), and a resource it issues tokens for;
#                         register (C) there first (GET <simulator>/onboarding)
#   IUA_AS_NOTHING        the metadata URL of the second run, default on 127.0.0.1:8109; NEGATIVE=0 leaves it out
#   SKIP_IUA=1            do nothing and say so: the ch-iua simulators are private
#   EXPECT_PROGRESS=1     require progress events of the first session (env.sh, expect_progress)
#   EXPECT="iuaAsHcpBasicToken=RESULT"   override the first expectation (to see the script fail)
#   IUA_CLIENT_SIMULATOR_URL, OIDC_REALM_URL, ITB_URL, GAZELLE_SIM_ADAPTER, ITB_ORG_KEY, ITB_SYSTEM, ITB_ACTOR: env.sh
set -euo pipefail
. "$(dirname "$0")/env.sh"

TC=iuaAsHcpBasicToken
NOTHING=${IUA_AS_NOTHING:-http://127.0.0.1:8109/.well-known/oauth-authorization-server}
if [ -n "${SKIP_IUA:-}" ]; then
  echo "skipped $TC (SKIP_IUA=1: it needs the ch-iua client simulator)"
  echo "skipped $TC [nothing listens] (SKIP_IUA=1: it needs the ch-iua client simulator)"
  exit 0
fi

require_adapter
require_realm default
require_simulator "ch-iua client simulator (C)" "$IUA_CLIENT_SIMULATOR_URL" \
  "It is private; IUA_CLIENT_SIMULATOR_URL sets its address, SKIP_IUA=1 leaves this run out."
require_url "Authorization Server metadata" "$IUA_AS_METADATA_URL" \
  "IUA_AS_METADATA_URL sets the address; the reference one is started with reference-as/start.sh --self-test, in ch-iua-simulator."

failed=""
session=$(itb_start_with "$TC" 180000 "metadataUrl=$IUA_AS_METADATA_URL" "resource=$IUA_AS_RESOURCE" "selfTest=$IUA_AS_SELF_TEST")
print_session "$TC" "$session" "$(expected_result "$TC" SUCCESS)" || failed="$failed $TC"
echo
[ -n "$failed" ] || expect_progress "$session"

if [ "${NEGATIVE:-1}" != 0 ]; then
  echo "-- against an address where nothing listens ($NOTHING)"
  session=$(itb_start_with "$TC" 180000 "metadataUrl=$NOTHING" "resource=$IUA_AS_RESOURCE" "selfTest=false")
  print_session "$TC [nothing listens]" "$session" FAILURE "Check that (C) reported PASSED" || failed="$failed $TC [nothing listens]"
  echo
fi

[ -z "$failed" ] || { echo "NOT as expected:$failed" >&2; exit 1; }
