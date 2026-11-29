# Design: add-container

Claims are marked **verified** (read in code or docs, or run; the runs are of 2026-11-28 on this machine: Docker
Desktop for macOS, engine 29.9.2, linux/arm64, ITB 1.30.0) or **estimate** / **inference**. Live checks of ITB
were made on a throwaway instance (`COMPOSE_PROJECT_NAME=gazelle-itb-bridge-throwaway`, ports 9100 and 8180, set up
with `itb/setup-itb.sh`, removed with `down -v` afterwards); the running ITB was only read.

## Context

See proposal.md for the motivation. What shapes the approach:

- The bridge is one Quarkus application, 0.1.0-SNAPSHOT, built to `target/quarkus-app` (19 MB, **verified**). It
  listens on `127.0.0.1:8161`; `bridge.public-url` is what a simulator calls back (`application.properties`).
- All outgoing HTTP goes through one class, `Http.post` (**verified**: `SimulationClient` and `Notifier` are its
  only callers).
- Sessions are in `InMemorySessionStore` behind the interface `SessionStore`: per session a reply address, ITB's
  session id, the waiting `receive` calls, the buffered reports and the pending interactions, every operation
  under the lock of its session (**verified**, phase 2 design D7).
- Everything in the acceptance net addresses the host's loopback (**verified**, read from the running ITB's table
  `domainparameters` and from `itb/env.sh`): ITB's simulator parameters are `http://127.0.0.1:8081`,
  `http://127.0.0.1:8102`, `http://127.0.0.1:8648/mcsd-simulator`; ITB's reply address is
  `http://localhost:8080/itbsrv/api/gitb` (from `CALLBACK_ROOT_URL`); the scripts reach the adapter at
  `http://127.0.0.1:8161`; ITB reaches it at `http://host.docker.internal:8161`.
- Neither API has authentication (phase 2 design D9 left it to this phase).
- The Python reference adapter is not changed and has none of this: no container, no health endpoint, no store, no
  token. Every decision below is therefore a difference from it; D10 lists them.

## Goals / Non-Goals

**Goals:**

- `docker compose up` instead of JDK 25, Maven and a jar started by hand.
- The test suite, ITB's parameters, `use-adapter.sh` and `run-net.sh` unchanged; the summary of the net identical
  for jar, container and Python adapter.
- A person's pending interaction survives a restart of the container.
- Nothing in the image or the compose file that only works on loopback by accident: what hosting needs later
  (tokens, health, a volume) exists and is off or harmless locally.

**Non-Goals:**

- A second way to build the application: the image is made from the Maven build's output.
- Reaching simulators or ITB by Docker service names. That is hosting; the loopback host is unset there.
- Retrying a notification, or receiving a report while the bridge is down.

## Decisions

### D1. The image: a Dockerfile over `target/quarkus-app`, on `ubi9/openjdk-25-runtime`

`src/main/docker/Dockerfile.jvm`, the place and layout Quarkus generates for a JVM image: four `COPY` layers
(`lib/`, `*.jar`, `app/`, `quarkus/`) to `/deployments`, so that a rebuild after a code change replaces the small
layers only. A `.dockerignore` that admits `target/quarkus-app/` only.

- Base image `registry.access.redhat.com/ubi9/openjdk-25-runtime:1.24`. **Verified**: it pulls without a login;
  `java -version` is OpenJDK 25.0.5.1 LTS; its default user is uid 185; it has `curl`; the built
  `target/quarkus-app` mounted at `/deployments` and started with `java -jar /deployments/quarkus-run.jar` logs
  "started in 0.436s. Listening on: http://0.0.0.0:8161", and `GET /getModuleDefinition` answers `200` from the
  host through a published port, from inside the container and from another container.
- It is the JDK 25 member of the family Quarkus' own `Dockerfile.jvm` uses (`openjdk-21-runtime`, **inference**
  from Quarkus' generated files; 3.31.4's generator was not run here).
