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
# ch-iua client simulator (C): plays an Authorization Client and grades an Authorization Server
# (repository ch-iua-simulator, private, client-simulator/)
IUA_CLIENT_SIMULATOR_URL=${IUA_CLIENT_SIMULATOR_URL:-http://127.0.0.1:8103}
# ch-iua resource-server checker (D): mints tokens and grades a Resource Server
# (ch-iua-simulator, resource-server-checker/)
IUA_RS_CHECKER_URL=${IUA_RS_CHECKER_URL:-http://127.0.0.1:8104}
# ch-oidc RP simulator: plays a relying party and grades an identity provider
# (repository ch-oidc-simulator, private, rp-simulator/)
OIDC_RP_SIMULATOR_URL=${OIDC_RP_SIMULATOR_URL:-http://127.0.0.1:8092}
# ch-oidc IdP simulator: a facade in front of the test realm that grades a relying party
# (ch-oidc-simulator, idp-simulator/); it needs the realm in the facade mode
OIDC_IDP_SIMULATOR_URL=${OIDC_IDP_SIMULATOR_URL:-http://127.0.0.1:8093}
for _v in IUA_CLIENT_SIMULATOR_URL IUA_RS_CHECKER_URL OIDC_RP_SIMULATOR_URL OIDC_IDP_SIMULATOR_URL; do
  printf -v "$_v" '%s' "${!_v%/}"
done
unset _v

# The reference systems under test of the new runs, and the realm whose mode they depend on. Not domain
# parameters: the run scripts give them to the test cases as inputs and check that they answer.
# The ch-oidc test realm (ch-oidc-simulator, realm/start.sh): the identity provider of the ch-iua simulators and
# the system under test of run-oidc-idp.sh. Its mode is read from its discovery document (require_realm).
OIDC_REALM_URL=${OIDC_REALM_URL:-http://127.0.0.1:8091/realms/ch-openid-connect}
OIDC_REALM_URL=${OIDC_REALM_URL%/}
# run-iua-as.sh: the metadata of the ch-iua reference Authorization Server (A) (ch-iua-simulator,
# reference-as/start.sh --self-test), and whether (C) grades it as its own reference (self_test)
IUA_AS_METADATA_URL=${IUA_AS_METADATA_URL:-http://127.0.0.1:8101/.well-known/oauth-authorization-server}
IUA_AS_SELF_TEST=${IUA_AS_SELF_TEST:-true}
# ... and the resource (C) requests the token for, which the Authorization Server must know; (A) accepts this one
IUA_AS_RESOURCE=${IUA_AS_RESOURCE:-http://127.0.0.1:8104/fhir}
# run-iua-rs.sh: the FHIR base URL of the ch-iua reference Resource Server (ch-iua-simulator,
# reference-rs/start.sh), the checker's tenant it trusts, and whether it holds the reference fixture
IUA_RS_BASE_URL=${IUA_RS_BASE_URL:-http://127.0.0.1:8105/fhir}
IUA_RS_ISSUER_NAME=${IUA_RS_ISSUER_NAME:-reference}
IUA_RS_FIXTURE_LOADED=${IUA_RS_FIXTURE_LOADED:-true}
# run-oidc-rp.sh: the relying party under test, by default the stand-in relying party of ch-oidc-simulator
# (IdpStandInLiveTest). The JWKS URL is as the realm's Keycloak, in Docker, reaches it.
OIDC_RP_CLIENT_ID=${OIDC_RP_CLIENT_ID:-ch-oidc-vendor-rp}
OIDC_RP_REDIRECT_URI=${OIDC_RP_REDIRECT_URI:-http://127.0.0.1:8094/callback}
OIDC_RP_JWKS_URI=${OIDC_RP_JWKS_URI:-http://host.docker.internal:8094/jwks.json}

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

# Stop unless something answers at this URL. Any HTTP answer counts: the check is that a system is there, not
# that it is right.
require_url() {  # what  url  hint
  local code
  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$2" || true)
  [ -n "$code" ] && [ "$code" != 000 ] && return 0
  echo "No $1 at $2 (no answer). Nothing was started. $3" >&2
  exit 2
}

# The mode of the ch-oidc test realm at OIDC_REALM_URL: "default" when the issuer of its discovery document is
# the realm's own address, "facade" otherwise (the issuer is then the ch-oidc IdP simulator's). Prints the mode
# and the issuer; prints nothing and returns 1 when the realm does not answer with a discovery document.
realm_mode() {
  curl -s --max-time 5 "$OIDC_REALM_URL/.well-known/openid-configuration" | python3 -c '
import sys, json
try:
    issuer = json.load(sys.stdin)["issuer"]
except Exception:
    sys.exit(1)
print("default" if issuer.rstrip("/") == sys.argv[1] else "facade", issuer)' "$OIDC_REALM_URL"
}

# Stop unless the realm is in the mode a script needs. The realm is a shared service and a switch restarts its
# container, so no script switches it: the message names the command, in ch-oidc-simulator, for its operator.
require_realm() {  # default|facade
  local found issuer command
  case "$1" in
    default) command="realm/start.sh" ;;
    facade)  command="realm/start.sh --facade" ;;
    *) echo "require_realm: default or facade, not '$1'" >&2; exit 2 ;;
  esac
  read -r found issuer < <(realm_mode) || true
  if [ -z "${found:-}" ]; then
    echo "No ch-oidc realm at $OIDC_REALM_URL (no discovery document; OIDC_REALM_URL sets the address). Nothing was started." >&2
    echo "$0 needs it in the $1 mode: $command, in ch-oidc-simulator (private)." >&2
    exit 2
  fi
  [ "$found" = "$1" ] && return 0
  cat >&2 <<MSG
The ch-oidc realm at $OIDC_REALM_URL is in the $found mode (its issuer is $issuer), and $0 needs the $1 mode.
Nothing was started. The realm's operator switches it with: $command, in ch-oidc-simulator. No script does:
the realm is shared, and a switch restarts it.
MSG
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

# The start call of one test case, as JSON on stdout, with its inputs given as name=value arguments. Built with
# json.dumps, so that a URL or a password is never part of a shell string or of a here-document. The values true
# and false become boolean inputs, every other value a string. name@VARIABLE instead of name=value takes the
# value from that environment variable, which must be exported: a secret is then on no command line, where the
# process list would show it.
itb_start_json() {  # test-case  wait-ms (0: do not wait)  name=value | name@VARIABLE ...
  python3 -c '
import json, os, sys
system, actor, test_case, wait = sys.argv[1:5]
inputs = []
for pair in sys.argv[5:]:
    name, _, value = pair.partition("=")
    if "@" in name:
        name, _, variable = name.partition("@")
        value = os.environ[variable]
    entry = {"name": name, "value": value, "embeddingMethod": "STRING"}
    if value in ("true", "false"):
        entry["type"] = "boolean"
    inputs.append({"input": entry})
call = {"system": system, "actor": actor, "testCase": [test_case], "waitForCompletion": int(wait) > 0}
if int(wait) > 0:
    call["maximumWaitTime"] = int(wait)
if inputs:
    call["inputMapping"] = inputs
print(json.dumps(call))' "$ITB_SYSTEM" "$ITB_ACTOR" "$@"
}

# Start one test case with inputs and print its session id.
itb_start_with() {  # test-case  wait-ms  name=value | name@VARIABLE ...
  itb_start_json "$@" | itb_start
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

# EXPECT_PROGRESS=1 (capability progress-events): count the entries of ITB's session log that a simulator's
# progress events became, "[<time>] <LEVEL> - [<label>] ..."; ITB's own never begin with a bracket after the
# level. Prints the count and the entries; exits non-zero when there is none, even if the test case ended as
# expected. Without the variable it does nothing.
expect_progress() {  # session
  [ -n "${EXPECT_PROGRESS:-}" ] || return 0
  itb_status "$1" | python3 -c '
import sys, json, re
sessions = json.load(sys.stdin).get("sessions") or [{}]
entry = re.compile(r"^\[[^\]]*\]\s+[A-Z]+\s+-\s+(\[[^\]]+\] .*)$")
found = [m.group(1) for line in "\n".join(sessions[0].get("logs", [])).split("\n") for m in [entry.match(line)] if m]
print("progress entries in the session log: %d" % len(found))
for line in found:
    print("  progress: " + line[:200])
sys.exit(0 if found else 1)' || { echo "NOT as expected: the session log has no progress entry (EXPECT_PROGRESS=1)" >&2; exit 1; }
}
