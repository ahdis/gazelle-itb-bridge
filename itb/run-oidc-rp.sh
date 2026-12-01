#!/bin/bash
# Run the test case oidcRpCodeFlowPerson over ITB's REST API, with the acknowledgement skipped: the ch-oidc IdP
# simulator registers a relying party as a client of its realm, plays the identity provider in front of it and
# grades the login the relying party makes, sequence Authorization Code Flow. Expected: SUCCESS. Exit 0 only then.
#
# This script starts no relying party and logs nobody in: a relying party that logs in once its client appears
# in the realm must run already, by default the stand-in relying party of ch-oidc-simulator (private), which
# handles as many runs as its defects list has entries and then ends. Needs ITB set up, the adapter, the ch-oidc
# realm (8091) in the FACADE mode, the IdP simulator (8093) and the stand-in (its JWKS on 8094), started in this
# order in ch-oidc-simulator:
#
#   realm/start.sh --facade        # the realm's operator; afterwards realm/start.sh puts it back
#   java -jar idp-simulator/target/quarkus-app/quarkus-run.jar
#   mvn -B -f idp-simulator/pom.xml -Dquarkus.container-image.build=false test -Dtest=IdpStandInLiveTest \
#     -Dch-oidc.idp.standin.live=true -Dch-oidc.idp.standin.defects=NONE,NONE      # one entry per run
#
#   OIDC_RP_CLIENT_ID, OIDC_RP_REDIRECT_URI, OIDC_RP_JWKS_URI   another relying party: its client_id, redirect
#                         URI and public JWKS URL as the realm's Keycloak, in Docker, reaches it (env.sh)
#   SKIP_OIDC=1           do nothing and say so: the ch-oidc simulators are private
#   EXPECT_PROGRESS=1     require progress events of the session (env.sh, expect_progress)
#   EXPECT="oidcRpCodeFlowPerson=RESULT"   override the expectation (to see the script fail)
#   OIDC_IDP_SIMULATOR_URL, OIDC_REALM_URL, ITB_URL, GAZELLE_SIM_ADAPTER, ITB_ORG_KEY, ITB_SYSTEM, ITB_ACTOR: env.sh
#
# The simulator sends its report 2 s after the relying party's UserInfo request, and at the latest 302 s after
# the resume; this script waits 360 s.
set -euo pipefail
. "$(dirname "$0")/env.sh"

TC=oidcRpCodeFlowPerson
LABEL="$TC [acknowledgement skipped]"
if [ -n "${SKIP_OIDC:-}" ]; then echo "skipped $LABEL (SKIP_OIDC=1: it needs the ch-oidc IdP simulator)"; exit 0; fi

require_adapter
require_realm facade
require_simulator "ch-oidc IdP simulator" "$OIDC_IDP_SIMULATOR_URL" \
  "It is private; OIDC_IDP_SIMULATOR_URL sets its address, SKIP_OIDC=1 leaves this run out."
# the JWKS URL is the one Keycloak fetches from its container; this machine reaches the same server on loopback
JWKS_HERE=$(echo "$OIDC_RP_JWKS_URI" | sed -E 's#//host\.docker\.internal([:/]|$)#//127.0.0.1\1#')
require_url "relying party (its JWKS, OIDC_RP_JWKS_URI)" "$JWKS_HERE" \
  "No relying party is started by this script. The stand-in: mvn -B -f idp-simulator/pom.xml -Dquarkus.container-image.build=false test -Dtest=IdpStandInLiveTest -Dch-oidc.idp.standin.live=true -Dch-oidc.idp.standin.defects=NONE,NONE, in ch-oidc-simulator; one that has used up its defects list has ended."

session=$(itb_start_with "$TC" 360000 "clientId=$OIDC_RP_CLIENT_ID" "redirectUri=$OIDC_RP_REDIRECT_URI" \
  "clientJwksUri=$OIDC_RP_JWKS_URI" "skipInteractions=true")
print_session "$LABEL" "$session" "$(expected_result "$TC" SUCCESS)" || { echo "NOT as expected: $LABEL" >&2; exit 1; }
echo
expect_progress "$session"
