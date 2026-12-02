# Probe: what ITB 1.30.0 draws (task group 1)

Run on 2026-12-02 on a **throwaway ITB 1.30.0**: `itb/docker-compose.yml` as compose project `gzl-probe`, UI 9100,
test engine 8180, set up with `setup-itb.sh`, removed afterwards with its volumes. The shared ITB on 9000 was not
touched. The adapter was the bridge container on 8161 (`GazelleSimAdapter` = `http://host.docker.internal:8161`),
used and not restarted. Simulators: Hello Gazelle on 8081 (started for the probe and stopped afterwards) and the
stub [`fail-stub.py`](fail-stub.py) on 8171. The stub answers a setup with `switch-to-execution` and posts the
bridge's recorded `src/test/resources/reports/mcsd-failed.json` to the callback.

The probe suite is in [`suite/`](suite/). It validates against `gitb_tdl.xsd` 1.30.0. It was deployed to a
specification of its own (`gzl-probe-spec`) with `ignoreWarnings: false`. It has two SUT actors, *Probe Client* and
*Probe Server*, and one simulated actor `Sim` with `hidden="true"`. The diagrams were read as the instance's
administrator in the *Session dashboard*.

Baseline on the same instance: `ITB_URL=http://localhost:9100 TEST_CASES=helloGazelle itb/run-gazelle-sim.sh` ended
with SUCCESS (steps 1–5) before the probe.

## 1.1 Names and lanes

| Probe | What was set | What ITB drew |
|---|---|---|
| `pNames` | `<gitb:actor id="Sim" role="SIMULATED" name="Probe simulator (B)"/>`, two `interact`, one with `with="ProbeClient"` and one without | lanes *Probe simulator (B)*, *SUT: Probe Client*, *USER: Probe Client*, *Test Engine*. Both `interact`s on the same USER lane ([screenshot](probe1-names-self-arrows.png)) |
| `pUserName` | as `pNames`, plus `<actors userName="Person at the Probe Client" engineName="Test bed">` | lanes *Probe simulator (B)*, *SUT: Probe Client*, *USER: Person at the Probe Client*, *Test bed* ([screenshot](probe2-username-enginename.png)) |
| `pReverse`, `pFail` | no `interact` | no USER lane at all |

Further findings:

- **`TestRole name` is honoured.** The suite's name of `Sim` (*Gazelle simulator*) appears in no diagram. One
  simulated actor renamed per test case is enough.
- **`with` changes nothing when there is one SUT actor.** Without it, ITB binds the `interact` to the SUT actor
  too. It is set anyway, to make the binding explicit.
- **`userName` and `engineName` replace the lane labels.** Without `userName` the USER lane carries the SUT actor's
  name, which is the doubled *System under test* of the original screenshot.
- **`hidden="true"` hides the simulated actor where it matters.** With statements for *Probe Client* and *Probe
  Server* in place, the administrator's *Create statements* page said "All available conformance statements are
  already created", so `Sim` was not offered. The REST API is less strict: `PUT /conformance/gzl-system/<Sim's
  key>` answered 200 and created a statement for the hidden actor, which was deleted again (`DELETE` → 200).
  Scripts must therefore create statements for SUT actors only.
- **The statement list follows the number of actors.** A specification with one actor is listed under its own
  name only (*Gazelle simulators from ITB*). A specification with several actors lists one row per actor under its
  name (*Probe actors (throwaway)* → *Probe Client*, *Probe Server*).

## 1.2 Arrows

| Probe | Steps | Deploy | Run | Drawn |
|---|---|---|---|---|
| `pNames` | `btxn`, `send` setup and resume, `etxn` with `from="Sim" to="Sim"`; `receive` from `ProbeClient` to `Sim` | accepted, no warnings | SUCCESS | setup and resume as loops on the simulator's lane; the report from the SUT lane to the simulator |
| `pReverse` | the same control calls; `receive` from `Sim` to `ProbeServer` | accepted, no warnings | SUCCESS | the report as an arrow from the simulator to the SUT |
| `pFail` | setup by self-arrow, no resume; `receive` from `Sim` to `ProbeServer`; the stub reports FAILED | accepted, no warnings | FAILURE: step 1 SUCCESS, step 2 (the report) FAILURE, step 3 (verify) FAILURE | the report's arrow red and the first red step, then the red check ([screenshot](probe4-failed-reverse-arrow.png)) |

The failed report's step opens a *Step report* with FAILURE, `result` FAILED, `sequenceId`, the report, and
**3 errors**, each `ITI-130 - FAILED - Invalid traceparent: …` ([screenshot](probe4-failed-step-report.png)). These
are the items `ReportMapper.toTar` builds, unchanged.

The bridge was not affected by the drawing. It saw the same setup, resume and callback as for the suite of before
(the stub's log: one sequence lookup, one setup, one callback answered 200).

## 1.3 REST answers (community key `gzl-community`, organisation key `gzl-org`)

| Call | Answer |
|---|---|
| `PUT /specification` (new) | 200 `{"apiKey":"gzl-probe-spec"}` |
| `PUT /actor` (new, `identifier` `ProbeClient`, `apiKey` `gzl-probe-client`) | 200 `{"apiKey":"gzl-probe-client"}` |
| `PUT /actor`, the same identifier again (same or another key) | 400 `{"error_code":"520","error_description":"The specification already defines an actor with the provided identifier."}` |
| `GET /actor/gzl-probe-client` | 200 with `identifier`, `name`, `hidden`, `default` |
| `GET /actor/nope` | 400 `{"error_code":"504","error_description":"No actor found for the provided API keys."}` |
| `GET /specification/{spec}/actors` | 200, every actor with key, identifier, name, `hidden` |
| `POST /testsuite/deploy` | the actor created beforehand kept its key `gzl-probe-client`; the two actors the suite brought were created with generated keys (`ADD150C8X…`, `2D0E658CX…`) |
| redeploy with `updateSpecification: true` and another `<gitb:name>` for `ProbeClient` | the actor's name changed (*Probe Client renamed*), and back again on the next deploy; key unchanged |
| `PUT /conformance/gzl-system/gzl-probe-client` (new) | 200, empty body |
| the same again | 400 `{"error_code":"514","error_description":"A conformance statement already exists for the provided system and actor."}` |
| `GET /conformance/gzl-system` | 200, the list of `{system, actor}` pairs |
| `POST /tests/start` for `pReverse` under `gzl-probe-client` (not its SUT actor) | 400 `{"error_code":"506","error_description":"One or more requested test cases could not be found [pReverse]."}` |

## Decisions (carried into design.md)

- **D2:** one simulated actor `GazelleSimulator`, renamed per test case with `TestRole name`, and `hidden="true"`
  in the suite. The fallback (one actor per simulator) is not needed.
- **D3:** control calls (`btxn`, `send`, `etxn`) `from="GazelleSimulator" to="GazelleSimulator"`. The report's
  `receive` runs in the direction of the graded traffic, simulated → SUT included. Neither fallback is needed.
- **D4:** `with` on every `interact`, and `userName` = *Person at the &lt;SUT actor's name&gt;* in the test cases
  that have an `interact`. `engineName` is left at *Test Engine*.
- **D5:** create an actor only after `GET /actor/{key}` answered 504. Create a statement only when `GET
  /conformance/{system}` does not list it. Treat 520 and 514 as "exists" all the same, for a race. Never create a
  statement for the simulated actor. The suite's names are applied by the deploy.
