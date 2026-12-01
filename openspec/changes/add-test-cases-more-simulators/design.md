# Design: add-test-cases-more-simulators

Each claim is marked **verified** (read in code or documentation on 2026-12-01, or run), **verified live** (read
from a running service on 2026-12-01), **inference** or **estimate**. Where a simulator's behaviour is taken from
its repository's README and was not run through the bridge, it says "README": the apply verifies it live, and the
task that does is named.

## Context

See proposal.md for the motivation. What shapes the approach:

- **The suite today** (verified, `itb/testsuite/gazelle-sim/`): five test cases, two patterns. *Runs alone*:
  `iuaHcpTokenSelfTest` (setup, log the instruction, resume, receive, verify `PASSED`) and `mcsdDirectory` (the
  sequence and the system under test's base URL as test case variables, set by the run script's `inputMapping`).
  *A person acts*: `iuaHcpTokenPerson` (an onboarding `interact` with two `request`s, setup, an acknowledgement
  `interact` with `skipInteractions` / `delegateInteractions` / `acknowledgeTimeout`, resume, receive).
- **A dialog's values can come from the start call** (verified, `run-iua-person.sh` and `acceptance.md`: the
  onboarding step is SUCCESS in runs over the REST API that give `clientId` and `clientJwks` in `inputMapping`).
- **The bridge needs nothing new** (inference from its specs): setup with 202 and a resume, typed BOOLEAN
  parameters, the report's items (`<transaction> - <result> - <note>` and
  `validation <profile>: <result>`), and `progress_url` for a sequence that declares it are all in
  `simulation-messaging` and `progress-events`. The four simulators use the same report library as (B)
  (verified, README of both repositories), whose reports the bridge maps today.
- **What runs on this machine now** (verified live, `lsof` and `docker ps`): the realm on 8091 in the default mode
  (its discovery names `http://127.0.0.1:8091/realms/ch-openid-connect` as issuer), ch-iua (B) on 8102 and 8112,
  the mCSD simulator on 8648 with one Directory stub on 8649, ITB on 9000, the bridge's container on 8161. Not
  running: Hello Gazelle (8081), the ch-iua reference Authorization Server (8101), client simulator (8103),
  checker (8104), reference Resource Server (8105), both ch-oidc simulators (8092, 8093), the second Directory
  stub (8659), the Python adapter (8160). So **no sequence list of a new simulator could be read live**; their
  parameters below are from the READMEs.
- **The progress changes of the simulators are not there yet** (verified: `openspec/changes/` of both
  repositories holds only `archive/`; (B) is the only simulator whose sequences list `progress_url`, verified
  live). This change must not depend on them.

## Goals / Non-Goals

**Goals:** a vendor finds one test case per simulator in ITB and can run it against its own system by filling a
dialog; the net runs the same test cases unattended against reference systems; the Python comparison stays exact.

**Non-Goals:** coverage of the simulators' sequences (19 + 5 + 3 + 15); a design for a hosted deployment; changing
what a simulator grades or reports.

## Decisions

### D1. One representative sequence per simulator

| Test case | Simulator, sequence | Why this sequence |
|---|---|---|
| `iuaAsHcpBasicToken` | (C) `CH_IUA_Client_Simulator`, *HCP Basic Token* (25 checks) | the first sequence that does what the actor is for: a login at the identity provider and an ITI-71 token. *Metadata* is simpler but logs nobody in and requests no token |
| `iuaRsAcceptsValidTokens` | (D) `CH_IUA_Resource_Server_Checker`, *Accepts Valid Tokens* (13) | the entry sequence: it needs neither the fixture nor a control, and it is the only one of the five that a Resource Server without the fixture can pass |
| `oidcIdpCodeFlow` | ch-oidc `CH_OIDC_RP_Simulator`, *Authorization Code Flow* (35) | the sequence the two others build on |
| `oidcRpCodeFlowPerson` | ch-oidc `CH_OIDC_IdP_Simulator`, *Authorization Code Flow* (24) | the only one of its fifteen besides *Logout* that needs no answer from the tester on the simulator's status page |

