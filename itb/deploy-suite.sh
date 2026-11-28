#!/bin/bash
# Deploy the test suite gazelleSim, as it is in testsuite/gazelle-sim/, to an ITB that is set up already, and
# set the four domain parameters its test cases use.
#
#   itb/deploy-suite.sh
#
#   GazelleSimAdapter      the adapter as ITB reaches it              default http://host.docker.internal:8161
#   HelloGazelleSimulator  \
#   IuaAsSimulator          > the simulators as the adapter reaches them
#   McsdSimulator          /
#
# Variables (env.sh has the defaults): ITB_URL, ITB_COMMUNITY_KEY, ITB_SPECIFICATION; GAZELLE_SIM_ADAPTER_URL
# for the adapter's address as ITB sees it (derived from GAZELLE_SIM_ADAPTER otherwise); HELLO_GAZELLE_URL,
# IUA_AS_SIMULATOR_URL, MCSD_SIMULATOR_URL.
#
# The suite keeps its ids, so a second deploy replaces the test cases by the same ones. If the specification is
# not known to the ITB nothing is changed.
set -euo pipefail
. "$(dirname "$0")/env.sh"

ADAPTER_URL=$(adapter_for_itb)
ZIP="$ITB_OUT/gazelle-sim.zip"

call() {  # method path body -> prints the line, sets CODE
  local out
  out=$(curl -sS -X "$1" "$ITB_URL/api/rest$2" -H "ITB-API-KEY: $ITB_COMMUNITY_KEY" \
        -H "Content-Type: application/json" ${3:+-d "$3"} -w $'\n%{http_code}')
  CODE=$(printf '%s' "$out" | tail -1)
  printf '%-34s -> %s %s\n' "$1 $2" "$CODE" "$(printf '%s' "$out" | sed '$d' | cut -c1-200)"
}

echo "== the specification $ITB_SPECIFICATION at $ITB_URL =="
call GET "/specification/$ITB_SPECIFICATION" ""
[ "$CODE" = 200 ] || { echo "No specification '$ITB_SPECIFICATION' for this community key: nothing deployed, no parameter set." >&2; exit 1; }

parameter() {  # key value description: create it, or update it when it exists already
  local body
  body=$(python3 -c 'import json, sys; print(json.dumps({"key": sys.argv[1], "value": sys.argv[2], "description": sys.argv[3]}))' "$@")
  call PUT /configure/domain "$body"
  case "$CODE" in 2*) return 0;; esac
  call POST /configure/domain "$body"
  case "$CODE" in 2*) return 0;; esac
  echo "could not set the domain parameter $1" >&2; exit 1
}

echo "== domain parameters (PUT creates; refused for an existing one, then POST updates) =="
parameter GazelleSimAdapter "$ADAPTER_URL" "GITB REST messaging adapter for Gazelle simulators (gazelle-itb-bridge), as ITB reaches it"
parameter HelloGazelleSimulator "$HELLO_GAZELLE_URL" "Simulation Service API base URL, as the adapter reaches it"
parameter IuaAsSimulator "$IUA_AS_SIMULATOR_URL" "ch-iua Authorization Server simulator (B), as the adapter reaches it"
parameter McsdSimulator "$MCSD_SIMULATOR_URL" "Gazelle mCSD FHIR simulator, as the adapter reaches it"

echo "== the test suite, zipped from the working tree =="
rm -f "$ZIP"
(cd "$ITB_DIR/testsuite/gazelle-sim" && zip -qr -X "$ZIP" . -x '.*' -x '*/.*')
python3 -c 'import base64, json, sys; print(json.dumps({"specification": sys.argv[1],
    "testSuite": base64.b64encode(open(sys.argv[2], "rb").read()).decode(),
    "ignoreWarnings": True, "updateSpecification": True}))' "$ITB_SPECIFICATION" "$ZIP" > "$ZIP.json"
out=$(curl -sS -X POST "$ITB_URL/api/rest/testsuite/deploy" -H "ITB-API-KEY: $ITB_COMMUNITY_KEY" \
      -H "Content-Type: application/json" -d @"$ZIP.json" -w $'\n%{http_code}')
rm -f "$ZIP.json"
CODE=$(printf '%s' "$out" | tail -1)
printf '%-34s -> %s %s\n' "POST /testsuite/deploy" "$CODE" "$(printf '%s' "$out" | sed '$d' | cut -c1-300)"
case "$CODE" in 2*) ;; *) echo "the deploy was refused" >&2; exit 1;; esac

cat <<EOF

Deployed gazelleSim to $ITB_SPECIFICATION.
  GazelleSimAdapter      $ADAPTER_URL
  HelloGazelleSimulator  $HELLO_GAZELLE_URL
  IuaAsSimulator         $IUA_AS_SIMULATOR_URL
  McsdSimulator          $MCSD_SIMULATOR_URL
EOF
