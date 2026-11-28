# Design: add-test-suite-and-switch

Each claim is marked **verified** (read in a file or run today, 2026-11-28, with where) or **estimate** /
**inference**. "Live" means a read-only call against the running ITB 1.30.0 on port 9000. `maestro-tutorial` was
read at `627bbad`.

## Context

See proposal.md for the motivation. What shapes the approach:

- This repository is public. `maestro-tutorial` and `ch-iua-simulator` are private. Nothing here may depend on the
  first; the second may be named as a prerequisite of three test cases.
- The running ITB is `maestro-tutorial`'s: compose project `itb`, containers `itb-ui`, `itb-srv`, `itb-mysql`,
  `itb-redis`, ports 9000 and 8080 (**verified**, `docker ps`). A second ITB of another project runs on this
  machine on 9001 and 8082, with a matchbox on 8083 (**verified**, `docker ps`).
- The objects in it have fixed API keys: `gzl-domain`, `gzl-community`, `gzl-spec`, `gzl-actor`, `gzl-org`,
  `gzl-system` (**verified**: `setup-itb.sh`, and live `GET /api/rest/specification/gzl-spec` and
  `…/gzl-spec/actors` with the community key).
- Domain parameters today (**verified**, `SELECT` on `gitb.domainparameters`): `GazelleSimAdapter`
  `http://host.docker.internal:8160`, `HelloGazelleSimulator` `http://127.0.0.1:8081`, `IuaAsSimulator`
  `http://127.0.0.1:8102`, `McsdSimulator` `http://127.0.0.1:8648/mcsd-simulator`, and `FHIRValidator`, which is
  not ours.
- Listening now (**verified**, `nc`): 9000, 8080, 8160, 8081, 8102, 8091, 8648, 8649, 8659. 8161 is free.
- The six suite files and the three run scripts were read in full. They contain no key, token or password, no
  home-directory path and no host other than `127.0.0.1`, `localhost` and `host.docker.internal` (**verified**).
  What they do contain that needs a decision is listed in D3.

## Goals / Non-Goals

**Goals:**

- A reader with Docker, JDK 25, Python 3 and two public simulators can run `helloGazelle` and the mCSD runs from
  this repository alone.
- The driver can run the whole net from here against the existing ITB without setting anything up again.
- The same scripts, unchanged, run against the Python adapter.

**Non-Goals:**

- A second copy of anything `maestro-tutorial` keeps for Maestro (`maestro-demo`, `fhir-demo`, matchbox).
- Making the ch-iua test cases runnable without the private simulator.
- Changing what a test case does. The suite must stay comparable with the baseline.

## Decisions

### D1. Layout: one directory `itb/`, scripts flat in it

```
itb/
  README.md               the net: prerequisites and their values, setup, the runs, the comparison
  docker-compose.yml      ITB 1.30.0 (D2)
  env.sh                  defaults, sourced by every script: ITB_URL, the gzl-* keys, GAZELLE_SIM_ADAPTER, the
                          adapter check, the output directory
  setup-itb.sh            a fresh instance, then deploy-suite.sh
  deploy-suite.sh         the suite and the four parameters on an existing instance
  use-adapter.sh          bridge | python | <url>
  run-gazelle-sim.sh  run-mcsd.sh  run-iua-person.sh  run-timeout.sh  run-net.sh
  check-public.sh         D8
  testsuite/gazelle-sim/  testSuite.xml, testCases/*.xml
  simulators/             mcsd-directory-sut.py, start-mcsd-simulator.sh (D4)
  ui/                     package.json, package-lock.json, lib.mjs, mcsd.mjs, iua-person.mjs (D7)
  out/                    ignored: summaries, client logs, screenshots, the zipped suite
```

The brief suggested `itb/scripts/`. Flat instead: the scripts keep the relative names they have in
`acceptance.md`, in the plan and in the tutorial (`itb/run-mcsd.sh`), and setup and run scripts share `env.sh`.
The suite's zip is built on each deploy into `itb/out/` and is not tracked (`maestro-tutorial` builds it on each
run too, **verified** in `setup-itb.sh`; whether its zip is tracked there: it is not in `git ls-files`,
**verified**).

