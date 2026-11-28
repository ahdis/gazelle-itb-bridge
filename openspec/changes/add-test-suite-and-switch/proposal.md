# Proposal: add-test-suite-and-switch

Phase 3 of the plan (`gazelle-itb-bridge-plan.md` in the ahdis/gazelle workspace).

## Why

Since phase 2 the bridge gives the same results as the Python adapter on the whole acceptance net, but the net is
not here: the GITB TDL test suite, the run scripts and the ITB setup are in the private repository `maestro-tutorial`,
the timeout run is a `curl` call in `acceptance.md`, and the UI walkthrough is a set of scratch files. A reader of
this public repository can build the bridge and cannot test it against ITB, and ITB still uses the Python adapter
by default. This change brings the net here and makes the bridge the adapter ITB uses.

## What Changes

- **The test suite moves here**: `gazelleSim` with its five test cases (`helloGazelle`,
  `helloGazelleUnknownSequence`, `iuaHcpTokenSelfTest`, `iuaHcpTokenPerson` with `skipInteractions`,
  `delegateInteractions` and `acknowledgeTimeout`, `mcsdDirectory`) to `itb/testsuite/gazelle-sim/`. Ids, actors,
  steps and variables are unchanged; only descriptions and comments that name the Python adapter are reworded.
- **The run scripts move here** (`itb/run-gazelle-sim.sh`, `itb/run-mcsd.sh`, `itb/run-iua-person.sh`), with a new
  `itb/run-timeout.sh` for the run that is a start call in `acceptance.md` today, and `itb/run-net.sh` for all of
  them in one go. New: each script knows its expected results and exits non-zero when one differs.
- **The UI walkthrough becomes repository scripts** in `itb/ui/` (Playwright): the vendor's password comes from an
  environment variable, no password and no browser session is stored, screenshots go to an ignored directory.
- **ITB setup from here**: `itb/docker-compose.yml` (ITB 1.30.0), `itb/setup-itb.sh` for a fresh instance,
  `itb/deploy-suite.sh` to deploy the suite and the domain parameters to an instance that exists already, and
  `itb/use-adapter.sh` to point `GazelleSimAdapter` at the bridge or at another adapter.
- **What the mCSD runs need comes along**: the Directory stub and a start script for the public Gazelle mCSD
  simulator (`itb/simulators/`). Hello Gazelle is public and documented as a prerequisite. The ch-iua test cases
  stay; they need a private simulator, which `itb/README.md` says, with how to skip them.
- **The switch**: every default becomes the bridge. `GazelleSimAdapter` defaults to
  `http://host.docker.internal:8161`, the scripts to `http://127.0.0.1:8161`. `GAZELLE_SIM_ADAPTER` still
  overrides, so the same scripts run against the Python adapter on 8160.
- **A "not diverged" check**: `run-net.sh` writes a summary without the values that change per run; two summaries,
  one per adapter, are compared with `diff`. Any difference counts as diverged.
- **A publication check**: `itb/check-public.sh` looks for home-directory paths, private keys, links out of the
  repository and dependencies on `maestro-tutorial` in the tracked files and in the commits not yet pushed.
- **Tests without ITB**: a JUnit test validates the suite against `schema/gitb_tdl.xsd` and checks it against the
  bridge's module definition.
- `README.md`, `acceptance.md` and `openspec/config.yaml` are updated: the net is here, the bridge is the default.

No change to the bridge's Java code or to either of its APIs is planned. If a run from here differs from the
baseline, the cause is fixed and named in `acceptance.md`.

### Out of scope

- Editing `maestro-tutorial` or any document outside this repository. `design.md` lists the exact changes
  (sections *What maestro-tutorial needs afterwards* and *Documents outside this repository*); the driver makes
  them.
