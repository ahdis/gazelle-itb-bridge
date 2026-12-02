# Design: model-ihe-actors

## Context

See proposal.md, *Why*. Current state (all **verified** by reading the files at `c0c44cc`):

- `testSuite.xml` declares two actors, `MaestroSUT` (*System under test*) and `GazelleSimulator` (*Gazelle
  simulator*). All nine test cases use `MaestroSUT` as `SUT` and `GazelleSimulator` as `SIMULATED`.
- Every test case opens `btxn from="GazelleSimulator" to="MaestroSUT"`. It sends `setup` and `resume` (none in
  `mcsdDirectory`, which starts at setup) `from="GazelleSimulator" to="MaestroSUT"`, and receives `report`
  `from="MaestroSUT" to="GazelleSimulator"`. No `interact` sets `with`.
- `setup-itb.sh` creates the one actor `MaestroSUT` with the key `gzl-actor`, because a deploy that finds no actor
  of the suite's id creates one with a generated key (comment at `setup-itb.sh:61`). It also creates one
  conformance statement, `gzl-system` × `gzl-actor`. Every run script starts with `ITB_ACTOR` from `env.sh`. The
  walkthrough opens the first statement, or the one `ITB_UI_SPECIFICATION` names (`itb/ui/lib.mjs:249`).
- The bridge already returns the grade on the report's step: `ReportMapper.toTar` maps FAILED to
  `TestResultType.FAILURE`, with one ERROR item per failed transaction and validation and one per unexpected
  error. `TestSuiteTest` validates every file against the TDL schema and checks the inputs against the module
  definition.

What the TDL schema of `gitb-types-specs` 1.30.0 allows (**verified** in `schema/gitb_core.xsd` and
`schema/gitb_tdl.xsd`). How ITB 1.30.0 draws each of these was **verified live** on a throwaway instance in task group
1; the results are in [probe.md](probe.md).

