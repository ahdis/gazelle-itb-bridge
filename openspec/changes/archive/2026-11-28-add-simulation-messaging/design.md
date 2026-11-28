# Design

Every claim is marked **verified** (read in code or documents, or run; where and how is said) or **estimate** /
**inference**. "Probe" is a scratch Maven project of 2026-11-28 (JDK 25, Jackson 2.20.1 from the Quarkus 3.31.4 BOM)
that resolved the artifacts and ran the bindings named below; it is not part of the repository. "Python adapter"
is `../maestro-tutorial/itb/gazelle-sim-adapter.py` at `c5c7819`, "its README" is the section *Gazelle simulators
from ITB* of `../maestro-tutorial/itb/README.md`.

## Context

See `proposal.md` for the motivation. The repository holds only the OpenSpec scaffold. What exists outside it:

- ITB 1.30.0 (`isaitb/*` images), the three simulators, their stubs and the Python adapter on 8160 are running on
  this machine (**verified**: listening ports 9000, 8080, 8081, 8102, 8091, 8648, 8649, 8659, 8160; 8161 is free).
- The GITB contract: `rest/gitb_ms.json` and `rest/gitb_client.json` in `gitb-types-specs-1.30.0.jar`, downloaded
  from Maven Central, SHA-1 `a1e9e6a9…` equal to the published one (**verified**). Seven operations, relative paths
  `/getModuleDefinition` (GET), `/initiate`, `/send` (both `200`), `/receive`, `/beginTransaction`,
  `/endTransaction`, `/finalize` (all `204`); the callback `/notifyForMessage` and `/log` (`204`). Every operation
  but `getModuleDefinition` declares the optional headers `Gitb-Reply-To`, `Gitb-Test-Session-Identifier`,
  `Gitb-Test-Case-Identifier`, `Gitb-Test-Engine-Version`, and all but `initiate` also
  `Gitb-Test-Step-Identifier` (**verified**, read in the OpenAPI; only `Gitb-Reply-To` was seen live, by the Python
  adapter).
- The Gazelle contract: `../core/simulation-service-api`, modules `simulation-api`, `simulation-jaxrs-api`,
  `simulation-client`, `simulation`. ch-iua uses 0.3.0 (**verified**, its POMs). Between the tag `0.3.0` and the
  checkout (0.3.2-SNAPSHOT) only `simulation-mocks` differs under `src/main` (**verified**, `git diff 0.3.0 HEAD`),
  so the sources read here are those of 0.3.0.

## Goals / Non-Goals

**Goals:**

- The behaviour of `specs/simulation-messaging/spec.md`, with the JSON of both APIs written and read through the
  published model classes.
- Most behaviour checked without ITB: tests that play ITB, the simulator and ITB's callback.
- Phase 2 (interaction relay) adds code, and changes neither the `receive` operation's contract nor the notify path.

**Non-Goals:**

- Reproducing the Python adapter's JSON byte for byte. The differences are listed in D10.
- A general GITB service framework, reactive pipelines, persistence, health endpoints.

## Decisions

### D1. GITB types: depend on `eu.europa.ec.itb:gitb-types-model` 1.30.0

ITB publishes Java classes for the REST JSON. `gitb-types-model` is on Maven Central for 1.30.0 to 1.30.5 and for no
earlier version; its POM describes it as "Plain Java types and interfaces for the GITB types and services" and
declares no dependencies (**verified**, `maven-metadata.xml` and the POM). The 1.30.0 jar has `com.gitb.model.core`,
`.ms`, `.tr` (and `.ps`, `.vs` for later): `SendRequest`, `ReceiveRequest`, `InitiateRequest`/`Response`,
`BeginTransactionRequest`, `FinalizeRequest`, `BasicRequest`, `GetModuleDefinitionResponse`, `MessagingModule`,
`TypedParameter`, `SendResponse`, `NotifyForMessageRequest`, `TAR`, `ReportItem`, `ValidationCounters`,
`AnyContent`, the enums, and the interfaces `MessagingService` (the seven operations) and `MessagingClient`
(`notifyForMessage`, `log`) (**verified**, `javap`). The classes carry no annotations (**verified**).

