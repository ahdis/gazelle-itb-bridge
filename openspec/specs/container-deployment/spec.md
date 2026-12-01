# container-deployment Specification

## Purpose

Runs the bridge as a container next to ITB: the image and its configuration, the health endpoints an orchestrator
asks, and how a bridge inside a container reaches simulators and ITB that are addressed on the host's loopback.

Sources cited below: `rest/gitb_ms.json` is the messaging OpenAPI in `eu.europa.ec.itb:gitb-types-specs` 1.30.0
(parameter `GitbReplyTo`); the simulator's address is the input `simulator` of a `send` (capability
`simulation-messaging`, requirement *Simulation setup*); `SimulationCallbackAPI` is the Gazelle callback interface
in `net.ihe.gazelle:simulation-jaxrs-api`.

## Requirements

### Requirement: The image

The repository SHALL hold a Dockerfile that builds an image of the bridge from the output of the Maven build. Every
image it builds on SHALL be pulled without credentials. The container SHALL run as a user other than root, listen
on port `8161` on all its interfaces, and stop on `SIGTERM`. The image SHALL contain no secret.

#### Scenario: Build and start

- **WHEN** the Maven build has run, the image is built from the Dockerfile and started with its port published
- **THEN** `GET /getModuleDefinition` on the published port answers `200`, and the process in the container does
  not run as uid `0`

#### Scenario: No registry login

- **WHEN** the image is built on a machine that is logged in to no registry
- **THEN** the build succeeds

### Requirement: The Maven build does not build an image

The Maven build SHALL NOT build or push a container image, with or without the property
`quarkus.container-image.build`.

#### Scenario: The documented build

- **WHEN** `mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install` runs on a machine
  without Docker
- **THEN** it succeeds and produces `target/quarkus-app`

### Requirement: Configuration by environment variables

Every setting of the bridge SHALL be settable in the container by an environment variable named after the property
in the MicroProfile Config way (`bridge.public-url` is `BRIDGE_PUBLIC_URL`). The image SHALL need no file mounted
to run.

#### Scenario: The public URL of a container

- **WHEN** the container is started with `BRIDGE_PUBLIC_URL=http://127.0.0.1:8162` and a setup is sent for session
  `s1`
- **THEN** the callback URL given to the simulator is `http://127.0.0.1:8162/simulation/v1/report?session=s1`

### Requirement: Liveness

The bridge SHALL answer `GET /q/health/live` with `200` and a JSON object whose `status` is `UP` while the process
serves requests, without authentication.

#### Scenario: A running bridge

- **WHEN** `GET /q/health/live` is sent to a running bridge
- **THEN** the answer is `200` with `"status": "UP"`

### Requirement: Readiness

The bridge SHALL answer `GET /q/health/ready` with `200` and `status` `UP` when it can take a session and keep it:
the sessions are loaded and, with a store on disk, the last write to it succeeded. Otherwise it SHALL answer `503`
with `status` `DOWN`. ITB and the simulators SHALL NOT be part of readiness. No authentication.

#### Scenario: Ready with sessions in memory

- **WHEN** the bridge runs without a store directory
- **THEN** `GET /q/health/ready` answers `200` with `UP`

#### Scenario: No simulator and no ITB

- **WHEN** no simulator and no ITB is running
- **THEN** `GET /q/health/ready` answers `200` with `UP`

#### Scenario: The store directory cannot be written

- **WHEN** the store directory is configured and a session cannot be written to it
- **THEN** `GET /q/health/ready` answers `503` with `DOWN`, and answers `200` again after a later write succeeded

### Requirement: The container reports its health

The image SHALL declare a health check that asks readiness inside the container, so that the container is
`healthy` only when the bridge is ready.

#### Scenario: A started container

- **WHEN** the container has started
- **THEN** its health status becomes `healthy`

### Requirement: The loopback host for outgoing calls

