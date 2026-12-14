# Personal 3.1.0 verification

- Baseline: uploaded AIBridge-main.zip and prior partial source checkpoint; actual existing Kotlin/Compose, protocol, relay/MCP, controller inspected.
- New source: imported typed JSON command, per-command coordinator approval independent of relay session, foreground/stop guard, actual response copy/share, parser trailing-content rejection, initial-load timeout, public-read cancellation and cleanup, version 3.1.0/code 4, CI workflow, optional signing restore. Existing command set unchanged. Source inspection only for new behavior.
- New unit cases: imported command approval without relay session, background rejection, trailing JSON rejection. NOT RUN.
- Android compilation / unit / lint: BLOCKED at wrapper dependency download (see personal-evidence/android-build.log); Android SDK absent. No APK generated here.
- GitHub workflow YAML structure parsed successfully; actual GitHub Actions job NOT RUN. CI success not guaranteed until run.
- Relay npm build/test and real phone HTTPS pairing: NOT RUN in this revision. CLI credential echo fallback removed. No server deployed.
- V2 phone evidence and earlier Chromium/queue tests are historical, not Personal 3.1.0 test passes. Cloud disabled for this scope.
- Direct ChatGPT integration: NOT VERIFIED; manual user-mediated workflow implemented in source, needs real phone test. No subscription or paid infrastructure configured.
