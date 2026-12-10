"""Poll Elasticsearch APM transactions and create one Jira Task per open incident."""
import argparse
import base64
import hashlib
import json
import os
import re
import sqlite3
import time
from datetime import datetime, timedelta, timezone
from urllib.request import Request, urlopen
from urllib.error import HTTPError, URLError


def api(url, body, headers):
    request = Request(url, json.dumps(body).encode(), {"Content-Type": "application/json", **headers})
    with urlopen(request, timeout=30) as reply:
        return json.load(reply)


def groups(end):
    filters = [{"range": {"@timestamp": {"gte": (end - timedelta(minutes=15)).isoformat(), "lt": end.isoformat()}}},
               {"term": {"processor.event": "transaction"}},
               {"terms": {"event.outcome": ["success", "failure"]}}]
    fields = {"service": "service.name", "operation": "transaction.name", "environment": "service.environment"}
    page = {"size": 200, "sources": [{k: {"terms": {"field": v, "missing_bucket": k == "environment"}}}
                                      for k, v in fields.items()]}
    index = os.getenv("RADPA_ELASTIC_TRACES_INDEX", "traces-apm-*")
    url = os.environ["RADPA_ELASTIC_URL"].rstrip("/") + "/" + index + "/_search?allow_partial_search_results=false"
    key = os.getenv("RADPA_ELASTIC_API_KEY")
    while True:
        response = api(url, {"size": 0, "query": {"bool": {"filter": filters}},
                            "aggs": {"groups": {"composite": page, "aggs": {
                                "failed": {"filter": {"term": {"event.outcome": "failure"}}}}}}},
                       {"Authorization": "ApiKey " + key} if key else {})
        if response["timed_out"] or response["_shards"]["failed"]:
            raise ValueError("Incomplete Elasticsearch response")
        result = response["aggregations"]["groups"]
        yield from result["buckets"]
        if not result.get("after_key"):
            return
        page["after"] = result["after_key"]


def scan(args, db):
    end = datetime.now(timezone.utc)
    found = 0
    for group in groups(end):
        total, failed = group["doc_count"], group["failed"]["doc_count"]
        if total < args.minimum or 100 * failed < args.percent * total:
            continue
        found += 1
        g = group["key"]
        label = "radpa-rate-" + hashlib.sha256(json.dumps(g, sort_keys=True).encode()).hexdigest()[:24]
        print(g, f"{failed}/{total}", flush=True)
        if not args.execute:
            continue
        base = os.environ["RADPA_JIRA_BASE_URL"].rstrip("/")
        if not base.startswith("https://"):
            raise ValueError("HTTPS Jira URL required")
        auth = os.environ["JIRA_EMAIL"] + ":" + os.environ["JIRA_API_TOKEN"]
        headers = {"Authorization": "Basic " + base64.b64encode(auth.encode()).decode()}
        existing = api(base + "/rest/api/3/search/jql", {"jql": f'project = "{args.project}" AND labels = "{label}" AND statusCategory != Done', "fields": ["key"], "maxResults": 1}, headers)
        if existing["issues"]:
            with db:
                db.execute("UPDATE incidents SET ticket=? WHERE id=? AND ticket='pending'",
                           (existing["issues"][0]["key"], args.project + label))
            print("Existing:", existing["issues"][0]["key"], flush=True)
            continue
        identity = args.project + label
        previous = db.execute("SELECT ticket FROM incidents WHERE id=?", (identity,)).fetchone()
        if previous:
            if previous[0] == "pending":
                print("Unconfirmed previous creation; reconcile label", label, flush=True)
                continue
            request = Request(base + "/rest/api/3/issue/" + previous[0] + "?fields=status", headers=headers)
            with urlopen(request, timeout=30) as reply:
                category = json.load(reply)["fields"]["status"]["statusCategory"]["key"]
            if category != "done":
                continue
            with db:
                db.execute("DELETE FROM incidents WHERE id=? AND ticket=?", (identity, previous[0]))
        # Reserve before POST. An ambiguous timeout needs reconciliation before another attempt.
        with db:
            if not db.execute("INSERT OR IGNORE INTO incidents VALUES (?,?)", (args.project + label, "pending")).rowcount:
                continue
        summary = f"High failure rate: {g['service']} / {g['operation']}"[:250]
        detail = f"{failed}/{total} observed transactions failed over 15 minutes ending {end.isoformat()}. Environment: {g['environment']}. Investigate the affected operation."
        fields = {"project": {"key": args.project}, "issuetype": {"name": "Task"}, "summary": summary,
                  "labels": [label], "description": {"type": "doc", "version": 1, "content": [
                      {"type": "paragraph", "content": [{"type": "text", "text": detail}]}]}}
        try:
            issue = api(base + "/rest/api/3/issue", {"fields": fields}, headers)
        except HTTPError as error:
            if 400 <= error.code < 500:
                with db:
                    db.execute("DELETE FROM incidents WHERE id=?", (args.project + label,))
            raise
        with db:
            db.execute("UPDATE incidents SET ticket=? WHERE id=?", (issue["key"], args.project + label))
        print(base + "/browse/" + issue["key"], flush=True)
    print("Groups exceeding threshold:", found, flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--execute", action="store_true")
    parser.add_argument("--watch", action="store_true")
    parser.add_argument("--minimum", type=int, default=20)
    parser.add_argument("--percent", type=float, default=10)
    parser.add_argument("--project", default="RADPA")
    args = parser.parse_args()
    if args.minimum < 1 or not 0 < args.percent <= 100 or not re.fullmatch("[A-Z][A-Z0-9]+", args.project):
        parser.error("Invalid threshold or project key")
    db = sqlite3.connect(os.getenv("RADPA_RATE_DB", "data/rate-incidents.sqlite") if args.execute else ":memory:")
    db.execute("CREATE TABLE IF NOT EXISTS incidents(id TEXT PRIMARY KEY, ticket TEXT NOT NULL)")
    while True:
        try:
            scan(args, db)
        except (URLError, TimeoutError, ValueError, KeyError) as error:
            print("Scan failed:", error, flush=True)
            if not args.watch:
                raise SystemExit(1)
        if not args.watch:
            break
        time.sleep(60)
