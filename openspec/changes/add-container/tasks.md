# Tasks: add-container

Build and test with JDK 25 and system `mvn`:
`mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install`. Decisions D1–D10 are in
design.md; requirement names are those of the spec files under `specs/`.

Standing rules for every task: never commit a key, token or password, and never write `ITB_VENDOR_PASSWORD` or a
token to a file in the repository or to `itb/out/` (a generated token goes to a `/tmp` work directory, mode 600);
do not stop or restart ITB (compose project `itb`: no `docker compose` on it), the jar on `127.0.0.1:8161`
(PID 67260), the Python adapter on 8160 or a simulator; stop what you started by its PID or its container name
only, never by a pattern; containers of this change run under their own compose project names and on host port
8162 or a free one, and are removed with their volumes when the task is done; commit on `main`, do not push, do
not push an image; run `itb/check-public.sh` before every commit.

## 1. The loopback host

- [x] 1.1 Add `bridge.loopback-host` (no default) and apply it in `Http` to URLs whose host is `127.0.0.1`,
  `localhost` or `[::1]` (D3); log the URL that is called. Verify: new tests show setup, resume and
  `notifyForMessage` arriving at the stubs with the configured host in the `Host` header, an unset setting and
  another host untouched, and the callback URL and a loopback simulation parameter passed on unchanged
  (requirements *The loopback host for outgoing calls*, *Only the bridge's own calls are redirected*).
- [x] 1.2 Document the setting in `README.md` (Configuration, and *Who reaches what* for a bridge in a container).
  Verify: `mvn install` is green and the table names the key, its default and what it rewrites.

## 2. Health

- [x] 2.1 Add `quarkus-smallrye-health` and the readiness check `session-store` (D2; always `UP` until group 3
  gives it a store on disk). Verify: tests get `200` and `UP` from `/q/health/live` and `/q/health/ready`, and the
  existing tests of `/` (`getModuleDefinition`, `SmokeTest`) still pass, which shows `/q` does not collide.
- [x] 2.2 Document both endpoints and what readiness means in `README.md`. Verify: the started jar answers the two
  documented `curl` commands as written (start it on a free port, stop it by its PID).

## 3. Sessions on disk

- [x] 3.1 Add the store on disk behind `SessionStore` (D5): `bridge.store.dir`, one file per session, atomic
  write under the session's lock, delete on `finalize`, the choice of store at start; `InMemorySessionStore`
  stays the default. Verify: `InMemorySessionStoreTest` runs against both stores and is green; new tests on a
  temporary directory cover write and reload of an interaction, a waiting receive, a buffered report and the order
  of arrival, nothing on disk after `finalize`, a completed interaction gone from the file, and two completions at
  once (requirements *A session is kept on disk*, *Sessions are loaded at start*, *What has ended is removed from
  disk*, *A completion is applied once*, *Sessions in memory by default*).
- [x] 3.2 Loading at start: a file that cannot be read is renamed and skipped, another `version` likewise, sessions
  older than `bridge.store.max-age` are removed. Verify: tests with a cut-off file next to an intact one, and with
  a session dated eight days ago (requirements *A file the bridge cannot read*, *Old sessions are dropped at
  start*).
- [x] 3.3 A failed write: logged, served from memory, readiness `DOWN` until a write succeeds. Verify: a test with
  the directory made unwritable gets a `sessionId` from `initiate`, `503` from `/q/health/ready`, and `200` again
  after the directory is writable and another write happened (requirements *A write that fails*, *Readiness*).
- [x] 3.4 `Notifier` sends what is scheduled before it stops (D6). Verify: a test schedules a notification, stops
  the notifier, and the stub ITB has received it (requirement *Scheduled notifications are sent before a regular
  stop*).
- [x] 3.5 A restart in one test: build a session with a pending interaction over HTTP, re-create the store from
  the directory, complete the interaction, and check the stub ITB's `notifyForMessage` (same id, `since`,
  `callId`); the same for a waiting receive whose report arrives afterwards. Verify: the test is green and fails
  when the store directory is not set.
