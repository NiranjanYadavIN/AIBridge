# Local Chromium development worker (not public cloud)

This runnable reference uses the repository's original two self-contained HTML assets, actual Playwright/Chromium DOM operations, fixed typed actions, a fresh browser/context per job, no external URL or script input. It is intentionally a developer CLI only; no phone integration, public endpoint, live website, tenant auth or production isolation claim. The `.invalid` host is not used; `page.set_content` loads bundled HTML into about:blank, with sourceAsset in the result. The HTML's own random generator runs inside Chromium. The local job ledger is not provider billing.

Install in a non-root developer environment with supported Chromium sandbox:

```sh
cd cloud-worker
python -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
python -m playwright install chromium
python -m unittest -v test_worker test_job_store
AIBRIDGE_RUN_BROWSER_TESTS=1 python -m unittest -v test_worker test_job_store
```

Local queue smoke (each invocation opens same local SQLite file):

```sh
python -c 'import json,uuid; print(json.dumps({"taskId":str(uuid.uuid4()),"actions":[{"action":"RUN_TEST","args":{}}]}))' | python queue_cli.py submit
python queue_cli.py run-next
# Copy returned actual task ID
python queue_cli.py get <task-id>
```

Use `--chromium-path /path/to/chromium` on `run-next` for an installed Chromium if compatible. No sandbox bypass in a deployed service. For this restricted environment only, actual local fixture tests ran with `AIBRIDGE_TRUSTED_FIXTURE_NO_SANDBOX=1` and CLI `--trusted-fixture-test-no-sandbox`; do not use those switches with untrusted content. Production requires a sandboxed unprivileged worker with independently enforceable network isolation, watchdog/cancellation/termination checks, scoped authorization, per-tenant storage and secrets protection. A crash/timeout leaves the reservation and RUNNING job for operator recovery; do not run recovery until the worker and browser are verified terminated. No automatic mutation replay. This module does not start a web server.
