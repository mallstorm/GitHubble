"""Private, read-only Hubble CI handoff service. The Android agent is not executed here."""
import argparse
import hmac
import json
import os
import re
import sqlite3
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.error import HTTPError, URLError
from urllib.request import HTTPRedirectHandler, Request, build_opener

REPO = re.compile(r"[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}", re.ASCII)
JOB = re.compile(r"[A-Za-z0-9_-]{8,64}")
SHA = re.compile(r"[a-f0-9]{40}")
BRANCH = re.compile(r"[A-Za-z0-9_./-]{1,240}", re.ASCII)
POLL_SECONDS = 20
MAX_AGE = 24 * 3600
MAX_REQUEST = 4096
MAX_RESPONSE = 2 * 1024 * 1024
TERMINAL = {"CI_FAILED", "COMPLETED", "NO_ARTIFACT", "ACCESS_BLOCKED", "MISMATCH", "TIMED_OUT", "CANCELLED"}


class Invalid(ValueError):
    pass


class Conflict(ValueError):
    pass


class Retry(Exception):
    def __init__(self, delay=0):
        self.delay = delay


class Blocked(Exception):
    pass


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def pin(data):
    keys = ("task_id", "repository", "branch", "sha", "run_id")
    if not isinstance(data, dict) or set(data) != set(keys):
        raise Invalid("Expected only task_id, repository, branch, sha, run_id")
    task, repo, branch, sha, run = (data[key] for key in keys)
    for check, value in zip((JOB, REPO, BRANCH, SHA), (task, repo, branch, sha)):
        if not isinstance(value, str) or not check.fullmatch(value):
            raise Invalid("Invalid task identity or Git ref")
    if repo.split("/")[1] in (".", "..") or any(p in ("", ".", "..") for p in branch.split("/")) or ".." in branch:
        raise Invalid("Invalid Git ref")
    if type(run) is not int or not 0 < run <= 2**63 - 1:
        raise Invalid("Invalid run ID")
    return task, repo.lower(), branch, sha, run


class Store:
    def __init__(self, path, clock=time.time):
        self.path, self.clock = path, clock
        with self.db() as db:
            db.execute("PRAGMA journal_mode=WAL")
            db.execute("""CREATE TABLE IF NOT EXISTS jobs (
                task_id TEXT PRIMARY KEY, repository TEXT NOT NULL, branch TEXT NOT NULL, sha TEXT NOT NULL,
                run_id INTEGER NOT NULL, created INTEGER NOT NULL, next_at INTEGER NOT NULL,
                state TEXT NOT NULL, failures INTEGER NOT NULL DEFAULT 0, attempt INTEGER,
                result TEXT NOT NULL DEFAULT '{}')""")

    def db(self):
        # sqlite3's transaction context does not close the handle.
        return sqlite3.connect(self.path, timeout=10, factory=ClosingConnection)

    def now(self):
        return int(self.clock())

    def submit(self, data, allowed):
        values = pin(data)
        task, repo = values[:2]
        if repo not in allowed:
            raise Blocked()
        now = self.now()
        with self.db() as db:
            db.execute("BEGIN IMMEDIATE")
            existing = db.execute("SELECT repository,branch,sha,run_id FROM jobs WHERE task_id=?", (task,)).fetchone()
            if existing is not None and existing != values[1:]:
                raise Conflict("Task is already bound to another run")
            if existing is None:
                db.execute("DELETE FROM jobs WHERE created < ? AND state NOT IN ('QUEUED','TRACKING','RETRY')", (now - 30 * MAX_AGE,))
                if db.execute("SELECT COUNT(*) FROM jobs").fetchone()[0] >= 1000:
                    raise Conflict("Queue storage limit")
                db.execute("INSERT INTO jobs(task_id,repository,branch,sha,run_id,created,next_at,state) VALUES(?,?,?,?,?,?,?,'QUEUED')",
                           (*values, now, now))
        return self.get(task)

    def get(self, task):
        with self.db() as db:
            db.row_factory = sqlite3.Row
            row = db.execute("SELECT * FROM jobs WHERE task_id=?", (task,)).fetchone()
        return dict(row, result=json.loads(row["result"])) if row else None

    def cancel(self, task):
        with self.db() as db:
            db.execute("UPDATE jobs SET state='CANCELLED', result='{}' WHERE task_id=? AND state IN ('QUEUED','TRACKING','RETRY')", (task,))
        return self.get(task)

    def due(self):
        with self.db() as db:
            db.execute("UPDATE jobs SET state='TIMED_OUT', result='{}' WHERE created<=? AND state IN ('QUEUED','TRACKING','RETRY')", (self.now()-MAX_AGE,))
            rows = db.execute("SELECT task_id FROM jobs WHERE next_at<=? AND state IN ('QUEUED','TRACKING','RETRY') ORDER BY next_at,task_id LIMIT 10", (self.now(),)).fetchall()
        return [self.get(row[0]) for row in rows]

    def record(self, job, state, result=None, delay=POLL_SECONDS, failures=0, attempt=None):
        with self.db() as db:
            db.execute("""UPDATE jobs SET state=?, result=?, next_at=?, failures=?, attempt=COALESCE(?,attempt)
                WHERE task_id=? AND state IN ('QUEUED','TRACKING','RETRY') AND next_at=? AND failures=?""",
                (state, json.dumps(result or {}), self.now()+delay, failures, attempt,
                 job["task_id"], job["next_at"], job["failures"]))