- [x] 3.6 Document in `README.md` what survives a restart and what does not, the file layout, and that the files
  hold instructions and reports in clear text. Verify: the section names the three things that do not survive
  (requirement *What does not survive*).

## 4. Authentication

- [x] 4.1 Add `bridge.interactions.token` and `bridge.messaging.token` and the request filter (D7): `401` with
  `WWW-Authenticate: Bearer` and a JSON `error`, constant-time comparison, the callback and health open, no token
  in a log line. Verify: tests in profiles with one, the other and both tokens (generated per run) cover every
  scenario of `specs/api-authentication/spec.md`, including an empty value and the log line of a refusal.
- [x] 4.2 `itb/env.sh`: a helper that adds the `Authorization` header when `BRIDGE_INTERACTIONS_TOKEN` or
  `BRIDGE_MESSAGING_TOKEN` is set; use it in `require_adapter`, `run-iua-person.sh` and `run-timeout.sh`; a
  refused request ends the script with a message that names `401`. Verify: `bash -n` on the three files; with the
  variables unset the requests are byte for byte those of today (compare with `curl --trace-ascii` against the jar
  on 8161, read only: `GET /getModuleDefinition` and `GET /interactions`); `.gitignore` has `.env`.
- [x] 4.3 Document authentication in `README.md` (what each token covers, what stays open and why, the
  test-service registration in ITB's user interface and that ITB's REST API refuses it) and replace the paragraph
  *No authentication*. Verify: the documented `curl` with a token gets `200` and without it `401` from a jar
  started with a generated token on a free port (stopped by its PID).

## 5. The image and the compose file

- [x] 5.1 Add `src/main/docker/Dockerfile.jvm` and `.dockerignore` (D1). Verify: after `mvn install`,
  `docker build` succeeds with no registry login in use; a container on a free port answers
  `/getModuleDefinition` with `200`, runs as uid 185, becomes `healthy`, and `docker stop` returns in under ten
  seconds with exit code 143 or 0; the image's history and `docker inspect` show no token (requirements *The
  image*, *The container reports its health*). Remove the container by its name.
- [x] 5.2 Check that the Maven build is unchanged: `mvn -B -Dquarkus.container-image.build=false
  -Dmaven.javadoc.skip=true install` and the same without the property both succeed and build no image. Verify:
  `docker image ls` has no new image after either (requirement *The Maven build does not build an image*).
- [x] 5.3 Add `itb/docker-compose.bridge.yml` (D4). Verify: `COMPOSE_PROJECT_NAME=gazelle-itb-bridge-acceptance
  BRIDGE_PORT=8162 docker compose -f itb/docker-compose.bridge.yml up -d --build` creates one container and one
  volume; `lsof` shows 8162 bound on `127.0.0.1` only; `docker ps` shows every other container with the start time
  it had before; `curl http://127.0.0.1:8162/q/health/ready` is `200`; the jar on 8161 still answers
  (requirement *A compose file runs the bridge next to ITB*).
- [x] 5.4 `itb/README.md` and `README.md`: build and start with compose first, the jar second; the port table;
  `BRIDGE_PORT`; removing the bridge; Linux not verified. Update the message of `require_adapter`. Verify: the
  documented commands are the ones 5.3 ran.

## 6. The restart run

- [x] 6.1 Add the restart hook to `itb/run-iua-person.sh` (`RESTART_BEFORE_ACK=<container>`: after the pending
  interaction is found, `docker restart` that one container, wait for `/q/health/ready`, list again and require
  the same id) and `itb/run-restart.sh`, which requires `BRIDGE_CONTAINER`, honours `SKIP_IUA=1` and calls it.
  Verify: `bash -n`; without `BRIDGE_CONTAINER` it exits `2` before any call to ITB; with `SKIP_IUA=1` it prints
  that it was skipped and exits `0` (requirements *The restart run*, *The restart run restarts only what it is
  told*).
- [x] 6.2 Document it in `itb/README.md` (*The runs*): what it shows, that it is not part of `run-net.sh` (the
  Python adapter cannot pass it), and that it restarts one named container. Verify: the section's command is the
  one 7.2 runs.

## 7. Acceptance against the container