### D2. The repository carries its own ITB compose file

Decision: `itb/docker-compose.yml`, based on the official ITB compose file as `maestro-tutorial`'s is, with what
this net needs.

Why carry it, instead of naming ITB as a prerequisite: three settings are not in the official file and each one
stops a reader. `AUTOMATION_API_ENABLED=true` and a known `AUTOMATION_API_MASTER_KEY` on `gitb-ui`, without which
no script works; `extra_hosts: host.docker.internal:host-gateway` on `gitb-srv`, without which ITB on Linux does
not reach an adapter on the host (**verified** present and commented in `maestro-tutorial`'s compose file; that
each is necessary was established there, not rechecked today). About 50 lines, pinned to 1.30.0, the version the
bridge's types come from.

Differences from `maestro-tutorial`'s file, all deliberate:

| | `maestro-tutorial` | here | Why |
|---|---|---|---|
| Project name | `itb` (from the directory) | `name: gazelle-itb-bridge` | A directory named `itb` here would give the same project name and the same volume names. `docker compose up` from here would then act on the running instance and recreate containers whose configuration differs. **Inference** from how Compose names projects; the running project is `itb` (**verified**). |
| `container_name` | `itb-ui`, … | none | Two instances can then exist side by side. Scripts use `docker compose exec` instead of `docker exec itb-mysql`. |
| Ports | `9000:9000`, `8080:8080` on all interfaces | `127.0.0.1:${ITB_UI_PORT:-9000}:9000`, `127.0.0.1:${ITB_SRV_PORT:-8080}:8080` | Loopback only, as everything here; configurable so that a second instance can run. The other ITB on this machine publishes on `127.0.0.1` and works (**verified** in `docker ps`; that ours does too: **estimate**, checked by task 3.4). |
| `CALLBACK_ROOT_URL` | `http://localhost:8080/itbsrv` | `http://localhost:${ITB_SRV_PORT:-8080}/itbsrv` | It is the `Gitb-Reply-To` the bridge answers to (**verified** in `acceptance.md`: `http://localhost:8080/itbsrv/api/gitb`). |
| Master key | `maestro-tutorial-master-key` | `${ITB_MASTER_KEY:-gazelle-itb-bridge-local-key}` | A fixed, published value for a loopback instance, said so in the file. Not a secret; the README says to change it for anything else. |

`setup-itb.sh` (fresh instance) creates domain, community, specification, the actor `MaestroSUT`, organisation,
system, enables the automation API for the community by the same database write and `gitb-ui` restart as
`maestro-tutorial`'s script (there is no REST operation for it: the API description served at `GET /api/rest`
does not contain the word "automation", **verified** by a text search; the write itself was established in
`maestro-tutorial`, and with `docker compose exec` instead of a container name it is an **estimate** until task
3.4), calls
`deploy-suite.sh`, and creates the conformance statement. It uses the same `gzl-*` keys, so the run scripts need
no configuration on either instance. It refuses to run if `GET /api/rest/specification/gzl-spec` answers `200`
(the instance is set up already; live this call answers `200` here and `400` with `error_code` 519 for an unknown
key, **verified**). It does not create users: the vendor account for the walkthrough is made in the UI, as the
README describes (first-start wizard, *Create user*), taken from the tutorial's text.

A reader with an ITB of their own skips the compose file and `setup-itb.sh`, enables the automation API in the
community's settings, and runs `deploy-suite.sh` with their keys (`ITB_COMMUNITY_KEY`, `ITB_SPECIFICATION`,
then `ITB_ORG_KEY`, `ITB_SYSTEM`, `ITB_ACTOR` for the runs).

Alternative considered: prerequisite only, with the three settings in the README. Rejected: it cannot be run in a
check, and the fresh path would stay unverified.

