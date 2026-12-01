# Spec Delta: acceptance-net

## ADDED Requirements

### Requirement: The person's run can require progress

With `EXPECT_PROGRESS=1`, `run-iua-person.sh` SHALL, after the session has ended, count the entries of ITB's
session log that begin with a simulator label (`[…] ` after ITB's time and level), print the count, and exit
non-zero when there is none, even if the test case ended as expected. Without the variable the script SHALL behave
as before: the Python reference adapter forwards no progress.

#### Scenario: Through the bridge, against a simulator that reports progress

- **WHEN** `EXPECT_PROGRESS=1 itb/run-iua-person.sh` runs through the bridge against a ch-iua (B) that declares
  `progress_url`
- **THEN** the test case ends with SUCCESS, the script prints the number of progress entries, at least one, and
  exits `0`

#### Scenario: Through an adapter that forwards none

- **WHEN** `EXPECT_PROGRESS=1 itb/run-iua-person.sh` runs through the Python reference adapter
- **THEN** the script exits non-zero and says that the session log has no progress entry

#### Scenario: Not asked for

- **WHEN** `itb/run-iua-person.sh` runs without `EXPECT_PROGRESS`
- **THEN** its output and its exit status are those of before this capability

### Requirement: The walkthrough can check progress live

With `ITB_UI_PROGRESS=1`, the walkthrough of *ch-iua HCP Token Request, run by a person* SHALL open ITB's session
log ("View log") before it runs the client, leave it open, and exit non-zero unless progress entries appear in it
while the client runs and before the session ends, in the order of the client's steps given in
`ITB_UI_PROGRESS_STEPS`. Without `ITB_UI_PROGRESS` the walkthrough SHALL be the one of before.

#### Scenario: Entries arrive while the log is open

- **WHEN** the walkthrough runs with `ITB_UI_PROGRESS=1` through the bridge against a (B) that reports progress
- **THEN** the number of progress entries in the open log grows without the script touching the page, the first
  entry of each named step comes in the order given, the test case ends with SUCCESS and the script exits `0`

#### Scenario: No entry arrives

- **WHEN** the walkthrough runs with `ITB_UI_PROGRESS=1` and the open log shows no progress entry before the
  session ends
- **THEN** the script exits non-zero and says so

### Requirement: Progress does not make two adapters diverge

The summary of `run-net.sh` SHALL NOT contain entries of ITB's session log, so that an adapter that forwards
progress and one that does not have identical summaries. The repository's documentation SHALL name this as the one
deliberate difference between the bridge and the Python reference adapter.

#### Scenario: The net through both adapters, with a simulator that reports progress

- **WHEN** `run-net.sh` ran through the bridge and through the Python adapter against a (B) that declares
  `progress_url`
- **THEN** `diff` of the two summaries prints nothing, and neither summary has a line of the session log
