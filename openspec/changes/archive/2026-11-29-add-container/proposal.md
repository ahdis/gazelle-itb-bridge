# Proposal: add-container

## Why

The bridge is ITB's default adapter since phase 3, but somebody has to build it with JDK 25 and start a jar by hand,
its sessions and pending interactions are gone with the process, and neither API has authentication. Phase 4 of the
plan makes it a container that runs next to ITB and is ready to be hosted later (`testbed.ahdis.ch`, not in this
phase).

## What Changes

- **A container image**, built from a Dockerfile in this repository over the Quarkus JVM layout, on the public base
  image `registry.access.redhat.com/ubi9/openjdk-25-runtime` (JDK 25, non-root). Name
  `ghcr.io/ahdis/gazelle-itb-bridge`, tag the Maven version. Built locally only: nothing is pushed, and there is no
  CI workflow in this phase. The Maven build does not change (`-Dquarkus.container-image.build=false` keeps
  working; no container-image extension is added).
- **Health endpoints**: `GET /q/health/live` and `GET /q/health/ready`. Ready means that the bridge can take a
  session and keep it: the session store is loaded and, when it is on disk, writable. ITB and the simulators are
  not part of it: they are reached per request. The image's `HEALTHCHECK` and the compose healthcheck use readiness.
- **Loopback addresses from inside a container**: a new setting `bridge.loopback-host`
  (`BRIDGE_LOOPBACK_HOST=host.docker.internal` in the compose file). When it is set, every address the bridge
  itself calls whose host is `127.0.0.1`, `localhost` or `[::1]` is called at that host instead: the simulator of a
  setup or resume, and ITB's `Gitb-Reply-To`. The test suite, the domain parameters and the run scripts stay as
  they are, and the Python adapter comparison keeps working. Unset, nothing changes for the jar.
- **A compose file for the bridge**, `itb/docker-compose.bridge.yml`, its own compose project: host port
  `127.0.0.1:${BRIDGE_PORT:-8161}`, a volume for the sessions, the healthcheck. It sits next to any ITB on the same
  Docker host: ITB reaches it at `host.docker.internal:<port>`, as it reaches the jar today. `use-adapter.sh` and
  `run-net.sh` need no new name: on 8161 the container is `bridge`; on another port it is a URL.
- **Sessions that survive a restart**: with `bridge.store.dir` set (the image sets it, on a volume) each session is
  one JSON file: its reply address, its waiting `receive` calls, its buffered reports and its pending
  interactions. A pending interaction created before a restart is listed and can be completed after it. Without
  the setting sessions stay in memory, as today. On a regular stop, notifications that are already scheduled are
  still sent.
- **Optional authentication**, off by default: `bridge.interactions.token` for `/interactions`
  and `bridge.messaging.token` for the seven GITB operations, each a bearer token from the environment. ITB 1.30.0
  can send the second one (verified, see design D7). The run scripts send them when the variables are set. The
  simulator callback stays open: its URL carries the session id, which is random.
- **The acceptance net against the container**, and a restart run `itb/run-restart.sh`.
- **Documentation**: `README.md` and `itb/README.md` (start with compose instead of the jar, the new settings,
  what survives a restart and what does not, what authentication covers).

## Capabilities

### New Capabilities

- `container-deployment`: the image, its configuration by environment variables, the health endpoints, the
  loopback host for outgoing calls, and the compose file that runs the bridge next to ITB.
- `session-persistence`: what the bridge keeps over a restart, where, and what it does with a file it cannot read.
- `api-authentication`: the optional bearer tokens of the interaction relay and of the messaging API, and what
  stays open.

### Modified Capabilities

- `acceptance-net`: the scripts send the tokens when they are set; the net runs against a bridge in a container;
  a restart run is added. Requirements are added, none changes.

`simulation-messaging` and `interaction-relay` keep their requirements: the bridge behaves the same on both APIs.
The default bind address and callback URL (requirement *Addresses*) are the jar's and stay; the image configures
others.

## Impact

- **Code**: `Http` (the loopback host), `session/` (a store on disk next to the one in memory), `Notifier` (sends
  what is scheduled on shutdown), a request filter for the tokens, health checks; `pom.xml` gets
  `quarkus-smallrye-health`.
- **New files**: `src/main/docker/Dockerfile.jvm`, `.dockerignore`, `itb/docker-compose.bridge.yml`,
  `itb/run-restart.sh`.
- **Changed scripts**: `itb/env.sh`, `itb/run-iua-person.sh`, `itb/run-timeout.sh` (the tokens, and the restart
  hook of `run-iua-person.sh`). `use-adapter.sh`, `run-net.sh`, `deploy-suite.sh`, `setup-itb.sh`, the test suite
  and `itb/docker-compose.yml` do not change.
- **Acceptance**: `itb/run-net.sh container http://127.0.0.1:8162` must exit `0` and its summary must be identical
  to `itb/out/net-bridge.txt` and `itb/out/net-python.txt` (98 lines each, identical to each other, phase 3);
  `itb/run-restart.sh` must end with SUCCESS; the UI walkthrough (`itb/ui/`, `mcsd.mjs` and `iua-person.mjs`) must
  pass as in phase 3. During these runs the jar on `127.0.0.1:8161` (PID 67260) stays up; the container uses host
  port 8162, and `GazelleSimAdapter` is set back to `http://host.docker.internal:8161` afterwards.
- **Running services**: none is stopped or restarted. The running ITB (compose project `itb`) is not touched with
  `docker compose`; only its parameter `GazelleSimAdapter` changes for the runs, through `use-adapter.sh`.

### Out of scope

- Pushing or publishing the image, a CI workflow, hosting on `testbed.ahdis.ch`, TLS, a reverse proxy.
- The container taking over port 8161 from the jar: decided at review. The switch is in design.md, Migration Plan.
- Registering the bridge in ITB as a *test service* with a token on the running ITB: it is a change in ITB's user
  interface (ITB's REST API refuses it, design D7), shown on a throwaway instance only.
- A database, several bridge instances behind one address, sessions shared between instances.
- Linux hosts: the networking was verified on Docker Desktop for macOS only (design D3).
- Gazelle validators as GITB validation services (later).

### Assumptions (where the plan leaves it open)

- Two tokens, not one: ITB and a person's script are different parties.
- Sessions older than 24 hours are dropped when the bridge starts (`bridge.store.max-age`): ITB ends a session
  with `finalize`, and one that never got it (ITB was reset) would stay for ever otherwise.
- The compose file for the bridge is separate from ITB's, so that either can be started, rebuilt and removed
  without the other.

### Docs outside this repository (for the driver, not part of the tasks)

- `maestro-tutorial/itb/README.md`: the section *Gazelle simulators from ITB* names the jar's start command.
- `maestro-tutorial/itb-gui-tutorial.md`: the start commands before the walkthrough.
- `gazelle-itb-bridge-plan.md`: phase 4 done, what was decided (base image, loopback host, file store, tokens).
- `AGENTS.md`: the `gazelle-itb-bridge/` row (start with compose, port, the volume, the tokens) and the plan row.
- `setup.md`: Docker image build on the second machine; the sessions volume is not carried by git.
- `maestro-tutorial/TODO.md`, `WORKSPACE.md`: the state after phase 4.