### D3. What changes in the moved files

The suite, per file (**verified** by reading each):

| File | Change |
|---|---|
| `testSuite.xml` | description: "through the GITB REST messaging adapter gazelle-sim-adapter.py" becomes "through a GITB REST messaging adapter (gazelle-itb-bridge)" |
| `helloGazelle.xml` | name "Hello Gazelle through the adapter" stays; the comment naming `setup-itb.sh` and `gazelle-sim-adapter.py` is reworded |
| `helloGazelleUnknownSequence.xml`, `iuaHcpTokenSelfTest.xml` | none |
| `iuaHcpTokenPerson.xml` | none in steps or variables; comments keep naming `run-iua-person.sh`, which now is here |
| `mcsdDirectory.xml` | the comment "mcsd-directory-sut.py by default" stays true (D4) |

Ids, actor ids, step ids and descriptions, variables and defaults stay byte for byte, so that step lines compare
with the baseline. The actor of the system under test keeps the identifier `MaestroSUT`: the running instance has
the actor `gzl-actor` under that identifier (**verified** live), and a renamed actor would be created as a second
one with a generated key at the next deploy (**verified** as a comment in `setup-itb.sh`, established there).

The scripts:

- Defaults move to `env.sh`: `ITB_URL`, `ITB_ORG_KEY=gzl-org`, `ITB_SYSTEM=gzl-system`, `ITB_ACTOR=gzl-actor`,
  `ITB_COMMUNITY_KEY=gzl-community`, `ITB_SPECIFICATION=gzl-spec`, `GAZELLE_SIM_ADAPTER=http://127.0.0.1:8161`.
  These keys are identifiers chosen at setup, known to whoever reads `setup-itb.sh`; they are not credentials of
  anything outside a local instance.
- `run-iua-person.sh` finds the ch-iua checkout by `CH_IUA_SIMULATOR`; if unset it takes the sibling directory
  `ch-iua-simulator` next to this repository when it exists, and otherwise stops (today: a path through
  `maestro-tutorial`'s parent, **verified**).
- It reads (B)'s copy of the reference client, the public JWK Set for the onboarding and the key file path it
  passes to `iua-client.py`, from `IUA_AS_SIM_WORK`, default `/tmp/ch-iua-as-sim`. **This default stays**: it is
  (B)'s own default work directory, a place where a generated test key lies at run time, not a key. It is the one
  `/tmp` key path in the moved files; named here so that the driver can decide otherwise.
- The client's log goes to `itb/out/` instead of a fixed file in `/tmp`. It can contain tokens of a test session,
  so it is in the ignored directory and never in a summary.
- New in every script: expected results and the exit code, the adapter check (D5), `SKIP_IUA` (spec).
- `run-timeout.sh` is the start call of `acceptance.md` (**verified** there, with `acknowledgeTimeout` 5000) plus
  the polling and the four checks of the spec. `ACK_TIMEOUT_MS` overrides 5000.

### D4. What the mCSD runs need is brought along; Hello Gazelle and ch-iua are prerequisites

- **Hello Gazelle** is public (`ehealthsuisse/ru-simulation-api`, subproject `hello-gazelle-simulator`). The
  README gives the clone, the build (JDK 25, `-Dmaven.javadoc.skip=true`) and the one start command with the two
  settings it needs (port 8081, an unreachable `websocket.url.base`), taken from `start-ru-simulators.sh`
  (**verified** there; the command itself is rerun by nobody in this change, the simulator is already up).
- **The Gazelle mCSD simulator** is public (`gazelle/public/simulation/mcsd-fhir-simulators` on GitLab Inria). It
  needs four settings and a generated resource index to start locally, about 40 lines of shell (**verified** in
  `start-mcsd-simulator.sh`). Decision: bring a trimmed `itb/simulators/start-mcsd-simulator.sh` (no Maestro text,
  no default path into the workspace: `MCSD_HOME` is required; JDK from `JAVA_HOME` or `MCSD_JAVA_HOME`).
- **The Directory under test** is `mcsd-directory-sut.py`, 322 lines, standard library, in `maestro-tutorial`.
  Without a Directory no mCSD run can pass, and the negative run needs its `--no-traceparent`. Decision: publish a
  copy in `itb/simulators/`. Checked: it contains no secret; its one token is the fixed placeholder
  `mcsd-directory-sut-does-not-check-this`, which is in this repository's test fixtures already (**verified**,
  `acceptance.md` phase 1). Its docstring refers to `mcsd-simulators.md`, which is reworded. `maestro-tutorial`
  keeps its own copy for its Maestro runs; two copies of a stub are accepted. **For the driver to confirm**: this
  publishes a file from the private repository.
  Alternative: describe what a Directory must answer and leave the reader to provide one. Rejected: then the
  public half of the net cannot be run from here.