They bind with a plain Jackson mapper (**verified**, probe): a `SendRequest` with a `BASE_64` input and a nested
`map` item is read; a `SendResponse` with a TAR is written with `date` as an ISO offset date-time (with
`jackson-datatype-jsr310` and timestamps off), `result`, `counters`, `context`, `items`; the enum constant
`ValueEmbeddingEnumeration.BASE_64` is written and read by its name `BASE_64`, which is the wire value in the
OpenAPI (its `value()` is `BASE64`, so the mapper must not be switched to `toString`/`value` for enums).

Alternatives:

- *Generate from the OpenAPI* (`gitb-types-specs`): a generator plugin and generated sources for some twenty
  schemas that ITB already publishes compiled; rejected.
- *Hand-written records*: no dependency, but the drift the plan wants to avoid; rejected.
- *`gitb-types-jakarta`*: the JAXB classes of the SOAP services (**inference** from the artifact name and the specs
  jar's WSDLs; not inspected); not meant for the REST JSON.

Consequences:

- The resource class implements `com.gitb.model.ms.MessagingService`, so the compiler holds it to the seven
  operations. `void` operations answer `204` in JAX-RS; the headers come from an injected `HttpHeaders`.
- Serialisation needs two adjustments, both by Jackson mix-ins registered on the application's mapper for
  `com.gitb.model` classes only: omit `null` properties, and omit an empty `item` list (the probe wrote
  `"item": []` on a leaf content item, which the Python adapter never sent, so the bridge does not send it;
  ITB accepts the TARs without it, **verified** 2026-11-28, `acceptance.md`). An empty string `value` stays (`"value": ""`, as the Python adapter sends it for
  an empty `instruction`).
- `gitb-types-specs` 1.30.0 is a test dependency: a contract test reads `rest/gitb_ms.json` from the classpath and
  checks that each path answers with the declared method and success status, and that the JSON the bridge writes
  uses only properties the schemas declare.

### D2. Gazelle types: `simulation-jaxrs-api` 0.3.0 for the request and the report, not for the setup answer

`net.ihe.gazelle:simulation-jaxrs-api` 0.3.0 has the interfaces `SimulationAPI` and `SimulationCallbackAPI` and the
DTOs; it brings `simulation-api` (the business objects and the enums `ParameterType`, `Result`). The DTOs implement
`DTO` from `framework-model-marshaller` and reference `UnexpectedErrorDTO` from `error-handling`, both `provided`
there, so both are declared here at 2.2.1, as ch-iua does (**verified**: the POMs; the probe resolved all of it
from the public Gazelle Nexus and Maven Central without credentials). `net.ihe.gazelle:simulation` is the *server*
side (`SimulationController`, `SimulationCallbackImpl`) and is not a dependency; it is the source of two facts the
spec cites.

- **Setup request: `SimulationRequestDTO`** over `SimulationRequest`, `Parameter`, `ParameterType`. A plain mapper
  writes `{"sequenceId":…,"timeoutSeconds":120,"simulationParameters":[{"name","value","type"}]}` and leaves
  `simulationParameters` out when there are none (**verified**, probe). The parameter type is the enum, so an
  untyped parameter cannot be built.
- **Setup and resume answer: read as a JSON tree, not as `SetupOutcomeDTO`.** `SetupOutcomeDTO` is polymorphic on
  the property `outcome`; a plain mapper cannot read it (`InvalidTypeIdException`, known type ids `[]`; it needs
  the sub-type registration of Gazelle's `JacksonSerDes`), and without `outcome` it cannot be read at all
  (**verified**, probe). ch-iua (B) sends `outcome` (**verified**, `gazelle-sim-adapter.log`), and so do Hello
  Gazelle, which implements the API by hand, and mCSD (**verified** 2026-11-28, the bridge's log of the
  acceptance runs, `acceptance.md`). The bridge nevertheless takes the
  outcome from the HTTP status, as the Python adapter does (201 / 202, **verified** there with all three
  simulators), and reads `simulationId` and `instruction` from the tree if the body is a JSON object.
- **Report: `SimulationReportDTO`**, then its business objects (`SimulationReport`, `TransactionReport`,
  `ValidationReport`), read with null checks. The DTO getters are not used: they call `.name()` on a result that may
  be absent (**verified**, source). Probe results (**verified**): a full report binds, unknown properties are
  ignored (with `FAIL_ON_UNKNOWN_PROPERTIES` off), `{}` binds with a null result and empty lists, a `result`
  outside the enum fails (`No enum constant`), an explicit `"initiator": null` fails (`NullPointerException` in
  the setter).
- **A report that does not bind is mapped from the JSON tree.** A real simulator may send either of the two (a
  hand-written one above all), and the Python adapter maps whatever it finds; the bridge is not to be stricter on
  reports. The mapping rules are therefore written once against a small read-only view of a report (result,
  sequence id, transactions with transaction, result, note, their validations with profile id and result, the
  unexpected errors as text), with two implementations: over the business objects when the DTO binds, over the
  `JsonNode` when it does not. In the second case the TAR gets one `WARNING` item, `report did not bind to
  SimulationReportDTO: <first line of the exception>`. The simulator is answered `200` in both cases. Only a body
  that is not a JSON object is answered `400` and delivered as `UNDEFINED` with an `ERROR` item and the body in
  `report`. See the spec's requirements *A report the Gazelle model refuses* and *A callback body that is not a
  JSON object*.
  Maestro depends on `simulation-client`, whose `SimulationCallbackController` takes a `SimulationReportDTO`
  (**verified**, sources and POMs), and Maestro runs all three simulators (**verified**, `../maestro-tutorial`), so
  their reports were expected to bind, and do: all ten reports of the acceptance runs bound (**verified**
  2026-11-28; four of them are fixtures of `RecordedReportsTest`). Nothing depends on it any more.
- **The body as received is kept as text** next to the typed report: the context item `report` carries what the
  simulator sent, not a re-serialisation that would drop properties the DTO does not know and rewrite the date.

Alternative: *`simulation-client`* (`SimulationServiceClientImpl`, `SimulationRestClient`). It builds the same
callback URL (`callbackRootUrl + SimulationCallbackAPI.PATH + "?session=" + sessionId`, **verified**, source), but
it maps every non-2xx answer to an exception and returns only the outcome object, while the TAR needs the status
and the body; it needs the MicroProfile REST client and the sub-typing `JacksonSerDes`. Rejected.

### D3. Outgoing calls: `java.net.http.HttpClient`

Two POSTs to the simulator and one to ITB, each to a base URL known only at run time (an input of the step, a
header of the session), each needing the raw status and body. The Quarkus REST client is built for interfaces
bound to a configured base URL, and throws on a status of 400 or more unless the default mapper is switched off.
`java.net.http` has no such defaults and adds no extension. One shared client, forced to HTTP/1.1 (the default
tries an upgrade to HTTP/2 on clear text; whether every simulator tolerates that is not worth finding out),
connect timeout 5 s, request timeout `bridge.simulator.request-timeout` (30 s, the Python adapter's). Bodies are
written with the application's `ObjectMapper`. The callback URL is encoded with `URLEncoder` as one query value;
the simulator address has a trailing `/` removed.

### D4. Sessions and pairing

`SessionStore` (an interface, one in-memory implementation over a `ConcurrentHashMap`; phase 4 replaces the
implementation) holds per bridge session: the reply-to address, ITB's own session id from
`Gitb-Test-Session-Identifier` if sent (phase 2's `itbSession`, and the log), a queue of waiting `callId`s and a
queue of buffered reports (each: the body as text, and the typed report, or the JSON tree with the reason it did
not bind, or nothing when the body is not a JSON object).
`initiate` creates the session with a random UUID. Both `receive` and the callback end in the same step, under the
session's lock: while both queues are non-empty, take the head of each and hand the pair to the notifier. This is
the Python adapter's `deliver()` (**verified** there: Hello Gazelle posts its report while the resume call is still
open, and is delivered after the `receive`).

### D5. The notification follows the `receive`

ITB's documentation asks for the notification after `receive` returned (its README, *What it took*); the Python
adapter sends it from a thread that first sleeps 0.5 s, and that is the only timing **verified** against ITB.
Whether ITB also accepts a notification that overtakes the `204` is **not verified** and the bridge does not rely
on it: the notifier schedules the POST `bridge.notify-delay` (default 500 ms) after the pairing, on a scheduled
executor, never on the request thread (two daemon threads). With 500 ms ITB accepted all ten notifications of the acceptance runs,
  sent 508 to 541 ms after the pairing (**verified** 2026-11-28). A failed notification is logged and not retried,
  as today. The tests set
a short delay and assert the order (the stub records the notification only after the test's `receive` call has
returned).

### D6. Room for phase 2

- `receive` classifies the request first: with an input `interaction` it is a delegated `interact` step. Phase 1
  answers `204`, logs it, and does not queue the `callId` (otherwise it would take the simulation report meant for
  the next real `receive`). Phase 2 replaces that branch by "hold it and offer it at `/interactions`".
- The notifier's one method takes reply-to, `sessionId`, `callId` and a TAR; phase 2 calls it with the TAR of a
  completed interaction. `receive` reads `Gitb-Reply-To` from its own request and falls back to the session's, as
  the Python adapter does for interactions. A simulation report goes to the session's reply-to (the `initiate`
  header, as the spec states), and to the `receive`'s own only when the session has none.
- The TAR builder (context items, report items, counters) is shared; `completed` is already a declared output.

### D7. Report mapping

One class, pure functions, covered by unit tests without HTTP: the report view of D2 plus the body text in, `TAR`
out, as the spec's requirements *Result of the report*, *Items of the report* and *Unexpected errors of the report*
state. The rules are the Python adapter's `report_tar()` (**verified**: its item lines are in the baseline output,
e.g. `LOG to console. - PASSED - …`, `validation ch-iua-authorization-client@477fa9f: PASSED`,
`ITI-130 - FAILED - Invalid traceparent: …`). An unexpected error is written as `unexpected error: ` plus its JSON,
cut at 300 characters: the JSON of its `UnexpectedErrorDTO` (`name`, `message`, `cause`) for a bound report, the
entry as sent for one mapped from the tree. In the tree a property that is absent, null or of another JSON type
than expected counts as absent, and an entry of a list that is not an object is skipped.

### D8. Configuration

| Key | Default | Notes |
|---|---|---|
| `quarkus.http.host` | `127.0.0.1` | set in `application.properties`; Quarkus' own production default is `0.0.0.0` |
| `quarkus.http.port` | `8161` | |
| `bridge.public-url` | `http://127.0.0.1:${quarkus.http.port}` | the Python `--public-url`; a trailing `/` is removed |
| `bridge.default-timeout-seconds` | `120` | |
| `bridge.simulator.request-timeout` | `30s` | |
| `bridge.notify-delay` | `500ms` | D5 |

No secrets exist in this phase. Quarkus' default mapper ignores unknown properties and writes dates as ISO text
with the offset (**verified** 2026-11-28, `ContractTest`). In a `@QuarkusTest` `${quarkus.http.port}` resolves to
the port the test instance listens on, so the default public URL follows the real port there too (**verified**,
`SetupTest`).

### D9. Project layout and tests

One Maven module `ch.ahdis:gazelle-itb-bridge`, Quarkus 3.31.4 BOM, `maven.compiler.release` 25, extensions
`quarkus-rest` and `quarkus-rest-jackson`; test scope `quarkus-junit` (the name of `quarkus-junit5` since Quarkus
3.31, as ch-iua declares it; **verified** 2026-11-28, the BOM), `rest-assured`, `awaitility`, `gitb-types-specs`. Repositories: Maven Central and the public Gazelle Nexus. Packages under
`ch.ahdis.gazelle.itbbridge`: `gitb` (resource, module definition, TAR builder, notifier), `gazelle` (simulation
client, send handler, callback resource, parameter typing), `session`, `report`; the one outgoing HTTP client
(`Http`) is in the root package, used by the simulation client and the notifier.

Stubs are JDK `com.sun.net.httpserver.HttpServer` instances started by a Quarkus test resource: a stub simulator
whose answers a test sets per case and which can post a report to the bridge *before* it answers a resume (the
early report), and a stub ITB callback that records `notifyForMessage` calls. WireMock was considered; its
callbacks run after the response, which cannot stage the early report. The tests play ITB with REST Assured.

### D10. Deliberate differences from the Python adapter

1. **Paths.** The operations are served at the root path only; the Python adapter matches any path that ends in
   the operation name.
2. **A `send` that cannot work is refused before the simulator is called**: a missing `sequenceId` (setup) or
   `simulationId` (resume), an `operation` other than `setup`/`resume`, an unknown `sessionId`, a `timeoutSeconds`
   that is not a positive number. The Python adapter sends the request anyway (a null `sequenceId`, the path
   `/simulations//resume`, any other operation treated as setup, a callback for a session it will answer `404`),
   and a non-numeric timeout ends in an unhandled exception.
3. **A failure TAR of `send` always has the four context items** (empty where unknown); the Python adapter sends
   none for a missing `simulator` and only `httpStatus` for an unreachable simulator.
4. **A report that does not bind to the Gazelle model is flagged, not refused**: it is mapped from the JSON tree as
   the Python adapter maps it, answered `200`, and its TAR has one more item, a `WARNING` with the reason. Only a
   body that is not a JSON object differs in status: `400` and an `UNDEFINED` TAR with an `ERROR` item, where the
   Python adapter answers `200` and delivers an `UNDEFINED` TAR without items.
5. **Validation reports are read by `validationResult` only**, bound or from the tree. The Python adapter also
   accepts a property `result`; no simulator of the net is known to need it (**estimate**).
6. **The text of an unexpected error** of a bound report is the typed error's JSON, not the raw entry's.
7. **The context item `report`** is the body as received (re-indented by Jackson), not Python's `json.dumps`; the
   TAR `date` has the local offset instead of UTC.
8. **A simulation parameter without a value** is sent with an empty string; the Python adapter sends `null`.
9. **A `receive` with `interaction`** is acknowledged and not completed (phase 2); the Python adapter holds it.
10. **Module metadata**: `version` is the project's and the description names the bridge; the id, the inputs and
    the outputs are unchanged.

## Risks / Trade-offs

- [ITB treats the model's JSON differently from the Python adapter's: a property order, the omitted `item`, the
  offset in `date`] → the acceptance runs are the check; the mix-ins of D1 are the place to adjust, and the
  contract test pins what was found.
- [A simulator's report does not bind to `SimulationReportDTO` although the Python adapter accepted it] → it is
  mapped from the JSON tree with the same rules and a `WARNING` item, so the verdict is the simulator's either
  way. Task 5.4 adds each simulator's recorded report as a fixture and says which of them bind.
- [Two implementations of the report view can drift apart] → the unit tests of task 4.1 run every mapping case
  through both, from the same JSON.
- [The notify delay is a guess at what ITB needs] → it is the value that ran; configurable; D5 says what is not
  verified.
- [Request size] Quarkus refuses bodies over 10 MB by default (**estimate**, documentation); a report with inline
  validation content or a FILE parameter could exceed it, the Python adapter has no limit. → the sizes of the
  reports seen in the acceptance runs are recorded (`acceptance.md`: 28 267 bytes at most, **verified**
  2026-11-28); the limit is raised only if one comes near it.
- [Root paths] a later validation service also has `/getModuleDefinition`; it gets a prefix. Moving messaging
  under a prefix changes the domain parameter and is cheap in phase 3, when the parameter changes anyway.
- [Gazelle artifacts come from a third-party Nexus] → versions are pinned to those ch-iua builds with; `~/.m2`
  already has them on this machine.
- [Switching the domain parameter touches a running ITB] → one `POST /api/rest/configure/domain` with the
  community key (`gzl-community`), the update operation in ITB 1.30.0's own REST API description (**verified**,
  read at `http://localhost:9000/api/rest`; run twice on 2026-11-28, answered `200`, effective for the next
  session), set back and read back in the same task. The REST API has no operation that reads a domain parameter;
  it is read back with a `SELECT` on `gitb.domainparameters` in the `itb-mysql` container. Sessions the
  user starts through the Python adapter in between would go to the bridge.

## Migration Plan

Nothing is replaced. The bridge runs next to the Python adapter; ITB chooses between them by the domain parameter
`GazelleSimAdapter`. Rollback is setting the parameter back to `http://host.docker.internal:8160`, which the last
acceptance task does in any case.

## Open Questions

- Does ITB accept a `notifyForMessage` sent before its `receive` call returned? Only matters for removing the
  delay of D5; can be tried in phase 2, where an interaction may be completed quickly.
- Does ITB read the module definition once per session or cache it per address? Only matters for the comparison
  runs, where the address changes and the definition is the same.