- Entry point `java -jar /deployments/quarkus-run.jar` (the command that was verified), not the image's
  `run-java.sh`: one process, PID 1, which gets `SIGTERM` directly. JVM options through `JAVA_TOOL_OPTIONS`.
- Image defaults, as `ENV`: `QUARKUS_HTTP_HOST=0.0.0.0` (inside a container loopback is unreachable from outside;
  the compose file publishes the port on the host's loopback only) and `BRIDGE_STORE_DIR=/var/lib/gazelle-itb-bridge`
  (D5), a directory owned by uid 185 and declared a `VOLUME`. `EXPOSE 8161`. No other setting, no secret.
- Name and tag: `ghcr.io/ahdis/gazelle-itb-bridge:<Maven version>`, today `0.1.0-SNAPSHOT`. The name says where it
  would be published; this phase builds it locally and pushes nothing.
- Build: `mvn … install`, then `docker compose -f itb/docker-compose.bridge.yml build` (D4). No container-image
  extension in `pom.xml`, so Maven cannot build an image, and `-Dquarkus.container-image.build=false` stays the
  harmless flag it is today (**verified**: today's build passes with it and has no such extension).

Alternatives considered:

- `eclipse-temurin:25-jre`: **verified** to pull and to be JDK 25.0.5.1, 384 MB against 437 MB. It runs as root by
  default and has neither `curl` nor `wget` (**verified**), so the health check would need a `bash /dev/tcp` line
  (**verified** to work) or an installed package, and a user would have to be added. More lines for 50 MB.
- A multi-stage Dockerfile that runs Maven in the build: nobody would need JDK 25 locally. Not chosen: it needs a
  Maven image with JDK 25 and the Gazelle Nexus reachable from the build, downloads every dependency in each
  uncached build, and makes a second build path next to the one the tests run in (**estimate**; not tried).
- `quarkus-container-image-docker`: builds the same image from Maven. Not chosen: the workspace rule is that the
  Maven build never builds an image, and a forgotten flag would start doing it.
- A native image: no JDK 25 GraalVM build was tried; start-up time is not a problem here (0.4 s).

**No CI workflow** in this phase, as the brief prefers. A workflow that builds without pushing would only repeat
the local build; the one worth adding builds and pushes on a tag, and belongs to the decision to publish.

### D2. Health: `quarkus-smallrye-health`, readiness is the session store

The extension gives `GET /q/health/live` and `GET /q/health/ready` under Quarkus' non-application root `/q`, which
does not collide with the messaging service at `/` (**estimate** until built; the paths are the extension's
documented defaults).

- Liveness: the extension's default, `UP` while the HTTP server answers. No check of our own.
- Readiness: one check, `session-store`. `UP` when the sessions are loaded and, with a store on disk, the last
  write succeeded (D5). With sessions in memory it is always `UP`.
- Not in readiness: ITB and the simulators. The bridge learns a simulator's address in each `send` and ITB's in
  each `initiate`; it has no address to probe at start, and a simulator that is down fails that one `send` with
  the report the Python adapter also gives (phase 1). A readiness that probed them would take the bridge out of
  service for something another party must fix.
- The image's `HEALTHCHECK` and the compose `healthcheck`:
  `curl -fsS http://127.0.0.1:8161/q/health/ready`, interval 10 s, start period 5 s.
- ITB has a health view of its own for registered test services (`testservices.monitor_health`,
  `GET /api/health/testServices`, **verified** to exist in the schema and the routes; what it calls was not
  observed). Not used: the bridge is a plain domain parameter (D7).

### D3. Networking: one setting, `bridge.loopback-host`, applied in `Http`

The three directions, each **verified** against the running stack with the bridge in a container published on
`127.0.0.1:8162`:

| Direction | Address | Result |
|---|---|---|
| ITB (container) → bridge | `http://host.docker.internal:8162` | another container gets `200`; the throwaway ITB ran `initiate` … `finalize` against it |
| simulator (host) → bridge callback | `http://127.0.0.1:8162/simulation/v1/report?session=x` | `404 {"error":"unknown session"}` from the bridge: the published loopback port |
| scripts (host) → bridge | `http://127.0.0.1:8162` | `GET /getModuleDefinition` `200` |
| bridge (container) → simulators | `http://127.0.0.1:8081` | **fails**: `000` from inside a container; `helloGazelle` through the unchanged bridge ended `FAILURE`, "simulator unreachable: java.net.ConnectException" |
| bridge (container) → simulators | `http://host.docker.internal:8081`, `:8102`, `:8648/mcsd-simulator` | `200` on `/simulation/v1/sequences/checksum` each, also for those bound to `127.0.0.1` only (8102) |
| bridge (container) → ITB's reply address | `http://localhost:8180/itbsrv/api/gitb` as received | would fail the same way; `http://host.docker.internal:8080/itbsrv/` answers (`404` from ITB's server) |

So two addresses that arrive in requests name the host's loopback, and both are addresses the bridge calls itself.
The decision: with `bridge.loopback-host` set, `Http.post` replaces the host of a URL whose host is `127.0.0.1`,
`localhost` or `[::1]` by the configured one, and logs the URL it calls. The compose file sets
`BRIDGE_LOOPBACK_HOST=host.docker.internal`; the image does not (hosted, the addresses are real ones).

- Nothing else changes: the test suite, ITB's four parameters, `env.sh`, `use-adapter.sh`, `run-net.sh`, and the
  Python adapter, which runs on the host and needs none of it.
- Only the bridge's own calls are redirected. What it passes on stays: the callback URL (`bridge.public-url`,
  `http://127.0.0.1:<host port>`, which the simulator on the host calls), and simulation parameters such as the
  mCSD Directory's address `http://127.0.0.1:8649`, which the simulator on the host calls (spec requirement *Only
  the bridge's own calls are redirected*).
