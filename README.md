# gazelle-itb-bridge

Gazelle simulators as test services of the EU Interoperability Test Bed (ITB). An ITB test case sets up, resumes
and waits for a Gazelle Simulation Service API simulator through the bridge, and can delegate an `interact` step to
it, so that a script can complete over HTTP what ITB's REST API cannot. Later, possibly, Gazelle validators as ITB
validation services.

Quarkus 3.31.4, JDK 25. Status: phase 3, **the bridge is the adapter ITB uses by default**. The messaging half
(phase 1, change `add-simulation-messaging`, archived): setup, resume, the wait for the report, and the
SimulationReport as a GITB TAR, specified in
[openspec/specs/simulation-messaging/spec.md](openspec/specs/simulation-messaging/spec.md), with the reasons in
that change's [design.md](openspec/changes/archive/2026-11-28-add-simulation-messaging/design.md) (decisions
D1–D10, which the code comments cite). The interaction relay (phase 2, change `add-interaction-relay`, archived): a
delegated `interact` step is held, listed and completed over [`/interactions`](#the-interaction-relay), specified in
[openspec/specs/interaction-relay/spec.md](openspec/specs/interaction-relay/spec.md) with its
[design.md](openspec/changes/archive/2026-11-28-add-interaction-relay/design.md). The acceptance net (phase 3,
change `add-test-suite-and-switch`, archived): the test suite, the ITB setup and the scripts that run it are in
[`itb/`](#testing-against-itb), specified in [openspec/specs/acceptance-net/spec.md](openspec/specs/acceptance-net/spec.md)
with its [design.md](openspec/changes/archive/2026-11-28-add-test-suite-and-switch/design.md). How each phase did against ITB is in [acceptance.md](acceptance.md).

The bridge is a port of the Python adapter `gazelle-sim-adapter.py` in the private repository `maestro-tutorial`.
That adapter stays there, on port 8160, as a readable reference and to compare with; it is no longer what ITB
uses. Plan and phases: `gazelle-itb-bridge-plan.md` in the ahdis/gazelle workspace.

An ahdis learning project, not agreed with the ITB team or Kereval.

## Build and start

System `mvn` and JDK 25. The artifacts resolve from Maven Central (`eu.europa.ec.itb:gitb-types-model` 1.30.0) and
the public Gazelle Nexus (`net.ihe.gazelle:simulation-jaxrs-api` 0.3.0), without credentials.

```bash
export JAVA_HOME=/opt/homebrew/Cellar/openjdk/25/libexec/openjdk.jdk/Contents/Home
mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install   # with the tests
$JAVA_HOME/bin/java -jar target/quarkus-app/quarkus-run.jar                      # http://127.0.0.1:8161
curl -s http://127.0.0.1:8161/getModuleDefinition
```

The tests need neither ITB nor a simulator: they play ITB against the bridge, with a stub simulator and a stub of
ITB's callback, and check the bridge's JSON against ITB's OpenAPI documents (`gitb-types-specs`).

## Testing against ITB

[itb/README.md](itb/README.md) has all of it: an ITB 1.30.0 from `itb/docker-compose.yml`, `itb/setup-itb.sh` for a
fresh instance or `itb/deploy-suite.sh` for one that exists, the test suite `gazelleSim`
(`itb/testsuite/gazelle-sim/`), and the runs, each of which knows its expected results and exits non-zero when one
differs. With the bridge and the public Hello Gazelle simulator started:

```bash
docker compose -f itb/docker-compose.yml up -d && itb/setup-itb.sh
TEST_CASES=helloGazelle itb/run-gazelle-sim.sh       # ok  helloGazelle: SUCCESS, expected SUCCESS
SKIP_IUA=1 itb/run-net.sh bridge                     # everything that needs no private simulator
```

Three test cases need the ch-iua simulator, which is not public; `SKIP_IUA=1` leaves them out. `itb/use-adapter.sh
bridge | python | <url>` points ITB at an adapter, and `itb/run-net.sh` writes a summary per adapter to compare
with `diff`. `itb/check-public.sh` is run before every commit.

## Who reaches what

```
ITB (gitb-srv) --GITB REST messaging--> bridge --Simulation Service API--> simulator
ITB <--notifyForMessage (TAR)---------- bridge <--SimulationReport-------- simulator
```

- **ITB to the bridge**: the handler address of the test case's `send` and `receive` steps, the bare address of
  the bridge (the operations are served at the root path). From ITB in Docker: `http://host.docker.internal:8161`.
  In the test suite that is the domain parameter `GazelleSimAdapter`, which `itb/deploy-suite.sh` and
  `itb/use-adapter.sh` set.
- **The bridge to ITB**: `POST {Gitb-Reply-To}/notifyForMessage`, the address ITB sent with `initiate`.
- **The bridge to a simulator**: the input `simulator` of the `send` step, e.g. `http://127.0.0.1:8081`.
- **A simulator to the bridge**: the callback `<bridge.public-url>/simulation/v1/report?session=<id>` the bridge
  hands it with the setup. `bridge.public-url` must be an address the simulator can reach.

**A bridge in a container** cannot reach the host's loopback as `127.0.0.1`: there that is the container itself.
The addresses it is given do name the host's loopback, though: ITB's simulator parameters
(`http://127.0.0.1:8081`) and ITB's `Gitb-Reply-To` (`http://localhost:8080/itbsrv/api/gitb`). With
`bridge.loopback-host` set (`BRIDGE_LOOPBACK_HOST=host.docker.internal` in
[itb/docker-compose.bridge.yml](itb/docker-compose.bridge.yml)), the bridge sends every request of its own whose
host is `127.0.0.1`, `localhost` or `[::1]` to that host instead, with scheme, port, path and query as they were, and
logs the address it calls. That is the simulator's setup and resume and `notifyForMessage`, and nothing else: what
the bridge passes on stays as it is, so the callback URL (`bridge.public-url`) and a simulation parameter such as
`http://127.0.0.1:8649/fhir` still name the loopback of the host, where the simulator runs and calls them. The test
suite, ITB's parameters and the run scripts are therefore the same for the jar, the container and the Python
adapter. Unset, which is the default, every URL is called as it is.

Inputs of a `send` step: `simulator`, `operation` (`setup`, the default, or `resume`), `sequenceId` (setup),
`simulationId` (resume), `timeoutSeconds` (setup, 120 by default); every other input becomes a simulation parameter,
typed `FILE` (a binary input), `BOOLEAN` or `TEXT`. Its outputs: `httpStatus`, `outcome` (`SwitchToExecution` or
`AdditionalInstructions`), `simulationId`, `instruction`. A `receive` step gets the report: `result` (as the
simulator reported it), `sequenceId` and `report` (the SimulationReport JSON). A delegated `interact` step gets
`completed`.

## The interaction relay

ITB's REST API cannot complete an `interact` step. A test case can hand the step to the bridge instead
(`handlerEnabled`, with the bridge as `handler` and an input `interaction` in its `handlerConfig`): ITB sends it as a
`receive`, the bridge holds it as a pending interaction, and whoever stands in for the person lists and completes it.
[`itb/run-iua-person.sh`](itb/run-iua-person.sh) does that for the test case `iuaHcpTokenPerson`, at the bridge by
default (`GAZELLE_SIM_ADAPTER` names another adapter).

```bash
curl -s 'http://127.0.0.1:8161/interactions'                       # all pending interactions, [] when none
curl -s 'http://127.0.0.1:8161/interactions?itbSession=<ITB session>'
curl -s -X POST 'http://127.0.0.1:8161/interactions/<id>' -d '{}'  # {} ; ITB's step goes on
```

- `GET /interactions[?itbSession=<id>]` answers `200` with a JSON array in order of arrival. Each element has `id`,
  `since` (UTC, ISO 8601) and the step's `handlerConfig` inputs as strings: `interaction`, `itbSession`,
  `instruction` and any other. `itbSession` filters by the input of that name; empty or absent lists all.
- `POST /interactions/{id}` completes one. The body is a JSON object with the answers for the step's `request`s by
  name, `{}` or nothing at all when there are none. Any `Content-Type` is taken, so `curl -d` works as it is. The
  answer is `200` with `{}`; ITB is then notified (`notifyForMessage` for the held `receive`) with a TAR whose
  context has the answers and `completed` = `true`. A test case reads that as `$<step id>{completed}` if the step
  has a `request name="completed"`.
- An id that is not pending, because it was completed, its session was finalized or it never existed, gets `404`
  with `{"error": "no such pending interaction"}`. An interaction is completed at most once.
- A pending interaction goes with its session: ITB ends the step on the step's `timeout` without telling the
  bridge, and the `finalize` that follows drops it. The bridge has no timeout of its own, and pending interactions
  are in memory.

Where a caller used to the Python adapter gets something else:

- **A body that is not a JSON object** (`oops`, `[]`, `"text"`) is refused with `400` and `{"error": "…"}`, and the
  interaction stays pending. The Python adapter completes the step with no answers. A completion cannot be
  repeated, so a body the caller got wrong does not use it up.
- **Answers that are not strings** are passed as their JSON text: `true`, `2`, `{"a":1}`. The Python adapter passes
  Python's `True`, `2`, `{'a': 1}`. `null` is the empty string in both.
- **A posted `completed`** is left out: the bridge's own `completed` = `true` is the only one. The Python adapter
  sends both.

**No authentication.** Whoever reaches the port can read every pending instruction and complete any pending step:
`GET /interactions` hands out the ids. That is acceptable on loopback, which is the default bind address, and not on
a network; a `quarkus.http.host` other than loopback exposes it, and the GITB operations and the simulator callback
with it. Authentication is planned with hosting (phase 4).

## Configuration

`src/main/resources/application.properties`; override with `-D<key>=<value>` or an environment variable.

| Key | Default | |
|---|---|---|
| `quarkus.http.host` | `127.0.0.1` | bind address; there is no authentication on either API, so loopback by default |
| `quarkus.http.port` | `8161` | |
| `bridge.public-url` | `http://127.0.0.1:${quarkus.http.port}` | how a simulator reaches the bridge for its callback; a trailing `/` is removed |
| `bridge.loopback-host` | none | for a bridge in a container: the host at which the bridge's own calls to `127.0.0.1`, `localhost` or `[::1]` are made instead (simulator setup and resume, `notifyForMessage`); what is passed on (callback URL, simulation parameters) is not rewritten. Unset: every URL as it is |
| `bridge.default-timeout-seconds` | `120` | `timeoutSeconds` of a setup whose step gives none |
| `bridge.simulator.request-timeout` | `30s` | how long a simulator may take to answer setup or resume |
| `bridge.notify-delay` | `500ms` | `notifyForMessage` is sent this long after a receive and a report were paired |

`-Dquarkus.log.category.\"ch.ahdis.gazelle.itbbridge.reports\".level=DEBUG` logs every report body as it arrives.
Sessions and their pending interactions are in memory.

## Working with OpenSpec

Changes are specified before they are built, with [OpenSpec](https://openspec.dev): `openspec/config.yaml` holds the
project context and rules, `openspec/specs/` the current capabilities, `openspec/changes/` the work in progress.

```
/opsx:propose <change-name>   # proposal, design, delta specs, tasks
/opsx:apply <change-name>     # implement the tasks
/opsx:archive <change-name>   # merge the delta specs into openspec/specs/
```

`openspec validate --strict` checks a change. The commands are in `.claude/commands/opsx/` and are picked up by
Claude Code started in this directory.

## License

Apache License 2.0, see [LICENSE](LICENSE).
