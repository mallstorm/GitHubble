import concurrent.futures
import json
import tempfile
import threading
import unittest
from http.server import ThreadingHTTPServer
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError

from hubble_runner import Blocked, Conflict, Invalid, Retry, Store, handler, watch


class FakeGitHub:
    def __init__(self):
        self.row = dict(id=19, head_sha="a"*40, head_branch="hubble/t", repository={"full_name":"Mallstorm/GitHubble"},
                        status="in_progress", run_attempt=1, conclusion=None)
        self.artifacts = dict(total_count=1, artifacts=[dict(id=60, expired=False, digest="sha256:"+"b"*64, size_in_bytes=1100)])
        self.error = None
        self.calls = []
        self.after = None

    def get(self, repo, path):
        self.calls.append((repo,path))
        if self.error:
            raise self.error
        if path == "runs/19":
            return self.after if self.after is not None and len(self.calls) >= 3 else self.row
        if path == "runs/19/artifacts?per_page=100":
            return self.artifacts
        raise AssertionError(path)


class RunnerTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.path = str(Path(self.temp.name)/"jobs.sqlite")
        self.now = 1800000000
        self.store = Store(self.path,lambda:self.now)
        self.api = FakeGitHub()
        self.allowed = {"mallstorm/githubble"}
        self.pin = dict(task_id="abcdefgh_19",repository="Mallstorm/GitHubble",branch="hubble/t",sha="a"*40,run_id=19)

    def submit(self):
        return self.store.submit(self.pin, self.allowed)

    def tick(self):
        for row in self.store.due():
            watch(self.store,self.api,self.allowed,row)
        return self.store.get(self.pin["task_id"])

    def successful(self):
        self.api.row.update(status="completed", conclusion="success")

    def test_same_client_and_worker_restart(self):
        self.submit()
        self.assertEqual(self.tick()["state"],"TRACKING")
        self.store=Store(self.path, lambda:self.now)
        self.assertEqual(self.store.due(),[])
        self.now+=20
        self.successful()
        job=self.tick()
        self.assertEqual(job["state"],"COMPLETED")
        self.assertEqual(job["result"]["artifacts"][0]["id"],60)
        self.assertNotIn("signature_verified",job["result"])
        calls=len(self.api.calls)
        self.now+=300
        self.assertEqual(self.tick(),job)
        self.assertEqual(len(self.api.calls),calls)

    def test_atomic_duplicate_admissions_and_no_retarget(self):
        with concurrent.futures.ThreadPoolExecutor(5) as pool:
            self.assertTrue(all(j["task_id"]==self.pin["task_id"] for j in pool.map(lambda _:self.submit(),range(20))))
        self.assertEqual(len(self.store.due()),1)
        with self.assertRaises(Conflict):
            self.store.submit(dict(self.pin,run_id=20),self.allowed)

    def test_denies_invalid_and_secrets(self):
        for v in (dict(self.pin,token="dont-store"),dict(self.pin,run_id=True),dict(self.pin,branch="foo/../bar"),dict(self.pin,sha="short")):
            with self.assertRaises(Invalid):
                self.store.submit(v,self.allowed)
        with self.assertRaises(Blocked):
            self.store.submit(dict(self.pin,repository="Some/Other"),self.allowed)

    def test_cancel_during_inflight_resolution(self):
        job=self.submit()
        self.store.cancel(job["task_id"])
        self.successful()
        watch(self.store,self.api,self.allowed,job)
        self.assertEqual(self.tick()["state"],"CANCELLED")

    def test_wrong_commit_or_repository(self):
        self.submit()
        self.api.row["head_sha"]="c"*40
        self.assertEqual(self.tick()["state"],"MISMATCH")
        self.assertEqual(len(self.api.calls),1)

    def test_retry_respects_cooldown_and_permissions(self):
        self.submit()
        self.api.error=Retry(150)
        self.assertEqual(self.tick()["next_at"],self.now+150)
        self.api.error=Blocked()
        self.now+=149
        self.assertEqual(self.tick()["state"],"RETRY")
        self.now+=1
        self.assertEqual(self.tick()["state"],"ACCESS_BLOCKED")

    def test_failure_does_not_invent_apk(self):
        self.submit()
        self.api.row.update(status="completed",conclusion="failure")
        self.assertEqual(self.tick()["state"],"CI_FAILED")
        self.assertEqual(len(self.api.calls),1)

    def test_missing_digest(self):
        self.submit()
        self.successful()
        del self.api.artifacts["artifacts"][0]["digest"]
        self.assertEqual(self.tick()["state"],"NO_ARTIFACT")

    def test_rerun_during_upload(self):
        self.submit()
        self.successful()
        self.api.after=dict(self.api.row,run_attempt=2)
        self.assertEqual(self.tick()["state"],"MISMATCH")

    def test_cannot_attribute_artifact_of_rerun(self):
        self.submit()
        self.successful()
        self.api.row["run_attempt"]=2
        self.assertEqual(self.tick()["result"]["reason"],"rerun_artifact_not_attributed")

    def test_ttl(self):
        self.submit()
        self.now+=24*3600
        self.assertEqual(self.tick()["state"],"TIMED_OUT")
        self.assertFalse(self.api.calls)

    def test_http_lifecycle(self):
        key="x"*43
        with ThreadingHTTPServer(("127.0.0.1",0),handler(self.store,self.allowed,key.encode())) as server:
            thread=threading.Thread(target=server.serve_forever)
            thread.start()
            base="http://127.0.0.1:"+str(server.server_port)
            def request(path, method="GET", token=key, body=None):
                req=Request(base+path,method=method,data=json.dumps(body).encode() if body else None,headers={
                    "Authorization":"Bearer "+token,"Content-Type":"application/json"})
                try:
                    with urlopen(req, timeout=3) as res:
                        return res.status,json.load(res)
                except HTTPError as err:
                    with err:
                        return err.code,json.load(err)
            try:
                self.assertEqual(request("/v1/jobs","POST","bad",self.pin)[0],401)
                self.assertEqual(request("/v1/jobs","POST",body=dict(self.pin,repository="Some/Other"))[0],403)
                self.assertEqual(request("/v1/jobs","POST",body=self.pin)[0],202)
                path="/v1/jobs/"+self.pin["task_id"]
                self.assertEqual(request(path)[1]["state"],"QUEUED")
                self.assertEqual(request(path, "DELETE")[1]["state"],"CANCELLED")
                self.assertEqual(request("/v1/jobs","POST",body=self.pin)[1]["state"],"CANCELLED")
            finally:
                server.shutdown()
                thread.join()


if __name__ == "__main__":
    unittest.main()