- Removing or changing the Python adapter. It stays in `maestro-tutorial` on 8160 as a readable reference.
- Renaming the suite's ids or actors (`gazelleSim`, `MaestroSUT`, `GazelleSimulator`) or the API keys `gzl-*`.
- A container image for the bridge, health endpoints, authentication, persisted interactions (phase 4).
- The other test suites of `maestro-tutorial` (`maestro-demo`, `fhir-demo`, `helloWorld`) and matchbox.
- Validation services. Changes to ITB or to a simulator. Filing anything upstream. Pushing.

### Assumptions (where the plan leaves a question open)

- **The repository carries its own ITB compose file**, with configurable ports and its own project name. A reader
  must get three settings right that the official compose file does not have; see design D2.
- **Scripts check that the adapter answers and say how to start it; they do not start the bridge.** See design D5.
- **`maestro-tutorial` should remove its copy of the suite and of the three run scripts** and deploy from this
  repository. One home for the suite; see design D9. This is a recommendation for the driver.
- **The mCSD Directory stub is published here as a copy.** It is the driver's own file from the private repository,
  so this is for the driver to confirm at review; see design D4.
- **At the end `GazelleSimAdapter` is left at `http://host.docker.internal:8161`** and the bridge this change
  started is stopped by its PID. Until someone starts the bridge, the `gazelleSim` test cases fail at their first
  step. The driver confirms or reverses this at review; see design D10.

## Acceptance

All from this repository's scripts, against the running ITB 1.30.0. Baseline: the Python adapter's results in the
plan, repeated through the bridge in `acceptance.md` (phases 1 and 2).

| Script | Must give | Baseline |
|---|---|---|
| `itb/run-gazelle-sim.sh` | `helloGazelle` SUCCESS, `helloGazelleUnknownSequence` FAILURE at setup, `iuaHcpTokenSelfTest` SUCCESS | SUCCESS / FAILURE as expected / SUCCESS, 21 PASSED |
| `itb/run-mcsd.sh` | seven Directory sequences SUCCESS, the run against the stub without `traceparent` FAILURE | 7 × SUCCESS, FAILURE as expected |
| `itb/run-iua-person.sh` | SUCCESS, the acknowledgement completed through `/interactions` | SUCCESS, 21 PASSED |
| `SKIP=1 itb/run-iua-person.sh` | SUCCESS, the acknowledgement skipped | SUCCESS |
| `itb/run-timeout.sh` | FAILURE about 5 s after the step started, (B) not resumed, nothing left pending | FAILURE after about 5 s |
| `itb/ui/` walkthrough as the vendor user | mCSD Directory SUCCESS, *ch-iua HCP Token Request, run by a person* SUCCESS | SUCCESS, SUCCESS |

First with `GazelleSimAdapter` at `:8161` and the bridge. Then the same scripts with `GAZELLE_SIM_ADAPTER` at the
Python adapter on 8160 and the parameter at `:8160`; the two summaries of `run-net.sh` must not differ. Both are
recorded in `acceptance.md`. In addition `setup-itb.sh` is run once against a second, throwaway ITB from this
repository's compose file on other ports, to show the path a reader takes.

## Capabilities

### New Capabilities

- `acceptance-net`: the test suite `gazelleSim`, the scripts that run it against an ITB and state the expected
  results, the ITB setup that deploys it and selects the adapter, the comparison of two adapters, and the rules
  that keep the published files free of secrets and of dependencies on private repositories.

### Modified Capabilities

None. The requirements of `simulation-messaging` and `interaction-relay` do not change.

## Impact

- New directory `itb/` (suite, scripts, compose file, simulator helpers, UI walkthrough, its own `README.md`).
- One new test class and no new Maven dependency: `gitb-types-specs` 1.30.0 is a test dependency already.
- A new development dependency for the walkthrough only: Node.js with `playwright` (in `itb/ui/package.json`).
- `.gitignore` gains `itb/out/` and `itb/ui/node_modules/`.
- The running ITB: the suite is redeployed from here (same ids, so the same test cases), and `GazelleSimAdapter`
  changes value. Nothing else in it is touched; no service is stopped except a bridge this change starts.
- `maestro-tutorial` and the workspace documents need the changes listed in `design.md`; not made here.
