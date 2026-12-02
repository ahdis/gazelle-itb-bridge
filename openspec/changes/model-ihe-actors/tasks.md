# Tasks: model-ihe-actors

Decisions D1–D6 are in design.md; requirement names are those of `specs/acceptance-net/spec.md`. Build and test
with JDK 25 and system `mvn`: `mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install`.

Prerequisite: `add-test-cases-more-simulators` is archived (its specs synced), so that this change's delta applies
to the requirements it was written against.

Standing rules for every task: no change to `src/main` (a drawing that needs one stops the apply with a report);
never commit a key, token or password, and never write `OIDC_TEST_PASSWORD`, `ITB_VENDOR_PASSWORD` or a token to a
file in the repository or to `itb/out/`; do not stop, rebuild or restart ITB, the bridge's container, the realm or
any service you did not start; the realm's mode is switched by the driver only; `GazelleSimAdapter` is changed
with `itb/use-adapter.sh` only and is `http://host.docker.internal:8161` again at the end; no script and no task
deletes an actor, statement or session in ITB; commit on `main`, do not push, run `itb/check-public.sh` before
every commit.

## 1. What ITB 1.30.0 draws (before any test case is edited)

Each probe runs on a **throwaway ITB 1.30.0** (`itb/docker-compose.yml` with its own `COMPOSE_PROJECT_NAME` and
ports, set up with `setup-itb.sh`, removed afterwards with its volumes), never on the shared ITB, so that it runs
while `add-test-cases-more-simulators` is still running on the shared one. The probe suite `probeActors` and its
scripts live in the scratchpad; one test case per question, run against a Hello Gazelle simulator and the bridge,
and looked at in the UI. Results and screenshots' descriptions go to `probe.md` in this change's folder (not to
`acceptance.md`, which the other change is still writing); task 5.4 carries them into `acceptance.md`.

- [x] 1.1 Names and lanes: a suite with a SUT actor *Probe Client* and a simulated actor `Sim` with
  `hidden="true"`, a test case with `<gitb:actor id="Sim" role="SIMULATED" name="Probe simulator (B)"/>` and an
  `interact with="ProbeClient"`. Record with a screenshot: does the lane read *Probe simulator (B)*; is `Sim`
  offered when creating a conformance statement; what the USER lane reads with `with` and without it, and with
  `userName` set. Decide D2 (per test case name, or the fallback) and D4, and write the decision and the
  screenshot names into design.md's D2 and D4.
