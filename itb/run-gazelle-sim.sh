#!/bin/bash
# Run three test cases of gazelleSim over ITB's REST API and compare each result with the expected one.
#
#   helloGazelle                 SUCCESS   the Hello Gazelle simulator runs its sequence and reports PASSED
#   helloGazelleUnknownSequence  FAILURE   at the setup step: the simulator refuses a sequence it does not have
#   iuaHcpTokenSelfTest          SUCCESS   ch-iua (B) grades its own reference client (private simulator)
#
# Exit 0 only if every result is the expected one. Needs ITB set up (setup-itb.sh or deploy-suite.sh), the
# adapter, and the simulators of the test cases that run; see README.md.
#
#   TEST_CASES="helloGazelle"   a subset
#   SKIP_IUA=1                  leave out iuaHcpTokenSelfTest, which needs the ch-iua simulator and the ch-oidc
#                               realm in the default mode (OIDC_REALM_URL, env.sh)
#   EXPECT="name=RESULT"        override an expectation (to see the script fail)
#   ITB_URL, GAZELLE_SIM_ADAPTER, ITB_ORG_KEY, ITB_SYSTEM, ITB_ACTOR: env.sh
#
# iuaHcpTokenPerson: run-iua-person.sh and run-timeout.sh; mcsdDirectory: run-mcsd.sh
set -euo pipefail
. "$(dirname "$0")/env.sh"

cases=${TEST_CASES:-helloGazelle helloGazelleUnknownSequence iuaHcpTokenSelfTest}

require_adapter
for tc in $cases; do
  case "$tc" in
    helloGazelle*) require_simulator "Hello Gazelle simulator" "$HELLO_GAZELLE_URL" "See README.md, Hello Gazelle." ;;
    iua*) if [ -z "${SKIP_IUA:-}" ]; then
            require_simulator "ch-iua Authorization Server simulator (B)" "$IUA_AS_SIMULATOR_URL" \
              "It is private; SKIP_IUA=1 leaves its test cases out."
            require_realm default   # (B)'s reference client logs in at the ch-oidc realm
          fi ;;
  esac
done

failed=""
for tc in $cases; do
  case "$tc" in iua*) if [ -n "${SKIP_IUA:-}" ]; then echo "skipped $tc (SKIP_IUA=1: it needs the ch-iua simulator)"; echo; continue; fi ;; esac
  case "$tc" in
    helloGazelleUnknownSequence) expected=FAILURE; failing="Set up a simulation of an unknown sequence" ;;
    *) expected=SUCCESS; failing="" ;;
  esac
  expected=$(expected_result "$tc" "$expected")
  [ "$expected" = FAILURE ] || failing=""
  session=$(itb_start <<EOF
{"system":"$ITB_SYSTEM","actor":"$ITB_ACTOR","testCase":["$tc"],"waitForCompletion":true,"maximumWaitTime":120000}
EOF
  )
  print_session "$tc" "$session" "$expected" "$failing" || failed="$failed $tc"
  echo
done

[ -z "$failed" ] || { echo "NOT as expected:$failed" >&2; exit 1; }
