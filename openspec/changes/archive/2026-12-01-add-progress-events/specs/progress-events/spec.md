# Spec Delta: progress-events

## Purpose

Lets a Gazelle simulator that supports it report what it observes while a simulation runs, and shows those events to
the ITB user in the test session log as they happen, without a change to the Gazelle Simulation Service API and
without any effect on the simulation's result.

Sources cited below: `rest/gitb_client.json` and `rest/gitb_ms.json` are the OpenAPI documents in
`eu.europa.ec.itb:gitb-types-specs` 1.30.0; `SimulationAPI`, `SimulationSequenceDTO`, `SupportedParameterDTO`,
`SimulationRequestDTO` and `ParameterDTO` are in `net.ihe.gazelle:simulation-jaxrs-api` 0.3.0. "Session" is a
session created by `initiate` (capability `simulation-messaging`). "Event" is the JSON object a simulator posts:
`level` (`INFO`, `WARNING` or `ERROR`), `message`, and the optional `step`, `requirement` and `result`.

## ADDED Requirements

### Requirement: The interface a simulator implements

The bridge SHALL offer a simulator exactly the interface of the scenarios below, which together are the whole of
it: a simulator author needs no other document. The requirements after this one say how the bridge keeps each
part. `<sessionId>` is everywhere the bridge's session id, the one in the `callback` URL of the same setup, and
never ITB's own test session id.

#### Scenario: Declaring the parameter

- **WHEN** a simulator lists, in `GET /simulation/v1/sequences`, a supported parameter with `name` = `progress_url`
  and `type` = `TEXT` on a sequence (it should declare it with `required` = `false` and no default value)
- **THEN** the bridge offers progress for that sequence and for no other, and a client that does not know the
  parameter (Maestro, another adapter) never sends it

#### Scenario: The URL a simulator receives

- **WHEN** the bridge sets up such a sequence
- **THEN** `simulationParameters` of the setup carries
  `{"name": "progress_url", "value": "<bridge>/simulation/v1/progress?session=<sessionId>", "type": "TEXT"}`, a URL
  the simulator uses as it is, for this simulation only

#### Scenario: The event

- **WHEN** a simulator sends `POST <progress_url>` with a JSON object in UTF-8 of at most 8192 bytes as the body,
  with the fields of the table, without a credential and with any `Content-Type` (`application/json` is the one to
  send)
- **THEN** the event is taken and answered `204` without a body; any other field is ignored

| Field | | Value |
|---|---|---|
| `level` | required | the string `INFO`, `WARNING` or `ERROR` |
| `message` | required | a string that is not blank; shown as one line, up to 500 characters; it is shown to the ITB user and must not carry a secret |
| `step` | optional | a string: the simulator's name for what it is doing; shown up to 100 characters |
| `requirement` | optional | a string: the id of the requirement the event is about; shown up to 100 characters |
| `result` | optional | the string `PASS`, `FAIL`, `MANUAL`, `SKIPPED` or `NOT_GRADED` |

#### Scenario: The answers

- **WHEN** a simulator posts to its `progress_url`
- **THEN** the answer is the first row of the table that applies; `204` says that the bridge took the event, not
  that ITB showed it, so a simulator should not wait for the answer to go on with its work, should not retry, and
  may ignore every status; after a `404` it can stop sending for that simulation

| Status | When |
|---|---|
| `404` | the session is not known: never created, or ended by ITB's `finalize`; also when the bridge runs with progress switched off |
| `413` | the body is larger than 8192 bytes |
| `400` | the body is not a JSON object, `level` is not one of the three, or `message` is missing, not a string or blank |
| `204` | otherwise |

#### Scenario: Until when events are taken

- **WHEN** a simulator posts an event after its report and before ITB has sent `finalize` (ITB sends it when the
  test session has ended, after the report was delivered)
- **THEN** the answer is `204` and the event is shown like any other; `404` comes only after `finalize`

#### Scenario: Order

- **WHEN** a simulator posts its events one after the other, each after the previous one was answered
- **THEN** ITB's log shows them in that order; of events posted at the same time the bridge keeps the order in
  which it took them

#### Scenario: The result

- **WHEN** a simulator posts events of any level and result, or none, because it was given no `progress_url`
- **THEN** the `SimulationReport` it sends to the `callback` is the only result, and it is the same report in both
  cases

#### Scenario: What ITB receives

- **WHEN** the bridge has taken an event
- **THEN** it sends `POST {Gitb-Reply-To}/log` with `{"sessionId": "<sessionId>", "level": "<level>",
  "message": "<line>"}` (`rest/gitb_client.json`, `LogRequest`), where the line is
  `[<label>] <step> - <requirement> <result> - <message>` without the parts that are absent

