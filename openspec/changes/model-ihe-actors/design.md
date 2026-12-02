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
`schema/gitb_tdl.xsd`). How ITB 1.30.0 draws each of these is **not verified yet**; that is task group 1.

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
conformance statement. Whether ITB already treats a simulated actor that way is checked in task 1.1.

*Fallback* if ITB 1.30.0 ignores `TestRole name` in the diagram: one hidden simulated actor per simulator in
the suite (`IuaAsSimulatorB`, `IuaClientSimulatorC`, …), each named in `Actor/name`. Same diagram, seven more actors
in the specification.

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

*Fallbacks*, decided in task 1.2 from what ITB 1.30.0 accepts and draws:

- If ITB rejects or does not draw `from` = `to`, a third, hidden simulated actor *Test bed* takes the control
  calls (`from="TestBed" to="GazelleSimulator"`), drawn next to the test engine.
- If ITB rejects a `receive` from a simulated actor to the SUT actor, as needed for (C), (D), the RP simulator and
  mCSD, those report steps are drawn from the SUT to the simulator. The label still names the exchange and who
  sends it (*(D)'s ITI-67 searches to your Resource Server, graded by (D)*).

*Alternative.* Make setup and resume processing steps (`process` with a GITB processing service). They would then
be drawn on the test engine's lane, but the bridge would need a second service type. This is out of scope, since
the bridge stays unchanged.

### D4. The USER lane

Every `interact` gets `with="<the test case's SUT actor id>"`. `Roles userName` and `engineName` stay unset, unless
task 1.1 shows that ITB then writes something other than the actor's name. In that case `userName` is set to the
SUT actor's name. Merging the USER lane into the SUT lane is not possible in TDL (**inferred** from the schema:
`interact` has no form without a USER lane).

### D5. Actors and statements by the scripts

`deploy-suite.sh` creates each missing SUT actor before the deploy (`PUT /api/rest/actor` with `identifier`, `name`,
`specification`, `apiKey`), so that the deploy matches them by id instead of creating them with generated keys. It
creates each missing statement after the deploy (`PUT /api/rest/conformance/{system}/{actor}`, organisation key).
Both checks look before they write, because the deploy and the setup run again on an existing ITB. How ITB answers
an existing actor or statement (`PUT` on an existing domain parameter answers 523) is found in task 1.3, and the
script handles the answer it finds. `setup-itb.sh` reuses the same step. `MaestroSUT`'s name is updated by the
deploy from the suite (`updateSpecification: true`, as today), which task 1.3 confirms.

Each run script gets the key of its test cases' actor. `run-gazelle-sim.sh` keeps `gzl-actor` for the demo test
cases. `run-iua-person.sh` and `run-timeout.sh` use `gzl-actor-iua-client`, and so on. `env.sh` holds a
`ITB_ACTOR_<…>` per actor, so a reader's own ITB can override each one.

### D6. The walkthrough

`lib.mjs` opens the statement by the actor's name. ITB lists statements as *specification – actor*, so the actor's
name is enough within one specification. `ITB_UI_SPECIFICATION` stays for a vendor with several specifications.
Each part passes the actor of its test case.

## Differences from the Python adapter

None. The adapters see the same calls, because actor ids do not reach a messaging service (see D3). That is why
`run-net.sh python` is part of the acceptance.

## Risks / Trade-offs

- [ITB draws `from` = `to` as nothing, or puts self-arrows in the wrong place] → The D3 fallback to a *Test bed*
  actor; decided once, in task 1.2, before any test case is edited.
- [`hidden="true"` on the simulated actor hides it from the diagram too] → Task 1.1 checks it. Without `hidden`, a
  simulated actor offered for a statement is harmless (no test case has it as SUT) but confusing. In that case it
  is left unhidden and noted in `itb/README.md`.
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