With `bridge.loopback-host` set, the bridge SHALL send every request of its own whose URL has the host `127.0.0.1`,
`localhost` or `[::1]` to the configured host instead, keeping scheme, port, path and query: the simulator's setup
and resume, the sequence lookup before a setup (capability `progress-events`), and `notifyForMessage` and `log` to
the `Gitb-Reply-To` address (`rest/gitb_ms.json`, parameter `GitbReplyTo`). Without the setting, and for any other
host, the URL SHALL be used as it is.

#### Scenario: A simulator on the host's loopback

- **WHEN** the setting is `host.docker.internal` and a setup names the simulator `http://127.0.0.1:8081`
- **THEN** the bridge posts the setup to `http://host.docker.internal:8081/simulation/v1/simulations?callback=…`

#### Scenario: The sequence lookup

- **WHEN** the setting is `host.docker.internal` and a setup names the simulator `http://127.0.0.1:8102`
- **THEN** the lookup goes to `http://host.docker.internal:8102/simulation/v1/sequences`

#### Scenario: ITB's reply address

- **WHEN** the setting is `host.docker.internal` and the session's `Gitb-Reply-To` is
  `http://localhost:8080/itbsrv/api/gitb`
- **THEN** the notification goes to `http://host.docker.internal:8080/itbsrv/api/gitb/notifyForMessage`

#### Scenario: A progress event to ITB's log

- **WHEN** the setting is `host.docker.internal`, the session's `Gitb-Reply-To` is
  `http://localhost:8080/itbsrv/api/gitb`, and a simulator posts an event
- **THEN** the entry goes to `http://host.docker.internal:8080/itbsrv/api/gitb/log`

#### Scenario: The progress URL is passed on as it is

- **WHEN** the setting is `host.docker.internal`, the public URL is `http://127.0.0.1:8161` and the sequence
  declares `progress_url`
- **THEN** the simulator receives a `progress_url` that starts with `http://127.0.0.1:8161`

#### Scenario: Another host

- **WHEN** the setting is `host.docker.internal` and the simulator is `http://simulator.example.org:8081`
- **THEN** the setup goes to `http://simulator.example.org:8081`

#### Scenario: Not set

- **WHEN** the setting is absent and the simulator is `http://127.0.0.1:8081`
- **THEN** the setup goes to `http://127.0.0.1:8081`

### Requirement: Only the bridge's own calls are redirected

The loopback host SHALL NOT change anything the bridge passes on: the callback URL it gives a simulator (the
public URL), simulation parameters, and the content of reports and TARs.

#### Scenario: A system under test on the host's loopback

- **WHEN** the setting is `host.docker.internal` and a setup carries the simulation parameter
  `baseUrl` = `http://127.0.0.1:8649/fhir` and the public URL is `http://127.0.0.1:8161`
- **THEN** the simulator receives `baseUrl` = `http://127.0.0.1:8649/fhir` and a callback URL that starts with
  `http://127.0.0.1:8161`

### Requirement: A compose file runs the bridge next to ITB

The repository SHALL hold a compose file that builds and runs the image as its own compose project: the port
published on `127.0.0.1` only, `8161` unless `BRIDGE_PORT` says otherwise, the public URL on that port, the loopback
host `host.docker.internal`, a volume for the sessions, and the health check. Starting, stopping or removing it
SHALL NOT create, stop or remove a container or volume of an ITB.

#### Scenario: Next to a running ITB

- **WHEN** an ITB runs on the same Docker host and the bridge's compose file is started
- **THEN** only the bridge's container and volume are created, the port is bound on `127.0.0.1` only, and ITB,
  with `GazelleSimAdapter` = `http://host.docker.internal:8161`, runs `helloGazelle` to SUCCESS through it

#### Scenario: Another host port

- **WHEN** the compose file is started with `BRIDGE_PORT=8162` while another adapter holds 8161
- **THEN** the container answers on `127.0.0.1:8162`, the other adapter is not affected, and a simulator on the
  host is given a callback URL on port 8162

#### Scenario: Removing the bridge

- **WHEN** the bridge's compose project is removed with its volumes
- **THEN** the containers and volumes of every ITB on the host are as before