#### Scenario: A simulator written against this requirement

- **WHEN** a simulator declares `progress_url` (`TEXT`) on the sequence `S`, is set up for `S` through the bridge,
  posts `{"level": "INFO", "message": "token request received", "step": "token request"}` to the URL it was
  given, then its report to the callback, then `{"level": "INFO", "message": "graded", "requirement": "r-1",
  "result": "PASS"}` to the same URL
- **THEN** both posts are answered `204`, ITB's session log shows `[<label>] token request - token request
  received` and then `[<label>] r-1 PASS - graded`, and the test step gets the TAR of the report alone

### Requirement: Progress is offered only to a sequence that declares it

Before a setup (`SimulationAPI.setup`), the bridge SHALL read the simulator's sequences with
`GET {simulator}/simulation/v1/sequences` (`SimulationAPI.getSimulationSequences`, `SimulationSequenceDTO[]`). It
SHALL add a simulation parameter `progress_url` to the setup only when the sequence whose `id` equals the setup's
`sequenceId` has an entry named `progress_url` in `supportedParameters` (`SupportedParameterDTO`) of type `TEXT`.

#### Scenario: The sequence declares the parameter

- **WHEN** the simulator lists the sequence `S` with a supported parameter `progress_url` of type `TEXT`, and ITB
  sends a setup `send` for `S`
- **THEN** the setup's `simulationParameters` has an entry `progress_url`

#### Scenario: Another sequence of the same simulator declares it

- **WHEN** the simulator lists `S` with `progress_url` and `T` without, and ITB sends a setup for `T`
- **THEN** the setup for `T` has no parameter `progress_url`

#### Scenario: The parameter is declared with another type

- **WHEN** the sequence declares `progress_url` with type `FILE`
- **THEN** the setup has no parameter `progress_url`

### Requirement: The progress parameter

The parameter SHALL be `{"name": "progress_url", "value": <URL>, "type": "TEXT"}` (`ParameterDTO`), the last entry
of `simulationParameters` (`SimulationRequestDTO`), with the URL
`<public base URL>/simulation/v1/progress?session=<sessionId>`, where `<sessionId>` is the bridge session of the
`send`. An input of the `send` named `progress_url` SHALL be replaced by it, not sent next to it.

#### Scenario: The value

- **WHEN** the public base URL is `http://127.0.0.1:8161`, the session is `s1`, the sequence declares the parameter
  and the `send` has the input `message` = `Hello`
- **THEN** `simulationParameters` is `message` followed by
  `{"name": "progress_url", "value": "http://127.0.0.1:8161/simulation/v1/progress?session=s1", "type": "TEXT"}`

#### Scenario: The test case names the parameter itself

- **WHEN** the sequence declares the parameter and the `send` has an input `progress_url` = `http://elsewhere`
- **THEN** `simulationParameters` has exactly one entry `progress_url`, with the bridge's URL

### Requirement: A setup without progress is the setup of before

For a sequence that does not declare the parameter, the setup request SHALL be the one the bridge sends without
this capability: the same URL, the same body byte for byte. The bridge SHALL NOT add `progress_url` to it.

#### Scenario: Hello Gazelle

- **WHEN** the simulator lists `Hello Gazelle` without `progress_url` and ITB sends the setup of
  `simulation-messaging`'s scenario "Setup reaches the simulator"
- **THEN** the simulator receives one `POST /simulation/v1/simulations` whose body is byte for byte the body it
  receives with `bridge.progress.enabled` = `false`

#### Scenario: An input of that name for a sequence that does not declare it

- **WHEN** the sequence does not declare the parameter and the `send` has an input `progress_url` = `x`
- **THEN** the input is passed on as any other input, as before this capability

### Requirement: A lookup that fails switches progress off and nothing else

When the sequences cannot be read (no answer within `bridge.progress.lookup-timeout`, 3 seconds by default; a
status other than `200`; a body that is not a JSON array; no sequence with that `id`), the bridge SHALL send the
setup without `progress_url` and SHALL answer the `send` as it does without this capability.

#### Scenario: The lookup is answered 500

- **WHEN** the simulator answers `GET /simulation/v1/sequences` with `500` and the setup with `201`
- **THEN** the setup has no `progress_url` and the `send` is answered with a TAR of result `SUCCESS`

#### Scenario: The simulator is down

- **WHEN** nothing listens at the simulator's address
- **THEN** the `send` is answered with the TAR of `simulation-messaging`'s scenario "The simulator is unreachable"

#### Scenario: The lookup does not answer

- **WHEN** the simulator does not answer the lookup and answers the setup with `201`
- **THEN** the setup is sent after at most the lookup timeout, without `progress_url`

### Requirement: Progress can be switched off

