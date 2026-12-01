#!/bin/bash
# Run the test case oidcIdpCodeFlow over ITB's REST API: the ch-oidc RP simulator plays a relying party and
# grades an identity provider, sequence Authorization Code Flow, logging the test user in through the identity
# provider's login form. Expected: SUCCESS. Exit 0 only then.
#
# The dialog's values come as inputs of the start call. By default the identity provider is the ch-oidc test
# realm, graded as the simulator's own reference (self_test). Needs ITB set up, the adapter, the realm (8091) in
# the default mode and the RP simulator (8092), in ch-oidc-simulator (private):
#
#   realm/start.sh
#   java -jar rp-simulator/target/quarkus-app/quarkus-run.jar
#
#   OIDC_TEST_PASSWORD    required: the test user's password, a synthetic user of a test realm. Give it in the
#                         environment of this command only. It goes into the start call's body and nowhere else:
#                         it is not printed, not on a command line and not written to out/. No file of this
#                         repository holds it.
#   OIDC_IDP_DISCOVERY_URL, OIDC_IDP_CLIENT_ID, OIDC_IDP_REDIRECT_URI, OIDC_TEST_USER, OIDC_TEST_GLN,
#   OIDC_IDP_SELF_TEST    another identity provider: its discovery URL, the simulator's client there and its
#                         redirect URI, a test user and its GLN, and false; the simulator's operator registers
#                         its two clients there and starts it with their keys
#   SKIP_OIDC=1           do nothing and say so (no password needed): the ch-oidc simulators are private
#   EXPECT_PROGRESS=1     require progress events of the session (env.sh, expect_progress)
#   EXPECT="oidcIdpCodeFlow=RESULT"   override the expectation (to see the script fail)
#   OIDC_RP_SIMULATOR_URL, OIDC_REALM_URL, ITB_URL, GAZELLE_SIM_ADAPTER, ITB_ORG_KEY, ITB_SYSTEM, ITB_ACTOR: env.sh
set -euo pipefail
. "$(dirname "$0")/env.sh"

TC=oidcIdpCodeFlow
if [ -n "${SKIP_OIDC:-}" ]; then echo "skipped $TC (SKIP_OIDC=1: it needs the ch-oidc RP simulator)"; exit 0; fi

if [ -z "${OIDC_TEST_PASSWORD:-}" ]; then
  echo "OIDC_TEST_PASSWORD is not set: the password of the test user the simulator logs in. Give it in the environment of this command only, or SKIP_OIDC=1. Nothing was started." >&2
  exit 2
fi
export OIDC_TEST_PASSWORD
DISCOVERY=${OIDC_IDP_DISCOVERY_URL:-$OIDC_REALM_URL/.well-known/openid-configuration}

require_adapter
require_realm default
require_simulator "ch-oidc RP simulator" "$OIDC_RP_SIMULATOR_URL" \
  "It is private; OIDC_RP_SIMULATOR_URL sets its address, SKIP_OIDC=1 leaves this run out."
require_url "identity provider discovery" "$DISCOVERY" "OIDC_IDP_DISCOVERY_URL sets the address."

session=$(itb_start_with "$TC" 180000 "discoveryUrl=$DISCOVERY" "clientId=${OIDC_IDP_CLIENT_ID:-ch-oidc-test-client}" \
  "redirectUri=${OIDC_IDP_REDIRECT_URI:-http://127.0.0.1:8092/callback}" "username=${OIDC_TEST_USER:-test-hcp}" \
  "password@OIDC_TEST_PASSWORD" "gln=${OIDC_TEST_GLN:-0200000000011}" "selfTest=${OIDC_IDP_SELF_TEST:-true}")
print_session "$TC" "$session" "$(expected_result "$TC" SUCCESS)" || { echo "NOT as expected: $TC" >&2; exit 1; }
echo
expect_progress "$session"
