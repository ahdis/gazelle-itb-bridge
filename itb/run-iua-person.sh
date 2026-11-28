#!/bin/bash
# Run the test case iuaHcpTokenPerson over ITB's REST API, with this script as the person: it onboards the
# ch-iua reference client, reads (B)'s instruction, and runs ch-iua-simulator's iua-client.py against the
# session's issuer while (B) waits. Expected: SUCCESS. Exit 0 only then.
#
# In ITB's user interface the same test case asks for client_id and JWK Set, shows the instruction and waits
# until the person acknowledges it. ITB's REST API cannot complete an interaction, so this run sets
# delegateInteractions=true: ITB hands the acknowledgement to the adapter, which holds it until this script
# reads the instruction at GET /interactions and acknowledges at POST /interactions/<id>. The onboarding values
# come as inputs.
#
#   SKIP=1                skip the acknowledgement instead (skipInteractions=true); the issuer is then read
#                         from ITB's session log, and the adapter's /interactions is not used
#   SKIP_IUA=1            do nothing and say so: the ch-iua simulator is private
#   CH_IUA_SIMULATOR      a checkout of ch-iua-simulator, for iua-client.py; by default the directory
#                         ch-iua-simulator next to this repository
#   IUA_AS_SIM_WORK       (B)'s work directory, default /tmp/ch-iua-as-sim: (B) writes its copy of the
#                         reference client there when it starts (the public JWK Set for the onboarding and the
#                         key file iua-client.py signs with). This script reads the first and passes the path
#                         of the second on; it copies neither.
#   ITB_URL, GAZELLE_SIM_ADAPTER, ITB_ORG_KEY, ITB_SYSTEM, ITB_ACTOR: env.sh
#
# Needs: the ch-oidc test realm (8091) and (B) (8102), both from private repositories, the adapter, and ITB
# set up. ITB's parameter GazelleSimAdapter must point at the adapter GAZELLE_SIM_ADAPTER names
# (use-adapter.sh): the pending acknowledgement is at the adapter ITB called.
set -euo pipefail
. "$(dirname "$0")/env.sh"

if [ -n "${SKIP:-}" ]; then FLAG=skipInteractions; LABEL="iuaHcpTokenPerson [acknowledgement skipped]"
else FLAG=delegateInteractions; LABEL="iuaHcpTokenPerson [acknowledgement delegated]"; fi

if [ -n "${SKIP_IUA:-}" ]; then echo "skipped $LABEL (SKIP_IUA=1: it needs the ch-iua simulator)"; exit 0; fi

IUA=${CH_IUA_SIMULATOR:-$(cd "$ITB_DIR/../.." && pwd)/ch-iua-simulator}
WORK=${IUA_AS_SIM_WORK:-/tmp/ch-iua-as-sim}
CLIENT=ch-iua-reference-client
CLIENT_LOG="$ITB_OUT/iua-person-client.log"

require_adapter
[ -f "$IUA/iua-client.py" ] || { echo "No iua-client.py in '$IUA': set CH_IUA_SIMULATOR to a checkout of ch-iua-simulator (private), or SKIP_IUA=1." >&2; exit 2; }
require_simulator "ch-iua Authorization Server simulator (B)" "$IUA_AS_SIMULATOR_URL" "It is private; SKIP_IUA=1 leaves this run out."
[ -f "$WORK/$CLIENT-jwks.json" ] || { echo "No $WORK/$CLIENT-jwks.json: (B) writes it when it starts; set IUA_AS_SIM_WORK to its work directory." >&2; exit 2; }
JWKS=$(python3 -c 'import json,sys; print(json.dumps(json.dumps(json.load(open(sys.argv[1])))))' "$WORK/$CLIENT-jwks.json")

session=$(itb_start <<EOF
{"system":"$ITB_SYSTEM","actor":"$ITB_ACTOR","testCase":["iuaHcpTokenPerson"],"waitForCompletion":false,
 "inputMapping":[
   {"input":{"name":"clientId","value":"$CLIENT","embeddingMethod":"STRING"}},
   {"input":{"name":"clientJwks","value":$JWKS,"embeddingMethod":"STRING"}},
   {"input":{"name":"$FLAG","value":"true","type":"boolean","embeddingMethod":"STRING"}}]}
EOF
)
echo "ITB session $session"

issuer=""
if [ "$FLAG" = delegateInteractions ]; then
  # the person reads the instruction in the pending acknowledgement, then acknowledges it
  for _ in $(seq 1 30); do
    read -r interaction issuer < <(curl -sS "$GAZELLE_SIM_ADAPTER/interactions?itbSession=$session" | python3 -c '
import sys, json, re
for it in json.load(sys.stdin):
    if it.get("interaction") == "acknowledge":
        m = re.search(r"\(issuer (\S+);", it.get("instruction", ""))
        print(it["id"], m.group(1) if m else ""); break') || true
    [ -n "$issuer" ] && break
    sleep 1
  done
  if [ -z "$issuer" ]; then
    echo "No pending acknowledgement at $GAZELLE_SIM_ADAPTER/interactions for this session." >&2
    echo "Does ITB's parameter GazelleSimAdapter point at this adapter? (itb/use-adapter.sh)" >&2
    echo '{"session":["'"$session"'"]}' | itb_post /tests/stop > /dev/null || true
    exit 1
  fi
  curl -sS -f -X POST "$GAZELLE_SIM_ADAPTER/interactions/$interaction" -d '{}' > /dev/null
  echo "acknowledged at the adapter (interaction $interaction)"
else
  # skipped: wait for (B)'s issuer to appear in the session log
  for _ in $(seq 1 30); do
    issuer=$(itb_status "$session" | python3 -c '
import sys, json, re
sessions = json.load(sys.stdin).get("sessions") or [{}]   # empty until the session has started
logs = "\n".join(sessions[0].get("logs", []))
m = re.search(r"\(issuer (\S+);", logs)
print(m.group(1) if m else "")')
    [ -n "$issuer" ] && break
    sleep 1
  done
  [ -n "$issuer" ] || { echo "no instruction in the session log" >&2; exit 1; }
fi
echo "issuer from the instruction: $issuer"

# ... and runs the client. (B) waits from the resume on, which follows the acknowledgement at once.
sleep 2
client_dir=$(mktemp -d)
client_exit=0
(cd "$IUA" && python3 iua-client.py all --issuer "$issuer" --resource "$issuer/fhir" \
   --client-id "$CLIENT" --client-key "$WORK/$CLIENT-key.pem" --client-jwks "$WORK/$CLIENT-jwks.json" \
   --dir "$client_dir") > "$CLIENT_LOG" 2>&1 || client_exit=$?
rm -rf "$client_dir"
echo "iua-client.py all: exit $client_exit (log $CLIENT_LOG)"

itb_wait "$session" 120 || echo "the session has not ended after 120 s" >&2
print_session "$LABEL" "$session" "$(expected_result iuaHcpTokenPerson SUCCESS)" || { echo "NOT as expected: $LABEL" >&2; exit 1; }
