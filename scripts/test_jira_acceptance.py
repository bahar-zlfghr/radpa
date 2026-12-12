import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('acceptance', Path(__file__).with_name('jira-acceptance.py'))
acceptance = importlib.util.module_from_spec(spec)
spec.loader.exec_module(acceptance)


class AcceptancePreflightTest(unittest.TestCase):
    def test_checklist_alone_performs_no_network_and_never_claims_acceptance(self):
        with patch.object(acceptance, 'read_json') as read:
            report = acceptance.preflight()
        read.assert_not_called()
        self.assertEqual(report['acceptanceStatus'], 'NOT_RUN')
        self.assertFalse(report['liveWritesPerformed'])
        self.assertTrue(all(s['status'] == 'NOT_RUN' for s in report['scenarios']))

    def test_healthy_exact_build_still_does_not_prove_live_jira_acceptance(self):
        sha = 'a' * 40
        with patch.object(acceptance, 'read_json', side_effect=[{'status': 'UP'}, {'revision': sha, 'secret': 'never-save'}]) as read:
            report = acceptance.preflight('http://127.0.0.1:8781', sha, 'https://test.example', 'TEST')
        self.assertEqual(read.call_count, 2)
        self.assertTrue(all(call.args[0].startswith('http://127.0.0.1:8781/api/') for call in read.call_args_list))
        self.assertNotIn('never-save', str(report))
        self.assertEqual(report['acceptanceStatus'], 'NOT_RUN')

    def test_wrong_or_unknown_build_fails_without_exposing_response(self):
        with patch.object(acceptance, 'read_json', side_effect=[{'status': 'UP'}, {'revision': 'b' * 40}]):
            report = acceptance.preflight('http://localhost:8781', 'a' * 40)
        self.assertEqual(report['preflight'][1]['status'], 'FAIL')
        self.assertIsNone(report['preflight'][1]['revision'])

    def test_unavailable_service_is_reported_without_raw_error_messages(self):
        with patch.object(acceptance, 'read_json', side_effect=OSError('secret-in-error')):
            report = acceptance.preflight('http://localhost:8781')
        self.assertNotIn('secret-in-error', str(report))
        self.assertEqual(report['preflight'][0]['status'], 'FAIL')

    def test_credentials_and_non_loopback_plain_http_are_rejected_before_network(self):
        for url in ('https://user:password@example.test', 'http://example.test', 'https://example.test?token=x', 'file:///tmp/data'):
            with self.subTest(url=url), patch.object(acceptance, 'read_json') as read:
                with self.assertRaises(ValueError):
                    acceptance.preflight(url)
                read.assert_not_called()
        self.assertIsNone(acceptance.NoRedirect().redirect_request(None, None, 302, '', {}, 'https://other.example'))


if __name__ == '__main__':
    unittest.main()
