import os
import unittest
import uuid
from worker import execute, validate


def job(*steps):
    return {'taskId': str(uuid.uuid4()), 'actions': [{'action': a, 'args': b} for a,b in steps]}


class ValidationTests(unittest.TestCase):
    def test_reject_external_url(self):
        with self.assertRaises(ValueError): validate(job(('OPEN_PUBLIC_DEMO', {'url':'https://example.com/'})))
    def test_reject_unknown_args(self):
        with self.assertRaises(ValueError): validate(job(('RUN_TEST', {'script':'1+1'})))
    def test_require_open_fixture(self):
        with self.assertRaises(ValueError): validate(job(('CLICK_FIXTURE', {'target':'increment'})))
    def test_reject_arbitrary_target(self):
        with self.assertRaises(ValueError): validate(job(('OPEN_FIXTURE',{}),('CLICK_FIXTURE',{'target':'body'})))
    def test_reject_oversize(self):
        with self.assertRaises(ValueError): validate(job(('OPEN_FIXTURE',{}),('FILL_FIXTURE',{'text':'x'*121})))
    def test_reject_more_than_eight(self):
        with self.assertRaises(ValueError): validate(job(*[('RUN_TEST',{})]*9))
    def test_reject_more_than_five_navigations(self):
        with self.assertRaises(ValueError): validate(job(*[('RUN_TEST',{})]*6))
    def test_reject_unknown_fields(self):
        j=job(('RUN_TEST',{})); j['owner']='other'
        with self.assertRaises(ValueError): validate(j)
    def test_reject_control_characters(self):
        with self.assertRaises(ValueError): validate(job(('OPEN_FIXTURE',{}),('FILL_FIXTURE',{'text':'a\nb'})))


@unittest.skipUnless(os.environ.get('AIBRIDGE_RUN_BROWSER_TESTS')=='1','real browser opt-in')
class RealBrowserTests(unittest.TestCase):
    def run_job(self,j):
        return execute(j,executable=os.environ.get('AIBRIDGE_CHROMIUM_PATH'),trusted_fixture_test=os.environ.get('AIBRIDGE_TRUSTED_FIXTURE_NO_SANDBOX')=='1')
    def test_diagnostic_live_and_fresh(self):
        r=self.run_job(job(('RUN_TEST',{}),('RUN_TEST',{})))
        first,second=[x['result'] for x in r['results']]
        self.assertEqual(first['title'],'RevaBrowser Test')
        self.assertRegex(first['code'],r'^[A-Z0-9]{8}$')
        self.assertNotEqual(first['code'],second['code'])
        print('Actual DOM diagnostic:',first,second,flush=True)
    def test_increment_reset_and_fill(self):
        text='AIBridge '+uuid.uuid4().hex[:12]
        r=self.run_job(job(('OPEN_FIXTURE',{}),('CLICK_FIXTURE',{'target':'reset'}),*([('CLICK_FIXTURE',{'target':'increment'})]*3),('READ_FIXTURE',{'field':'counter'}),('FILL_FIXTURE',{'text':text}),('READ_FIXTURE',{'field':'input'})))
        self.assertEqual(r['results'][5]['result']['value'],'3')
        self.assertEqual(r['results'][6]['result'],{'value':text,'echo':text})
        self.assertEqual(r['results'][7]['result']['value'],text)
        print('Actual DOM counter/readback:',r['results'][5]['result'],r['results'][7]['result'],flush=True)
    def test_new_job_is_isolated(self):
        first=self.run_job(job(('OPEN_FIXTURE',{}),('CLICK_FIXTURE',{'target':'increment'})))
        second=self.run_job(job(('OPEN_FIXTURE',{}),('READ_FIXTURE',{'field':'counter'})))
        self.assertEqual(first['results'][1]['result']['counter'],1)
        self.assertEqual(second['results'][1]['result']['value'],'0')

if __name__=='__main__': unittest.main(verbosity=2)