- **ch-iua (B)**, its client `iua-client.py` and the ch-oidc realm are private. Three test-case runs and the
  timeout run need them. The README says so, lists what must run (the realm on 8091, (B) on 8102, a checkout with
  `iua-client.py`, (B)'s work directory), and gives `SKIP_IUA=1`. The test cases stay in the suite: they are the
  only ones that exercise a BOOLEAN parameter and the interaction relay.

### D5. Scripts check the adapter; they do not start it

Decision: every run script calls `GET <adapter>/getModuleDefinition` first and stops with the bridge's build and
start commands if it does not answer `200`. Both adapters answer it (**verified** live for the Python adapter on
8160: `200`, and `GET /interactions` `200`; for the bridge in the README and its tests).

Why not start the bridge: a script that starts a JVM leaves a process nobody owns, needs the build and a JDK 25
it would have to find, and would make the same script behave differently against the Python adapter. The standing
rule that a started bridge is stopped by its PID needs someone who knows the PID.

What the check does not cover: ITB chooses the adapter by its parameter, the scripts by `GAZELLE_SIM_ADAPTER`,
and ITB's REST API has no operation that reads a domain parameter (**verified** in the API listing: `/configure/domain`
has `put` and `post` only; established in `acceptance.md` as well). The two can disagree. `run-net.sh` therefore
takes the adapter as its argument and calls `use-adapter.sh` itself before the runs; a single script trusts the
caller. If they disagree, `run-iua-person.sh` finds no pending interaction and says so; the other scripts run
through whatever ITB uses.

`use-adapter.sh` derives ITB's view of the address from the host's: `127.0.0.1` or `localhost` becomes
`host.docker.internal`. `GAZELLE_SIM_ADAPTER_URL` overrides that for an ITB that is not in Docker.

### D6. Not diverged: two summaries and `diff`

`run-net.sh <label>` sets the parameter (D5), runs `run-gazelle-sim.sh`, `run-mcsd.sh`, `run-iua-person.sh`,
`SKIP=1 run-iua-person.sh` and `run-timeout.sh`, and writes `itb/out/net-<label>.txt`: the scripts' result, step
and item lines, with these removed: session ids and every other UUID, the issuer path of a (B) session, times,
report sizes, session-log lines. Which other values change between two runs is an **estimate** until two bridge
runs are compared with each other (task 5.2); whatever that shows is added to the filter, and nothing else.

Diverged means: `diff itb/out/net-bridge.txt itb/out/net-python.txt` prints a line. The three deliberate
differences the README names (a non-object body, non-string answers, a posted `completed`) are not exercised by
the net, so the expected diff is empty (**inference**: phase 2's runs showed the same steps and items for both
adapters, compared by reading, not by `diff`).

The comparison needs the Python adapter, which is private. A public reader has nothing to compare with; the
README says the check is for whoever maintains both.

The UI walkthrough is not part of the summary. Its two results are recorded for the bridge. Whether it is repeated
against the Python adapter is not asked by the brief; it is run once more there only if the summaries differ.

