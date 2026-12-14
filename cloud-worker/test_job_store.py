import json
import tempfile
import unittest
from pathlib import Path
from job_store import JobStore
from test_worker import job


class StoreTests(unittest.TestCase):
    def setUp(self):
        self.directory=tempfile.TemporaryDirectory()
        self.path=Path(self.directory.name)/'jobs.sqlite'
        self.store=JobStore(self.path)
    def tearDown(self):
        self.store.close()
        self.directory.cleanup()
    def create(self):
        return self.store.submit(job(('RUN_TEST',{})))
    def settle(self,row,seconds=60):
        return self.store.finish(row['id'],row['lease'],{'taskId':row['id'],'status':'SUCCEEDED'},process_terminated=True,elapsed_seconds=seconds)
    def test_idempotent_conflict(self):
        j=job(('RUN_TEST',{}))
        self.assertEqual(self.store.submit(j), self.store.submit(j))
        j['actions']=[{'action':'OPEN_FIXTURE','args':{}}]
        with self.assertRaisesRegex(ValueError,'CONFLICT'):self.store.submit(j)
    def test_one_active_and_restart(self):
        self.create();self.create()
        row=self.store.claim()
        second=JobStore(self.path)
        try:
            self.assertIsNone(second.claim())
            self.assertEqual(second.get(row['id'])['status'],'RUNNING')
        finally:second.close()
        self.settle(row)
        self.assertIsNotNone(self.store.claim())
    def test_daily_cap(self):
        for _ in range(5):
            self.create(); self.settle(self.store.claim())
        self.create()
        self.assertIsNone(self.store.claim())
    def test_stale_lease_cannot_settle(self):
        self.create(); row=self.store.claim()
        with self.assertRaisesRegex(ValueError,'STALE_LEASE'):
            self.store.finish(row['id'],'wrong',{'taskId':row['id'],'status':'SUCCEEDED'},process_terminated=True,elapsed_seconds=1)
        self.assertEqual(self.store.get(row['id'])['reserved'],60)
    def test_recover_holds_until_termination(self):
        self.create(); row=self.store.claim()
        with self.assertRaises(ValueError):self.store.recover_terminated(row['id'],operator_verified_termination=False)
        self.assertTrue(self.store.recover_terminated(row['id'],operator_verified_termination=True))
        result=self.store.get(row['id'])
        self.assertEqual((result['status'],result['error'],result['charged']),('FAILED','UNKNOWN_OUTCOME',60))
    def test_cancel_queued_not_running(self):
        a=self.create();b=self.create();self.assertTrue(self.store.cancel_queued(a['id']))
        row=self.store.claim();self.assertEqual(row['id'],b['id']);self.assertFalse(self.store.cancel_queued(b['id']))
    def test_queue_limit(self):
        for _ in range(3):self.create()
        with self.assertRaisesRegex(ValueError,'QUEUE_FULL'):self.create()
    def test_terminal_immutable(self):
        self.create();row=self.store.claim();self.settle(row,1)
        with self.assertRaisesRegex(ValueError,'STALE_LEASE'):self.settle(row,2)
    def test_unverified_termination_holds_reservation(self):
        self.create();row=self.store.claim()
        with self.assertRaises(ValueError):self.store.finish(row['id'],row['lease'],{'taskId':row['id'],'status':'SUCCEEDED'},process_terminated=False,elapsed_seconds=1)
        self.assertEqual(self.store.get(row['id'])['reserved'],60)

if __name__=='__main__':unittest.main(verbosity=2)
