# Leaf test driver (for AI agents)

Full guide: `replica/test-driver.md` (tools, rules, gotchas, coverage, next steps).

An MCP server that runs Leaf **offscreen** (no window on the desktop, never touches the user's files) with real pointer and key events.

- Server: `leaf.app.agent.AgentServerKt` (`app-desktop/src/main/kotlin/leaf/app/agent/`). Build the launcher with `:app-desktop:writeAgentLauncher` -> `app-desktop/build/agent/run-agent.cmd` (uses the Microsoft JDK 17 first: under Android Studio's runtime Tesseract crashed with "Invalid memory access"; it was the runtime, not Leaf).
- `.mcp.json` registers it as `leaf-test`; a new Claude Code session picks it up.
- Python client: `tools/agent/leafdrive.py`. Scenarios: `python -I tools/agent/scenarios/<name>.py` (smoke, f023_links, reader, notes, tools, organise, panels, edit). Each test is numbered `T-Fnnn-nn`, written to `replica/test-results.csv` with a screenshot in `%TEMP%\leaf-agent-data\shots`.
- Rules for tests: every file dialog must go through `LeafPickers` (`PickerGuardTest` enforces it); call `reset` between tool groups; a click made right after opening a file can be lost, so retry.
- Not covered (the user checks these): real mouse and keyboard in the real window, a real printer, a screen reader, crash recovery after a real crash, the registry write for F083, 150% screen scale.