- That the whole chain works with the rewrite is not yet run end to end: it needs the code. Each hop is verified
  above; the acceptance net against the container is the proof (tasks 7).
- `host.docker.internal` resolves inside a container on Docker Desktop by itself (**verified**); the compose file
  adds `extra_hosts: host.docker.internal:host-gateway` as ITB's does, for Linux.

Alternatives considered:

- Simulator parameters with `host.docker.internal` (a second `deploy-suite.sh` configuration): changes ITB's
  parameters, breaks the Python adapter and the scripts' own checks from the host, and leaves the reply address,
  which is ITB's `CALLBACK_ROOT_URL` and would need a change to ITB's compose file.
- `network_mode: host`: on Docker Desktop for macOS it is an opt-in setting of the desktop application, and it
  makes the bridge bind on the host directly (**not tried**).
- A shared Docker network with ITB: works for ITB → bridge only, ties the bridge to one ITB's compose project,
  and does nothing for the simulators on the host.

**Linux is not verified.** There `host-gateway` is the Docker bridge's address: a simulator bound to `127.0.0.1`
is not reachable from a container, nor is a port published on `127.0.0.1` from another container (**inference**
from Docker's networking model). The README says so; on Linux the jar, or host networking, is the way until
somebody tests it.

### D4. Compose: a file of its own, `itb/docker-compose.bridge.yml`

```yaml
name: gazelle-itb-bridge-adapter
services:
  bridge:
    image: ghcr.io/ahdis/gazelle-itb-bridge:${BRIDGE_TAG:-0.1.0-SNAPSHOT}
    build: { context: .., dockerfile: src/main/docker/Dockerfile.jvm }
    restart: unless-stopped
    ports: ["127.0.0.1:${BRIDGE_PORT:-8161}:8161"]
    environment:
      BRIDGE_PUBLIC_URL: http://127.0.0.1:${BRIDGE_PORT:-8161}
      BRIDGE_LOOPBACK_HOST: host.docker.internal
      BRIDGE_INTERACTIONS_TOKEN: ${BRIDGE_INTERACTIONS_TOKEN:-}
      BRIDGE_MESSAGING_TOKEN: ${BRIDGE_MESSAGING_TOKEN:-}
    extra_hosts: ["host.docker.internal:host-gateway"]
    volumes: ["sessions:/var/lib/gazelle-itb-bridge"]
    healthcheck: …
volumes: { sessions: }
```

- Its own project (`gazelle-itb-bridge-adapter`; `COMPOSE_PROJECT_NAME` overrides, as for a second instance on
  8162), not a service in `itb/docker-compose.yml`: the bridge is rebuilt and restarted far more often than ITB;
  `down -v` of one must not take the other's volumes; and the same file then serves both ITBs it has to sit next
  to. It reaches neither by a Docker network: ITB calls `host.docker.internal:<port>` in both cases, exactly as it
  calls the jar (**verified**, D3).
  - Next to the running ITB of `maestro-tutorial` (compose project `itb`): `docker compose -f
    itb/docker-compose.bridge.yml up -d` creates one container and one volume in another project. That ITB is not
    addressed by any compose command.
  - Next to this repository's ITB (project `gazelle-itb-bridge`): the same command; a fresh setup is two `up -d`.
- The container's name is compose's: `gazelle-itb-bridge-adapter-bridge-1`. The restart run takes the name from
  `BRIDGE_CONTAINER` and never guesses it.
- **No new name in `use-adapter.sh` or `run-net.sh`.** On 8161 the container *is* `bridge`
  (`http://127.0.0.1:8161`); on another port both scripts take a URL already (**verified**: `itb/use-adapter.sh
  http://127.0.0.1:8162` set `GazelleSimAdapter = http://host.docker.internal:8162` on the throwaway ITB). The
  acceptance run is `itb/run-net.sh container http://127.0.0.1:8162`, which writes `out/net-container.txt`.
- `require_adapter` in `env.sh` names the compose command first and the jar second in its message.

### D5. The store: one JSON file per session, behind `SessionStore`

**What must survive**, and does:

- A pending interaction a person has not completed: the reason for this decision. ITB's `interact` step waits for
  `notifyForMessage` with the `callId` and knows nothing of the bridge's restart (**inference** from phase 2: ITB
  made no call to the bridge between the `receive` and the completion; the restart run is the proof).
