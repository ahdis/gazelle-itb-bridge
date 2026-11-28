# Proposal

## Why

ITB test cases reach Gazelle simulators today through `../maestro-tutorial/itb/gazelle-sim-adapter.py`: about 400
lines of Python with hand-built JSON on both APIs. Every issue it hit was a contract detail that typed models state
(untyped simulation parameters, the callback URL shape, a missing `timeoutSeconds`). Phase 1 of
`../gazelle-itb-bridge-plan.md` replaces its messaging half with a Quarkus application built on the published models
of both sides, so that the bridge can later be hosted and extended (interaction relay, validation).

## What Changes

- A Quarkus application (single Maven module, JDK 25, Quarkus 3.31.4) on `127.0.0.1:8161`, port and bind address
  configurable.
- **The GITB side** (server): the REST messaging service of `rest/gitb_ms.json` (gitb-types-specs 1.30.0):
  `getModuleDefinition`, `initiate`, `send`, `receive`, `beginTransaction`, `endTransaction`, `finalize`. The module
  definition has the Python adapter's inputs and outputs, every input optional.
- **The Test Bed callback** (client): `POST {Gitb-Reply-To}/notifyForMessage` of `rest/gitb_client.json`, always after
  the `receive` it answers has returned `204`.
- **The Gazelle side** (client): `POST {simulator}/simulation/v1/simulations?callback=…` and
  `POST …/simulations/{id}/resume`, with typed simulation parameters (`TEXT`, `FILE`, `BOOLEAN`) and `timeoutSeconds`
  always sent (120 by default).
- **The simulator callback** (server): `POST /simulation/v1/report?session=<id>`, the one shape
  `SimulationCallbackImpl` of `net.ihe.gazelle:simulation` can parse; the public base URL is configurable.
- **SimulationReport → TAR**: the result mapping, one item per transaction report, one line per validation report,
  unexpected errors as `ERROR`, the context items `result`, `sequenceId`, `report`.
- A report that arrives before its `receive` is buffered and delivered once the `receive` is in.
- Sessions in memory.
- Tests on both API sides with a stub simulator and a stub ITB callback, and a record of the acceptance runs
  (`acceptance.md`) next to the Python baseline.

Models, decided in `design.md`: the GITB JSON types come from `eu.europa.ec.itb:gitb-types-model` 1.30.0 (plain Java
classes on Maven Central, no dependencies), the Gazelle request and report types from
`net.ihe.gazelle:simulation-jaxrs-api` 0.3.0 (public Gazelle Nexus). Outgoing calls use `java.net.http`.

### Out of scope

- The interaction relay: `/interactions`, a `receive` that carries `interaction` (phase 2, `add-interaction-relay`).
  The module definition already declares its inputs and output, and `receive` and the notify path are built so that
  phase 2 adds a second kind of `receive` without changing them. Until then such a `receive` is answered `204` and
  never completed.
- Moving the TDL test suite and the acceptance scripts into this repository, retiring the Python adapter (phase 3).
- Container image, health endpoints, persistence of sessions (phase 4).
- GITB validation services, authentication on either API, the SOAP flavour of the GITB services.
- `GET /simulation/v1/sequences`: nothing in ITB consumes a sequence list, and the module definition is static.
- Changes to ITB, to the simulators, to `../maestro-tutorial`.

### Assumptions (questions the plan leaves open, simplest option chosen)

- The messaging operations are served at the root path, so that the domain parameter stays a bare address
  (`http://host.docker.internal:8161`), as for the Python adapter. A later validation service gets its own prefix.
- The module keeps the id `GazelleSimulationAdapter`, so that nothing ITB may have recorded about the module changes
  during the comparison with the Python adapter. A rename can ride with phase 3.
- Results of the acceptance runs are recorded in this repository (`acceptance.md`); the plan's table is the user's.
- This change commits on `main` and does not push; pushing to `ahdis/gazelle-itb-bridge` is the user's call.

### Acceptance net for this change

Against the running ITB 1.30.0, with the domain parameter `GazelleSimAdapter` set to
`http://host.docker.internal:8161` for the runs and set back to `http://host.docker.internal:8160` afterwards:

| Script | Must give | Python baseline (plan, 2026-11-27/28) |
|---|---|---|
| `../maestro-tutorial/itb/run-gazelle-sim.sh` | `helloGazelle` SUCCESS; `helloGazelleUnknownSequence` FAILURE; `iuaHcpTokenSelfTest` SUCCESS with 21 checks PASSED | the same |
| `../maestro-tutorial/itb/run-mcsd.sh` | seven Directory sequences SUCCESS; the `--no-traceparent` run FAILURE | the same |

`run-iua-person.sh`, the timeout run and the UI walkthrough belong to phase 2.

## Capabilities

### New Capabilities

- `simulation-messaging`: a GITB REST messaging service through which an ITB test case sets up, resumes and waits
  for a Gazelle Simulation Service API simulation, and receives its SimulationReport as a GITB TAR.

### Modified Capabilities

None.

## Impact

- **This repository**: `pom.xml`, `src/main/java`, `src/test/java`, `src/main/resources/application.properties`,
  `README.md` (build, run, configuration), `acceptance.md`.
- **Dependencies**: Quarkus REST with Jackson; `eu.europa.ec.itb:gitb-types-model` 1.30.0 and, test scope,
  `gitb-types-specs` 1.30.0 (Maven Central); `net.ihe.gazelle:simulation-jaxrs-api` 0.3.0 with
  `framework-model-marshaller` and `error-handling` 2.2.1 (public Gazelle Nexus).
- **Running systems**: none changed. For the acceptance runs only, ITB's domain parameter `GazelleSimAdapter` is
  pointed at the bridge and set back. The Python adapter keeps port 8160.
- **Documents outside this repository that will need changing** (the user's; not part of this change):
  - `../gazelle-itb-bridge-plan.md`: phase 1 status and results; *Typed models from both sides* (the Gazelle side is
    marked an inference; `design.md` settles it, and names `gitb-types-model`); the remote, listed as open, exists.
  - `../AGENTS.md`: the rows for `gazelle-itb-bridge/` and for the plan (status of phase 1, how to build and start
    the bridge, port 8161).
  - `../setup.md`, `../WORKSPACE.md`: the state at handover, the build (JDK 25) and the port. `../README.md`,
    `../bootstrap.sh` and `../DEVELOPING.md` already know the repository; no change expected.
  - `../maestro-tutorial/itb/README.md`, section *Gazelle simulators from ITB*: the bridge as the second
    implementation on 8161, how to point `GazelleSimAdapter` at it, and the differences `design.md` lists.
  - `../maestro-tutorial/itb/setup-itb.sh`: nothing now; `GAZELLE_SIM_ADAPTER_URL` already overrides the address
    (the default changes in phase 3).
  - `../maestro-tutorial/TODO.md`: the phase done, what is left.