### D7. The walkthrough: Playwright in `itb/ui/`, no state on disk

The scratch scripts were read (`lib.mjs`, `lib2.mjs`, `m.mjs`, `i.mjs`, `p2login.mjs`; the password file next to
them was not opened). What they have that cannot move as it is (**verified**):

| In the scratch scripts | Here |
|---|---|
| Playwright imported from an absolute path in the home directory | `itb/ui/package.json` with `playwright` pinned (1.62.1 is what the scratch scripts ran with, **verified**), `npm ci`, `npx playwright install chromium` |
| the password read from a file in the scratch directory | `ITB_VENDOR_PASSWORD`, required; `ITB_VENDOR_USER` default `vendor@example.org` (an invented test user) |
| the login in its own script, the session kept in `state.json` | each script logs in itself in a fresh browser context and writes no storage state: a stored session is a credential |
| test pages opened by instance ids (`…/organisation/test/3/1/1/execute?tc=8`) | found by name: *My conformance statements*, the specification, the run button on the row of the test case. The scratch `v.mjs` does this for mCSD (**verified** it exists; that the selector is stable: **estimate**). `ITB_UI_TEST_URL` overrides, for an instance where it fails. |
| the ch-iua checkout by an absolute home path, (B)'s work directory fixed | `CH_IUA_SIMULATOR` and `IUA_AS_SIM_WORK`, as `run-iua-person.sh` |
| screenshots, `instruction.txt`, `client.log` in the working directory | `itb/out/ui/` |
| the result read by a person from the printed dialog text | the script asserts it: the step report of the wait step contains `PASSED` and the test's result shows success; exit code. How the page shows the overall result: **estimate**, settled at apply. |