With `bridge.progress.enabled` = `false` the bridge SHALL make no sequence lookup, SHALL never add `progress_url`,
and SHALL answer every request to the progress endpoint with `404`.

#### Scenario: Switched off

- **WHEN** the setting is `false` and ITB sends a setup for a sequence that declares the parameter
- **THEN** the simulator receives the setup and no `GET /simulation/v1/sequences`, and the setup has no
  `progress_url`

### Requirement: The progress endpoint

The bridge SHALL accept an event at `POST /simulation/v1/progress?session=<sessionId>` and answer `204` with no
body when the session exists and the body is an event. The answer SHALL NOT wait for ITB: it is given before the
event is forwarded.

#### Scenario: An event for a known session

- **WHEN** a simulator posts `{"level": "INFO", "message": "token request received"}` for a session created by
  `initiate`
- **THEN** the answer is `204`

#### Scenario: ITB is slow

- **WHEN** ITB's callback takes five seconds to answer `/log` and a simulator posts three events
- **THEN** each of the three is answered `204` within a second

### Requirement: Events for an unknown or ended session are dropped

The bridge SHALL answer `404` for a `session` it does not know, including one that was ended by `finalize`
(`rest/gitb_ms.json`, schema `FinalizeRequest`) and a missing `session` parameter, and SHALL send nothing to ITB
for it. Events of a session that are not yet forwarded when it ends SHALL be dropped.

#### Scenario: An unknown session

- **WHEN** a simulator posts an event with a `session` the bridge never created
- **THEN** the answer is `404` and ITB's callback receives nothing

#### Scenario: After the report and before finalize

- **WHEN** the simulator has posted its report, ITB has not yet sent `finalize`, and the simulator posts an event
- **THEN** the answer is `204` and the event is forwarded to ITB's log

#### Scenario: After finalize

- **WHEN** ITB sends `finalize` for a session and the simulator then posts an event for it
- **THEN** the answer is `404` and ITB's callback receives no `/log`

### Requirement: A body that is not an event

The bridge SHALL answer `400` and forward nothing when the body is not a JSON object, when `level` is not one of
`INFO`, `WARNING`, `ERROR`, or when `message` is missing, not a string or blank. An optional field that is not a
string, and a `result` other than `PASS`, `FAIL`, `MANUAL`, `SKIPPED` or `NOT_GRADED`, SHALL be ignored: the event is
accepted without that field.

#### Scenario: Not JSON

- **WHEN** a simulator posts the text `oops` for a known session
- **THEN** the answer is `400` and ITB's callback receives nothing

#### Scenario: A level outside the three

- **WHEN** a simulator posts `{"level": "DEBUG", "message": "m"}`
- **THEN** the answer is `400`

#### Scenario: No message

- **WHEN** a simulator posts `{"level": "INFO"}` or `{"level": "INFO", "message": "  "}`
- **THEN** the answer is `400`

#### Scenario: A result outside the list

- **WHEN** a simulator posts `{"level": "INFO", "message": "m", "result": "MAYBE", "step": 7}`
- **THEN** the answer is `204` and the line sent to ITB carries neither a result nor a step

### Requirement: The size limit

The bridge SHALL answer `413` and forward nothing for a body larger than 8192 bytes. A `message` longer than 500
characters in a body within the limit SHALL be accepted and cut to 500 characters.

#### Scenario: A body over the limit

- **WHEN** a simulator posts a body of 9000 bytes for a known session
- **THEN** the answer is `413` and ITB's callback receives nothing

#### Scenario: A long message

- **WHEN** a simulator posts an event whose `message` has 600 characters
- **THEN** the answer is `204` and the line sent to ITB carries the first 500 characters of the message

### Requirement: An event becomes one entry of ITB's session log

For each accepted event the bridge SHALL send `POST {Gitb-Reply-To}/log` (`rest/gitb_client.json`, operation `log`,
schema `LogRequest`) to the session's reply address, with `sessionId` the bridge's session id, `level` the event's
level (schema `LogLevel`) and `message` the line of the next requirement.

#### Scenario: A warning

- **WHEN** the session `s1` has the reply address `http://itb/callback` and the simulator posts
  `{"level": "WARNING", "message": "aud is missing"}`
- **THEN** `http://itb/callback/log` receives `{"sessionId": "s1", "level": "WARNING", "message": …}` with a message
  that ends with `aud is missing`

#### Scenario: A session without a reply address

- **WHEN** `initiate` carried no `Gitb-Reply-To` and the simulator posts an event
- **THEN** the answer is `204` and nothing is sent

### Requirement: The line in ITB's log

