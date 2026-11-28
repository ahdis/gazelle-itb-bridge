# Defaults and helpers of the acceptance net; sourced by every script in this directory, not run.
#
# Every value can be set in the environment before a script is started.

ITB_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# ITB's user interface, which also serves the REST API at /api/rest
ITB_URL=${ITB_URL:-http://localhost:9000}

# The API keys setup-itb.sh gives the objects it creates. They are identifiers of a local test instance that
# anyone reading this file knows: not credentials for anything else. Set them for an ITB of your own.
ITB_DOMAIN_KEY=${ITB_DOMAIN_KEY:-gzl-domain}
ITB_COMMUNITY_KEY=${ITB_COMMUNITY_KEY:-gzl-community}
ITB_SPECIFICATION=${ITB_SPECIFICATION:-gzl-spec}
ITB_ACTOR=${ITB_ACTOR:-gzl-actor}
ITB_ORG_KEY=${ITB_ORG_KEY:-gzl-org}
ITB_SYSTEM=${ITB_SYSTEM:-gzl-system}

# The adapter as this machine reaches it: the bridge. The Python reference adapter listens on 8160.
GAZELLE_SIM_ADAPTER=${GAZELLE_SIM_ADAPTER:-http://127.0.0.1:8161}
GAZELLE_SIM_ADAPTER=${GAZELLE_SIM_ADAPTER%/}

# The simulators as the adapter reaches them (ITB's domain parameters; the scripts use them to check that a
# simulator is there before a run)
HELLO_GAZELLE_URL=${HELLO_GAZELLE_URL:-http://127.0.0.1:8081}
IUA_AS_SIMULATOR_URL=${IUA_AS_SIMULATOR_URL:-http://127.0.0.1:8102}
MCSD_SIMULATOR_URL=${MCSD_SIMULATOR_URL:-http://127.0.0.1:8648/mcsd-simulator}

# Run output: summaries, client logs, screenshots, the zipped suite. Ignored by git.
ITB_OUT=${ITB_OUT:-$ITB_DIR/out}
mkdir -p "$ITB_OUT"

# The adapter's address as ITB sees it. ITB runs in Docker, where the host's loopback is host.docker.internal.
# GAZELLE_SIM_ADAPTER_URL overrides, for an ITB that is not in Docker.
adapter_for_itb() {  # [host-side URL]
  if [ $# -eq 0 ] && [ -n "${GAZELLE_SIM_ADAPTER_URL:-}" ]; then echo "$GAZELLE_SIM_ADAPTER_URL"; return; fi
  echo "${1:-$GAZELLE_SIM_ADAPTER}" | sed -E 's#//(127\.0\.0\.1|localhost)([:/]|$)#//host.docker.internal\2#'
}

# curl to the adapter, with the token of one of the bridge's two APIs when that token is in the environment:
#
#   adapter_curl messaging|interactions <curl arguments>
#
# BRIDGE_MESSAGING_TOKEN is for the GITB operations (the scripts call getModuleDefinition only; ITB sends its
# own header), BRIDGE_INTERACTIONS_TOKEN for /interactions. Unset or empty, which is the default, the request is
# the one curl makes without this function. The header reaches curl through a file descriptor and not on its
# command line, where the process list would show it; it is never printed. The Python reference adapter knows
# no token and ignores the header.
adapter_curl() {
  local token=""
  case "$1" in
    messaging)    token=${BRIDGE_MESSAGING_TOKEN:-} ;;
    interactions) token=${BRIDGE_INTERACTIONS_TOKEN:-} ;;
    *) echo "adapter_curl: messaging or interactions, not '$1'" >&2; return 2 ;;
  esac
  shift
  if [ -n "$token" ]; then
    curl -H @<(printf 'Authorization: Bearer %s\n' "$token") "$@"
  else
    curl "$@"
  fi
}

# Stop unless the adapter answers. The scripts start nothing: whoever starts the bridge knows its container
# or its PID.
require_adapter() {
  local code
  code=$(adapter_curl messaging -s -o /dev/null -w '%{http_code}' --max-time 5 "$GAZELLE_SIM_ADAPTER/getModuleDefinition" || true)
  [ "$code" = 200 ] && return 0
  if [ "$code" = 401 ]; then
    cat >&2 <<MSG
The adapter at $GAZELLE_SIM_ADAPTER refused GET /getModuleDefinition (401): it runs with a messaging token.
Set BRIDGE_MESSAGING_TOKEN to that token in this script's environment. Nothing was started.
MSG
    exit 2
  fi
  cat >&2 <<MSG
No adapter at $GAZELLE_SIM_ADAPTER (GET /getModuleDefinition answered ${code:-nothing}). Nothing was started.

Build the bridge with JDK 25 and start it as a container, from the repository's directory:

  mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install
  docker compose -f itb/docker-compose.bridge.yml up -d --build      # http://127.0.0.1:8161

or start the jar instead of the container:

  java -jar target/quarkus-app/quarkus-run.jar                       # http://127.0.0.1:8161

or name another adapter: GAZELLE_SIM_ADAPTER=http://127.0.0.1:8160 $0
MSG
  exit 2
}

# Stop if the adapter refuses this script at /interactions: a bridge that runs with an interactions token.
require_interactions() {
  local code
  code=$(adapter_curl interactions -s -o /dev/null -w '%{http_code}' --max-time 5 "$GAZELLE_SIM_ADAPTER/interactions" || true)
  [ "$code" = 401 ] || return 0
  cat >&2 <<MSG
The adapter at $GAZELLE_SIM_ADAPTER refused GET /interactions (401): it runs with an interactions token.
Set BRIDGE_INTERACTIONS_TOKEN to that token in this script's environment. Nothing was started.
MSG
  exit 2
}

# Stop unless a Simulation Service answers at this base URL.
require_simulator() {  # name  base-url  hint
  local code
  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$2/simulation/v1/sequences/checksum" || true)
  [ "$code" = 200 ] && return 0
  echo "No $1 at $2 (GET /simulation/v1/sequences/checksum answered ${code:-nothing}). Nothing was started. $3" >&2
  exit 2
}

# POST a JSON body (stdin) to ITB's REST API with the organisation's key; the answer on stdout.
itb_post() {  # path
  curl -sS -X POST "$ITB_URL/api/rest$1" -H "ITB-API-KEY: $ITB_ORG_KEY" -H "Content-Type: application/json" -d @-
}

itb_status() {  # session  [with reports: true|false]
  echo "{\"session\":[\"$1\"],\"withLogs\":true,\"withReports\":${2:-false}}" | itb_post /tests/status
}

# Start one test case and print its session id. Fails with ITB's answer when no session was created.
itb_start() {  # start-call JSON on stdin
  itb_post /tests/start | python3 -c '
import sys, json
text = sys.stdin.read()
try:
    print(json.loads(text)["createdSessions"][0]["session"])
except Exception:
    sys.exit("ITB did not start a session: " + text[:300])'
}

# Wait until a session has ended (status has an endTime); 1 if it has not after the given seconds.
itb_wait() {  # session  seconds
  local i end
  for ((i = 0; i < $2; i++)); do
    end=$(itb_status "$1" | python3 -c 'import sys, json; print(((json.load(sys.stdin).get("sessions") or [{}])[0]).get("endTime") or "")')
    [ -n "$end" ] && return 0
    sleep 1
  done
  return 1
}

# Print a finished session: the result next to the expected one, each step with its result, each report item
# with its level. Exit status 0 when the result is the expected one. With a fourth argument the first step
# that failed must have that description.
print_session() {  # label  session  expected  [description of the step expected to fail]
  itb_status "$2" true | python3 -c '
import sys, json, xml.etree.ElementTree as ET
label, expected, failing = sys.argv[1], sys.argv[2], sys.argv[3]
sessions = json.load(sys.stdin).get("sessions") or []
if not sessions:
    print("!!  %s: no such session, expected %s" % (label, expected)); sys.exit(1)
s = sessions[0]
result = s.get("result", "UNDEFINED")
ns = {"tr": "http://www.gitb.com/tr/v1/"}
lines, failed = [], None
for step in ET.fromstring(s["report"]).iter("{http://www.gitb.com/tr/v1/}step") if s.get("report") else []:
    report = step.find("tr:report", ns)
    description, outcome = step.findtext("tr:description", "", ns), report.findtext("tr:result", "", ns)
    if outcome == "FAILURE" and failed is None:
        failed = description
    lines.append("      %s -> %s" % (description, outcome))
    items = report.find("tr:reports", ns)
    for item in (items if items is not None else []):
        lines.append("        %-7s %s" % (item.tag.split("}")[1].upper(), item.findtext("tr:description", "", ns)[:300]))
at = bool(failed) and failed.endswith(failing)   # ITB prefixes the description with "Step <n>: "
ok = result == expected and (not failing or at)
note = "" if not failing or at else "; the first failed step is %r, expected %r" % (failed, failing)
print("%s %s: %s, expected %s%s (session %s)" % ("ok " if ok else "!! ", label, result, expected, note, s["session"]))
print("\n".join(lines))
for line in s.get("logs", []):
    if "INFO" in line or "ERROR" in line or "WARN" in line:
        print("      log: " + line[:160])
sys.exit(0 if ok else 1)
' "$1" "$3" "${4:-}"
}

# The expected result of a test case; EXPECT="name=RESULT ..." overrides (to see a script fail).
expected_result() {  # name  default
  local pair
  for pair in ${EXPECT:-}; do
    [ "${pair%%=*}" = "$1" ] && { echo "${pair#*=}"; return; }
  done
  echo "$2"
}
