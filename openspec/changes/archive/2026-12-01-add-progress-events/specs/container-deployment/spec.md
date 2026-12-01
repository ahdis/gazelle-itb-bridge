# Spec Delta: container-deployment

## MODIFIED Requirements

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