The line SHALL be `[<label>] ` followed by the parts that are present, joined by ` - `: the `step`; the
`requirement` and the `result`, separated by a space; the `message`. `<label>` is the `name` of the first entry of
`simulatedRoles` of the sequence (`SimulationSequenceDTO`), or `simulator` when there is none. The line SHALL be one
line: a line break or other control character in any part becomes a space. `step` and `requirement` are cut to 100
characters.

#### Scenario: All fields

- **WHEN** the sequence's first simulated role is `ch-iua-authorization-server` and the event is
  `{"level": "INFO", "message": "the client assertion is signed with a registered key", "step": "basic token
  request", "requirement": "iti71-4", "result": "PASS"}`
- **THEN** the message sent to ITB is
  `[ch-iua-authorization-server] basic token request - iti71-4 PASS - the client assertion is signed with a registered key`

#### Scenario: Level and message only

- **WHEN** the event is `{"level": "INFO", "message": "GET /.well-known/oauth-authorization-server"}`
- **THEN** the message is `[ch-iua-authorization-server] GET /.well-known/oauth-authorization-server`

#### Scenario: A requirement without a result

- **WHEN** the event has `requirement` = `iua-2` and no `step` and no `result`
- **THEN** the message is `[ch-iua-authorization-server] iua-2 - <message>`

#### Scenario: A line break in the message

- **WHEN** the `message` is `first` followed by a line feed and `[other] second`
- **THEN** the message sent to ITB is one line that contains `first [other] second`

### Requirement: Events reach ITB in order

The `/log` requests of one session SHALL be sent one after the other, in the order in which the bridge accepted
the events. Events of different sessions SHALL NOT wait for each other.

#### Scenario: Fifty events

- **WHEN** a simulator posts fifty events numbered 1 to 50, each after the previous one was answered
- **THEN** ITB's callback receives fifty `/log` requests for that session, numbered 1 to 50 in that order

#### Scenario: Another session is not held up

- **WHEN** ITB's callback does not answer the `/log` of session `a`, and an event is posted for session `b`
- **THEN** the `/log` of `b` is sent without waiting for `a`

### Requirement: A forward that fails is dropped

When a `/log` request fails (no answer within `bridge.progress.forward-timeout`, 5 seconds by default; ITB cannot
be reached; a status outside 2xx), the bridge SHALL log the failure without the event's text, SHALL NOT retry, and
SHALL go on with the session's next event.

#### Scenario: ITB answers 403

- **WHEN** ITB's callback answers the second of three `/log` requests with `403`
- **THEN** ITB's callback receives all three requests once each, in order, and the bridge's log has one line for the
  failure

#### Scenario: ITB is unreachable

- **WHEN** nothing listens at the reply address and a simulator posts two events
- **THEN** both are answered `204`, and a report posted afterwards is still answered `200`

### Requirement: A cap on the events of a session

The bridge SHALL forward at most `bridge.progress.max-events` events per session, 500 by default. The first event
over the cap SHALL produce one `/log` entry of level `WARNING` that says that further progress is not shown and
names the limit. That event and every later one SHALL be answered `204` and dropped.

#### Scenario: Three events with a cap of two

- **WHEN** the cap is `2` and a simulator posts three events and then two more
- **THEN** all five are answered `204`, and ITB's callback receives three `/log` requests: the first two events and
  one `WARNING` that names the limit `2`

### Requirement: Events never change the result

An event SHALL have no effect on the session's buffered reports, on its waiting `receive` calls, on a pending
interaction, or on any TAR. The simulator's report SHALL be delivered as the one it would be without events.

#### Scenario: Events before the report

- **WHEN** ITB has sent `receive` with `callId` = `c1`, the simulator posts five events, two of them `WARNING` and
  one `ERROR`, and then a report with `result` = `PASSED`
- **THEN** ITB's callback receives one `notifyForMessage` with `callId` = `c1` whose TAR is equal, except for its
  date, to the TAR of the same report without events: result `SUCCESS`, the same items, the same counters

#### Scenario: An event does not answer a receive

- **WHEN** ITB has sent `receive` and the simulator posts an event and no report
- **THEN** ITB's callback receives one `/log` and no `notifyForMessage`

### Requirement: Progress state does not survive a restart

Progress state SHALL be kept in memory only. After a restart of the bridge, a session that was loaded from disk
(capability `session-persistence`) SHALL still take events: they are answered `204` and forwarded, with the label
`simulator` and a count that starts at zero. Events that were accepted and not yet forwarded when the bridge stops
SHALL be dropped.

#### Scenario: An event after a restart

- **WHEN** a session with a waiting `receive` is on disk, the bridge is restarted, and the simulator posts
  `{"level": "INFO", "message": "m"}`
- **THEN** the answer is `204`, ITB's callback receives a `/log` with the message `[simulator] m`, and the
  session's file is unchanged