The tip dialogs, the onboarding fields `#input-0` and `#input-1`, the view button and the two closes are taken
over as they are (**verified** working today in the driver's run of 13:27, per `acceptance.md`).

Alternative: a Python or Java UI test in the Maven build. Rejected: the walkthrough needs a running ITB, a vendor
account and a private simulator; it is a script of the net, not a unit test.

### D8. The publication check

`itb/check-public.sh` runs over `git ls-files`, and over the patches of the commits that `origin/main` does not
have. It fails on: an absolute path in a user's home directory or in a session scratch directory; a PEM private
key block; a link in a Markdown file whose target leaves the repository; the word `maestro-tutorial` in any file
under `itb/` that is not Markdown, or as part of a path that a script, test or compose file uses. Prose that
mentions `maestro-tutorial` as the home of the reference adapter stays allowed: the existing README, specs and
`acceptance.md` do (**verified**).

State today (**verified**): the tracked files and the whole history contain no home-directory path
(`git grep`, `git log -p --all`). `main` equals `origin/main`. `.gitignore` already excludes `*.pem`, `*.der`,
`*.jwt`, `*.p12`, `*.jks`.

The check is a script and a task, not a JUnit test: it needs `git`, and it must run before each commit of this
change, including on files that the build does not see.

The artifacts of this change name the forbidden patterns in words and do not spell them, so that they pass the
check themselves.

### D9. The switch, and one home for the suite

In this repository the switch is three defaults (`env.sh`, `deploy-suite.sh`, `use-adapter.sh`), the README's
status paragraph, and `openspec/config.yaml` (context: the net is here; apply guidance: the parameter is left at
`:8161`, not set back to `:8160`).

Recommendation for `maestro-tutorial`: **remove** its copy of the suite and of the three run scripts, and deploy
from here. Reasons: the suite is the bridge's acceptance net, and two copies of a TDL file drift without anyone
running both; a private repository may depend on a public one, not the reverse; `maestro-tutorial` has needed a
workspace checkout for the simulators all along (`../../ch-iua-simulator`, `../../ch-oidc-simulator`,
**verified** in its scripts), so it is not self-contained today. What it loses: `./setup-itb.sh` alone no longer
gives the `gazelleSim` suite without this repository checked out next to it; the script should say so and go on
with the two other suites.

### D10. The state this change leaves

`GazelleSimAdapter` at `http://host.docker.internal:8161`; the bridge started for the runs stopped by its PID; the
Python adapter, ITB and the simulators running as found; the throwaway ITB of task 3.4 removed with its volumes.
With the bridge stopped, a `gazelleSim` test case started in ITB fails at its first step until a bridge runs. The
alternative, leaving the bridge running, contradicts the standing rule and is the driver's call at review.

## What maestro-tutorial needs afterwards

Not edited by this change. For the driver, assuming the recommendation of D9. Paths are in `maestro-tutorial`.

| File | Change |
|---|---|
| `itb/testsuite/gazelle-sim/` (six files) | remove |
| `itb/run-gazelle-sim.sh`, `itb/run-mcsd.sh`, `itb/run-iua-person.sh` | remove |
| `itb/setup-itb.sh` | drop `SIM_SUITE` and its zip step, the four `PUT /configure/domain` calls for `GazelleSimAdapter`, `HelloGazelleSimulator`, `IuaAsSimulator`, `McsdSimulator`, and the suite from the deploy loop; after the conformance statement call `../../gazelle-itb-bridge/itb/deploy-suite.sh` with `ITB_URL`, when that file exists, else print where to get it; drop `GAZELLE_SIM_ADAPTER_URL` and the three simulator variables (the bridge's script has them, default `:8161`); in the closing text replace the *Gazelle simulators from ITB* block by a pointer to `gazelle-itb-bridge/itb/README.md`; the comment on line 24 |
| `itb/gazelle-sim-adapter.py` | stays, on 8160. Its header: a readable reference; ITB uses the bridge by default; `gazelle-itb-bridge/itb/use-adapter.sh python` selects it |
| `itb/docker-compose.yml` | unchanged |
| `itb/README.md`, section *Gazelle simulators from ITB* | the heading's "(GITB REST messaging adapter)" and the first paragraph: the bridge is in between by default, this adapter is the reference; the diagram's `:8160`; the results table's *Run with* column and the command block (scripts now `../../gazelle-itb-bridge/itb/…`, the bridge's start command instead of `python3 gazelle-sim-adapter.py`); the two `/interactions` example lines (`:8160`); the paragraph *A Quarkus port* and the one after it ("stays the default until phase 3"): rewrite as done, with `use-adapter.sh`; the bullet *Two addresses per simulator* (`:8160` twice); mentions of `run-iua-person.sh` and `run-mcsd.sh` as local files |
| `itb/README.md`, section *Run it* and *The test suite* | check for a mention of the `gazelleSim` suite; say where it is |
| `itb-gui-tutorial.md` | the intro's link to `itb/gazelle-sim-adapter.py`; the port table row 8160 (now 8161, the bridge, started from `gazelle-itb-bridge`) and the *Started from* column; the diagram's `adapter :8160`; *Before you start*: the last block (start the bridge, `docker compose up -d && ./setup-itb.sh`); the link to `itb/testsuite/gazelle-sim/`; *Over the REST API instead*: the two script paths. The screenshots stay valid: the test cases and their names are unchanged |
| `TODO.md`, item 2d and the summary near line 27 | the suite and scripts moved, the bridge is the default, the adapter is the reference |
| `ru-simulators.md`, `start-ru-simulators.sh`, `ru-simulation-api-iua-sim-client-pr.md` | matched a search for these names or for the port; check whether a line refers to the adapter or the moved scripts (not read for this design) |
| `itb/gazelle-sim-adapter.log` | untracked run output; nothing to do |

The running ITB needs nothing from the driver: this change redeploys the suite from here and sets the parameter.

If the driver prefers to keep the copies: keep the six files and three scripts, change only the default
`GAZELLE_SIM_ADAPTER_URL` in `setup-itb.sh` and the adapter default in `run-iua-person.sh` to 8161, and accept
that the two suites must be kept equal by hand.

## Documents outside this repository

Not edited by this change. In the ahdis/gazelle workspace:

| Document | What |
|---|---|
| `AGENTS.md` | the layout rows `gazelle-itb-bridge/` (the net and the ITB setup are in `itb/`, the bridge is ITB's default, the parameter's value, `use-adapter.sh`) and `gazelle-itb-bridge-plan.md` (phase 3 done, next phase 4); the row `maestro-tutorial/itb-gui-tutorial.md` (through the bridge, not `itb/gazelle-sim-adapter.py`) |
| `gazelle-itb-bridge-plan.md` | the phase table (3 done, with commit ids); the acceptance net table (script paths, the timeout script, the walkthrough's place); the runtime table (8160: reference, 8161: default; where the compose file is); the paragraph on the Python adapter |
| `setup.md` | the second machine: Node.js and `npm ci` in `itb/ui` for the walkthrough; that the vendor password is not carried by git; the parameter's value |
| `README.md`, `bootstrap.sh`, `open-id-connect-simulator-plan.md` | matched a search for the repository or script names; check (not read for this design) |
| `WORKSPACE.md`, `DEVELOPING.md` | check for the adapter, the port or the phase |
| `ch-iua-simulator` and `ch-oidc-simulator` documents | no match for `run-iua-person`, the adapter or 8160 in their Markdown (**verified** by search); nothing expected |

## Risks / Trade-offs

- [`docker compose` from `itb/` here touching the running instance] → the project name is set in the file (D2);
  task 3.4 uses other ports; the tasks never run `up`, `down` or `restart` against project `itb`.
- [A redeploy changes the running suite] → same ids and steps, so the test cases are replaced by equal ones; the
  first run after the deploy is compared with the baseline before anything else. The files in `maestro-tutorial`
  remain until the driver removes them, so going back is one `setup`-free redeploy from there.
- [The parameter left at `:8161` with no bridge running] → named in D10 and in the final report; one
  `use-adapter.sh python` reverts it.
- [The password in an environment variable appears in a command line the session records] → it is set once in the
  shell that runs the walkthrough, not written in a file or a task note; the scripts never print it; the acceptance
  record names the user, not the password.
- [UI selectors by name break on another ITB version or language] → pinned to 1.30.0; `ITB_UI_TEST_URL` as a way
  around; the walkthrough is one line of the net, not a gate of the build.
- [A second ITB on this machine for task 3.4 costs memory and minutes] → started, used for two test cases and
  removed with `down -v`; if it cannot start, the fresh path is recorded as not verified, not as passed.
- [Publishing the Directory stub] → for the driver to confirm (D4); if refused, the file is not committed, the
  README describes what a Directory must answer, and the fresh path's mCSD run is dropped from task 3.4.
- [The summary filter hides a real difference] → it removes values by pattern (UUIDs, times, sizes), never whole
  step or item lines; the filter is in the repository and shown in `acceptance.md`.

## Migration Plan

1. Land the files and the tests without touching ITB (groups 1, 2, 4 of the tasks).
2. Deploy from here to the running ITB with the parameter still at `:8160` and run one test case: the moved suite
   works through the Python adapter.
3. Start the bridge, `use-adapter.sh bridge`, the whole net, the walkthrough.
4. `use-adapter.sh python`, the net again, compare.
5. `use-adapter.sh bridge`, one test case as the last run, stop the bridge.

Rollback: `itb/use-adapter.sh python` (or the `POST /api/rest/configure/domain` call in `acceptance.md`), and a
redeploy of the suite from `maestro-tutorial` while it still has it.

## Open Questions

- Whether the walkthrough should also produce the tutorial's screenshots (`maestro-tutorial/images/itb-tutorial/`)
  in one run. Not needed for acceptance; the scripts keep the same shots in `itb/out/ui/` either way.
- Whether `gzl-*` and `MaestroSUT` should get bridge-specific names once `maestro-tutorial` no longer shares the
  instance. A later change; it needs a new instance or a migration of the existing objects.
