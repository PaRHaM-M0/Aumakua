"""Offline probe guards; these tests do not prove provider availability."""
import contextlib
import io
import json
import unittest
import urllib.error
from unittest.mock import patch

import public_collections_probe as probe


class PublicCollectionsProbeTest(unittest.TestCase):
    def run_probe(self, opener):
        output = io.StringIO()
        with patch.object(probe.urllib.request, 'build_opener', return_value=opener), contextlib.redirect_stdout(output):
            probe.main()
        return [json.loads(line) for line in output.getvalue().splitlines()]

    def test_refused_origin_not_retried_and_error_body_not_logged(self):
        calls = []
        class Opener:
            def open(self, request, **kwargs):
                calls.append(request)
                raise urllib.error.HTTPError(request.full_url, 403, 'SECRET_BODY', {}, None)
        rows = self.run_probe(Opener())
        self.assertEqual(13, len(rows))
        self.assertEqual(1, sum('api-ig.storiesig.info' in req.full_url for req in calls))
        self.assertNotIn('SECRET_BODY', json.dumps(rows))
        self.assertTrue(all(req.get_header('Cookie') is None for req in calls))

    def test_challenge_not_reported_as_media_and_stops_origin(self):
        calls = []
        class Headers:
            def get_content_type(self): return 'text/html'
        class Response:
            headers = Headers()
            def __enter__(self): return self
            def __exit__(self, *args): pass
            def read(self, size): return b'<title>Just a moment</title><script src="/private.js"></script>'
        class Opener:
            def open(self, request, **kwargs):
                calls.append(request)
                return Response()
        rows = self.run_probe(Opener())
        self.assertEqual('challenge-stopped', rows[0]['result'])
        self.assertEqual('transport-or-protocol-unavailable', rows[1]['result'])
        self.assertFalse(any('/private.js' in req.full_url for req in calls))

    def test_redirects_are_not_followed(self):
        with self.assertRaisesRegex(ValueError, 'redirect-stopped'):
            probe.NoRedirect().redirect_request(None, None, 302, 'redirect', {}, 'https://127.0.0.1')


if __name__ == '__main__':
    unittest.main()