Before: the container of 5.3 is up on 8162 (`gazelle-itb-bridge-acceptance`); the jar (PID 67260) on 8161, the
Python adapter on 8160, ITB and the simulators are up and stay up. Read `GazelleSimAdapter` from the running ITB's
table before and after (a `SELECT`, as in phase 3).

- [x] 7.1 `itb/run-net.sh container http://127.0.0.1:8162`. Verify: exit `0`; `diff itb/out/net-container.txt
  itb/out/net-bridge.txt` and `diff itb/out/net-container.txt itb/out/net-python.txt` print nothing (baseline: 98
  lines each, identical); the container's log shows the sessions and the rewritten addresses; the jar's log did
  not grow during the run (requirement *The net runs against a bridge in a container*).
- [x] 7.2 `BRIDGE_CONTAINER=gazelle-itb-bridge-acceptance-bridge-1 GAZELLE_SIM_ADAPTER=http://127.0.0.1:8162
  itb/run-restart.sh` with `GazelleSimAdapter` at the container. Verify: the id listed after the restart is the
  one listed before, ITB's session ends SUCCESS, the script exits `0`; the container's log shows the session
  loaded at start and the `notifyForMessage` answered `200`; then once more against a second container started
  without a store directory (`BRIDGE_STORE_DIR=` on a free port, its own project name): the script exits non-zero
  and says that the interaction is gone. Remove that second container.
- [ ] 7.3 **Driver step** (decided at review, 2026-11-28: the driver runs it after the apply; not run by the
  apply and not ticked by it). The UI walkthrough through the container: `itb/ui/mcsd.mjs` and `itb/ui/iua-person.mjs` as in phase 3,
  with `ITB_VENDOR_PASSWORD` from the driver in the environment of the command only. Verify: both end as in
  phase 3's record, the screenshots are in `itb/out/ui/`, and no file holds the password (`grep` over the
  repository and `itb/out/` for it prints nothing; run the `grep` with the value from the environment, not typed).
- [x] 7.4 The tokens against a real ITB, on a throwaway instance (`COMPOSE_PROJECT_NAME=gazelle-itb-bridge-throwaway
  ITB_UI_PORT=9100 ITB_SRV_PORT=8180`, `itb/setup-itb.sh`): a container on a free port with both tokens generated
  into `/tmp`; `GazelleSimAdapter` registered as a REST messaging test service with the header `Authorization:
  Bearer <messaging token>` (the user interface's call, as in design D7); `TEST_CASES=helloGazelle
  itb/run-gazelle-sim.sh` with `BRIDGE_MESSAGING_TOKEN` set → SUCCESS; the same after the header is removed from
  the registration → the session fails and the container's log shows `401` for `initiate`; `curl` to
  `/interactions` without and with the interactions token → `401`, `200`. Remove the instance with `down -v` and
  the container; `docker ps` afterwards shows the other containers with their earlier start times.
- [x] 7.5 Set `GazelleSimAdapter` back with `itb/use-adapter.sh bridge`, read it back
  (`http://host.docker.internal:8161`), run `TEST_CASES=helloGazelle itb/run-gazelle-sim.sh` through the jar
  (SUCCESS, the jar's log grows), and remove the acceptance container and its volume
  (`COMPOSE_PROJECT_NAME=gazelle-itb-bridge-acceptance docker compose -f itb/docker-compose.bridge.yml down -v`).
  Verify: 8162 is free, PID 67260 still listens on 8161, the Python adapter on 8160, and no container or volume of
  this change is left.
- [x] 7.6 Record all of it in `acceptance.md`, section *add-container (phase 4)*: what ran, the results next to
  the baseline, the restart run with the ids, the walkthrough, the token run, what the runs settled (the rewrite
  end to end, anything that differed from design.md), tests without ITB with their count, and the state everything
  was left in. Verify: `itb/check-public.sh` exits `0` and the section contains no token and no password.

## Workflow follow-up

- The driver decides whether the container takes over 8161 (design.md, Migration Plan) and updates the documents
  outside this repository listed in proposal.md.
- Archive the change after the driver's review of the acceptance record.
