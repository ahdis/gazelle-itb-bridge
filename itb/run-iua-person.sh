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
#   EXPECT_PROGRESS=1     require progress events (capability progress-events): after the session has ended,
#                         count the entries of ITB's session log that begin with a simulator label
#                         ("[<label>] ..." after ITB's time and level), print the count, and exit non-zero when
#                         there is none, even if the test case ended as expected. Needs the bridge as the
#                         adapter and a (B) that declares progress_url; the Python reference adapter forwards
#                         none. Unset, the script is the one of before.
#   CH_IUA_SIMULATOR      a checkout of ch-iua-simulator, for iua-client.py; by default the directory
#                         ch-iua-simulator next to this repository
#   IUA_AS_SIM_WORK       (B)'s work directory, default /tmp/ch-iua-as-sim: (B) writes its copy of the
#                         reference client there when it starts (the public JWK Set for the onboarding and the
#                         key file iua-client.py signs with). This script reads the first and passes the path
#                         of the second on; it copies neither.
#   RESTART_BEFORE_ACK    the name of the bridge's container: once the acknowledgement is pending, restart
#                         that one container (docker restart <name>, nothing else), wait until the bridge is
#                         ready again, and go on only if the same interaction is still listed. A bridge that
#                         keeps its sessions on disk passes; one with sessions in memory does not, and the
#                         script says that the interaction is gone. run-restart.sh is the run that sets it.
#   BRIDGE_INTERACTIONS_TOKEN, BRIDGE_MESSAGING_TOKEN   the tokens of a bridge that runs with them (env.sh)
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
if [ "$FLAG" = delegateInteractions ]; then require_interactions; fi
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

stop_session() { echo '{"session":["'"$session"'"]}' | itb_post /tests/stop > /dev/null || true; }

# The pending acknowledgement of this session at the adapter: "<id> <issuer>", or nothing.
pending_acknowledgement() {
  adapter_curl interactions -sS "$GAZELLE_SIM_ADAPTER/interactions?itbSession=$session" | python3 -c '
import sys, json, re
for it in json.load(sys.stdin):
    if it.get("interaction") == "acknowledge":
        m = re.search(r"\(issuer (\S+);", it.get("instruction", ""))
        print(it["id"], m.group(1) if m else ""); break'
}

issuer=""
if [ "$FLAG" = delegateInteractions ]; then
  # the person reads the instruction in the pending acknowledgement, then acknowledges it
  for _ in $(seq 1 30); do
    read -r interaction issuer < <(pending_acknowledgement) || true
    [ -n "$issuer" ] && break
    sleep 1
  done
  if [ -z "$issuer" ]; then
    echo "No pending acknowledgement at $GAZELLE_SIM_ADAPTER/interactions for this session." >&2
    echo "Does ITB's parameter GazelleSimAdapter point at this adapter? (itb/use-adapter.sh)" >&2
    stop_session
    exit 1
  fi
  if [ -n "${RESTART_BEFORE_ACK:-}" ]; then
    # the bridge is restarted while the person has not acknowledged yet; ITB waits and knows nothing of it
    echo "pending at the adapter: interaction $interaction; restarting the container $RESTART_BEFORE_ACK"
    docker restart "$RESTART_BEFORE_ACK" > /dev/null || { stop_session; exit 1; }
    ready=""
    for _ in $(seq 1 60); do
      code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 "$GAZELLE_SIM_ADAPTER/q/health/ready" || true)
      [ "$code" = 200 ] && { ready=1; break; }
      sleep 1
    done
    if [ -z "$ready" ]; then
      echo "The adapter at $GAZELLE_SIM_ADAPTER is not ready 60 s after the restart (GET /q/health/ready)." >&2
      stop_session
      exit 1
    fi
    read -r after _ < <(pending_acknowledgement) || true
    if [ "${after:-}" != "$interaction" ]; then
      echo "The interaction is gone after the restart: $interaction was pending before it, ${after:-none} is after it." >&2
      echo "Does the bridge keep its sessions on disk (bridge.store.dir, BRIDGE_STORE_DIR in the container)?" >&2
      stop_session
      exit 1
    fi
    echo "restarted and ready; the same interaction is listed after the restart ($after)"
  fi
  adapter_curl interactions -sS -f -X POST "$GAZELLE_SIM_ADAPTER/interactions/$interaction" -d '{}' > /dev/null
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

if [ -n "${EXPECT_PROGRESS:-}" ]; then
  # the entries a simulator's progress events became: "[<time>] <LEVEL> - [<label>] ..."; ITB's own never
  # begin with a bracket after the level
  itb_status "$session" | python3 -c '
import sys, json, re
sessions = json.load(sys.stdin).get("sessions") or [{}]
entry = re.compile(r"^\[[^\]]*\]\s+[A-Z]+\s+-\s+(\[[^\]]+\] .*)$")
found = [m.group(1) for line in "\n".join(sessions[0].get("logs", [])).split("\n") for m in [entry.match(line)] if m]
print("progress entries in the session log: %d" % len(found))
for line in found:
    print("  progress: " + line[:200])
sys.exit(0 if found else 1)' || { echo "NOT as expected: the session log has no progress entry (EXPECT_PROGRESS=1)" >&2; exit 1; }
fi
