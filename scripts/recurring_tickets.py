"""Find repeated support issues and keep one development task per group."""
import argparse
import base64
import hashlib
import json
import os
import re
import sqlite3
import time
import unicodedata
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

MARK = "radpa-recurring"
STOP = set("از در به با برای و هنگام بروز نمایش خطا خطای شده منوی the a an of in on error".split())
ALIASES = {"خسارتها": "خسارت", "خسارتهای": "خسارت", "خسارت": "خسارت", "خسارات": "خسارت",
           "تعهدات": "تعهد", "تعهد": "تعهد"}


def tokens(title):
    title = unicodedata.normalize("NFKC", title).casefold().translate(str.maketrans("يكى", "یکی"))
    words = re.findall(r"[^\W_]+", "".join(c for c in title if not unicodedata.combining(c)))
    return {ALIASES.get(w, w) for w in words if w not in STOP and not (w.isdecimal() and len(w) > 3)}


def similar(a, b):
    return len(a & b) >= 3 and len(a & b) / len(a | b) >= 0.65


def groups(issues):
    clusters = []
    for issue in sorted(issues, key=lambda x: int(x["id"])):
        terms = tokens(issue["fields"]["summary"])
        for cluster in clusters:
            if all(similar(terms, other) for _, other in cluster):
                cluster.append((issue, terms))
                break
        else:
            clusters.append([(issue, terms)])
    return [[issue for issue, _ in cluster] for cluster in clusters]


class Jira:
    def __init__(self):
        self.base = os.environ["RADPA_JIRA_BASE_URL"].rstrip("/")
        if not self.base.startswith("https://"):
            raise ValueError("Jira HTTPS URL required")
        credentials = os.environ["JIRA_EMAIL"] + ":" + os.environ["JIRA_API_TOKEN"]
        self.headers = {"Content-Type": "application/json",
                        "Authorization": "Basic " + base64.b64encode(credentials.encode()).decode()}

    def call(self, method, path, body=None):
        req = Request(self.base + "/rest/api/3/" + path,
                      None if body is None else json.dumps(body).encode(), self.headers, method=method)
        with urlopen(req, timeout=30) as response:
            data = response.read()
            return json.loads(data) if data else None

    def search(self, jql):
        query = {"jql": jql, "fields": ["summary", "labels", "description"], "maxResults": 100}
        while True:
            page = self.call("POST", "search/jql", query)
            yield from page["issues"]
            if not page.get("nextPageToken"):
                return
            query["nextPageToken"] = page["nextPageToken"]


def source_links(doc, base, project):
    links = set()
    for para in (doc or {}).get("content", []):
        for part in para.get("content", []):
            for mark in part.get("marks", []):
                href = mark.get("attrs", {}).get("href", "")
                match = re.fullmatch(re.escape(base + "/browse/") + "(" + project + r"-\d+)", href)
                if match:
                    links.add(match[1])
    return links


def link_paragraph(base, key):
    return {"type": "paragraph", "content": [{"type": "text", "text": key,
            "marks": [{"type": "link", "attrs": {"href": base + "/browse/" + key}}]}]}


def scan(jira, db, project, minimum, execute):
    sources = jira.search(f'project = {project} AND issuetype in (Bug, Story, Task) AND created >= -90d ORDER BY created ASC')
    candidates = [i for i in sources if not any(label.startswith("radpa-rate-") or label == MARK
                  for label in i["fields"]["labels"])]
    tasks = list(jira.search(f'project = {project} AND labels = "{MARK}"'))
    for cluster in groups(candidates):
        if len(cluster) < minimum:
            continue
        keys = {i["key"] for i in cluster}
        fingerprint = "rec-" + hashlib.sha256(cluster[0]["id"].encode()).hexdigest()[:20]
        existing = next((t for t in tasks if fingerprint in t["fields"]["labels"] or
                         keys & source_links(t["fields"]["description"], jira.base, project)), None)
        print("Matched", ", ".join(sorted(keys)), flush=True)
        if not execute:
            continue
        db.execute("BEGIN IMMEDIATE")
        try:
            row = db.execute("SELECT ticket FROM receipts WHERE id=?", (fingerprint,)).fetchone()
            if existing is None and row and row[0]:
                existing = jira.call("GET", "issue/" + row[0] + "?fields=description,labels")
            if existing:
                doc = existing["fields"]["description"]
                missing = keys - source_links(doc, jira.base, project)
                if missing:
                    doc["content"].extend(link_paragraph(jira.base, k) for k in sorted(missing))
                    jira.call("PUT", "issue/" + existing["key"], {"fields": {"description": doc}})
                key = existing["key"]
                print("Existing", key, flush=True)
            elif row:
                print("Pending reconciliation:", fingerprint, flush=True)
                continue
            else:
                db.execute("INSERT INTO receipts VALUES (?,NULL)", (fingerprint,))
                db.commit()  # A timeout after POST must not trigger a second creation.
                doc = {"type": "doc", "version": 1, "content": [link_paragraph(jira.base, k) for k in sorted(keys)]}
                fields = {"project": {"key": project}, "issuetype": {"name": "Task"},
                          "summary": ("بررسی گزارش‌های تکراری: " + cluster[0]["fields"]["summary"])[:250],
                          "labels": [MARK, fingerprint], "description": doc}
                try:
                    key = jira.call("POST", "issue", {"fields": fields})["key"]
                except HTTPError as err:
                    if 400 <= err.code < 500 and err.code != 408:
                        db.execute("DELETE FROM receipts WHERE id=?", (fingerprint,))
                    raise
                print("Created", key, flush=True)
            db.execute("INSERT OR REPLACE INTO receipts VALUES (?,?)", (fingerprint, key))
        finally:
            db.commit()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--execute", action="store_true")
    parser.add_argument("--watch", action="store_true")
    parser.add_argument("--minimum", type=int, default=3)
    parser.add_argument("--project", default="RADPA")
    args = parser.parse_args()
    if args.minimum < 2 or not re.fullmatch("[A-Z][A-Z0-9]+", args.project):
        parser.error("Invalid project or minimum")
    db = sqlite3.connect(os.getenv("RADPA_RECURRING_DB", "data/recurring.sqlite") if args.execute else ":memory:")
    db.execute("CREATE TABLE IF NOT EXISTS receipts(id TEXT PRIMARY KEY, ticket TEXT)")
    while True:
        try:
            scan(Jira(), db, args.project, args.minimum, args.execute)
        except (URLError, TimeoutError, ValueError, sqlite3.Error) as error:
            print("Scan failed:", error, flush=True)
            if not args.watch:
                raise SystemExit(1)
        if not args.watch:
            break
        time.sleep(60)
