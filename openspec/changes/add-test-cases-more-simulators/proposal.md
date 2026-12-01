# Proposal: add-test-cases-more-simulators

## Why

The suite `gazelleSim` shows a vendor one of our four ch-iua simulators and neither of the two ch-openid-connect
ones: only the Authorization Server simulator (B) has test cases. The bridge can already drive the others (they
speak the same Simulation Service API), and since `add-progress-events` it can show their progress live, so what
is missing is test cases, simulator addresses, runs with stated results, and a check that the dialogs work in
ITB's user interface. The simulators gain progress events in parallel, in their own repositories; this change is
the ITB side.

## What Changes

- **Four test cases** in `itb/testsuite/gazelle-sim/`, one representative sequence per simulator (design D1):

  | Test case | Simulator | System under test | Sequence | Who acts |
  |---|---|---|---|---|
  | `iuaAsHcpBasicToken` | ch-iua client simulator (C) | an Authorization Server | *HCP Basic Token* | nobody |
  | `iuaRsAcceptsValidTokens` | ch-iua resource-server checker (D) | a Resource Server | *Accepts Valid Tokens* | nobody |
  | `oidcIdpCodeFlow` | ch-oidc RP simulator | an identity provider | *Authorization Code Flow* | nobody (form login) |
  | `oidcRpCodeFlowPerson` | ch-oidc IdP simulator | a relying party | *Authorization Code Flow* | a person logs in at the relying party |

  Each asks for the system under test in a dialog (`interact`), whose values a run over the REST API gives as
  inputs, as `iuaHcpTokenPerson` does today. No key and no vendor password passes through ITB (design D3).
- **Four domain parameters** set by `deploy-suite.sh`, with defaults on `127.0.0.1` in `env.sh`:
  `IuaClientSimulator` (8103), `IuaRsChecker` (8104), `OidcRpSimulator` (8092), `OidcIdpSimulator` (8093).
- **Four run scripts**, one per simulator, each against a reference system under test so that the net stays
  automatic: `run-iua-as.sh` (the reference Authorization Server (A), 8101), `run-iua-rs.sh` (the reference
  Resource Server, 8105), `run-oidc-idp.sh` (the ch-oidc test realm, 8091), `run-oidc-rp.sh` (the stand-in relying
  party of ch-oidc-simulator). `EXPECT_PROGRESS=1` works on each as on `run-iua-person.sh`.
- **`run-net.sh` in two parts.** The ch-oidc realm runs in one mode at a time, and the IdP simulator needs the
  other one (the facade). `run-net.sh <label>` stays the net of the default mode and gains three scripts;
  `REALM=facade run-net.sh <label>` runs the fourth. `SKIP_OIDC=1` leaves out the ch-oidc runs, as `SKIP_IUA=1`
  does for ch-iua.
- **A third part of the UI walkthrough**, one script for the three test cases that run alone: fill the dialog,
  start, optionally watch *View log*, expect SUCCESS. A fourth part (a person at a relying party, in the facade
  mode) and the screenshots for the tutorial come later (design D8).
- `TestSuiteTest`, `itb/README.md`, `README.md`, `acceptance.md` and `openspec/config.yaml` follow.

Assumptions, where the brief left a choice (each is a decision of design.md):

- A sequence's parameters that the first vendor does not need are left at the simulator's defaults; a test case
  sends only what its dialog asks for.
- The realm's mode is never switched by a script: a script that finds the wrong mode starts nothing and says which
  command switches it.
- ITB system configuration properties (`$SYSTEM{…}`) as the place for a vendor's addresses are examined in this
  change and not used by it.

## Out of scope

- Any edit to `ch-iua-simulator`, `ch-oidc-simulator` or `maestro-tutorial`; progress events in the simulators
  (their own changes `add-progress-events-client-and-checker` and `add-progress-events`). Docs outside this
  repository are listed in design.md, not written.
- Any change to the bridge's code or to the capabilities `simulation-messaging`, `interaction-relay` and
  `progress-events`: if a new simulator needs one, the apply stops and reports it.
- More than one sequence per simulator (the rule for adding them is design D2), the thirteen negative sequences of
  the IdP simulator, sequences where a person decides at a page of the simulator.
- Hello Gazelle and Gazelle's mCSD: unchanged. Nothing PDQm.
- Hosting, TLS, a vendor's real test user, ITB system properties in the test cases, the fourth walkthrough part,
  the tutorial `itb-gui-tutorial.md`.
- The Python reference adapter: unchanged; it is only run for the comparison.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `acceptance-net`: the suite holds nine test cases; `deploy-suite.sh` sets eight domain parameters; four run
  scripts are added with their expected results; the net has a default part and a facade part chosen by `REALM`,
  and a script checks the realm's mode before it starts a session; `SKIP_OIDC=1`; `EXPECT_PROGRESS=1` on the new
  scripts; the walkthrough has a third part.

## Acceptance

Baseline (2026-12-01, `add-progress-events`): `itb/run-net.sh` through the bridge exits `0` with five scripts, and
its summary is identical to the Python adapter's.

The change must turn green, through the bridge on 8161 and then through the Python adapter on 8160:

| Script | Runs | Expected |
|---|---|---|
| `run-gazelle-sim.sh`, `run-mcsd.sh`, `run-iua-person.sh`, the same with `SKIP=1`, `run-timeout.sh` | as today | as today, summary lines unchanged |
| `run-iua-as.sh` | `iuaAsHcpBasicToken` against (A), `self_test` | SUCCESS |
| | the same against an address where nothing listens | not SUCCESS, at the step that checks the result (estimate; fixed at apply) |
| `run-iua-rs.sh` | `iuaRsAcceptsValidTokens` against the reference Resource Server, tenant `reference`, fixture loaded | SUCCESS |
| | the same against an address where nothing listens | not SUCCESS, as above |
| `run-oidc-idp.sh` | `oidcIdpCodeFlow` against the realm, `self_test`, form login | SUCCESS |
| `REALM=facade`: `run-oidc-rp.sh` | `oidcRpCodeFlowPerson`, acknowledgement skipped, the stand-in relying party logs in | SUCCESS |

`diff` of the two adapters' summaries prints nothing, for each part. With `EXPECT_PROGRESS=1` through the bridge,
each new script passes once its simulator declares `progress_url`; until then the acceptance record says which do.
The third walkthrough part ends with SUCCESS for its three test cases.

## Impact

- `itb/testsuite/gazelle-sim/` (four files, `testSuite.xml`), `itb/env.sh`, `itb/deploy-suite.sh`, four new
  `itb/run-*.sh`, `itb/run-net.sh`, `itb/ui/` (one script, small additions to `lib.mjs`),
  `src/test/java/.../TestSuiteTest.java`, the documentation named above.
- ITB: four more domain parameters and four more test cases in the specification `gzl-spec`; existing ones keep
  their ids.
- No change to the bridge's main code, its container, its API or its configuration.
- The net needs more services running (design, *Services*): up to eight from two private repositories, started by
  the operator, never by a script.