Sequence names and check counts: verified in the READMEs and `../maestro-tutorial/ch-iua-simulators.md`,
`oidc-simulators.md`.

The ids name the **system under test** and the sequence, as `iuaHcpToken*` do (a client's token request, graded
by (B)): `iuaAs…` grades an Authorization Server, `iuaRs…` a Resource Server, `oidcIdp…` an identity provider,
`oidcRp…` a relying party. The suffix `Person` marks a test case in which a person acts outside ITB.

*Alternative considered:* one test case per simulator with the sequence as a variable, as `mcsdDirectory`. Not
taken: the sequences of one simulator list different parameters (verified, the parameter tables of (C) and (D);
`testrun-iua-rsc-reference.json` gives `fixture_loaded` to three of (D)'s five steps only), and whether a
simulator refuses a parameter its sequence does not list is not verified. mCSD's seven sequences share their one
parameter.

### D2. The rule for adding a sequence later

A further sequence becomes a test case of its own, `<sut><Sequence>`, when all three hold:

1. it ran to its expected result against the reference system under test through the bridge, twice, with
   identical summary lines;
2. every parameter it needs beyond the simulator's defaults has a variable and, if a vendor must give it, a
   `request` in the dialog;
3. it either runs alone, or its person acts in ITB's dialogs and at the vendor's own system only.

A sequence whose tester must act at **a page of the simulator** ((C)'s `page_driver` `person`, the IdP simulator's
thirteen negative sequences, the RP simulator's `login: browser`) waits for a decision on how ITB shows that page:
today the instruction's URL in the acknowledgement dialog would do (inference), but none was tried.

A sequence that would only repeat its neighbour's parameters may share a test case through a `sequenceId`
variable once 1 shows that the simulator accepts the common parameter set for each of them.

Each new test case gets a line in its run script, in `TestSuiteTest`'s list and in `itb/README.md`.

### D3. How a vendor supplies the system under test

**Addresses and identifiers: a dialog at the start of the test case**, each `request` bound to a variable, the
variable's default the reference system's value. Verified pattern (Context). Over the REST API the same variables
come as `inputMapping`.

| Test case | Asked in the dialog (variable → simulation parameter) | Fixed or defaulted |
|---|---|---|
| `iuaAsHcpBasicToken` | `metadataUrl` → `metadata_url`; `resource` → `resource`; `selfTest` → `self_test` (BOOLEAN) | everything else is the simulator's default: `client_id` `ch-iua-as-checks`, the realm as identity provider, `test-hcp` |
| `iuaRsAcceptsValidTokens` | `baseUrl` → `base_url`; `issuerName` → `issuer_name`; `fixtureLoaded` → `fixture_loaded` (BOOLEAN) | `keyWaitSeconds` → `key_wait_seconds`, a variable not asked for, default `30` |
| `oidcIdpCodeFlow` | `discoveryUrl`, `clientId`, `redirectUri`, `username`, `password`, `gln`, `selfTest` → the parameters of the same names in snake case | `login` is not sent: the simulator's default `form` |
| `oidcRpCodeFlowPerson` | `clientId` → `client_id`; `redirectUri` → `redirect_uri`; `clientJwksUri` → `client_jwks_uri` | `username` not sent: `test-hcp` |

**Found at apply (2026-12-01, verified live):** (C) refuses a setup of *HCP Basic Token* without `resource`
(`400 Missing required parameter : resource`), although its sequence list shows a default for it: a required
parameter's default is what a client offers, not what the simulator fills in. So `resource` is asked for in the
dialog, with (C)'s listed default `http://127.0.0.1:8104/fhir`, which (A) accepts. A boolean variable's default is
`false`, the simulator's own, not the reference system's `true`: a vendor who changes nothing must not get a
self-test, which excuses deviations. A `request` with `required="true"` fails a session started over the REST API
that gives no input for it, so no request is marked required.

Parameter names, defaults and which are required: verified in the READMEs (*Client simulator*, *Parameters*;
*Resource-server checker (D)*; *RP simulator (C)*, *Sequences*; *IdP simulator (B): Simulation Service*).

**What the vendor does before the run** is the simulator's onboarding, outside ITB, and the test case's
description says where to read it: (C) `GET <simulator>/onboarding` (its `client_id` and JWK Set to register, the
test users); (D) trust the issuer `<simulator>/iua/<issuer_name>`; the RP simulator's two clients registered at
the identity provider with keys the *operator* gives the simulator; for the IdP simulator nothing, the setup
registers the relying party. The setup's instruction, which repeats the session's values, is written to the
session log by each test case and shown in the dialog of `oidcRpCodeFlowPerson`.

**Credentials.**
- *Keys* are never parameters of any of the four simulators (verified, READMEs): a vendor gives public keys only
  (`client_jwks_uri`), and a simulator's own keys are its configuration.
- *The test user's password* is a required parameter of the RP simulator's form login, with no default
  (verified, README). `oidcIdpCodeFlow` asks for it with `inputType="SECRET"` (verified:
  `schema/gitb_core.xsd`, `InputRequestInputType` has `SECRET`; how ITB 1.30.0 renders and stores it is
  **not verified**, task 3.4). The run script takes it from `OIDC_TEST_PASSWORD`; no file here holds the realm's
  test password.
- (C) needs a password too, but not as a parameter: on loopback it uses the realm's, and for a real test user
  the operator starts it with `IUA_CHECKS_PASSWORD` (verified, README, *Secrets*). The test case asks for none.

*Alternative considered: ITB configuration properties of the system or the organisation* (`$SYSTEM{…}`,
`$ORGANISATION{…}`), which a vendor would set once instead of at every run. ITB 1.30.0's REST API has
`PUT`/`POST /configure/system` and `/configure/organisation` (verified live, `GET /api/rest`), so `setup-itb.sh`
could create them. Not used now, because none of it is verified: what a test case sees when a property has no
value, whether a start call's input can override it for the net, and how a property of kind secret reaches a
`send`. Task 6.1 tries exactly these three on the running ITB and records the answers; switching the dialogs to
properties is then a small change of its own. With one test case per simulator a dialog of two to seven fields is
bearable; with nineteen sequences of (C) it would not be.

### D4. Which reference system under test the net uses

| Test case | Reference system | Exists? | Automatic? |
|---|---|---|---|
| `iuaAsHcpBasicToken` | ch-iua reference Authorization Server (A), `reference-as/start.sh --self-test`, 8101; `self_test` = `true` | verified (README; Maestro run `testrun-iua-cs-basic.json` PASSED, 2026-11-09) | yes: (C) logs `test-hcp` in at the realm by form |
| `iuaRsAcceptsValidTokens` | ch-iua reference Resource Server, `reference-rs/start.sh`, 8105, which trusts (D)'s tenant `reference` by default; `fixture_loaded` = `true` | verified (README; `testrun-iua-rsc-reference.json` five PASSED steps, 2026-11-14) | yes: no person |
| `oidcIdpCodeFlow` | the ch-oidc test realm, 8091, default mode; `self_test` = `true`, form login | verified (README; `testrun-oidc-rp-acf.json` PASSED) | yes |
| `oidcRpCodeFlowPerson` | the stand-in relying party of ch-oidc-simulator, `IdpStandInLiveTest` with `-Dch-oidc.idp.standin.live=true`: client `ch-oidc-vendor-rp`, JWKS on 8094 | verified (README, *Through Maestro*) | yes, with a limit (D6) |

For (D) the alternative was `self_test` = `true`, with which (D) launches a reference Resource Server itself and
needs nothing on 8105. Not taken for the test case's default: the run against 8105 sends exactly the three values
a vendor gives, and the report then names a fixed address, while a self-test's Resource Server listens on a free
port that may show in the report (inference).

`ReferenceRpLauncher` (a relying party web app on 8095 for a person, same client id, JWKS on the same 8094) is the
reference for the walkthrough's fourth part, later. It and the stand-in cannot run together (verified, README).

**Expected results** are in proposal.md, *Acceptance*. The two "nothing listens" runs use
`http://127.0.0.1:8109`, as the simulators' own `not-graded` Maestro runs do; the simulators then report
UNDEFINED with `NotGraded` (verified for Maestro). What ITB makes of a `receive` whose TAR is `UNDEFINED`,
followed by a failed `verify`, is an **estimate**: FAILURE at the check step. Task 4.2 establishes it through
both adapters before the script's expectation is written.

### D5. Domain parameters

| Domain parameter | `env.sh` variable | Default | Simulator |
|---|---|---|---|
| `IuaClientSimulator` | `IUA_CLIENT_SIMULATOR_URL` | `http://127.0.0.1:8103` | ch-iua client simulator (C) |
| `IuaRsChecker` | `IUA_RS_CHECKER_URL` | `http://127.0.0.1:8104` | ch-iua resource-server checker (D) |
| `OidcRpSimulator` | `OIDC_RP_SIMULATOR_URL` | `http://127.0.0.1:8092` | ch-oidc RP simulator, grades an identity provider |
| `OidcIdpSimulator` | `OIDC_IDP_SIMULATOR_URL` | `http://127.0.0.1:8093` | ch-oidc IdP simulator, grades a relying party |

Ports: verified (READMEs, `AGENTS.md` of the workspace). The values are as the **adapter** reaches the simulator.
The bridge's container reaches the host's loopback for the three existing parameters today (verified: the net is
green through the container on 8161 with `IuaAsSimulator` = `http://127.0.0.1:8102`), so the same form of address
works for the new ones (inference). `setup-itb.sh` needs no edit: it calls `deploy-suite.sh` (verified).

The existing `IuaAsSimulator` keeps its name although it is (B), "the Authorization Server simulator", and the new
(C) grades an Authorization Server: renaming it would change a deployed parameter for no gain. The descriptions
that `deploy-suite.sh` writes say which is which.

Also in `env.sh`, for the checks and the reference systems (not domain parameters): `OIDC_REALM_URL`
(`http://127.0.0.1:8091/realms/ch-openid-connect`), `IUA_AS_METADATA_URL`, `IUA_AS_SELF_TEST`, `IUA_RS_BASE_URL`,
`IUA_RS_ISSUER_NAME`, `IUA_RS_FIXTURE_LOADED`, `OIDC_RP_CLIENT_ID`, `OIDC_RP_REDIRECT_URI`, `OIDC_RP_JWKS_URI`,
each defaulting to its reference value of D4.

### D6. The realm's mode splits the net

The realm runs in one mode at a time (verified, `oidc-simulators.md` and the README: `realm/start.sh` for the
default issuer, `realm/start.sh --facade` for the IdP simulator's; "after a (B) session, `realm/start.sh` puts it
back"). The IdP simulator needs the facade; the RP simulator's self-test needs the default (verified, same
places); the ch-iua simulators name `http://127.0.0.1:8091/…` as `idp_issuer` (verified, README parameter
defaults), so they need the default mode too (inference: not tried in the facade mode).

A script must not switch it: the realm is a shared service and a switch restarts its container. So:

- `env.sh` gets `require_realm default|facade`: it reads the discovery document at `OIDC_REALM_URL`, compares the
  `issuer` with the realm's own address, and on a mismatch exits `2` with the mode found, the mode needed and the
  command (`realm/start.sh` or `realm/start.sh --facade`, in ch-oidc-simulator). In the facade mode Keycloak still
  answers on 8091 (verified, `oidc-tutorial.md`: "admin console http://127.0.0.1:8091/admin/"); that its
  discovery on 8091 then names the 8093 issuer is an **inference**, checked by task 5.1 when the operator has
  switched the mode.
- `run-net.sh` runs one part: `REALM` unset or `default`, or `facade`. The existing scripts that use the realm
  (`run-iua-person.sh`, `run-timeout.sh`, `run-gazelle-sim.sh` for `iuaHcpTokenSelfTest`) get the check as well,
  so that the default part fails fast and clearly in the wrong mode instead of with a refused ID token.

*Alternative considered:* let `run-net.sh` detect the mode and run the part that fits. Not taken: the same
command would then produce different summaries on different days, and the comparison of two adapters relies on
the same command producing the same summary.

**The stand-in's limit.** It handles the number of runs its `-Dch-oidc.idp.standin.defects` list has, one entry
per run, then ends (verified, README). The comparison needs two runs (bridge, Python), so the operator starts it
with `NONE,NONE`. `run-oidc-rp.sh` checks only that the JWKS URL answers; a stand-in that has used up its list is
gone, and the script then exits `2`.

### D7. One run script per simulator, shared parts in env.sh

Four scripts, not an extension of `run-gazelle-sim.sh`: each has its own prerequisites (reference system, realm
mode, password, skip variable), and a missing prerequisite must name itself. What they share moves into `env.sh`:

- `require_realm` (D6) and `require_url <what> <url> <hint>` (any HTTP answer counts, as `run-mcsd.sh`'s
  `require_directory`);
- `itb_start_with <test case> <wait ms> name=value …` that builds the start call's JSON with
  `python3 json.dumps` (as `run-mcsd.sh` does), typing `true`/`false` as boolean, so that a URL or a password is
  never interpolated into a shell string;
- `expect_progress <session>`: the count that is inline in `run-iua-person.sh` today, moved unchanged;
  `run-iua-person.sh` then calls it (its output must stay byte for byte: task 2.3).

| Script | Checks before a session | Runs | Wait |
|---|---|---|---|
| `run-iua-as.sh` | adapter; `IuaClientSimulator`; realm default; the metadata URL answers | 2 (D4) | 180 s |
| `run-iua-rs.sh` | adapter; `IuaRsChecker`; the base URL answers | 2, one after the other | 180 s |
| `run-oidc-idp.sh` | adapter; `OidcRpSimulator`; realm default; `OIDC_TEST_PASSWORD` | 1 | 180 s |
| `run-oidc-rp.sh` | adapter; `OidcIdpSimulator`; realm facade; the JWKS URL answers | 1, `skipInteractions` | 360 s: the simulator sends its report at the latest 302 s after the resume (verified, README) |

Timeouts: the simulators' Maestro runs use 120 s steps for the three that run alone (verified); 180 s is an
**estimate** with room for ITB. The bridge's own simulation timeout, `timeoutSeconds`, 120 s by default
(verified, `openspec/config.yaml`), is sent explicitly by `oidcRpCodeFlowPerson` as `420`, the value of the
simulator's Maestro run (verified), and left at the default by the three others.

### D8. Progress and the Python comparison

The scripts never require progress by default, and the summary never contains session-log lines (existing
requirement "Progress does not make two adapters diverge"), so the Python adapter, which forwards none, gives the
same summary (verified for (B) on 2026-12-01, `acceptance.md`). Nothing else differs between the adapters for
these test cases (inference: same control inputs, typed parameters and report mapping).

`EXPECT_PROGRESS=1` is the acceptance of the other workers' changes from the ITB side. The proposal's acceptance
does not wait for them: the record states per simulator whether `GET /simulation/v1/sequences` lists
`progress_url` for the sequence on the day of the run, and the result of `EXPECT_PROGRESS=1` for those that do.
The label in the log is the first simulated role of the sequence (existing requirement); for the new simulators
that is `ch-iua-authorization-client` for (C) and `ch-oidc-relying-party` for the RP simulator (verified,
READMEs), and for (D) and the IdP simulator **not verified** (task 4.1 reads them).

What may break the "same summary twice" requirement: a report item with a value of the run. The transaction notes
are coverage lines (`coverage 152: graded 25, …`, verified in the READMEs) and the validation items carry a pinned
profile id, so none is expected (inference); task 4.3 runs each script twice and diffs.

### D9. The UI walkthrough: a third part now, a fourth later

**Now:** one script, `itb/ui/alone.mjs <test case>`, for the three test cases that run alone. It is the only check
that the new dialogs work for a person: the REST runs feed the variables and never render a field. It reuses
`lib.mjs` (`open`, `openTest`, `finished`, `result`, `stepReport`, `openLog`, `logLines`, `progressEntries`;
verified to exist) and needs one new helper, filling a dialog's fields by their labels, which `iua-person.mjs`
does inline for its two fields today. Estimate: 120 lines and 40 in `lib.mjs`.

**Later:** the fourth part, `oidcRpCodeFlowPerson` with a person at `ReferenceRpLauncher`'s relying party. It needs
the facade mode, the launcher, and a second browser flow through Keycloak's login; `oidc-tutorial.md` part 2
already walks through the same login with Maestro. It is worth doing when the tutorial `itb-gui-tutorial.md` gets
its ch-oidc chapter, together with the screenshots and videos of parts 3 and 4, and after the simulators report
progress, so that the pictures show the log filling.

### D10. Docs outside this repository

To be updated by the driver after the apply, not by this change:

| File (workspace `ahdis/gazelle`) | What |
|---|---|
| `AGENTS.md` | the row `gazelle-itb-bridge/`: nine test cases, the four new scripts, the two parts of the net, `SKIP_OIDC`, the ports the net needs; a line under *Things that will surprise you* that the net's default part needs the realm in the default mode |
| `gazelle-itb-bridge-plan.md` | a phase 6 row and the acceptance net's new scripts |
| `maestro-tutorial/ch-iua-simulators.md` | (C) and (D) "from ITB": test case, script, what a vendor fills in |
| `maestro-tutorial/oidc-simulators.md` | the same for the two ch-oidc simulators, and the realm mode per part |
| `maestro-tutorial/itb-gui-tutorial.md` | later, with the fourth walkthrough part (D9) |
| `maestro-tutorial/TODO.md` | the fourth part, system properties (D3), further sequences (D2) |
| `maestro-tutorial/itb/README.md` | only if it lists the suite's test cases (to check) |
| `ch-iua-simulator/README.md`, `ch-oidc-simulator/README.md` | by their own workers: a pointer to the ITB test case of each simulator |

## Services

Ports and commands: verified in the READMEs and the workspace's `AGENTS.md`; "runs now" as of 2026-12-01 (verified
live). Nothing here is started or stopped by a script of the net. Start order is top to bottom within a part.

| # | Service | Port | Started with (in its repository) | Default part | Facade part | Runs now |
|---|---|---|---|---|---|---|
| 1 | ITB 1.30.0 | 9000 | `docker compose` (project `itb`) | yes | yes | yes |
| 2 | the bridge (ITB's adapter) | 8161 | container `gazelle-itb-bridge-adapter-bridge-1` | yes | yes | yes |
| 3 | the Python reference adapter | 8160 | `gazelle-sim-adapter.py` (private) | for the comparison | for the comparison | no |
| 4 | Hello Gazelle | 8081 | `itb/README.md`, *Hello Gazelle* | yes | | no |
| 5 | mCSD simulator, two Directory stubs | 8648, 8649, 8659 | `itb/simulators/` | yes | | 8648 and 8649 |
| 6 | ch-oidc realm, **default mode** | 8091 | ch-oidc-simulator `realm/start.sh` | yes | | yes |
| 7 | ch-iua (B) | 8102, 8112 | ch-iua-simulator, the jar of `authorization-server-simulator` | yes | | yes |
| 8 | ch-iua (C) | 8103 | the jar of `client-simulator`; writes its keys on first start, **before (A)** | yes | | no |
| 9 | ch-iua (A) | 8101 | `reference-as/start.sh --self-test`, **after (C) and the realm**: it trusts (C) and its probe identity provider, and creates its realm client | yes | | no |
| 10 | ch-iua (D) | 8104 | the jar of `resource-server-checker`, from the repository root | yes | | no |
| 11 | ch-iua reference Resource Server | 8105 | `reference-rs/start.sh`, **after (D)** is not required: it fetches (D)'s keys per request (inference) | yes | | no |
| 12 | ch-oidc RP simulator | 8092 | the jar of `rp-simulator`, after the realm | yes | | no |
| 13 | ch-oidc realm, **facade mode** | 8091 | `realm/start.sh --facade` (replaces 6) | | yes | no |
| 14 | ch-oidc IdP simulator | 8093 | the jar of `idp-simulator`, **after 13**, before any login | | yes | no |
| 15 | the stand-in relying party | 8094 | `mvn … test -Dtest=IdpStandInLiveTest -Dch-oidc.idp.standin.live=true -Dch-oidc.idp.standin.defects=NONE,NONE`, after 14 | | yes | no |

After the facade part the operator puts the realm back with `realm/start.sh` (6). A realm re-import removes (A)'s
realm client `ch-iua-reference-as`, and (A)'s next start creates it again (verified, `AGENTS.md`); only (A)'s
authorization page needs it, which no test case of this change uses.

The apply cannot run the net by itself: rows 3, 4, 8 to 12 and the second stub are not running, and rows 13 to 15
need the realm switched. It starts what it may (services nobody else started, by their documented commands, and
stops those by PID afterwards) and asks the driver for the realm switch; tasks 4 and 5 say where.

## Risks / Trade-offs

- **A simulator behaves differently through the bridge than through Maestro** (a blank parameter, an unlisted
  one, a report shape the bridge maps to another result) → every test case is first run alone against its
  reference system (tasks 3.x) before its script's expectation is written; a difference that needs a change of
  the bridge stops the apply with a report, per the proposal's scope.
- **The password in ITB.** `oidcIdpCodeFlow` sends the test user's password as a simulation parameter, so it
  passes ITB, the bridge and the simulator. The simulator redacts it in its report (verified, README); whether
  ITB shows a `SECRET` input in the step report or the session log, and whether the bridge logs it, is not
  verified → task 3.4 searches ITB's session report and log, the bridge's log and its session store for the
  value after a run. If it is found in the bridge's output, that is a finding for a change of its own and the
  test case stays out of the suite until then. It is the synthetic realm's password in any case; a real test
  user's does not belong in this test case (the description says so).
- **The IdP simulator's instruction contains the realm's test password** (verified, README: "the user and its
  password"), and the test case writes the instruction to ITB's session log, as the others do → accepted: it is
  the simulator's own published instruction for a synthetic user; `run-net.sh`'s summary drops log lines, and
  `itb/out/` is not tracked. Noted in `itb/README.md`.
- **The net needs fifteen services in two phases** → `SKIP_IUA`, `SKIP_OIDC` and the split by `REALM` let any
  subset run; each script names what is missing. The acceptance record says which parts ran.
- **The stand-in relying party is test code of a private repository, started through Maven** → the script only
  needs a relying party that logs in when its client appears; `OIDC_RP_*` name another one.
- **(C) has one run thread and (D) one session per issuer name** (verified, READMEs) → the scripts run their
  sessions one after the other and wait for the end of each; a second person using the same simulator queues or
  gets 409, which ITB shows as a failed setup with the simulator's message (inference).
- **`iuaAsHcpBasicToken` against a vendor leaves `gln` and `groups` unset**, so the checks they gate are SKIPPED
  (verified, README) → accepted for the first cut and stated in the description; D2's rule 2 adds them.
- **Dialogs at every run** → D3's alternative, examined in task 6.1.

## Migration Plan

`itb/deploy-suite.sh` on the running ITB adds four parameters and four test cases; the five existing test cases
are redeployed under their ids, unchanged. Rollback: deploy the suite of the previous commit; the four parameters
may stay, nothing reads them.

## Open Questions

- Whether a hosted ITB should offer each vendor its own `issuer_name` and client ids from a system property
  (follows task 6.1; does not change this change).
- Whether the fourth walkthrough part drives `ReferenceRpLauncher`'s relying party or a vendor-like one of our own
  in `itb/ui/` (decided with the tutorial chapter).