- `TestRole` (a test case's `<actor>`) has an optional `name` beside `id`, `role` and `displayOrder`.
- `Roles` (a test case's `<actors>`) has `userName`, `engineName`, `adminName` and their display orders.
- `Actor` (the suite's) has `hidden` and `displayOrder`.
- `UserInteraction` has `with` and `actor`.
- The messaging steps and `btxn` have `from` and `to` as `StringOrVariable`, with no constraint that they differ or
  that one be the SUT.

## Goals / Non-Goals

**Goals:** the diagram tells a vendor which IHE actor they are tested as, which simulator plays the other side,
which steps are the test bed's own, and which arrow carries the grade. All this without touching the bridge and
without changing a test case's sequence, inputs or dialogs.

**Non-Goals:** ITB's own lanes (USER, the test engine) cannot be removed, only named. A specification per profile.
Drawing each HTTP exchange of a sequence.

## Decisions

### D1. One specification, one suite, a SUT actor per IHE actor

The seven SUT actors of the spec's table go into the existing specification and suite. `MaestroSUT` keeps its id
and key (`gzl-actor`) and is renamed *Demo (no system under test)*. Three test cases grade no vendor system:
`helloGazelle`, `helloGazelleUnknownSequence`, and `iuaHcpTokenSelfTest` (where (B) runs its own reference client).
Keeping the id keeps the conformance statement and the session history of every ITB set up so far. The new
actors get fixed keys in `env.sh`: `gzl-actor-iua-client`, `gzl-actor-iua-as`, `gzl-actor-iua-rs`,
`gzl-actor-oidc-idp`, `gzl-actor-oidc-rp`, `gzl-actor-mcsd-directory`.

*Alternatives.* A specification per profile (CH:IUA, ch-oidc, mCSD, demo), each with its own suite. This groups a
vendor's statements by profile, the way ITB is meant to be used. But it splits the suite into four, gives
`deploy-suite.sh` four deploys and every script a specification as well as an actor, and a TDL suite cannot be
shared without ITB's shared-suite feature, which the net has never used. It stays possible later: the actor ids
chosen here carry over. Renaming only, keeping one SUT actor: this would not tell a vendor which actor they are
tested as, and the conformance statement would still read *System under test*.

### D2. The simulator's name per test case, one simulated actor

`GazelleSimulator` stays the one simulated actor of the suite. Each test case names it for its role with
`TestRole name`, for example `<gitb:actor id="GazelleSimulator" role="SIMULATED" name="Authorization Server
simulator (B)"/>`. The suite's actor is marked `hidden="true"` so that ITB does not offer it as an actor for a
conformance statement.

**Verified** (probe.md, 1.1): ITB 1.30.0 draws the lane with the test case's `name`, and the suite's name appears
nowhere. A hidden actor is not offered on *Create statements*, but the REST API still creates a statement for it if
asked, so no script asks. The fallback considered before the probe, one hidden simulated actor per simulator, is
not needed.

### D3. Control calls on the simulator's lane; the report's step as the graded exchange

- `btxn`, `setup`, `resume` and `etxn` run `from="GazelleSimulator" to="GazelleSimulator"`. They are calls from the
  test bed to the simulator, and the simulator's lane is where the test bed's calls to it belong.
- `receive id="report"` runs from the sender of the graded requests to the side that answers them, as the spec's
  table gives it. Its `desc` names the transaction and the simulator, for example *Your Authorization Client's
  token request (ITI-71), graded by (B)*. `txnId` stays `t1`: the bridge keys the session, not the actors, so the
  bridge sees the same calls as before (**verified**: the GITB `send` and `receive` calls carry no actor that the
  bridge reads; `simulation-messaging` keys by session id).
- Where no vendor system takes part (`helloGazelle`, `iuaHcpTokenSelfTest`), the report's step is also on the
  simulator's lane.

**Verified** (probe.md, 1.2): the deploy accepts `from` = `to` and a `receive` from the simulated actor to the
SUT actor without a warning. ITB draws the first as a loop on the simulator's lane and the second as an arrow from
the simulator to the SUT. On a FAILED report that arrow is the first red step and carries the bridge's error items;
the verify after it is red too. Two fallbacks were considered before the probe: a hidden *Test bed* actor for the
control calls, and report steps drawn from SUT to simulator whatever the traffic's direction. Neither is
needed.

*Alternative.* Make setup and resume processing steps (`process` with a GITB processing service). They would then
be drawn on the test engine's lane, but the bridge would need a second service type. This is out of scope, since
the bridge stays unchanged.

### D4. The USER lane

Every `interact` gets `with="<the test case's SUT actor id>"`. A test case with an `interact` sets `Roles
userName` to *Person at the &lt;SUT actor's name&gt;*, for example *Person at the CH:IUA Authorization Client*.
`engineName` stays unset, so the lane reads *Test Engine*.

**Verified** (probe.md, 1.1): without `userName` the USER lane carries the SUT actor's name. That is the doubled
*System under test* of the original screenshot, and the actor's own name would only double *CH:IUA Authorization
Client* instead. `with` changes nothing with one SUT actor, but makes the binding explicit. A test case without an
`interact` has no USER lane. Merging the USER lane into the SUT lane is not possible: an `interact` is always drawn
from the engine to the USER lane (**verified** in the diagrams).

### D5. Actors and statements by the scripts

`deploy-suite.sh` creates each missing SUT actor before the deploy (`PUT /api/rest/actor` with `identifier`, `name`,
`specification`, `apiKey`), so that the deploy matches them by id instead of creating them with generated keys. It
creates each missing statement after the deploy (`PUT /api/rest/conformance/{system}/{actor}`, organisation key).
Both checks look before they write, because the deploy and the setup run again on an existing ITB.
`setup-itb.sh` reuses the same step.

**Verified** (probe.md, 1.3):

- An actor exists when `GET /actor/{key}` answers 200; it is missing on 400 with `error_code` 504. A second `PUT
  /actor` with the same identifier answers 400 with 520.
- A statement exists when `GET /conformance/{system}` lists the pair. A second `PUT` answers 400 with 514.
- The script treats 520 and 514 as "exists" too.
- An actor created before the deploy keeps its key, and the deploy renames it from the suite
  (`updateSpecification: true`), so `MaestroSUT` becomes *Demo (no system under test)* without a call of its own.
- A test case started under an actor that is not its SUT actor is refused with 400 and 506 ("could not be
  found").

Each run script gets the key of its test cases' actor. `run-gazelle-sim.sh` keeps `gzl-actor` for the demo test
cases. `run-iua-person.sh` and `run-timeout.sh` use `gzl-actor-iua-client`, and so on. `env.sh` holds a
`ITB_ACTOR_<…>` per actor, so a reader's own ITB can override each one.

### D6. The walkthrough

`lib.mjs` opens the statement by the actor's name. **Verified** (probe.md, 1.1): a specification with
several actors is listed as its name with one row per actor under it, so the actor's name is enough within one
specification. As long as the specification had one actor, ITB listed only the specification's name. That is what
`lib.mjs` clicks today, and it changes with this change. `ITB_UI_SPECIFICATION` stays for a vendor with several specifications.
Each part passes the actor of its test case.

## Differences from the Python adapter

None. The adapters see the same calls, because actor ids do not reach a messaging service (see D3). That is why
`run-net.sh python` is part of the acceptance.

## Risks / Trade-offs

- [A script, or a person over the REST API, creates a statement for the hidden simulated actor] → ITB accepts it
  (probe.md). The statement lists no test case and is harmless. `deploy-suite.sh` creates statements only for the
  SUT actors of the table.
- [An existing ITB has statements under `MaestroSUT` for test cases that move to a new actor] → Their old sessions
  stay listed under the demo statement. New runs go to the new statement. This is noted in `acceptance.md` and the
  README. No data is deleted.
- [A reader's ITB with other actor keys] → Every key is an `env.sh` variable, as today.
- [The walkthrough's screenshots and the two videos become outdated] → They are re-recorded after the apply (open
  question 1).

## Migration Plan

1. On the shared ITB of the net: `itb/deploy-suite.sh` once. It creates the actors and statements, deploys the
   suite and sets the parameters. Nothing is removed.
2. Run the net and the walkthrough (tasks).
3. Rollback: deploy the suite of before. The new actors and statements stay in ITB without test cases, which is
   harmless. To remove them, delete them in ITB's UI. No script deletes anything.

## Open Questions

1. Re-recording `itb/out/video/itb-part1-mcsd.mp4` and `itb-part2-iua.mp4`, and the screenshots of
   `maestro-tutorial/itb-gui-tutorial.md`, with the new diagrams. This happens after the apply, in the workspace;
   it does not change this design.