- [x] 1.2 Arrows: in the same suite, `btxn`, `send` and `etxn` with `from="Sim" to="Sim"`; a `receive` with
  `from="Sim" to="ProbeClient"`; and a `receive` with `from="ProbeClient" to="Sim"`. Record whether the deploy
  accepts each one (its validation report), whether the session runs, and how each step is drawn. Then run a
  failing report (Hello Gazelle with a sequence that FAILS, or the bridge's stub through `TestSuiteTest`'s data if
  none) and record whether the `receive` turns red and lists its items. Decide D3 (self-arrow or *Test bed* actor;
  the direction of the report's step for (C), (D), the RP simulator and mCSD) and record it in design.md's D3.
- [x] 1.3 REST answers: `PUT /api/rest/actor` for an actor that exists, `PUT /api/rest/conformance/{system}/{actor}`
  for a statement that exists, a deploy with `updateSpecification: true` that renames an existing actor, and how
  to read whether an actor or statement exists (`GET` operations listed at `GET /api/rest`). Record the status
  codes and bodies in `probe.md`, as D5's input.

## 2. The suite and its test cases

- [ ] 2.1 `testSuite.xml`: the actors of the requirement "The test suite gazelleSim" (ids, names, `MaestroSUT`
  renamed, the simulated actor as decided in 1.1). `TestSuiteTest`: each test case has exactly one SUT actor, the
  one of the table, and one simulated actor; no lane is named *System under test* or *Gazelle simulator*. Verify:
  `mvn test` fails on the old test cases with a message naming them.
- [ ] 2.2 The nine test cases: SUT actor, simulator name, `with` on every `interact`, `userName` where there is an
  `interact` (D4), the control calls and the
  report's step as decided in 1.2, and the report's `desc` naming the exchange and the simulator (requirements
  "Each test case names the actors it shows" and "The diagram follows the real traffic"). Sequences, inputs,
  variables and dialog fields unchanged. `TestSuiteTest`: for each test case, the `from`/`to` of its report's step
  are those of the requirement's table, no `send` has the SUT actor as `to`, and a diff of each file's inputs,
  variables and `request`s against `c0c44cc` is empty (scenario "The sequences are unchanged"). Verify: `mvn test`
  passes.

## 3. Setup, deploy and scripts

- [ ] 3.1 `env.sh`: one `ITB_ACTOR_…` per SUT actor with the keys of D1, each overridable and commented with its
  actor. `deploy-suite.sh`: create the missing SUT actors before the deploy and the missing statements after it,
  by the answers found in 1.3, and print one line per actor and per statement. `setup-itb.sh`: no longer creates
  `MaestroSUT` and its statement itself, but leaves both to `deploy-suite.sh`. Verify against the shared ITB, once `add-test-cases-more-simulators` is archived:
  the first run creates six actors and six statements, a second run creates none and exits `0`, and
  `ITB_SPECIFICATION=nope` creates nothing (requirement "Deploying the suite to an existing ITB", all scenarios).
- [ ] 3.2 Each run script starts its test cases under their actor (requirement "A test case starts under its
  actor"): `run-gazelle-sim.sh` per test case, `run-mcsd.sh`, `run-iua-person.sh`, `run-timeout.sh`,
  `run-iua-as.sh`, `run-iua-rs.sh`, `run-oidc-idp.sh`, `run-oidc-rp.sh`. Verify: each script's header names its
  actor variable, and a script given a wrong actor key fails with ITB's 506 (probe.md, 1.3) and says so.
- [ ] 3.3 `setup-itb.sh` on a throwaway ITB (own `COMPOSE_PROJECT_NAME` and ports, removed afterwards), scenario
  "From nothing to a passing run". Verify: `TEST_CASES=helloGazelle itb/run-gazelle-sim.sh` against it ends with
  SUCCESS, and its system has seven statements.
- [ ] 3.4 `itb/README.md`: the actors and their keys, the diagram (lanes, the control calls, the report's step as
  the graded exchange), what an ITB set up before this change needs (one `deploy-suite.sh`), and that old sessions
  stay under the Demo statement. `README.md`: one line on the actors.

## 4. The walkthrough

- [ ] 4.1 `itb/ui/lib.mjs` opens the statement by the actor's name (D6), and each part passes the actor of its
  test case. Verify: `node itb/ui/alone.mjs nope` still exits `2` before a browser opens.
- [ ] 4.2 **With the driver** (`ITB_VENDOR_PASSWORD`, and `OIDC_TEST_PASSWORD` for `oidcIdpCodeFlow`): the
  walkthrough's three parts, `iua-person.mjs` and `alone.mjs` for its three test cases. Verify: each ends with
  SUCCESS, and the screenshots in `itb/out/ui/` show the lanes and arrows of the requirements' scenarios "The
  person's test case" and "A test case without a person". Name the screenshots in `acceptance.md`.

## 5. The acceptance net

- [ ] 5.1 `itb/run-net.sh bridge` (default part) and, with the driver's facade mode, `REALM=facade
  itb/run-net.sh bridge`. Verify: both exit `0` with the summaries of the baseline in `acceptance.md`
  (add-test-cases-more-simulators, `c0c44cc`), session ids aside; record both next to the baseline.
- [ ] 5.2 `itb/run-net.sh python` (ask the driver to start the Python adapter on 8160) and compare its summary with
  5.1's. Verify: identical; `GazelleSimAdapter` is the bridge again afterwards.
- [ ] 5.3 Negative runs (requirement "A failed grade shows on the exchange it grades"):
  `EXPECT="iuaRsAcceptsValidTokens=FAILURE"` with a defect of the reference Resource Server, the same for
  `run-iua-as.sh`, and `helloGazelleUnknownSequence`. Verify in ITB's UI: the report's arrow (or the set-up step
  for the unknown sequence) is the first red step and lists its error items; screenshot named in `acceptance.md`.
- [ ] 5.4 `acceptance.md`: the section *model-ihe-actors*, with the probe results of group 1, the decisions taken,
  the runs of 5.1–5.3 next to the baseline, and what an existing ITB showed after the deploy (old sessions under
  the Demo statement). `openspec/config.yaml`: the context names the actors. `itb/check-public.sh` passes;
  commit.

## Workflow follow-up

- Archive the change (`/opsx:archive`), syncing `acceptance-net`.
- In the workspace, not in this repository: re-record the walkthrough videos (`ITB_UI_VIDEO`) and update the
  screenshots of `maestro-tutorial/itb-gui-tutorial.md` (design, open question 1).
