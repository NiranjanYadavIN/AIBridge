"""Local developer CLI only. The database must never be exposed as a service."""
import argparse
import json
from pathlib import Path
import subprocess
import sys
import time
from job_store import JobStore


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--db',default='fixture-jobs.sqlite')
    commands=p.add_subparsers(dest='command',required=True)
    commands.add_parser('submit')
    get=commands.add_parser('get');get.add_argument('task_id')
    cancel=commands.add_parser('cancel');cancel.add_argument('task_id')
    run=commands.add_parser('run-next');run.add_argument('--chromium-path');run.add_argument('--trusted-fixture-test-no-sandbox',action='store_true')
    recover=commands.add_parser('recover-terminated');recover.add_argument('task_id');recover.add_argument('--verified-worker-and-browser-terminated',action='store_true',required=True)
    args=p.parse_args()
    store=JobStore(args.db)
    try:
        if args.command=='submit':
            raw=sys.stdin.buffer.read(32769)
            if len(raw)>32768:raise ValueError('Payload exceeds 32 KiB')
            result=store.submit(json.loads(raw))
        elif args.command=='get':result=store.get(args.task_id)
        elif args.command=='cancel':result={'cancelled':store.cancel_queued(args.task_id)}
        elif args.command=='recover-terminated':result={'recovered':store.recover_terminated(args.task_id,operator_verified_termination=args.verified_worker_and_browser_terminated)}
        else:
            row=store.claim()
            if not row:
                print(json.dumps({'status':'NO_ADMISSIBLE_JOB'}));return 0
            command=[sys.executable,str(Path(__file__).resolve().parent/'worker.py')]
            if args.chromium_path:command.extend(['--chromium-path',args.chromium_path])
            if args.trusted_fixture_test_no_sandbox:command.append('--trusted-fixture-test-no-sandbox')
            start=time.monotonic()
            try:
                completed=subprocess.run(command,input=row['payload'],text=True,capture_output=True,timeout=60)
                output=json.loads(completed.stdout)
                if completed.returncode!=0:
                    # A crashed browser might outlive the subprocess. Do not free quota
                    # or run another job until a local operator verifies termination.
                    print(json.dumps({'taskId':row['id'],'status':'RECOVERY_REQUIRED','reason':'Worker failed; reservation retained'}));return 1
                if output.get('status')!='SUCCEEDED':raise ValueError('Unexpected worker status')
                result=store.finish(row['id'],row['lease'],output,process_terminated=True,elapsed_seconds=time.monotonic()-start)
            except (subprocess.TimeoutExpired,ValueError,OSError):
                print(json.dumps({'taskId':row['id'],'status':'RECOVERY_REQUIRED','reason':'Worker outcome uncertain; reservation retained'}));return 1
        print(json.dumps(result,ensure_ascii=True));return 0
    except (ValueError,TypeError,KeyError) as e:
        print(json.dumps({'status':'FAILED','error':str(e)[:200]}));return 1
    finally:store.close()

if __name__=='__main__':raise SystemExit(main())
