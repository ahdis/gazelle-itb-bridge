#!/bin/bash
# Bring a fresh ITB, started from docker-compose.yml in this directory, to the state the run scripts expect:
# a domain, a community with the automation API enabled, a specification, the actor of the system under test,
# an organisation, a system, the test suite gazelleSim with its domain parameters (deploy-suite.sh) and the
# conformance statement.
#
#   docker compose -f itb/docker-compose.yml up -d
#   itb/setup-itb.sh
#
# For other ports give the same variables to both:
#   ITB_UI_PORT=9100 ITB_SRV_PORT=8180 docker compose -f itb/docker-compose.yml up -d
#   ITB_UI_PORT=9100 ITB_SRV_PORT=8180 itb/setup-itb.sh
#
# Every object gets a fixed API key (env.sh), so the run scripts need no configuration. ITB takes a requested
# key only when it is free, so this is for a fresh instance: the script stops, and changes nothing, when the
# specification exists already. On an instance that is set up, use deploy-suite.sh.
#
# It creates no users. The vendor account of the UI walkthrough is made in the user interface (README.md).
set -euo pipefail

if [ -z "${ITB_URL:-}" ] && [ -n "${ITB_UI_PORT:-}" ]; then export ITB_URL="http://localhost:$ITB_UI_PORT"; fi
. "$(dirname "$0")/env.sh"
MASTER=${ITB_MASTER_KEY:-gazelle-itb-bridge-local-key}
compose() { docker compose -f "$ITB_DIR/docker-compose.yml" "$@"; }

call() {  # method path key [body]
  local out code
  out=$(curl -sS -X "$1" "$ITB_URL/api/rest$2" -H "ITB-API-KEY: $3" -H "Content-Type: application/json" \
        ${4:+-d "$4"} -w $'\n%{http_code}')
  code=$(printf '%s' "$out" | tail -1)
  printf '%-34s -> %s %s\n' "$1 $2" "$code" "$(printf '%s' "$out" | sed '$d' | cut -c1-200)"
  case "$code" in 2*) return 0;; *) echo "FAILED" >&2; return 1;; esac
}

wait_for_itb() {  # seconds: until the REST API answers
  local i
  printf 'waiting for ITB at %s ' "$ITB_URL"
  for ((i = 0; i < $1; i += 5)); do
    [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$ITB_URL/api/rest" || true)" = 200 ] && { echo " ready"; return 0; }
    printf '.'; sleep 5
  done
  echo " no answer" >&2; return 1
}

wait_for_itb 300
if [ "$(curl -s -o /dev/null -w '%{http_code}' "$ITB_URL/api/rest/specification/$ITB_SPECIFICATION" -H "ITB-API-KEY: $ITB_COMMUNITY_KEY")" = 200 ]; then
  echo "The specification $ITB_SPECIFICATION exists at $ITB_URL: this instance is set up already. Nothing was changed." >&2
  echo "To deploy the suite and the parameters again: $ITB_DIR/deploy-suite.sh" >&2
  exit 1
fi

echo "== domain and community (master key) =="
call PUT /domain "$MASTER" \
  "{\"shortName\":\"Gazelle\",\"fullName\":\"Gazelle simulators\",\"apiKey\":\"$ITB_DOMAIN_KEY\"}"
call PUT /community "$MASTER" \
  "{\"shortName\":\"Gazelle\",\"fullName\":\"Gazelle simulators community\",\"domain\":\"$ITB_DOMAIN_KEY\",\"apiKey\":\"$ITB_COMMUNITY_KEY\"}"

echo "== specification and actor (community key) =="
call PUT /specification "$ITB_COMMUNITY_KEY" \
  "{\"shortName\":\"GazelleSim\",\"fullName\":\"Gazelle simulators from ITB\",\"domain\":\"$ITB_DOMAIN_KEY\",\"apiKey\":\"$ITB_SPECIFICATION\"}"
# The identifier must be the actor id in testSuite.xml (MaestroSUT, kept from the suite's first home):
# otherwise the deploy creates a second actor with a generated key.
call PUT /actor "$ITB_COMMUNITY_KEY" \
  "{\"identifier\":\"MaestroSUT\",\"name\":\"System under test\",\"specification\":\"$ITB_SPECIFICATION\",\"default\":true,\"apiKey\":\"$ITB_ACTOR\"}"

echo "== organisation and system (community key) =="
call PUT /organisation "$ITB_COMMUNITY_KEY" \
  "{\"shortName\":\"Gazelle\",\"fullName\":\"Gazelle test organisation\",\"apiKey\":\"$ITB_ORG_KEY\"}"
call PUT /system "$ITB_COMMUNITY_KEY" \
  "{\"shortName\":\"SUT\",\"fullName\":\"System under test\",\"organisation\":\"$ITB_ORG_KEY\",\"apiKey\":\"$ITB_SYSTEM\"}"

# Starting tests over the REST API is allowed per community, off by default, and not settable over the API:
# the supported way is the checkbox "Allow automation API usage" in the community's settings. For a scripted
# setup the flag is written to the database, and gitb-ui restarted so that it reads it.
echo "== allow the automation API for the community (database write, then a restart of gitb-ui) =="
flag=$(compose exec -T gitb-mysql sh -c "mysql -N -u root -p\"\$MYSQL_ROOT_PASSWORD\" -e \
  'UPDATE gitb.communities SET allow_automation_api=1 WHERE api_key=\"$ITB_COMMUNITY_KEY\";
   SELECT allow_automation_api FROM gitb.communities WHERE api_key=\"$ITB_COMMUNITY_KEY\";'" 2>/dev/null | tr -d '\r\n ')
[ "$flag" = 1 ] || { echo "the community was not updated (read back: '$flag')" >&2; exit 1; }
compose restart gitb-ui >/dev/null 2>&1
sleep 5
wait_for_itb 300

"$ITB_DIR/deploy-suite.sh"

echo "== conformance statement: system x actor (organisation key) =="
call PUT "/conformance/$ITB_SYSTEM/$ITB_ACTOR" "$ITB_ORG_KEY"

cat <<EOF

Done: $ITB_URL is set up. Start the bridge and a simulator, then for example
  ITB_URL=$ITB_URL TEST_CASES=helloGazelle $ITB_DIR/run-gazelle-sim.sh
EOF
