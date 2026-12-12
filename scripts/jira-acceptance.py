#!/usr/bin/env python3
"""Read-only Radpa preflight. It never writes to Jira or declares live acceptance passed."""
import argparse
import datetime
import json
from pathlib import Path
import re
import urllib.error
import urllib.parse
import urllib.request

SCENARIOS = [
    ('A1', 'Grounded missing-information request and acknowledgement ordering'),
    ('A2', 'Partial reply reassessment and successful-request timer reset'),
    ('A3', 'Expired wait handover and urgent incomplete bypass'),
    ('A4', 'Human handling blocks all automatic writes'),
    ('A5', 'Duplicate events, uncertain POST and restart recovery'),
    ('A6', 'Resumable closure checklist and exactly one internal Jira result'),
    ('A7', 'Configurable improvement and training approval/automatic policies'),
]


def base_url(value, *, https_only=False):
    uri = urllib.parse.urlsplit(value)
    loopback = uri.hostname in ('localhost', '127.0.0.1', '::1')
    if (not uri.hostname or uri.username is not None or uri.password is not None
            or uri.query or uri.fragment
            or not (uri.scheme == 'https' or uri.scheme == 'http' and loopback and not https_only)):
        raise ValueError('Use an HTTPS base URL (HTTP allowed only on loopback), without credentials, query or fragment')
    return value.rstrip('/')


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def read_json(url):
    # No cookies or credentials; do not follow a redirect to an unexpected service.
    opener = urllib.request.build_opener(NoRedirect())
    with opener.open(urllib.request.Request(url, headers={'Accept': 'application/json'}), timeout=5) as response:
        raw = response.read(65537)
        if len(raw) > 65536:
            raise ValueError('Response exceeds preflight limit')
        return json.loads(raw)


def preflight(radpa_url=None, revision=None, jira_site=None, project=None):
    if revision and not re.fullmatch(r'[a-fA-F0-9]{40}', revision):
        raise ValueError('Expected revision must be the full 40-character commit SHA')
    if project and not re.fullmatch(r'[A-Z][A-Z0-9_]{0,62}', project):
        raise ValueError('Invalid Jira project key')
    if jira_site:
        jira_site = base_url(jira_site, https_only=True)
    checks = []
    if radpa_url:
        radpa_url = base_url(radpa_url)
        for path in ('health', 'version'):
            try:
                data = read_json(radpa_url + '/api/' + path)
                valid = isinstance(data, dict)
                if path == 'health':
                    valid = valid and data.get('status') == 'UP'
                    evidence = {'up': valid}
                else:
                    actual = data.get('revision') if valid else None
                    valid = valid and bool(re.fullmatch(r'[a-fA-F0-9]{40}', str(actual)))
                    valid = valid and (not revision or actual.lower() == revision.lower())
                    # Only allowlisted build identity is saved; never serialize an arbitrary response.
                    evidence = {'revision': actual if valid else None}
                checks.append({'check': path, 'status': 'PASS' if valid else 'FAIL', **evidence})
            except (urllib.error.URLError, OSError, ValueError, TypeError):
                checks.append({'check': path, 'status': 'FAIL', 'reason': 'unavailable_or_invalid_response'})
    else:
        checks.append({'check': 'radpa_url', 'status': 'BLOCKED', 'reason': 'not_supplied'})
    checks.append({'check': 'test_destination', 'status': 'SELECTED' if jira_site and project else 'BLOCKED'})
    return {
        'schemaVersion': 1,
        'recordedAt': datetime.datetime.now(datetime.timezone.utc).isoformat(),
        'radpaUrl': radpa_url, 'expectedRevision': revision,
        'jiraSite': jira_site, 'project': project,
        'preflight': checks,
        'acceptanceStatus': 'NOT_RUN',
        'liveWritesPerformed': False,
        'scenarios': [{'id': key, 'name': name, 'status': 'NOT_RUN', 'evidence': []} for key, name in SCENARIOS],
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--radpa-url', help='Omit to generate the checklist without network access')
    parser.add_argument('--expected-revision')
    parser.add_argument('--jira-site', help='Record the approved destination; no Jira request is made')
    parser.add_argument('--project')
    parser.add_argument('--output', type=Path)
    args = parser.parse_args()
    try:
        report = preflight(args.radpa_url, args.expected_revision, args.jira_site, args.project)
    except ValueError as error:
        parser.error(str(error))
    encoded = json.dumps(report, ensure_ascii=False, indent=2) + '\n'
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(encoded, encoding='utf-8')
    else:
        print(encoded, end='')
    return 2 if any(c['status'] in ('FAIL', 'BLOCKED') for c in report['preflight']) else 0


if __name__ == '__main__':
    raise SystemExit(main())