- The session itself (reply address, ITB's session id): without it the completion has nowhere to go, and
  `finalize` and the simulator's callback find nothing.
- A waiting `receive` and a buffered report: they are two more lists of the same session. A simulation that
  reports after the restart is delivered; leaving them out would save nothing.

**What cannot**, said in the README as it is in the spec:

- A `send` in flight: ITB's HTTP call is cut and that step fails in ITB.
- A report a simulator posts while the bridge is down: the simulator gets a connection error. Whether a simulator
  retries is its matter (**not verified**; assume no). The `receive` then waits until ITB's own timeout.
- A notification after a kill (`SIGKILL`, power): the pair or the completion is already taken from the store. On a
  regular stop it is sent (D6).

**The store.** `bridge.store.dir` absent: sessions in memory, as today (the jar, the tests). Present:
`<dir>/<session id>.json`, one file per session, written whole on every change of that session:

```json
{"version": 1, "id": "…", "replyTo": "…", "itbSession": "…", "created": "2026-11-28T20:00:00Z",
 "waiting": ["c1"], "reports": ["<the report body as received>"],
 "interactions": [{"id": "…", "callId": "c2", "replyTo": "…", "since": "…", "arrival": 7, "inputs": {…}}]}
```

- Written to a temporary file in the same directory and moved over the old one (`ATOMIC_MOVE`), so a file is
  either the old or the new state. Directory mode 700, files 600: an instruction or a report may hold a test
  system's token.
- A buffered report is stored as the text that was received and read again with `ReceivedReport.read` at load, so
  the TAR after a restart is the TAR without one.
- `arrival` is the interaction's place in the order over all sessions; at load the counter continues after the
  highest one found.
- The session id is a UUID the bridge made, so it is safe as a file name; a file whose name is not
  `<uuid>.json` is ignored.
- Implementation: the store on disk wraps the one in memory. Each operation does what it does today under the
  session's lock and then, still under that lock, writes that session's file (or deletes it, on `finalize`).
  **Concurrency stays under the per-session lock**; the file adds no second lock and no shared state. Which of the
  two stores is used is decided once at start from the setting (a CDI producer); `InMemorySessionStore` loses its
  scope annotation and keeps its tests.
- At start: read every file; one that does not parse, has another `version`, or names another id than its file is
  renamed to `<name>.corrupt`, logged at `ERROR`, and skipped; sessions whose `created` is older than
  `bridge.store.max-age` (24 h) are deleted and logged. Only at start: a long-running bridge keeps a session ITB
  never finalized, as it does today in memory.
- A write that fails is logged at `ERROR`; the request is served from memory; readiness is `DOWN` until a write
  succeeds (D2). Failing the request instead would break a test session for a problem the next write may not have.

Why not a database: there is one bridge process, a handful of sessions at a time (as many as ITB sessions run at
once), each a few kilobytes that are always read and written whole, and no query other than "all pending
interactions", which the store answers from memory. A database would add a second container, a schema and a
connection to keep healthy, for nothing a directory does not do. Several instances behind one address would need
one, and are out of scope.

### D6. Shutdown: scheduled notifications are sent

`Notifier` schedules each `notifyForMessage` `bridge.notify-delay` (500 ms) after it is asked, and today's
`@PreDestroy` calls `shutdownNow()`, which drops what is scheduled (**verified** in `Notifier.java`). A completion
answered `200` and a restart within that half second would lose the notification although the interaction is
already gone from the store. Change: `shutdown()` and `awaitTermination` for the notify delay plus the request
timeout, at most 8 s, inside Docker's default 10 s stop period. A `ScheduledThreadPoolExecutor` runs delayed tasks
after `shutdown()` by default (**estimate**: from the JDK documentation of
`getExecuteExistingDelayedTasksAfterShutdownPolicy` as remembered, not run; task 3.4's test settles it).

Alternative: take a pair or an interaction from the file only after ITB answered the notification. Not chosen: it
makes the store a queue with redelivery, and ITB's behaviour on a second `notifyForMessage` for one `callId` is
unknown.

### D7. Authentication: two optional bearer tokens

**What ITB 1.30.0 can send to a messaging service** (all **verified** on the throwaway instance, with a logging
proxy in front of the bridge):

- The TDL has nothing: `schema/gitb_tdl.xsd` gives a handler `handlerApiType`, `handlerTimeout` and
  `handlerTimeoutFlag` only, and `rest/gitb_ms.json` declares no security scheme.
- ITB has *test services*: a domain parameter flagged `is_test_service`, with a row in `testservices` that holds
  `auth_basic_username`/`_password`, `auth_token_*` (WS-Security, SOAP) and `auth_http_header_name`/`_value`. Its
  user interface offers "REST" as API type and, for REST, authentication by an HTTP header.
- With `GazelleSimAdapter` registered as a REST messaging test service with the header `Authorization` and the
  value `Bearer <a generated token>`, `helloGazelle` ended SUCCESS and the proxy saw exactly that header and value
  on `initiate`, `beginTransaction`, `getModuleDefinition`, `send` (twice), `receive`, `endTransaction` and
  `finalize`: all seven operations. The test suite did not change: the handler is still
  `$DOMAIN{GazelleSimAdapter}`.
- ITB's REST API cannot create that registration: `PUT /api/rest/configure/service` with `"apiType": "rest"`
  answers `400`, error 523, "Only services with a SOAP API are currently supported", although its OpenAPI lists
  `rest`. The registration was made with the call the user interface makes (`POST /api/domains/1/services`, form
  fields, an administrator's session). So it is a manual step in ITB's user interface, once per instance.
- `use-adapter.sh` still works on a parameter that is a test service: `POST /api/rest/configure/domain` changed
  its address (`200`), and the header configuration stayed.
- Basic authentication is also sent on every call. In the one attempt (a service created as SOAP over the REST API
  and switched to REST in the throwaway database) the password that arrived was not the one configured; the cause
  was not pursued, since the header variant arrives intact.
- The header value is stored encrypted in ITB's database (56 characters for a value of 31).

**Decision.**

- `bridge.interactions.token`: when set, `/interactions` needs `Authorization: Bearer <token>`.
- `bridge.messaging.token`: when set, the seven operations need `Authorization: Bearer <token>`, which is what ITB
  sends once the parameter is a test service with that header.
- Both absent or empty by default: local use is unchanged, and the net compares with the Python adapter as before.
- Two tokens: the party that completes interactions (a vendor's script, later perhaps a web page) must not be able
  to drive simulators as ITB, and the other way round.
- `401` with `WWW-Authenticate: Bearer`, a JSON `error`, compared in constant time
  (`MessageDigest.isEqual`); the refusal is logged with method and path, never with a header value.
- One JAX-RS request filter that decides by path. No `quarkus-security`: there are no users or roles, only two
  shared secrets.
- Open in every configuration: `POST /simulation/v1/report?session=<id>` and `/q/health/*`. A simulator built on
  `net.ihe.gazelle:simulation` posts to the callback URL it was given and has no setting for credentials
  (**inference** from the Simulation Service API, whose setup carries a callback URL and nothing else; the
  headers of a callback were not captured). The session id is a random UUID given only to that simulator;
  who knows it can post one report for one session. The README says that this is the open part.
- The scripts: `env.sh` gets a helper that adds the header when the variable is set; `run-iua-person.sh`,
  `run-timeout.sh` and `require_adapter` use it. The Python adapter ignores the header.

Not proposed: a secret in the path of the domain parameter's URL (it would be in ITB's parameter table in clear
text and in every log line with a URL); mutual TLS (no TLS at all in this phase); ITB's API key for callbacks
(`TestService.apiKey`, "expected … as the ITB-API-KEY HTTP header in callbacks made by this service", only when
enabled at Test Bed level: off on the instances here; the bridge would have to send it with `notifyForMessage`,
which is a small addition for the day a hosted ITB turns it on).

**Hosting needs more than this**: TLS in front, both tokens set, the test-service registration in ITB. The tokens
are the part that has to be in the application.

### D8. No secret in the repository

- Tokens only from the environment. The compose file passes `${BRIDGE_INTERACTIONS_TOKEN:-}` through; it holds no
  value. No `.env` file is written; `.gitignore` gets `.env`.
- Tests generate their tokens (`UUID.randomUUID()`) per run. The acceptance runs generate one into a `/tmp` work
  directory, mode 600, as the project's rule says, and `acceptance.md` records that a token was used, not its
  value.
- `ITB_VENDOR_PASSWORD` for the walkthrough comes from the driver at apply time, in the environment of that one
  command; it is written to no file.
- `itb/check-public.sh` before every commit, unchanged.

### D9. Tests

Without ITB (JUnit, the stubs of phases 1 and 2):

- Loopback host: setup, resume and notification go to the configured host for `127.0.0.1`, `localhost` and
  `[::1]`; another host and an unset setting are untouched; the callback URL and a simulation parameter with a
  loopback address are passed on unchanged. The stub simulator and stub ITB listen on loopback, so the test sets
  the loopback host to a name that resolves to it (`localhost` for `127.0.0.1`) and asserts on the `Host` header
  the stub received.
- Store: the scenarios of `specs/session-persistence/spec.md` on a `@TempDir`: write and reload (interaction,
  waiting receive, buffered report, order of arrival), nothing on disk after `finalize`, a completed interaction
  gone from the file, completed twice at once, a cut-off file, a file of another version, an old session, a
  directory made read-only (write fails, readiness `DOWN`, then `UP`). The existing `InMemorySessionStoreTest`
  runs against both stores (one parameterised class).
- A restart inside one test: a Quarkus test profile with the store directory, state built over HTTP, the store
  bean re-created from the directory, then the completion and the stub ITB's notification.
- Health: live `UP`; ready `UP` in memory and on disk; `DOWN` after a failed write.
- Authentication: each scenario of `specs/api-authentication/spec.md`, in test profiles with one, the other and
  both tokens; the log line of a refusal holds no token.
- Shutdown: a scheduled notification is delivered when the notifier is stopped.

With Docker, without ITB: build the image, start it on a free port with a temporary volume, health becomes
`healthy`, the process is not uid 0, `docker stop` returns within the stop period.

With ITB (acceptance, tasks 7): the net against the container, the restart run, the walkthrough, and one run with
both tokens on a throwaway ITB.

### D10. Differences from the Python adapter

Deliberate, all additions; with the defaults the two still behave the same on both APIs, which the identical
summaries show:

| | Python adapter | Bridge after this change |
|---|---|---|
| Runs as | a script on the host | a jar or a container |
| `/q/health/live`, `/q/health/ready` | no such paths (404) | answered |
| A loopback URL | called as it is | called at `bridge.loopback-host` when that is set |
| Sessions over a restart | lost | kept when `bridge.store.dir` is set |
| A stop with a notification scheduled | lost | sent |
| `Authorization` | ignored | checked when a token is set; ignored otherwise |

## Risks / Trade-offs

- [The rewrite is verified hop by hop, not end to end] → the acceptance net against the container is task 7.1; if
  a simulator rejects the `Host: host.docker.internal:<port>` header, that run shows it. The three simulators of
  the net answered `200` to requests with that host (D3).
- [Linux] → not verified, said in the README; nothing in the image depends on Docker Desktop, only the compose
  file's way to the host does.
- [A file per session holds instructions and reports in clear text] → mode 600 in a volume only the container
  mounts; removed on `finalize`; old ones removed at start. No encryption: the same content is in ITB's database.
- [Readiness `DOWN` on a failed write takes a running bridge out of a load balancer] → intended for hosting; the
  local compose file only shows `unhealthy` and restarts nothing.
- [`restart: unless-stopped` brings the container back after a reboot on port 8161] → the jar then cannot bind.
  The README says which of the two holds 8161; during acceptance the container is on 8162 and is removed
  afterwards.
- [The test-service registration cannot be scripted] → the messaging token is exercised by tests and by one
  throwaway run; the running ITB stays a plain parameter with no token.
- [A token in `docker inspect`] → environment variables of a container are readable by whoever controls Docker
  on the host; acceptable locally, Docker secrets or the platform's secret store when hosted.
- [`ubi9/openjdk-25-runtime:1.24` is a moving tag] → pinned by tag, not by digest, like ITB's images in
  `itb/docker-compose.yml`; a digest when the image is published.

## Migration Plan

Nothing changes for a bridge started as a jar: every new setting is off by default.

During acceptance the container runs on host port 8162 (`BRIDGE_PORT=8162`, project
`gazelle-itb-bridge-acceptance`) next to the jar on 8161 (PID 67260), `GazelleSimAdapter` is pointed at it by
`run-net.sh` and set back with `itb/use-adapter.sh bridge`, and the container and its volume are removed.

The switch to the container on 8161, **if decided at review** (not a task):

1. Stop the jar (its PID; whoever started it).
2. `docker compose -f itb/docker-compose.bridge.yml up -d --build`: the container takes `127.0.0.1:8161`.
3. Nothing in ITB changes: `GazelleSimAdapter` is `http://host.docker.internal:8161` for both.
4. `TEST_CASES=helloGazelle itb/run-gazelle-sim.sh` → SUCCESS.

Back: `docker compose -f itb/docker-compose.bridge.yml down` (add `-v` to drop the sessions), start the jar.
Sessions do not move between the two: the jar's are in memory.

## Open Questions

- Does the container take over 8161 after acceptance? Decided at review; the steps are above and no task depends
  on the answer.
- Should the version become `0.1.0` with the first image? No task depends on it; the tag follows the Maven
  version either way.
- What ITB's health monitoring of a registered test service calls (D2) matters only once the bridge is registered
  as one on a hosted ITB.
