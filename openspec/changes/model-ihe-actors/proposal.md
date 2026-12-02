# Proposal: model-ihe-actors

## Why

A vendor who runs `iuaHcpTokenPerson` in ITB sees a sequence diagram that describes the bridge's plumbing, not their
test (screenshot of the walkthrough's second part, 2026-12-02):

- Every lane carries one of two generic actors from `testSuite.xml`, *System under test* (`MaestroSUT`) and
  *Gazelle simulator*. These names come from the suite's first home, a Maestro demo. The vendor cannot tell which
  IHE actor they are tested as, or which simulator plays the other side.
- ITB draws the person's dialogs in a USER lane named after the SUT actor, so the diagram shows *SUT: System under
  test* next to *USER: System under test*.
- The arrows run the wrong way. *Set up* and *Resume* are drawn from the simulator to the system under test, but
  they are control calls from ITB through the bridge to the simulator, and the vendor's system never sees them.
  The grading report is drawn coming from the system under test, but the simulator sends it. The real traffic (the
  vendor's client asking (B) for a token) is not drawn at all.
- A failed grade already comes back. The bridge maps FAILED to a FAILURE step with one error item per failed
  transaction or validation (`ReportMapper.toTar`). Because the arrow is unlabelled and points the wrong way, it is
  not obvious that this step carries the grade.

All nine test cases share the pattern, so the fix belongs in the suite, not in one test case. Now is the time,
before the walkthrough's screenshots and videos go into the tutorial and before more simulators (PDQm) are added
on the same pattern.

## What Changes

- **IHE actors as the systems under test.** The suite declares one SUT actor per IHE actor that a test case
  grades: *CH:IUA Authorization Client* (`iuaHcpTokenPerson`), *CH:IUA Authorization Server*
  (`iuaAsHcpBasicToken`), *CH:IUA Resource Server* (`iuaRsAcceptsValidTokens`), *ch-oidc Identity Provider*
  (`oidcIdpCodeFlow`), *ch-oidc Relying Party* (`oidcRpCodeFlowPerson`) and *mCSD Directory* (`mcsdDirectory`).
  `MaestroSUT` stays, renamed *Demo (no system under test)*, for the three test cases that grade no vendor system
  (`helloGazelle`, `helloGazelleUnknownSequence`, `iuaHcpTokenSelfTest`). Its key and conformance statement
  therefore stay too.
- **The simulator named for its role.** Each test case names its simulated actor after the simulator, for
  example *Authorization Server simulator (B)*, *Client simulator (C)*, *Resource Server checker (D)* or *mCSD Data
  Source simulator*. The name is given per test case where ITB allows it (design D2).
- **Arrows that follow the real traffic** (design D3):
  - *Set up* and *Resume* are drawn on the simulator's lane as control calls, not as messages to the system under
    test.
  - The report's step is drawn as the exchange it grades, in the direction the real traffic runs, and labelled
    with the transaction and the simulator that grades it. Examples: *Your Authorization Client's token request
    (ITI-71), graded by (B)*, from client to (B); *(C)'s token request to your Authorization Server (ITI-71),
    graded by (C)*, from (C) to the server.
  - A failed grade keeps turning that step red with its error items, now on the arrow that names the exchange.
- **The USER lane** is bound to the test case's SUT actor (`interact with=…`), so it reads *USER: CH:IUA
  Authorization Client*.
- **Setup and scripts follow.** `setup-itb.sh` and `deploy-suite.sh` create the new SUT actors with fixed API keys
  and give the test system a conformance statement for each. `env.sh` holds the keys. Each run script starts its
  test cases under the actor they belong to. The UI walkthrough opens the conformance statement of the test case's
  actor. `TestSuiteTest` checks the actors.
- **BREAKING** for an ITB set up before this change: its system has a statement for `MaestroSUT` only, so the six
  test cases of the IHE actors are not offered until `deploy-suite.sh` has run once. The sessions of before are
  kept.

Assumptions, where the request left a choice:

- **One specification, one suite.** The new actors live in the existing specification *Gazelle simulators from
  ITB*. A specification per profile (CH:IUA, ch-oidc, mCSD), each with its own suite, would group the conformance
  statements better, but it splits the suite, the deploy and every script's keys. It is recorded as a later step
  (design D1).
- Where the live ITB 1.30.0 does not draw what the TDL schema allows (a per-test-case actor name, a self-arrow,
  a `receive` from a simulated actor to a SUT actor), the fallback of design D2 or D3 applies. The bridge is not
  changed to work around ITB's drawing.

## Out of scope

- Any change to the bridge's code or to the capabilities `simulation-messaging`, `interaction-relay`,
  `progress-events`, `session-persistence`, `api-authentication` and `container-deployment`. The TAR of the report
  is already what is needed. If drawing it right needs a change there, the apply stops and reports it.
- A specification or suite per profile, ITB specification groups, and options per actor.
- Drawing each HTTP exchange of a sequence as its own arrow (it would need the simulator to report each exchange as
  it happens; `progress-events` is the place for that later).
- The test cases' sequences, inputs, dialogs and variables: unchanged.
- The Python reference adapter: unchanged; it is only run for the comparison.
- Docs and screenshots outside this repository (`maestro-tutorial/itb-gui-tutorial.md`, the videos in
  `itb/out/video/`). Re-recording them afterwards is listed in design.md.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `acceptance-net`: the suite's actors are the IHE actors, and the test cases draw the real traffic. Setup and
  deploy create the actors and their conformance statements. The run scripts and the walkthrough start each test
  case under its actor.

## Acceptance

This change depends on `add-test-cases-more-simulators`: it is applied after that change is archived, and its
delta is written against the requirements as that change leaves them.

Baseline: the results of `add-test-cases-more-simulators` in `acceptance.md` (commit `c0c44cc`). These are
`itb/run-net.sh bridge` and `REALM=facade itb/run-net.sh bridge`, the same summaries through the Python adapter,
and the walkthrough's three parts.

To turn green with this change, with the same results as the baseline:

- `itb/run-net.sh bridge` (default part) and `REALM=facade itb/run-net.sh bridge` (facade part).
- `itb/run-net.sh python`: an identical summary. This change touches neither adapter.
- The UI walkthrough's three parts (`itb/ui/`), with screenshots of the new diagrams.
- One negative run per kind of arrow: the report's step is red with its error items.
- `mvn test`, with `TestSuiteTest` extended.
