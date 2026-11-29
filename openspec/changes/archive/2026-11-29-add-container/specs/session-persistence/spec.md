# Spec Delta: session-persistence

## Purpose

Keeps the bridge's sessions over a restart, so that a person who has not yet completed a delegated interaction, or
a simulation that has not yet reported, does not lose the test session because the bridge was restarted.

Sources cited below: `rest/gitb_ms.json` and `rest/gitb_client.json` are the OpenAPI documents in
`eu.europa.ec.itb:gitb-types-specs` 1.30.0; `SimulationCallbackAPI` is the Gazelle callback interface in
`net.ihe.gazelle:simulation-jaxrs-api`. "Session" is a session created by `initiate` (capability
`simulation-messaging`); "pending interaction" is as in capability `interaction-relay`.

## ADDED Requirements

### Requirement: Sessions in memory by default

Without `bridge.store.dir` the bridge SHALL keep its sessions in memory only and write no file.

#### Scenario: The jar as before

- **WHEN** the bridge is started without `bridge.store.dir`, a session is created and the bridge is restarted
- **THEN** the session is unknown afterwards and no file was written

### Requirement: A session is kept on disk

With `bridge.store.dir` set, the bridge SHALL keep every session in that directory from `initiate`
(`rest/gitb_ms.json`, schema `InitiateRequest`) on: its id, its `Gitb-Reply-To` address, ITB's session id, the
`callId` of each waiting `receive`, each buffered simulation report, and each pending interaction with its id,
`callId`, reply address, time and inputs. What is on disk SHALL follow every change before the request that made
it is answered.

#### Scenario: A pending interaction is on disk

- **WHEN** ITB sends `receive` with an input `interaction` for a session and gets `204`
- **THEN** the directory holds that session with the interaction, its `callId` and its inputs

### Requirement: Sessions are loaded at start

When it starts with `bridge.store.dir` set, the bridge SHALL load the sessions it finds there before it answers a
request, and SHALL behave for each as if it had never stopped: same session id, same interaction ids and `since`,
same order of arrival.

#### Scenario: A pending interaction survives a restart

- **WHEN** an interaction with `callId` = `c2` is pending in a session whose `Gitb-Reply-To` is
  `http://itb/callback`, the bridge is restarted, and `POST /interactions/<id>` is sent with the id listed before
  the restart
- **THEN** `GET /interactions` lists the interaction with the same `id` and `since` after the restart, the
  completion is answered `200`, and `http://itb/callback/notifyForMessage` receives one request with that
  session's `sessionId` and `callId` = `c2`

#### Scenario: A waiting receive survives a restart

- **WHEN** ITB has sent `receive` with `callId` = `c1`, the bridge is restarted, and the simulator then posts its
  report to `/simulation/v1/report?session=<id>` (`SimulationCallbackAPI`)
- **THEN** the report is answered `200` and ITB's callback receives one `notifyForMessage` with `callId` = `c1`

#### Scenario: A buffered report survives a restart

- **WHEN** a report arrived before its `receive`, the bridge is restarted, and ITB then sends `receive` with
  `callId` = `c1`
- **THEN** ITB's callback receives one `notifyForMessage` with `callId` = `c1` and that report

#### Scenario: The order of arrival

- **WHEN** interactions are pending in two sessions, the second arrived later, and the bridge is restarted
- **THEN** `GET /interactions` lists them in the order of arrival, and one that arrives after the restart is
  listed last

### Requirement: What has ended is removed from disk

A session SHALL be removed from the directory on `finalize` (`rest/gitb_ms.json`, schema `FinalizeRequest`). A
completed interaction and a delivered report SHALL no longer be on disk once the completion or the delivery was
taken, so that a restart delivers nothing twice.

#### Scenario: Finalize

- **WHEN** ITB sends `finalize` for a session and the bridge is restarted
- **THEN** the directory holds nothing of that session and the session is unknown after the restart

#### Scenario: A completed interaction is not offered again

- **WHEN** an interaction is completed and the bridge is restarted
- **THEN** `GET /interactions` does not list it, and `POST /interactions/<id>` for it answers `404`

### Requirement: A completion is applied once

With a store on disk an interaction SHALL still be completed at most once, and operations on one session SHALL
not interleave: the state on disk is that of one of the orders in which the requests could have been answered.

#### Scenario: Completed twice at the same time

- **WHEN** `POST /interactions/<id>` is sent twice at the same time
- **THEN** one answer is `200`, the other `404`, ITB's callback receives exactly one `notifyForMessage`, and the
  session on disk has no interaction

### Requirement: A file the bridge cannot read

A session on disk that cannot be read SHALL NOT stop the bridge from starting or from loading the others. The
bridge SHALL log it, keep the file under another name for inspection, and not offer the session.

#### Scenario: One corrupt file among two

- **WHEN** the directory holds one intact session and one file that is cut off in the middle, and the bridge starts
- **THEN** the bridge is ready, the intact session's pending interaction is listed, the other session is unknown,
  and the cut-off file is still in the directory under a name that marks it

### Requirement: Old sessions are dropped at start

When it starts, the bridge SHALL remove sessions created longer ago than `bridge.store.max-age`, 24 hours by
default: ITB did not end them and will not.

#### Scenario: A session from last week

- **WHEN** the directory holds a session created eight days ago and one created a minute ago, and the bridge starts
- **THEN** only the second is known, and the first is no longer in the directory

### Requirement: A write that fails

When a session cannot be written, the bridge SHALL log the error, go on serving the request from memory, and
report not ready until a write succeeds again.

#### Scenario: The disk is full

- **WHEN** ITB sends `initiate` and the session cannot be written
- **THEN** `initiate` is answered `200` with a `sessionId`, the error is logged, and `GET /q/health/ready` answers
  `503`

### Requirement: Scheduled notifications are sent before a regular stop

When the bridge is stopped regularly (`SIGTERM`), it SHALL send the `notifyForMessage` requests
(`rest/gitb_client.json`, schema `NotifyForMessageRequest`) that are already scheduled before it exits, within the
time the stop allows.

#### Scenario: Stopped right after a completion

- **WHEN** an interaction is completed with `200` and the bridge receives `SIGTERM` before the notification was
  sent
- **THEN** ITB's callback receives the `notifyForMessage` of that completion

### Requirement: What does not survive

The bridge SHALL NOT pretend to more: a `send` that is being answered when the bridge stops fails for ITB, and a
simulator's report posted while the bridge is down is not received. Neither SHALL corrupt the session: after the
restart it is loaded as it was last written.

#### Scenario: A report while the bridge is down

- **WHEN** ITB has sent `receive`, the bridge is stopped, the simulator posts its report and gets no answer, and
  the bridge is started
- **THEN** the session is known with its waiting `receive`, nothing is sent to ITB, and `finalize` for it is
  answered `204`
