#!/usr/bin/env python3
"""Run Radpa's existing Jira evidence capture for a bounded set of issues.

The app remains responsible for AI analysis, Elasticsearch search, eligibility,
and publishing an internal Jira note plus its evidence attachment. This helper
only authenticates to Radpa and drives its existing API.
"""

from __future__ import annotations

import argparse
import base64
import tempfile
import http.cookiejar
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path


def load_env(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    if not path.is_file():
        raise RuntimeError(f"Environment file not found: {path}")
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("export "):
            line = line[7:].lstrip()
        key, separator, value = line.partition("=")
        if not separator:
            continue
        key = key.strip()
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
            value = value[1:-1]
        values[key] = value
    return values


class RadpaClient:
    def __init__(self, base_url: str):
        self.base_url = base_url.rstrip("/")
        self.cookies = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.cookies))

    def request(self, method: str, path: str, body: dict | None = None) -> dict:
        data = None if body is None else json.dumps(body).encode("utf-8")
        headers = {"Accept": "application/json"}
        if data is not None:
            headers["Content-Type"] = "application/json"
        if method not in {"GET", "HEAD", "OPTIONS"}:
            headers["X-Radpa-Client"] = "mvp"
        request = urllib.request.Request(self.base_url + path, data=data, headers=headers, method=method)
        try:
            with self.opener.open(request, timeout=300) as response:
                payload = response.read()
        except urllib.error.HTTPError as error:
            # Avoid echoing provider response bodies; they can contain sensitive data.
            detail = ""
            try:
                message = json.loads(error.read(4096)).get("message")
                if isinstance(message, str):
                    detail = ": " + " ".join(message.split())[:300]
            except (ValueError, AttributeError):
                pass
            raise RuntimeError(f"Radpa API returned HTTP {error.code} for {method} {path}{detail}") from None
        except (urllib.error.URLError, TimeoutError) as error:
            raise RuntimeError(f"Radpa API unavailable for {method} {path}: {error.reason if isinstance(error, urllib.error.URLError) else 'timeout'}") from None
        if not payload:
            return {}
        try:
            result = json.loads(payload)
        except json.JSONDecodeError:
            raise RuntimeError(f"Radpa returned invalid JSON for {method} {path}") from None
        if not isinstance(result, dict):
            raise RuntimeError(f"Radpa returned an unexpected response for {method} {path}")
        return result

    def login(self, username: str, password: str) -> None:
        if not username or not password:
            raise RuntimeError("RADPA_JIRA_PUBLISHER_USERNAME/PASSWORD must be configured in the env file")
        self.request("POST", "/api/session/login", {"username": username, "password": password})


def jira_issues(client: RadpaClient, selected: list[str] | None, limit: int) -> list[str]:
    if selected:
        return selected[:limit]
    keys: list[str] = []
    cursor: str | None = None
    while True:
        path = "/api/integrations/jira/issues"
        if cursor:
            path += "?" + urllib.parse.urlencode({"cursor": cursor})
        page = client.request("GET", path)
        for issue in page.get("issues", []):
            key = issue.get("key")
            if isinstance(key, str) and key not in keys:
                keys.append(key)
                if len(keys) >= limit:
                    return keys
        cursor = page.get("nextCursor")
        if not cursor:
            return keys


