#!/bin/bash
# Start the Gazelle mCSD FHIR simulator for the mcsdDirectory test case: one process, port 8648, root path
# /mcsd-simulator. It is public; clone and build it once with a JDK 21:
#
#   git clone https://gitlab.inria.fr/gazelle/public/simulation/mcsd-fhir-simulators.git
#   cd mcsd-fhir-simulators
#   JAVA_HOME=<jdk21> mvn -B -DskipTests -Dquarkus.container-image.build=false install
#
#   MCSD_HOME=/path/to/mcsd-fhir-simulators JAVA_HOME=<jdk21> itb/simulators/start-mcsd-simulator.sh
#
# Four settings are overridden for a local run; all are deployment configuration, nothing is patched:
#
#   mcsd.server.base.url        the address the simulator hands out. Ships as http://localhost/... (port 80,
#                               behind a reverse proxy).
#   mcsd.client.iua.endpoint    where it fetches the IUA access token it puts on every ITI-130 request. Ships
#                               pointing at a public IUA simulator; here the Directory stub answers it
#                               (mcsd-directory-sut.py on MCSD_SUT_PORT), so that a run stays local.
#                               MCSD_IUA_ENDPOINT overrides.
#   resources.summary.path      an index of directories with the ITI-90 resource pool. It is read at startup
#                               and the process exits if a listed directory is missing, so this script writes
#                               the index and the (empty) directories under MCSD_WORK. ITI-130 does not use them.
#   mcsd.server.validation.*    off. Enabled, every received message goes to a validation gateway that is not
#                               part of this setup.
#
# Stop it by the PID this script prints.
set -u

if [ -z "${MCSD_HOME:-}" ]; then
  sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//' >&2
  echo >&2; echo "MCSD_HOME is not set: the directory of the built mcsd-fhir-simulators checkout." >&2
  exit 1
fi
JAVA_HOME=${MCSD_JAVA_HOME:-${JAVA_HOME:-}}
JAVA=${JAVA_HOME:+$JAVA_HOME/bin/}java
command -v "$JAVA" >/dev/null || { echo "no java at '$JAVA': set JAVA_HOME or MCSD_JAVA_HOME to a JDK 21" >&2; exit 1; }

PORT=${MCSD_PORT:-8648}
SUT_PORT=${MCSD_SUT_PORT:-8649}
IUA_ENDPOINT=${MCSD_IUA_ENDPOINT:-http://127.0.0.1:$SUT_PORT/iua}
WORK=${MCSD_WORK:-/tmp/mcsd-simulator}
LOG=${MCSD_LOG:-$WORK/mcsd-simulator.log}
JAR="$MCSD_HOME/mcsd-fhir-simulators-infrastructure/target/quarkus-app/quarkus-run.jar"

if [ ! -f "$JAR" ]; then
  echo "not built: $JAR" >&2
  echo "  (cd \"$MCSD_HOME\" && mvn -B -DskipTests -Dquarkus.container-image.build=false install)   # JDK 21" >&2
  exit 1
fi

# The ITI-90 resource pool: an index and one directory per resource type. Empty is enough.
mkdir -p "$WORK"
{
  printf '[\n'
  sep=""
  for pair in Organization:organizations OrganizationAffiliation:organizationAffiliations \
              Endpoint:endpoints HealthcareService:healthcareServices Location:locations \
              Practitioner:practitioners PractitionerRole:practitionerRoles ValueSet:valueSets; do
    mkdir -p "$WORK/${pair#*:}"
    printf '%s  {"resourceType": "%s", "resourcesDirectory": "%s"}' "$sep" "${pair%%:*}" "$WORK/${pair#*:}"
    sep=$',\n'
  done
  printf '\n]\n'
} > "$WORK/resourcesSummary.json"

# From the jar's own directory: Quarkus reads ./config/application.properties relative to the working
# directory, and would take another application's configuration from the directory this was started in.
cd "$(dirname "$JAR")" || exit 1
nohup "$JAVA" \
  -Dquarkus.http.host=127.0.0.1 \
  -Dquarkus.http.port="$PORT" \
  -Dmcsd.server.base.url="http://127.0.0.1:$PORT/mcsd-simulator/fhir" \
  -Dmcsd.client.iua.endpoint="$IUA_ENDPOINT" \
  -Dresources.summary.path="$WORK/resourcesSummary.json" \
  -Dmcsd.server.validation.enabled=false \
  -Dmcsd.server.validation.http.enabled=false \
  -Dgzl.service.registry.enabled=false \
  -Dgzl.m2m.registration.startup.enabled=false \
  -Dmcsd.keystore.path=unused -Dmcsd.keystore.password=unused \
  -Dmcsd.truststore.path=unused -Dmcsd.truststore.password=unused \
  -jar quarkus-run.jar > "$LOG" 2>&1 &
PID=$!
echo "mcsd-fhir-simulators on $PORT (pid $PID, log $LOG); IUA token endpoint $IUA_ENDPOINT/token"

checksum=""
for _ in $(seq 1 30); do
  sleep 1
  checksum=$(curl -s --max-time 2 "http://127.0.0.1:$PORT/mcsd-simulator/simulation/v1/sequences/checksum")
  [ -n "$checksum" ] && break
done
[ -n "$checksum" ] || { echo "it did not come up: see $LOG" >&2; exit 1; }
echo "up: sequences checksum $checksum. The Directory it drives:  itb/simulators/mcsd-directory-sut.py &   # $SUT_PORT"
echo "stop it with:  kill $PID"
