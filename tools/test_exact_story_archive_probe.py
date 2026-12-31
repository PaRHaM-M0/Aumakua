import contextlib
import io
import json
import unittest
import urllib.error
from unittest.mock import patch
import exact_story_highlight_archive_probe as probe


class Response:
    def __init__(self, text): self.data = text.encode(); self.headers = self
    def get_content_type(self): return 'application/json'
    def __enter__(self): return self
    def __exit__(self, *args): pass
    def read(self, n): return self.data[:n]


class ArchiveProbeTest(unittest.TestCase):
    def run_probe(self, responses):
        with patch.object(probe.urllib.request.OpenerDirector, 'open', side_effect=responses) as request, contextlib.redirect_stdout(io.StringIO()) as output:
            probe.main()
        return json.loads(output.getvalue()), request

    def profile(self, private=False):
        return Response('<meta name="csrf-token" content="PUBLIC_CSRF"><div v-bind:user-info-prop=\'' + json.dumps({'id': '1428711664', 'username': 'nealsoltani', 'isPrivate': private}) + '\'></div>')

    def test_private_owner_stops_before_tray(self):
        result, request = self.run_probe([self.profile(True)])
        self.assertEqual(1, request.call_count)
        self.assertFalse(result['account_login_verified'])

    def test_explicit_empty_is_not_substituted_and_completed_entries_not_retried(self):
        tray = [{'id': 'highlight:17924033100182948'}, {'id': 'highlight:999'}, {'id': 'highlight:888'}]
        result, request = self.run_probe([self.profile(), Response(json.dumps(tray)), Response(''), Response('[]')])
        self.assertEqual(4, request.call_count)
        self.assertEqual(1, result['previously_inspected'])
        self.assertEqual(['999'], result['empty_collections'])
        self.assertTrue(result['scan_complete'])
        self.assertEqual(0, result['exact_matches'])
        self.assertNotIn('exact_transfer', result)
        self.assertNotIn('PUBLIC_CSRF', json.dumps(result))

    def test_refusal_stops_archive_without_trying_next_collection(self):
        tray = [{'id': 'highlight:999'}, {'id': 'highlight:888'}]
        result, request = self.run_probe([self.profile(), Response(json.dumps(tray)), urllib.error.HTTPError(probe.BASE, 429, 'SECRET_BODY', {}, None)])
        self.assertEqual(3, request.call_count)
        self.assertEqual(429, result['http'])
        self.assertNotIn('SECRET_BODY', json.dumps(result))


if __name__ == '__main__': unittest.main()
