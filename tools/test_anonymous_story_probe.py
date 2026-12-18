"""Offline protocol/privacy regressions, not live provider acceptance."""
import contextlib
import io
import json
import unittest
import urllib.error
from unittest.mock import patch

import anonymous_story_socket_probe as socket
from anonymous_story_browser_probe import media_probe


class Response:
    def __init__(self, data):
        self.data = data.encode()
    def __enter__(self):
        return self
    def __exit__(self, *args):
        pass
    def read(self, limit):
        return self.data[:limit]


class SocketProbeTest(unittest.TestCase):
    def test_refusal_stops_without_retry_or_leaking_body(self):
        calls = []
        class Opener:
            def open(self, req, **kwargs):
                calls.append(req)
                raise urllib.error.HTTPError(req.full_url, 403, 'PRIVATE_UPSTREAM_MESSAGE', {}, None)
        output = io.StringIO()
        with patch.object(socket.urllib.request, 'build_opener', return_value=Opener()), contextlib.redirect_stdout(output):
            socket.main()
        self.assertEqual(1, len(calls))
        self.assertEqual('http-refusal-stopped', json.loads(output.getvalue())['result'])
        self.assertNotIn('PRIVATE_UPSTREAM_MESSAGE', output.getvalue())

    def test_public_session_is_not_reported_as_media_without_a_transfer(self):
        bodies = iter([
            json.dumps({'token': 'SYNTHETIC_TOKEN'}),
            '0' + json.dumps({'sid': 'SYNTHETIC_INFO_SID'}), 'ok', '40{}', 'ok',
            '42' + json.dumps(['searchResult', {'data': {'status': 'success', 'user': {'username': 'realrudyreyes', 'id': '1428711664'}}}]),
            '0' + json.dumps({'sid': 'SYNTHETIC_SID'}),
            'ok', '40{}', 'ok',
            '42' + json.dumps(['searchResult', {'data': {'status': 'success', 'user': {'reels': []}}}]),
        ])
        requests = []
        class Opener:
            def open(self, req, **kwargs):
                requests.append(req)
                return Response(next(bodies))
        output = io.StringIO()
        with patch.object(socket.urllib.request, 'build_opener', return_value=Opener()), patch.object(socket, 'media_probe') as transfer, contextlib.redirect_stdout(output):
            socket.main()
        result = json.loads(output.getvalue())
        self.assertEqual('public-result-not-yet-media-proof', result['result'])
        self.assertEqual(0, result['items'])
        transfer.assert_not_called()
        self.assertNotIn('SYNTHETIC_TOKEN', output.getvalue())
        self.assertNotIn('SYNTHETIC_SID', output.getvalue())
        self.assertTrue(all(req.get_header('Cookie') is None for req in requests))
        self.assertEqual('realrudyreyes', json.loads(requests[4].data.decode()[2:])[1]['username'])

    def test_unreviewed_or_local_media_host_never_gets_a_request(self):
        with patch('urllib.request.build_opener') as opener:
            for url in ['http://cdninstagram.com/a', 'https://127.0.0.1/a', 'https://cdninstagram.com.evil.invalid/a', 'https://name:secret@cdninstagram.com/a']:
                self.assertEqual('media-host-not-reviewed', media_probe(url))
            opener.assert_not_called()


if __name__ == '__main__':
    unittest.main()
