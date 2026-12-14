"""AIBridge V3 development fixture executor. No public URL or script input.

Run as a separate process. Production browser sandbox is required by default.
The explicitly insecure test-only flag is for the bundled trusted HTML in an
isolated development environment, never for a public service or arbitrary page.
"""
import argparse
import datetime as dt
import json
import os
from pathlib import Path
import re
import sys
import time
import uuid

from playwright.sync_api import sync_playwright

ASSETS = Path(__file__).resolve().parents[1] / 'app/src/main/assets'
PAGES = {'test.html', 'automation_fixture.html'}
FIELDS = {'heading': 'fixture-heading', 'counter': 'fixture-counter', 'input': 'fixture-input', 'echo': 'fixture-echo', 'message': 'fixture-message'}


def validate(job):
    if not isinstance(job, dict) or set(job) != {'taskId', 'actions'}:
        raise ValueError('Expected exactly taskId and actions')
    try:
        if str(uuid.UUID(job['taskId'])) != job['taskId']:
            raise ValueError()
    except (ValueError, TypeError, AttributeError):
        raise ValueError('Invalid canonical UUID') from None
    actions = job['actions']
    if not isinstance(actions, list) or not 1 <= len(actions) <= 8:
        raise ValueError('Expected 1–8 actions')
    target = None
    for step in actions:
        if not isinstance(step, dict):
            raise ValueError('Invalid action')
        action = step.get('action')
        args = step.get('args')
        if set(step) != {'action', 'args'} or not isinstance(args, dict):
            raise ValueError('Invalid action fields')
        if action in ('RUN_TEST', 'OPEN_FIXTURE') and not args:
            target = 'test' if action == 'RUN_TEST' else 'fixture'
        elif target == 'fixture' and action == 'READ_FIXTURE' and set(args) == {'field'} and isinstance(args['field'], str) and args['field'] in FIELDS:
            pass
        elif target == 'fixture' and action == 'CLICK_FIXTURE' and set(args) == {'target'} and args['target'] in ('increment', 'reset'):
            pass
        elif target == 'fixture' and action == 'FILL_FIXTURE' and set(args) == {'text'} and isinstance(args['text'], str) and len(args['text']) <= 120 and len(args['text'].encode('utf-16-le')) <= 240 and not any(ord(c) < 32 or ord(c) == 127 for c in args['text']):
            pass
        else:
            raise ValueError('Unsupported action, arguments, or page state')
    if sum(step['action'] in ('RUN_TEST', 'OPEN_FIXTURE') for step in actions) > 5:
        raise ValueError('Navigation limit exceeded')
    return job


def execute(job, *, executable=None, trusted_fixture_test=False):
    validate(job)
    started = time.monotonic()
    deadline = started + 60
    results = []
    blocked = []
    with sync_playwright() as p:
        browser = p.chromium.launch(executable_path=executable, chromium_sandbox=not trusted_fixture_test, timeout=10000, args=['--disable-background-networking', '--disable-quic', '--force-webrtc-ip-handling-policy=disable_non_proxied_udp'])
        try:
            context = browser.new_context(service_workers='block', accept_downloads=False, ignore_https_errors=False, permissions=[])
            try:
                def route_handler(route):
                    request = route.request
                    blocked.append(request.url[:200])
                    route.abort()
                context.route('**/*', route_handler)
                context.route_web_socket('**/*', lambda ws: ws.close())
                page = context.new_page()
                page.on('popup', lambda popup: popup.close())
                asset = None
                for step in job['actions']:
                    remaining = int((deadline - time.monotonic()) * 1000)
                    if remaining <= 0:
                        raise TimeoutError('Job deadline exceeded')
                    page.set_default_timeout(min(5000, remaining))
                    page.set_default_navigation_timeout(min(5000, remaining))
                    action, args = step['action'], step['args']
                    if action == 'RUN_TEST':
                        asset = 'test.html'
                        page.set_content((ASSETS / asset).read_text(encoding='utf-8'), wait_until='load')
                        title = page.title()
                        code = page.locator('#test-code').inner_text().strip()
                        if title != 'RevaBrowser Test' or not re.fullmatch('[A-Z0-9]{8}', code):
                            raise ValueError('Invalid diagnostic DOM')
                        data = {'title': title, 'code': code}
                    elif action == 'OPEN_FIXTURE':
                        asset = 'automation_fixture.html'
                        page.set_content((ASSETS / asset).read_text(encoding='utf-8'), wait_until='load')
                        data = {'title': page.title(), 'counter': int(page.locator('#fixture-counter').inner_text())}
                    elif action == 'READ_FIXTURE':
                        locator = page.locator('#' + FIELDS[args['field']])
                        data = {'field': args['field'], 'value': locator.input_value() if args['field'] == 'input' else locator.inner_text()}
                    elif action == 'CLICK_FIXTURE':
                        page.locator('#fixture-' + args['target']).click()
                        data = {'target': args['target'], 'counter': int(page.locator('#fixture-counter').inner_text())}
                    else:
                        page.locator('#fixture-input').fill(args['text'])
                        value = page.locator('#fixture-input').input_value()
                        echo = page.locator('#fixture-echo').inner_text()
                        if value != args['text'] or echo != value:
                            raise ValueError('Fixture readback mismatch')
                        data = {'value': value, 'echo': echo}
                    if page.url != 'about:blank' or asset not in PAGES:
                        raise ValueError('Unexpected browser origin')
                    results.append({'action': action, 'sourceAsset': 'app/src/main/assets/' + asset, 'documentUrl': page.url, 'capturedAt': dt.datetime.now(dt.timezone.utc).isoformat(), 'result': data})
                version = browser.version
            finally:
                context.close()
        finally:
            browser.close()
    return {'taskId': job['taskId'], 'status': 'SUCCEEDED', 'executor': 'LOCAL_CHROMIUM_FIXTURE_DEV', 'browserVersion': version, 'sandboxRequested': not trusted_fixture_test, 'durationMs': int((time.monotonic()-started)*1000), 'results': results, 'blockedRequests': len(blocked)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--chromium-path')
    parser.add_argument('--trusted-fixture-test-no-sandbox', action='store_true')
    ns = parser.parse_args()
    task_id = None
    try:
        raw = sys.stdin.buffer.read(32769)
        if len(raw) > 32768:
            raise ValueError('Payload exceeds 32 KiB')
        job = json.loads(raw)
        validate(job)
        task_id = job['taskId']
        if not ns.trusted_fixture_test_no_sandbox and hasattr(os, 'geteuid') and os.geteuid() == 0:
            raise ValueError('Run the sandboxed worker as a non-root user')
        result = execute(job, executable=ns.chromium_path, trusted_fixture_test=ns.trusted_fixture_test_no_sandbox)
        print(json.dumps(result, ensure_ascii=True))
        return 0
    except Exception as exc:
        # Developer process stderr can contain technical errors; public API must not expose it.
        print(json.dumps({'taskId': task_id, 'status': 'FAILED', 'error': type(exc).__name__}))
        print(str(exc)[:1000], file=sys.stderr)
        return 1


if __name__ == '__main__':
    raise SystemExit(main())