class ClosingConnection(sqlite3.Connection):
    def __exit__(self, *exc):
        try:
            return super().__exit__(*exc)
        finally:
            self.close()


class GitHub:
    def __init__(self, token):
        self.token = token
        self.opener = build_opener(NoRedirect())

    def get(self, repo, suffix):
        headers = {"Accept": "application/vnd.github+json",
                   "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "GitHubble-Private-Runner"}
        if self.token:
            headers["Authorization"] = "Bearer " + self.token
        req = Request("https://api.github.com/repos/" + repo + "/actions/" + suffix, headers=headers)
        try:
            with self.opener.open(req, timeout=12) as res:
                raw = res.read(MAX_RESPONSE+1)
                if len(raw) > MAX_RESPONSE:
                    raise Blocked()
                data = json.loads(raw)
                if not isinstance(data, dict):
                    raise Blocked()
                return data
        except HTTPError as err:
            with err:
                if err.code in (429, 503) or (err.code == 403 and (
                        err.headers.get("X-RateLimit-Remaining") == "0" or "Retry-After" in err.headers)):
                    delay = err.headers.get("Retry-After", "")
                    reset = err.headers.get("X-RateLimit-Reset", "")
                    raise Retry(max(60, int(delay) if delay.isdigit() else 0,
                                    int(reset)-int(time.time()) if reset.isdigit() else 0))
                if 500 <= err.code < 600:
                    raise Retry()
                raise Blocked()
        except (URLError, OSError, ValueError):
            raise Retry()


def watch(store, github, allowed, job):
    if not job or job["state"] in TERMINAL:
        return
    repo, rid = job["repository"], job["run_id"]
    if repo not in allowed:
        store.record(job, "ACCESS_BLOCKED")
        return
    try:
        path = f"runs/{rid}"
        row = github.get(repo, path)

        def metadata_matches(value):
            return isinstance(value, dict) and value.get("id") == rid and value.get("head_sha") == job["sha"] and (
                value.get("head_branch") == job["branch"]
                and str((value.get("repository") or {}).get("full_name", "")).lower() == repo)

        if not metadata_matches(row):
            store.record(job, "MISMATCH")
            return
        attempt = row.get("run_attempt")
        if type(attempt) is not int or attempt < 1 or (job["attempt"] and attempt != job["attempt"]):
            store.record(job, "MISMATCH")
            return
        evidence = {"run_url": f"https://github.com/{repo}/actions/runs/{rid}", "run_attempt": attempt}
        status, conclusion = row.get("status"), row.get("conclusion")
        if status != "completed":
            store.record(job, "TRACKING", evidence, attempt=attempt)
            return
        if conclusion != "success":
            evidence["conclusion"] = conclusion if isinstance(conclusion, str) and re.fullmatch(r"[a-z_]{1,40}", conclusion) else "unknown"
            store.record(job, "CI_FAILED", evidence, attempt=attempt)
            return
        # Artifact metadata is run-level, not independently linked to a rerun. Fail closed on reruns.
        if attempt != 1:
            evidence["reason"] = "rerun_artifact_not_attributed"
            store.record(job, "NO_ARTIFACT", evidence, attempt=attempt)
            return
        payload = github.get(repo, path + "/artifacts?per_page=100")
        artifacts = payload.get("artifacts")
        if not isinstance(artifacts, list) or type(payload.get("total_count")) is not int:
            raise Retry()
        # Detect a new rerun during the artifact listing. Never export arbitrary URLs from API values.
        after = github.get(repo, path)
        if not metadata_matches(after) or after.get("run_attempt") != attempt or after.get("conclusion") != "success" or after.get("status") != "completed":
            store.record(job, "MISMATCH")
            return
        if payload["total_count"] > 100 or payload["total_count"] != len(artifacts):
            evidence["reason"] = "artifact_listing_incomplete"
            store.record(job, "NO_ARTIFACT", evidence, attempt=attempt)
            return
        valid = []
        for art in artifacts:
            if not isinstance(art, dict) or art.get("expired") is not False:
                continue
            aid, digest, size = art.get("id"), art.get("digest"), art.get("size_in_bytes")
            if type(aid) is int and aid > 0 and type(size) is int and size > 0 and isinstance(digest, str) and re.fullmatch(r"sha256:[a-f0-9]{64}", digest):
                valid.append({"id": aid, "digest": digest, "size": size,
                              "url": f"https://github.com/{repo}/actions/runs/{rid}/artifacts/{aid}"})
        evidence["artifacts"] = valid
        # Publication metadata only. Never claims to have inspected an APK or verified its signature.
        store.record(job, "COMPLETED" if valid else "NO_ARTIFACT", evidence, attempt=attempt)
    except Blocked:
        store.record(job, "ACCESS_BLOCKED")
    except (Retry, TypeError, AttributeError) as err:
        failures = job["failures"] + 1
        delay = max(min(900, POLL_SECONDS * 2**min(6, failures)), getattr(err, "delay", 0))
        store.record(job, "RETRY", delay=min(delay, MAX_AGE), failures=failures)


def handler(store, allowed, secret):
    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.0"
        def setup(self):
            self.request.settimeout(8)
            super().setup()

        def log_message(self, fmt, *args):
            pass  # Don't put request target, bearer or task IDs in proxy/application logs.

        def reply(self, status, value):
            data = json.dumps(value, separators=(",", ":"), ensure_ascii=True).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def auth(self):
            a = self.headers.get("Authorization", "").encode("latin-1")
            if not hmac.compare_digest(a, b"Bearer " + secret):
                self.reply(401, {"error": "unauthorized"})
                return False
            return True

        def do_POST(self):
            if not self.auth():
                return
            if self.path != "/v1/jobs":
                return self.reply(404, {"error": "not_found"})
            try:
                if self.headers.get("Transfer-Encoding") or self.headers.get_content_type() != "application/json":
                    raise Invalid()
                n = int(self.headers.get("Content-Length", "-1"))
                if not 0 < n <= MAX_REQUEST:
                    raise Invalid()
                body = json.loads(self.rfile.read(n))
                self.reply(202, store.submit(body, allowed))
            except (ValueError, UnicodeError) as err:
                self.reply(409 if isinstance(err, Conflict) else 400, {"error": "conflict" if isinstance(err, Conflict) else "invalid_pin"})
            except Blocked:
                self.reply(403, {"error": "repository_not_allowed"})

        def lookup(self, cancel=False):
            if not self.auth():
                return
            matched = re.fullmatch(r"/v1/jobs/([A-Za-z0-9_-]{8,64})", self.path)
            job = store.get(matched[1]) if matched else None
            if not job or job["repository"] not in allowed:
                return self.reply(404, {"error": "not_found"})
            self.reply(200, store.cancel(matched[1]) if cancel else job)

        do_GET = lookup

        def do_DELETE(self):
            self.lookup(cancel=True)

    return Handler


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--db", required=True, help="Durable SQLite file in a private directory")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--repo", required=True, action="append", help="Allowed owner/repository; repeat for more")
    args = parser.parse_args()
    secret, token = os.environ.get("HUBBLE_RUNNER_SECRET", ""), os.environ.get("HUBBLE_GITHUB_READ_TOKEN", "")
    if not re.fullmatch(r"[A-Za-z0-9_-]{43,128}", secret) or not token or token == secret:
        parser.error("Provide a random HUBBLE_RUNNER_SECRET and a separate read-only HUBBLE_GITHUB_READ_TOKEN")
    if any(not REPO.fullmatch(repo) or repo.split("/")[1] in (".", "..") for repo in args.repo):
        parser.error("Invalid --repo")
    os.umask(0o077)
    allowed, store, github = {repo.lower() for repo in args.repo}, Store(args.db), GitHub(token)

    def worker():
        while True:
            try:
                for job in store.due():
                    watch(store, github, allowed, job)
            except sqlite3.Error:
                # The durable DB remains the source of truth; don't retry any GitHub mutations (there aren't any).
                pass
            time.sleep(2)

    with ThreadingHTTPServer(("127.0.0.1", args.port), handler(store, allowed, secret.encode("ascii"))) as server:
        threading.Thread(target=worker, daemon=True).start()
        print(f"GitHubble runner listening on loopback:{args.port}", flush=True)
        server.serve_forever()


if __name__ == "__main__":
    main()
