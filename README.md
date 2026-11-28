# gazelle-itb-bridge

Gazelle simulators as test services of the EU Interoperability Test Bed (ITB). An ITB test case sets up, resumes
and waits for a Gazelle Simulation Service API simulator through the bridge, and can delegate an `interact` step to
it, so that a script can complete over HTTP what ITB's REST API cannot. Later, possibly, Gazelle validators as ITB
validation services.

Quarkus, JDK 25. Status: scaffold; the working reference is the Python adapter in
`maestro-tutorial/itb/gazelle-sim-adapter.py`. Plan and phases: `../gazelle-itb-bridge-plan.md` in the ahdis/gazelle
workspace.

An ahdis learning project, not agreed with the ITB team or Kereval.

## Working with OpenSpec

Changes are specified before they are built, with [OpenSpec](https://openspec.dev): `openspec/config.yaml` holds the
project context and rules, `openspec/specs/` the current capabilities, `openspec/changes/` the work in progress.

```
/opsx:propose <change-name>   # proposal, design, delta specs, tasks
/opsx:apply <change-name>     # implement the tasks
/opsx:archive <change-name>   # merge the delta specs into openspec/specs/
```

`openspec validate --strict` checks a change. The commands are in `.claude/commands/opsx/` and are picked up by
Claude Code started in this directory.

## License

Apache License 2.0, see [LICENSE](LICENSE).
