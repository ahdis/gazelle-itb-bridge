# gazelle-itb-bridge

Gazelle simulators as test services of the EU Interoperability Test Bed (ITB). An ITB test case sets up, resumes
and waits for a Gazelle Simulation Service API simulator through the bridge, and can delegate an `interact` step to
it, so that a script can complete over HTTP what ITB's REST API cannot. Later, possibly, Gazelle validators as ITB
validation services.

Quarkus 3.31.4, JDK 25. Status: phase 5, **the bridge is the adapter ITB uses by default, and runs as a container;
the jar is the alternative without Docker**. The messaging half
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
with its [design.md](openspec/changes/archive/2026-11-28-add-test-suite-and-switch/design.md). The container
(phase 4, change `add-container`, archived): an image and a compose file, [health endpoints](#health),
[sessions that survive a restart](#sessions-over-a-restart) and [optional tokens](#authentication), specified in
[openspec/specs/container-deployment/spec.md](openspec/specs/container-deployment/spec.md),
[openspec/specs/session-persistence/spec.md](openspec/specs/session-persistence/spec.md) and
[openspec/specs/api-authentication/spec.md](openspec/specs/api-authentication/spec.md) with its
[design.md](openspec/changes/archive/2026-11-29-add-container/design.md). Progress events
(phase 5, change `add-progress-events`, archived): what a simulator observes while a simulation runs, shown in
[ITB's session log](#progress-events) as it happens, specified in
[openspec/specs/progress-events/spec.md](openspec/specs/progress-events/spec.md) with its
[design.md](openspec/changes/archive/2026-12-01-add-progress-events/design.md). How each phase did against ITB is in
[acceptance.md](acceptance.md).

The bridge is a port of the Python adapter `gazelle-sim-adapter.py` in the private repository `maestro-tutorial`.
That adapter stays there, on port 8160, as a readable reference and to compare with; it is no longer what ITB
uses. Plan and phases: `gazelle-itb-bridge-plan.md` in the ahdis/gazelle workspace.

An ahdis learning project, not agreed with the ITB team or Kereval.

## Build and start

System `mvn` and JDK 25 build it. The artifacts resolve from Maven Central (`eu.europa.ec.itb:gitb-types-model`
1.30.0) and the public Gazelle Nexus (`net.ihe.gazelle:simulation-jaxrs-api` 0.3.0), without credentials.

```bash
export JAVA_HOME=/opt/homebrew/Cellar/openjdk/25/libexec/openjdk.jdk/Contents/Home
mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install   # with the tests
```

The tests need neither ITB nor a simulator nor Docker: they play ITB against the bridge, with a stub simulator and
a stub of ITB's callback, and check the bridge's JSON against ITB's OpenAPI documents (`gitb-types-specs`).

**As a container** (Docker with compose), the default on 8161, from the output of that build:

```bash
docker compose -f itb/docker-compose.bridge.yml up -d --build      # http://127.0.0.1:8161
curl -s http://127.0.0.1:8161/getModuleDefinition
curl -s http://127.0.0.1:8161/q/health/ready
docker compose -f itb/docker-compose.bridge.yml down               # add -v to drop the sessions
```

The image is built by [src/main/docker/Dockerfile.jvm](src/main/docker/Dockerfile.jvm) over `target/quarkus-app`,
on the public base image `registry.access.redhat.com/ubi9/openjdk-25-runtime` (JDK 25, uid 185, no registry
login). Its name is `ghcr.io/ahdis/gazelle-itb-bridge:<Maven version>`, which says where it would be published:
nothing is pushed, and there is no CI workflow. The Maven build never builds an image, with or without
`-Dquarkus.container-image.build=false`: `pom.xml` has no container-image extension.

[itb/docker-compose.bridge.yml](itb/docker-compose.bridge.yml) is a compose project of its own
(`gazelle-itb-bridge-adapter`), so starting, rebuilding or removing the bridge touches no container or volume of an
ITB. It publishes the port on the host's loopback only, keeps the sessions in a volume, sets the
[loopback host](#who-reaches-what) and passes the two [tokens](#authentication) through from the environment.

| Variable of the compose command | Default | |
|---|---|---|
| `BRIDGE_PORT` | `8161` | the host port, on `127.0.0.1`; also the port of the callback URL handed to a simulator |
| `COMPOSE_PROJECT_NAME` | `gazelle-itb-bridge-adapter` | another name for a second bridge; the container is `<project>-bridge-1` |
| `BRIDGE_TAG` | `0.1.0-SNAPSHOT` | the image tag |
| `BRIDGE_INTERACTIONS_TOKEN`, `BRIDGE_MESSAGING_TOKEN` | empty | the [tokens](#authentication); empty is no authentication |

A second bridge next to one that holds 8161:
`COMPOSE_PROJECT_NAME=gazelle-itb-bridge-second BRIDGE_PORT=8162 docker compose -f itb/docker-compose.bridge.yml up -d`,
and `itb/use-adapter.sh http://127.0.0.1:8162` to point ITB at it.

**As a jar**, the alternative without Docker:

```bash
$JAVA_HOME/bin/java -jar target/quarkus-app/quarkus-run.jar                      # http://127.0.0.1:8161
```

The jar and the container are the same application with other defaults: the jar listens on `127.0.0.1` and keeps
its sessions in memory; the container listens on all its interfaces behind a port published on the host's loopback,
keeps its sessions in a volume, and calls the host for loopback addresses. Only one of them can hold 8161, which
is the container's by default: stop it (`docker compose -f itb/docker-compose.bridge.yml stop`) before starting the
jar there. The container comes back after a reboot (`restart: unless-stopped`): if the jar cannot bind, look for
the container.

**Linux is not verified.** The container was run on Docker Desktop for macOS, where `host.docker.internal` reaches
whatever the host has bound to `127.0.0.1`. On Linux that name is the Docker bridge's address, from which a
simulator bound to `127.0.0.1` is not reachable, nor a port published on `127.0.0.1`. Run the jar there, or the
container with host networking, until somebody has tested it.

## Testing against ITB

[itb/README.md](itb/README.md) has all of it: an ITB 1.30.0 from `itb/docker-compose.yml`, `itb/setup-itb.sh` for a
fresh instance or `itb/deploy-suite.sh` for one that exists, the test suite `gazelleSim`
(`itb/testsuite/gazelle-sim/`), and the runs, each of which knows its expected results and exits non-zero when one
differs. With the bridge and the public Hello Gazelle simulator started:

```bash
docker compose -f itb/docker-compose.yml up -d && itb/setup-itb.sh
TEST_CASES=helloGazelle itb/run-gazelle-sim.sh       # ok  helloGazelle: SUCCESS, expected SUCCESS
SKIP_IUA=1 SKIP_OIDC=1 itb/run-net.sh bridge         # everything that needs no private simulator
```

The suite's nine test cases:

| Test case | Simulator | System under test | Who acts |
|---|---|---|---|
| `helloGazelle`, `helloGazelleUnknownSequence` | Hello Gazelle (public) | none | nobody |
| `mcsdDirectory` | Gazelle mCSD (public) | an mCSD Directory | nobody |
| `iuaHcpTokenSelfTest` | ch-iua (B) | (B)'s own reference client | nobody |
| `iuaHcpTokenPerson` | ch-iua (B) | an Authorization Client | a person runs the client |
| `iuaAsHcpBasicToken` | ch-iua client simulator (C) | an Authorization Server | nobody |
| `iuaRsAcceptsValidTokens` | ch-iua resource-server checker (D) | a Resource Server | nobody |
| `oidcIdpCodeFlow` | ch-oidc RP simulator | an identity provider | nobody (form login) |
| `oidcRpCodeFlowPerson` | ch-oidc IdP simulator | a relying party | a person logs in at the relying party |

The last four ask for the system under test in a dialog. The ch-iua and ch-oidc simulators are not public:
`SKIP_IUA=1` and `SKIP_OIDC=1` leave their test cases out. The net runs in two parts, because the ch-oidc realm
has two modes: `itb/run-net.sh <label>` for everything but `oidcRpCodeFlowPerson`, `REALM=facade itb/run-net.sh
<label>` for that one. `itb/use-adapter.sh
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
- **The bridge to ITB**: `POST {Gitb-Reply-To}/notifyForMessage`, the address ITB sent with `initiate`, and
  `POST {Gitb-Reply-To}/log` for [progress events](#progress-events).
- **The bridge to a simulator**: the input `simulator` of the `send` step, e.g. `http://127.0.0.1:8081`: setup and
  resume, and before each setup `GET /simulation/v1/sequences`.
- **A simulator to the bridge**: the callback `<bridge.public-url>/simulation/v1/report?session=<id>` the bridge
  hands it with the setup, and `<bridge.public-url>/simulation/v1/progress?session=<id>` if its sequence declares
  `progress_url`. `bridge.public-url` must be an address the simulator can reach.

**A bridge in a container** cannot reach the host's loopback as `127.0.0.1`: there that is the container itself.
The addresses it is given do name the host's loopback, though: ITB's simulator parameters
(`http://127.0.0.1:8081`) and ITB's `Gitb-Reply-To` (`http://localhost:8080/itbsrv/api/gitb`). With
`bridge.loopback-host` set (`BRIDGE_LOOPBACK_HOST=host.docker.internal` in
[itb/docker-compose.bridge.yml](itb/docker-compose.bridge.yml)), the bridge sends every request of its own whose
host is `127.0.0.1`, `localhost` or `[::1]` to that host instead, with scheme, port, path and query as they were, and
logs the address it calls. That is the simulator's setup and resume, the sequence lookup, `notifyForMessage` and
`log`, and nothing else: what the bridge passes on stays as it is, so the callback URL and the progress URL
(`bridge.public-url`) and a simulation parameter such as
`http://127.0.0.1:8649/fhir` still name the loopback of the host, where the simulator runs and calls them. The test
suite, ITB's parameters and the run scripts are therefore the same for the jar, the container and the Python
adapter. Unset, which is the default, every URL is called as it is.

Inputs of a `send` step: `simulator`, `operation` (`setup`, the default, or `resume`), `sequenceId` (setup),
`simulationId` (resume), `timeoutSeconds` (setup, 120 by default); every other input becomes a simulation parameter,
typed `FILE` (a binary input), `BOOLEAN` or `TEXT`. Its outputs: `httpStatus`, `outcome` (`SwitchToExecution` or
`AdditionalInstructions`), `simulationId`, `instruction`. A `receive` step gets the report: `result` (as the
simulator reported it), `sequenceId` and `report` (the SimulationReport JSON). A delegated `interact` step gets
`completed`.

## Progress events

While a simulation runs, the ITB user sees nothing until the simulator's report arrives. A simulator that supports
it can say what it observes as it happens, and the bridge shows it in ITB's test session log ("View log") at once.
Nothing of the Gazelle Simulation Service API changes for this: the simulator declares one more parameter and posts
to the URL it gets in it. The normative text, which a simulator author can implement against alone, is the
capability `progress-events` under `openspec/` (requirement *The interface a simulator implements*); in short:

- **The simulator declares** a supported parameter `progress_url` of type `TEXT` (not required, no default) on each
  sequence that reports progress, in `GET /simulation/v1/sequences`.
- **The bridge reads the sequences before every setup** (one `GET {simulator}/simulation/v1/sequences`, not cached)
  and, only for a sequence that declares the parameter, adds it to the setup as the last simulation parameter:
  `<bridge.public-url>/simulation/v1/progress?session=<session id>`. Every other sequence gets the setup it got
  before, byte for byte, and so does every sequence when the lookup fails or takes longer than
  `bridge.progress.lookup-timeout`.
- **The simulator posts events** to that URL, without a credential:

  ```bash
  curl -s -o /dev/null -w '%{http_code}\n' -X POST 'http://127.0.0.1:8161/simulation/v1/progress?session=<session id>' \
    -H 'Content-Type: application/json' \
    -d '{"level": "INFO", "message": "the client assertion is signed with a registered key", "step": "basic token request", "requirement": "iti71-4", "result": "PASS"}'
  ```

  `level` is `INFO`, `WARNING` or `ERROR` and `message` a string that is not blank; `step`, `requirement` and
  `result` (`PASS`, `FAIL`, `MANUAL`, `SKIPPED`, `NOT_GRADED`) are optional. A message is shown to the ITB user and
  must not carry a secret.

| Answer | When (checked in this order) |
|---|---|
| `404` | the session is not known: never created, or ended by ITB's `finalize`; and always with `bridge.progress.enabled=false` |
| `413` | the body is larger than 8192 bytes |
| `400` | the body is not a JSON object, `level` is not one of the three, or `message` is missing, not a string or blank |
| `204` | otherwise, at once and before the event is forwarded |

A session takes events until ITB finalizes it, so an event that a simulator posts right after its report is still
taken; `404` comes only after `finalize`. Each event becomes one entry of ITB's log,
`POST {Gitb-Reply-To}/log` with the bridge's session id, the event's level and one line:

```
[ch-iua-authorization-server] basic token request - iti71-4 PASS - the client assertion is signed with a registered key
```

The label is the name of the sequence's first simulated role (`simulator` when it has none, and after a restart of
the bridge: progress state is in memory only). A line break in any part becomes a space; the message is cut to 500
characters, step and requirement to 100. The entries of one session reach ITB in the order the bridge took them;
one that ITB does not take within `bridge.progress.forward-timeout` is logged without its text and dropped, never
retried. At most `bridge.progress.max-events` events of a session are forwarded, then one notice says that the rest
is not shown. **An event never changes a result**: the simulator's SimulationReport is the only verdict, and a TAR
is the same with and without events.

The bridge logs `sequence lookup …` per setup and `progress <session> #<n> <level> -> HTTP <status>` per entry;
`-Dquarkus.log.category.\"ch.ahdis.gazelle.itbbridge.progress\".level=DEBUG` adds each line's text.

Two things to know on ITB's side (1.30.0): the log dialog opened from the test's **execution page** shows new
entries as they come, while the one opened from the administrator's *session dashboard* shows what was there when
it was opened, so reopen it there. And ITB answers `/log` with `204` also for a session id it does not know, so the
bridge's `-> HTTP 204` says that ITB took the entry, not that it showed it.

The Python reference adapter does not forward progress: it never sends `progress_url`, so a simulator behaves
towards it as one that knows no such parameter. This is the one difference between the two adapters that is
deliberate and that the net exercises; it shows in session log lines only, which the summaries of `itb/run-net.sh`
never contained.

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
  bridge, and the `finalize` that follows drops it. The bridge has no timeout of its own. Pending interactions are
  in memory, and also on disk when the bridge [keeps its sessions there](#sessions-over-a-restart): then a restart
  of the bridge does not lose one.

Where a caller used to the Python adapter gets something else:

- **A body that is not a JSON object** (`oops`, `[]`, `"text"`) is refused with `400` and `{"error": "…"}`, and the
  interaction stays pending. The Python adapter completes the step with no answers. A completion cannot be
  repeated, so a body the caller got wrong does not use it up.
- **Answers that are not strings** are passed as their JSON text: `true`, `2`, `{"a":1}`. The Python adapter passes
  Python's `True`, `2`, `{'a': 1}`. `null` is the empty string in both.
- **A posted `completed`** is left out: the bridge's own `completed` = `true` is the only one. The Python adapter
  sends both.

With `bridge.interactions.token` set, both requests need `Authorization: Bearer <token>`; see
[Authentication](#authentication).

## Health

```bash
curl -s http://127.0.0.1:8161/q/health/live     # {"status": "UP", "checks": []}
curl -s http://127.0.0.1:8161/q/health/ready    # {"status": "UP", "checks": [{"name": "session-store", "status": "UP"}]}
```

- `GET /q/health/live` answers `200` with `"status": "UP"` while the process serves requests.
- `GET /q/health/ready` answers `200` with `UP` when the bridge can take a session and keep it: with sessions in
  memory always; with [sessions on disk](#sessions-over-a-restart) when they were loaded and the last write to the
  directory succeeded. Otherwise `503` with `DOWN`, until a write succeeds again.
- ITB and the simulators are not part of readiness. The bridge learns a simulator's address with each `send` and
  ITB's with each `initiate`; one that is down fails that step, with a report that says so, and is somebody else's
  to fix.
- Neither needs a token. The image's `HEALTHCHECK` and the compose file ask readiness inside the container, so
  `docker ps` shows `healthy` only for a bridge that is ready.

## Sessions over a restart

With `bridge.store.dir` set, the bridge keeps every session in that directory and loads what it finds there when
it starts. The container image sets it (`BRIDGE_STORE_DIR=/var/lib/gazelle-itb-bridge`, a volume in the compose
file); the jar does not, and keeps its sessions in memory as before.

**What survives a restart:**

- the session: its id, ITB's reply address and ITB's session id, so that `finalize`, a simulator's callback and a
  completion still find it;
- a pending interaction, with the same `id`, `since` and inputs, in the same place in the order of arrival: a
  person who has not acknowledged yet does so after the restart, and ITB, which waits for `notifyForMessage` and
  knows nothing of the restart, goes on ([`itb/run-restart.sh`](itb/README.md#the-restart-run) shows it);
- a `receive` that waits for a report, and a report that arrived before its `receive`: the TAR is the one it would
  have been without the restart;
- on a regular stop (`SIGTERM`, `docker stop`), the notifications that are already scheduled: they are sent before
  the process exits, within eight seconds.

**What does not:**

1. **A `send` in flight.** ITB's call is cut when the bridge stops, and that step fails in ITB.
2. **A report a simulator posts while the bridge is down.** The simulator gets a connection error and the bridge
   never sees the report; the `receive` then waits until ITB's own timeout. Whether a simulator tries again is its
   matter.
3. **A notification after a kill** (`SIGKILL`, power). A completed interaction or a delivered report is taken off
   the disk before ITB is notified, so that nothing is ever delivered twice; a process that is killed in the half
   second between the two has lost that one notification.

None of the three damages the session: it is loaded as it was last written.

**The files.** One per session, `<session id>.json`, written whole after every change of that session (to a
temporary file that is moved over the old one, so a file is the old state or the new) and deleted on `finalize`:

```json
{"version": 1, "id": "…", "replyTo": "…", "itbSession": "…", "created": "2026-11-28T20:00:00Z",
 "waiting": ["c1"], "reports": ["<a buffered report, as text>"],
 "interactions": [{"id": "…", "callId": "c2", "replyTo": "…", "since": "…", "arrival": 7, "inputs": {"…": "…"}}]}
```

- **They hold instructions and reports in clear text**, and either may contain a token of a test system. The
  directory is made with mode 700 and the files with 600; nothing is encrypted. Treat the volume as you treat
  ITB's database, which holds the same.
- When the bridge starts, a file it cannot read (cut off, another `version`, a session id that is not its name) is
  renamed to `<name>.corrupt`, logged at `ERROR` and skipped; the other sessions load. Sessions created more than
  `bridge.store.max-age` ago (24 hours) are deleted: ITB did not finalize them and will not. A file of any other
  name is ignored.
- A write that fails is logged at `ERROR`, the request is served from memory, and
  [readiness](#health) is `DOWN` until a write succeeds.
- One bridge per directory. Sessions do not move between the jar's memory and a container's volume.

## Authentication

Off by default: without the two tokens every request is answered, whatever `Authorization` header it carries. That
is acceptable on loopback, which is where the jar listens and where the compose file publishes the container's
port, and not on a network.

| Setting | Environment variable | Protects |
|---|---|---|
| `bridge.interactions.token` | `BRIDGE_INTERACTIONS_TOKEN` | the interaction relay: `GET /interactions` and `POST /interactions/{id}` |
| `bridge.messaging.token` | `BRIDGE_MESSAGING_TOKEN` | the seven GITB operations: `getModuleDefinition`, `initiate`, `beginTransaction`, `send`, `receive`, `endTransaction`, `finalize` |

```bash
curl -s -H "Authorization: Bearer $BRIDGE_INTERACTIONS_TOKEN" http://127.0.0.1:8161/interactions    # 200
curl -s -i http://127.0.0.1:8161/interactions       # 401, WWW-Authenticate: Bearer, {"error": "…"}
```

- With a token set, its API answers only a request with `Authorization: Bearer <token>`. Any other request gets
  `401` with `WWW-Authenticate: Bearer` and a JSON `error`, and has no effect: nothing is listed, completed or sent
  on. The refusal is logged with method and path, never with a header value.
- **Two tokens, because they are two parties.** Whoever completes interactions (a vendor's script) cannot drive
  simulators as ITB, and the other way round. Each opens its own API only; either can be set without the other.
- **The tokens come from the environment**, never from a file in this repository; an empty value is no token. The
  compose file passes them through and holds no value. Generate one outside the repository, for example
  `openssl rand -hex 32`. Whoever controls Docker on the host can read them with `docker inspect`.
- **What stays open, in every configuration:**
  - the simulator callback, `POST /simulation/v1/report?session=<id>`. A simulator posts to the callback URL it was
    given and has no credentials to send. What guards it is the session id in the URL: a random UUID that only
    the simulator of that session was given. Who knows it can post one report for that one session.
  - the progress endpoint, `POST /simulation/v1/progress?session=<id>` ([Progress events](#progress-events)), for
    the same reason and guarded the same way. It is no weaker than the callback: with a session id one can add
    labelled, length-limited log lines, at most `bridge.progress.max-events` of them, and never change a result.
  - `/q/health/live` and `/q/health/ready`.
- The run scripts in `itb/` send the tokens when `BRIDGE_INTERACTIONS_TOKEN` or `BRIDGE_MESSAGING_TOKEN` is in
  their environment ([itb/README.md](itb/README.md#the-tokens)).

**ITB and the messaging token.** ITB 1.30.0 sends a configured HTTP header to a messaging service that is
registered as a *test service* of its domain, on all seven operations. The test suite does not change: its handler
is still `$DOMAIN{GazelleSimAdapter}`. The registration is a step in ITB's user interface, once per instance:

1. As an administrator: *Domain management* → the domain → the parameter `GazelleSimAdapter` → mark it as a test
   service, type *Messaging*, API **REST**, authentication by **HTTP header**, name `Authorization`, value
   `Bearer <the messaging token>`.
2. `itb/use-adapter.sh` still works on it: it changes the address and leaves the header.

ITB's REST API cannot make that registration: `PUT /api/rest/configure/service` with `"apiType": "rest"` answers
`400`, error 523, *Only services with a SOAP API are currently supported*. ITB stores the header value encrypted.

A hosted bridge needs more than the tokens: TLS in front of it, both tokens set, and that registration.

## Configuration

`src/main/resources/application.properties`; override with `-D<key>=<value>` or an environment variable. A token
belongs in the environment only.

| Key | Default | |
|---|---|---|
| `quarkus.http.host` | `127.0.0.1` | bind address; without the tokens there is no authentication on either API, so loopback by default. The image sets `0.0.0.0` |
| `quarkus.http.port` | `8161` | |
| `bridge.public-url` | `http://127.0.0.1:${quarkus.http.port}` | how a simulator reaches the bridge for its callback; a trailing `/` is removed |
| `bridge.loopback-host` | none | for a bridge in a container: the host at which the bridge's own calls to `127.0.0.1`, `localhost` or `[::1]` are made instead (simulator setup and resume, the sequence lookup, `notifyForMessage`, `log`); what is passed on (callback URL, progress URL, simulation parameters) is not rewritten. Unset: every URL as it is |
| `bridge.default-timeout-seconds` | `120` | `timeoutSeconds` of a setup whose step gives none |
| `bridge.simulator.request-timeout` | `30s` | how long a simulator may take to answer setup or resume |
| `bridge.notify-delay` | `500ms` | `notifyForMessage` is sent this long after a receive and a report were paired |
| `bridge.store.dir` | none | the directory of the [sessions on disk](#sessions-over-a-restart); unset, sessions are in memory. The image sets `/var/lib/gazelle-itb-bridge` |
| `bridge.store.max-age` | `24h` | sessions on disk created longer ago are removed when the bridge starts |
| `bridge.progress.enabled` | `true` | [progress events](#progress-events); `false`: no sequence lookup before a setup, no `progress_url`, and `404` on the endpoint |
| `bridge.progress.max-events` | `500` | at most this many events of one session are forwarded to ITB's log; one notice says that the rest is not shown |
| `bridge.progress.lookup-timeout` | `3s` | how long `GET <simulator>/simulation/v1/sequences` may take before a setup; without an answer the setup is sent without `progress_url` |
| `bridge.progress.forward-timeout` | `5s` | how long ITB may take for one log entry before it is dropped |
| `bridge.interactions.token` | none | the bearer token of `/interactions`; unset or empty, no [authentication](#authentication) there |
| `bridge.messaging.token` | none | the bearer token of the seven GITB operations; unset or empty, no authentication there |

`-Dquarkus.log.category.\"ch.ahdis.gazelle.itbbridge.reports\".level=DEBUG` logs every report body as it arrives.

In a container every setting is an environment variable, named after the key in the MicroProfile Config way:
`bridge.public-url` is `BRIDGE_PUBLIC_URL`, `quarkus.http.port` is `QUARKUS_HTTP_PORT`. No file needs to be mounted.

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
