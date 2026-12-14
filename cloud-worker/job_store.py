"""Single-owner LOCAL development queue. No remote access or production auth.

Durable job records, atomic one-worker admission, and conservative daily resource
reservations. A lost running job is marked uncertain, never automatically replayed.
This ledger is not a cloud provider billing meter.
"""
import datetime as dt
import hashlib
import json
import sqlite3
import time
from contextlib import contextmanager
from pathlib import Path
import uuid

from worker import validate

RESERVE_SECONDS = 60
DAY_LIMIT_SECONDS = 300
MAX_PENDING = 3


class JobStore:
    def __init__(self, path, clock=time.time):
        self.clock = clock
        self.db = sqlite3.connect(path, timeout=5, isolation_level=None)
        self.db.row_factory = sqlite3.Row
        self.db.execute('PRAGMA journal_mode=WAL')
        self.db.execute('PRAGMA busy_timeout=5000')
        self.db.executescript('''CREATE TABLE IF NOT EXISTS fixture_jobs (
          id TEXT PRIMARY KEY, digest TEXT NOT NULL, payload TEXT NOT NULL,
          status TEXT NOT NULL, created REAL NOT NULL, started REAL,
          day TEXT, reserved INTEGER NOT NULL DEFAULT 0, charged INTEGER NOT NULL DEFAULT 0,
          lease TEXT, result TEXT, error TEXT
        );''')

    def close(self):
        self.db.close()

    @contextmanager
    def transaction(self):
        self.db.execute('BEGIN IMMEDIATE')
        try:
            yield
            self.db.execute('COMMIT')
        except BaseException:
            self.db.execute('ROLLBACK')
            raise

    def get(self, task_id):
        row = self.db.execute('SELECT * FROM fixture_jobs WHERE id=?', (task_id,)).fetchone()
        return dict(row) if row else None

    def submit(self, job):
        validate(job)
        payload = json.dumps(job, sort_keys=True, separators=(',', ':'), ensure_ascii=True)
        if len(payload.encode()) > 32768:
            raise ValueError('Payload exceeds limit')
        digest = hashlib.sha256(payload.encode()).hexdigest()
        with self.transaction():
            old = self.get(job['taskId'])
            if old:
                if old['digest'] != digest:
                    raise ValueError('CONFLICT')
                return old
            count = self.db.execute("SELECT count(*) FROM fixture_jobs WHERE status IN ('QUEUED','RUNNING')").fetchone()[0]
            if count >= MAX_PENDING:
                raise ValueError('QUEUE_FULL')
            self.db.execute("INSERT INTO fixture_jobs(id,digest,payload,status,created) VALUES(?,?,?,'QUEUED',?)", (job['taskId'], digest, payload, self.clock()))
            return self.get(job['taskId'])

    def claim(self):
        with self.transaction():
            # No automatic reclaim: an expired worker may still be running.
            # Operator must prove its process terminated before recovery.
            if self.db.execute("SELECT 1 FROM fixture_jobs WHERE status='RUNNING'").fetchone():
                return None
            row = self.db.execute("SELECT * FROM fixture_jobs WHERE status='QUEUED' ORDER BY created,id LIMIT 1").fetchone()
            if not row:
                return None
            now = self.clock()
            day = dt.datetime.fromtimestamp(now, dt.timezone.utc).date().isoformat()
            used = self.db.execute('SELECT coalesce(sum(reserved+charged),0) FROM fixture_jobs WHERE day=?', (day,)).fetchone()[0]
            if used + RESERVE_SECONDS > DAY_LIMIT_SECONDS:
                return None
            lease = str(uuid.uuid4())
            self.db.execute("UPDATE fixture_jobs SET status='RUNNING',started=?,day=?,reserved=?,lease=? WHERE id=?", (now,day,RESERVE_SECONDS,lease,row['id']))
            return self.get(row['id'])

    def finish(self, task_id, lease, result, *, process_terminated, elapsed_seconds):
        if not process_terminated:
            raise ValueError('Termination not verified; reservation retained')
        with self.transaction():
            row = self.get(task_id)
            if not row or row['status'] != 'RUNNING' or row['lease'] != lease:
                raise ValueError('STALE_LEASE')
            if not isinstance(result, dict) or result.get('taskId') != task_id or result.get('status') not in ('SUCCEEDED','FAILED'):
                raise ValueError('Invalid worker result')
            encoded = json.dumps(result, ensure_ascii=True)
            if len(encoded.encode()) > 16384:
                raise ValueError('Result exceeds limit')
            charge = max(1, int(elapsed_seconds + 0.999))
            # Never discard usage that exceeded its reservation.
            self.db.execute('UPDATE fixture_jobs SET status=?,result=?,reserved=0,charged=?,lease=NULL WHERE id=?', (result['status'],encoded,charge,task_id))
            return self.get(task_id)

    def cancel_queued(self, task_id):
        with self.transaction():
            return self.db.execute("UPDATE fixture_jobs SET status='CANCELLED' WHERE id=? AND status='QUEUED'", (task_id,)).rowcount == 1

    def recover_terminated(self, task_id, *, operator_verified_termination):
        # Conservative accounting: full reservation, no retry. This is an
        # explicit local operator recovery operation, not a remote API.
        if not operator_verified_termination:
            raise ValueError('Worker termination must be verified')
        with self.transaction():
            return self.db.execute("UPDATE fixture_jobs SET status='FAILED',error='UNKNOWN_OUTCOME',charged=reserved,reserved=0,lease=NULL WHERE id=? AND status='RUNNING'", (task_id,)).rowcount == 1