def main() -> int:
    root = Path(__file__).resolve().parents[1]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--env-file", type=Path, default=root / ".env")
    parser.add_argument("--url", help="Radpa base URL; defaults to localhost and RADPA_PORT")
    parser.add_argument("--issue", action="append", dest="issues", help="Issue key; repeat to select multiple issues")
    parser.add_argument("--all-from-jql", action="store_true", help="Use the configured Jira JQL (bounded by --max-issues)")
    parser.add_argument("--max-issues", type=int, default=5)
    parser.add_argument("--delay-seconds", type=int, default=60)
    parser.add_argument("--execute", action="store_true", help="Publish internal notes; without this flag the run is dry-run")
    parser.add_argument("--preview", action="store_true", help="Run analysis and save evidence locally without publishing to Jira")
    args = parser.parse_args()
    if args.preview and args.execute:
        parser.error("--preview and --execute are mutually exclusive")

    if args.max_issues < 1 or args.max_issues > 100:
        parser.error("--max-issues must be between 1 and 100")
    if args.delay_seconds < 0 or args.delay_seconds > 86400:
        parser.error("--delay-seconds must be between 0 and 86400")
    if args.issues and args.all_from_jql:
        parser.error("Use --issue or --all-from-jql, not both")
    if not args.issues and not args.all_from_jql:
        parser.error("Specify one or more --issue values, or --all-from-jql")
    if args.issues and any(len(key) > 40 or not key.replace("-", "").isalnum() for key in args.issues):
        parser.error("Invalid Jira issue key")

    try:
        env = load_env(args.env_file)
        port = env.get("RADPA_PORT", "8781")
        base_url = args.url or f"http://127.0.0.1:{port}"
        if args.execute and args.delay_seconds:
            print(f"Scheduled one-shot execution in {args.delay_seconds} seconds.", flush=True)
            time.sleep(args.delay_seconds)

        client = RadpaClient(base_url)
        client.login(env.get("RADPA_JIRA_PUBLISHER_USERNAME", ""),
                     env.get("RADPA_JIRA_PUBLISHER_PASSWORD", ""))
        integration = client.request("GET", "/api/integrations/jira/status?verify=true")
        if not integration.get("configured") or not integration.get("reachable"):
            raise RuntimeError("Jira read connection is not configured or reachable in the running Radpa app")
        if args.execute and not integration.get("internalCommentsConfigured"):
            raise RuntimeError("Internal Jira comment integration is not configured for the Jira reader site")
        if args.execute and integration.get("logAutomatic"):
            raise RuntimeError("Radpa automatic publishing is enabled; this manual batch endpoint is disabled")
        try:
            ai = client.request("GET", "/api/ai/status")
        except RuntimeError as error:
            if "HTTP 403" not in str(error):
                raise
            # AI status is settings-protected; keep Jira writes on the publisher account.
            admin = RadpaClient(base_url)
            admin.login(env.get("RADPA_SYSTEM_ADMIN_USERNAME", ""),
                        env.get("RADPA_SYSTEM_ADMIN_PASSWORD", ""))
            ai = admin.request("GET", "/api/ai/status")
        if not ai.get("enabled") or not ai.get("keyConfigured") or not ai.get("modelConfigured"):
            raise RuntimeError("AI is not fully configured in the running Radpa app; no issue was processed")

        keys = jira_issues(client, args.issues, args.max_issues)
        if not keys:
            print("No Jira issues matched the configured JQL.")
            return 0
        if args.preview:
            for key in keys:
                result = client.request("POST", "/api/integrations/jira/evidence-preview", {"issueKey": key})
                with tempfile.NamedTemporaryFile(prefix=key + "-", suffix=".json", delete=False) as report:
                    report.write(base64.b64decode(result["attachment"], validate=True))
                print(f"{key}: local evidence saved in {report.name}")
            return 0
        mode = "EXECUTE" if args.execute else "DRY-RUN"
        print(f"{mode}: {len(keys)} issue(s): {', '.join(keys)}")
        if not args.execute:
            print("No Jira writes performed. Re-run with --execute to publish internal notes.")
            return 0

        failures = 0
        for key in keys:
            try:
                result = client.request("POST", "/api/integrations/jira/log-comment", {"issueKey": key})
                action = "already-present" if result.get("alreadyPosted") else "posted"
                print(f"{key}: {action}; commentId={result.get('commentId', 'unknown')}")
            except RuntimeError as error:
                failures += 1
                print(f"{key}: failed ({error})", file=sys.stderr)
        print(f"Batch finished: {len(keys) - failures} succeeded, {failures} failed.")
        return 1 if failures else 0
    except RuntimeError as error:
        print(f"Preflight stopped: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
