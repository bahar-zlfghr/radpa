import importlib.util
import sqlite3
import unittest
from argparse import Namespace
from datetime import datetime, timezone
from pathlib import Path
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("rate", Path(__file__).resolve().parents[1] / "scripts/failure-rate-tasks.py")
rate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rate)


class FailureRates(unittest.TestCase):
    def test_threshold_volume_and_duplicate(self):
        def bucket(service, total, failures):
            return {"key": {"service": service, "operation": "GET", "environment": "test"},
                    "doc_count": total, "failed": {"doc_count": failures}}
        buckets = [bucket("small", 2, 2), bucket("healthy", 100, 9), bucket("broken", 20, 2)]
        args = Namespace(project="RADPA", percent=10, minimum=20, execute=True)
        db = sqlite3.connect(":memory:")
        db.execute("CREATE TABLE incidents(id TEXT PRIMARY KEY, ticket TEXT)")
        responses = [{"issues": []}, {"key": "RADPA-1"}, {"issues": [{"key": "RADPA-1"}]}]
        env = {"RADPA_JIRA_BASE_URL": "https://jira.invalid", "JIRA_EMAIL": "test", "JIRA_API_TOKEN": "unused"}
        with patch.dict(rate.os.environ, env), patch.object(rate, "groups", return_value=buckets), patch.object(rate, "api", side_effect=responses) as api:
            rate.scan(args, db)
            rate.scan(args, db)
        creates = [call for call in api.call_args_list if call.args[0].endswith("/issue")]
        self.assertEqual(len(creates), 1)
        fields = creates[0].args[1]["fields"]
        self.assertIn("broken", fields["summary"])
        href = fields["description"]["content"][-1]["content"][0]["marks"][0]["attrs"]["href"]
        from urllib.parse import urlsplit, parse_qs
        from json import loads
        state = loads(parse_qs(urlsplit(href).query)["p"][0])
        self.assertIn('service.name == "broken"', state["query"]["esql"])
        self.assertIn('transaction.name == "GET"', state["query"]["esql"])
        self.assertEqual(datetime.fromisoformat(state["timeRange"]["to"]).timestamp() -
                         datetime.fromisoformat(state["timeRange"]["from"]).timestamp(), 900)

    def test_preview_makes_no_jira_call(self):
        db = sqlite3.connect(":memory:")
        bucket = {"key": {"service": "demo"}, "doc_count": 20, "failed": {"doc_count": 2}}
        with patch.object(rate, "groups", return_value=[bucket]), patch.object(rate, "api") as api:
            rate.scan(Namespace(minimum=20, percent=10, execute=False), db)
        api.assert_not_called()
