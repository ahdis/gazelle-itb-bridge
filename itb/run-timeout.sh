#!/bin/bash
# The timeout run: start iuaHcpTokenPerson with the acknowledgement delegated to the adapter and a timeout of
# five seconds, and let nobody acknowledge. Expected, and exit 0 only if all four hold:
#
#   1. the session ends with FAILURE
#   2. within fifteen seconds
#   3. without a resume step: (B) is not resumed for nobody
#   4. the adapter has no pending interaction of the session afterwards (GET /interactions?itbSession=<id>)
#
#   ACK_TIMEOUT_MS=5000   the acknowledgement's timeout; with a long one this script gives up after its own
#                         limit, stops the session and exits non-zero
#   TIME_LIMIT=15         the script's limit, in seconds
#   SKIP_IUA=1            do nothing and say so: the ch-iua simulator is private
#   OIDC_REALM_URL        the ch-oidc realm, which must be in the default mode (env.sh, require_realm)
#   IUA_AS_SIM_WORK       (B)'s work directory, for the reference client's public JWK Set (run-iua-person.sh)
#   BRIDGE_INTERACTIONS_TOKEN, BRIDGE_MESSAGING_TOKEN   the tokens of a bridge that runs with them (env.sh)
#   ITB_URL, GAZELLE_SIM_ADAPTER, ITB_ORG_KEY, ITB_SYSTEM, ITB_ACTOR: env.sh
set -euo pipefail
. "$(dirname "$0")/env.sh"

LABEL="iuaHcpTokenPerson [nobody acknowledges]"
if [ -n "${SKIP_IUA:-}" ]; then echo "skipped $LABEL (SKIP_IUA=1: it needs the ch-iua simulator)"; exit 0; fi

ACK=${ACK_TIMEOUT_MS:-5000}
LIMIT=${TIME_LIMIT:-15}
WORK=${IUA_AS_SIM_WORK:-/tmp/ch-iua-as-sim}
CLIENT=ch-iua-reference-client

require_adapter
require_interactions
require_simulator "ch-iua Authorization Server simulator (B)" "$IUA_AS_SIMULATOR_URL" "It is private; SKIP_IUA=1 leaves this run out."
require_realm default
[ -f "$WORK/$CLIENT-jwks.json" ] || { echo "No $WORK/$CLIENT-jwks.json: (B) writes it when it starts; set IUA_AS_SIM_WORK to its work directory." >&2; exit 2; }
JWKS=$(python3 -c 'import json,sys; print(json.dumps(json.dumps(json.load(open(sys.argv[1])))))' "$WORK/$CLIENT-jwks.json")

pending() { adapter_curl interactions -sS "$GAZELLE_SIM_ADAPTER/interactions?itbSession=$1" | python3 -c 'import sys, json; print(len(json.load(sys.stdin)))'; }

started=$(date +%s)
session=$(itb_start <<EOF
{"system":"$ITB_SYSTEM","actor":"$ITB_ACTOR","testCase":["iuaHcpTokenPerson"],"waitForCompletion":false,
 "inputMapping":[
   {"input":{"name":"clientId","value":"$CLIENT","embeddingMethod":"STRING"}},
   {"input":{"name":"clientJwks","value":$JWKS,"embeddingMethod":"STRING"}},
   {"input":{"name":"delegateInteractions","value":"true","type":"boolean","embeddingMethod":"STRING"}},
   {"input":{"name":"acknowledgeTimeout","value":"$ACK","type":"number","embeddingMethod":"STRING"}}]}
EOF
)
echo "ITB session $session, acknowledgement timeout $ACK ms; nobody acknowledges"

seen=0; ended=""
while [ $(( $(date +%s) - started )) -lt "$LIMIT" ]; do
  sleep 1
  [ "$(pending "$session")" = 0 ] || seen=1
  ended=$(itb_status "$session" | python3 -c 'import sys, json; print(((json.load(sys.stdin).get("sessions") or [{}])[0]).get("endTime") or "")')
  [ -n "$ended" ] && break
done
elapsed=$(( $(date +%s) - started ))
echo "pending at the adapter while it ran: $([ $seen = 1 ] && echo yes || echo "not seen")"

problems=""
if [ -z "$ended" ]; then
  echo '{"session":["'"$session"'"]}' | itb_post /tests/stop > /dev/null || true
  echo "the session had not ended after $elapsed s; stopped it (POST /tests/stop)"
  problems="$problems; it took longer than $LIMIT s"
  sleep 2
else
  echo "the session ended after about $elapsed s"
fi

print_session "$LABEL" "$session" FAILURE "Stop if nobody acknowledged in time" | tee "$ITB_OUT/timeout-session.txt" \
  || true
grep -q '^ok ' "$ITB_OUT/timeout-session.txt" || problems="$problems; the result is not FAILURE at the stop step"
if grep -q 'resume the simulation' "$ITB_OUT/timeout-session.txt"; then problems="$problems; the simulation was resumed"; fi
left=$(pending "$session")
[ "$left" = 0 ] || problems="$problems; $left interaction(s) of the session are still pending at the adapter"
rm -f "$ITB_OUT/timeout-session.txt"

if [ -n "$problems" ]; then
  echo "!!  timeout run${problems}" ; echo "NOT as expected: $LABEL" >&2; exit 1
fi
echo "      checked: FAILURE within the limit, no resume step, nothing pending at the adapter"
