"""Offline public-protocol refusal and credential-isolation checks."""
import contextlib
import io
import json
import unittest
import urllib.error
from unittest.mock import patch
import exact_story_link_probe as probe


class Response:
    def __init__(self, text): self.text = text
    def __enter__(self): return self
    def __exit__(self, *args): pass
    def read(self, limit): return self.text.encode()[:limit]


class ExactStoryLinkProbeTest(unittest.TestCase):
    def run_probe(self, responses):
        with patch.object(probe.urllib.request.OpenerDirector, 'open', side_effect=responses) as request, contextlib.redirect_stdout(io.StringIO()) as output:
            probe.main()
        return json.loads(output.getvalue()), request

    def test_http_refusal_stops_without_second_request(self):
        for status in (302, 403, 429):
            result, request = self.run_probe([urllib.error.HTTPError(probe.BASE, status, 'refused', {}, None)])
            self.assertEqual(status, result['http'])
            self.assertEqual(1, request.call_count)

    def test_challenge_stops_before_token_request(self):
        result, request = self.run_probe([Response('Just a moment cf-chl-')])
        self.assertEqual('challenge-stopped', result['result'])
        self.assertEqual(1, request.call_count)

    def test_missing_public_token_stops(self):
        result, request = self.run_probe([Response('ordinary page'), Response('{"success":false}')])
        self.assertEqual('public-verification-not-issued', result['result'])
        self.assertEqual(2, request.call_count)

    def test_no_arbitrary_code_execution_or_media_substitution(self):
        html = 'eval(arbitrary_untrusted_code) <a href="https://evil.example/download">Download</a>'
        result, request = self.run_probe([Response('k_ver="v2"'), Response('{"success":true,"token":"site-issued-only"}'), Response(json.dumps({'status': 'ok', 'data': html}))])
        self.assertTrue(result['script_execution_required'])
        self.assertEqual(0, result['reviewed_direct_cdn_candidates'])
        self.assertNotIn('transfer', result)
        self.assertNotIn('site-issued-only', json.dumps(result))
        self.assertEqual(3, request.call_count)
        for call in request.call_args_list:
            self.assertNotIn('instagram.com', call.args[0].host)
            self.assertIsNone(call.args[0].get_header('Authorization'))
            self.assertIsNone(call.args[0].get_header('Cookie'))


if __name__ == '__main__': unittest.main()
