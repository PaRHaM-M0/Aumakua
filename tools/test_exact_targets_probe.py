"""Offline privacy/schema guards, not proof of provider availability or login."""
import contextlib
import io
import json
import unittest
import urllib.error
from unittest.mock import patch
import exact_targets_probe as probe


class Response:
    def __init__(self, text): self.data = text.encode()
    def __enter__(self): return self
    def __exit__(self, *args): pass
    def read(self, size): return self.data[:size]


class ExactTargetsTest(unittest.TestCase):
    def run_probe(self, opener):
        output = io.StringIO()
        with patch.object(probe.urllib.request, 'build_opener', return_value=opener), contextlib.redirect_stdout(output):
            probe.main()
        return json.loads(output.getvalue())

    def test_refusal_stops_and_never_logs_upstream_body(self):
        calls = []
        class Opener:
            def open(self, req, **kwargs):
                calls.append(req)
                raise urllib.error.HTTPError(req.full_url, 403, 'SENSITIVE_RESPONSE', {}, None)
        result = self.run_probe(Opener())
        self.assertEqual(1, len(calls))
        self.assertEqual('http-refusal-stopped', result['result'])
        self.assertNotIn('SENSITIVE_RESPONSE', json.dumps(result))

    def test_public_session_is_not_logged_or_called_instagram_login(self):
        calls = []
        bodies = iter([
            '<meta name="csrf-token" content="EPHEMERAL_PUBLIC_CSRF">',
            json.dumps([{'type': 'image', 'thumbnailUrl': 'https://img.cdninstagram.com/test.jpg', 'createdTime': 1}]),
            '<div v-bind:user-info-prop=\'{"id":"123","username":"nealsoltani","isPrivate":false}\'></div>',
            json.dumps({'stories': [{'id': probe.STORY, 'owner_id': '123', 'thumbnailUrl': 'https://img.cdninstagram.com/story.jpg'}]}),
        ])
        class Opener:
            def open(self, req, **kwargs):
                calls.append(req)
                return Response(next(bodies))
        with patch.object(probe, 'media_probe', return_value={'validated': True}) as transfer:
            result = self.run_probe(Opener())
        self.assertFalse(result['instagram_login'])
        self.assertEqual(1, result['exact_story_matches'])
        self.assertEqual(2, transfer.call_count)
        self.assertEqual('highlight:' + probe.HIGHLIGHT, json.loads(calls[1].data)['highlightId'])
        self.assertNotIn('EPHEMERAL_PUBLIC_CSRF', json.dumps(result))
        self.assertTrue(all(req.get_header('Cookie') is None for req in calls))

    def test_challenge_stops_without_api_request(self):
        calls = []
        class Opener:
            def open(self, req, **kwargs):
                calls.append(req)
                return Response('<title>Just a moment</title>')
        self.assertEqual('challenge-stopped', self.run_probe(Opener())['result'])
        self.assertEqual(1, len(calls))


if __name__ == '__main__': unittest.main()
