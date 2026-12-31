import json
import unittest
import urllib.parse
from unittest.mock import patch

import pinterest_resource_probe as probe


class PinterestResourceProbeTest(unittest.TestCase):
    def test_identity_crosscheck_reports_overlap_and_both_sides_of_difference(self):
        result = probe.identity_crosscheck(['1', '2', '3', '3'], ['2', '3', '4'])
        self.assertEqual({
            'board_feed_unique': 3,
            'widget_unique': 3,
            'shared': 2,
            'widget_only': 1,
            'feed_only': 1,
            'same_identity_set': False,
        }, result)

    def test_identity_crosscheck_does_not_mistake_equal_counts_for_same_items(self):
        result = probe.identity_crosscheck(['1', '2'], ['3', '4'])
        self.assertEqual(2, result['board_feed_unique'])
        self.assertEqual(2, result['widget_unique'])
        self.assertEqual(0, result['shared'])
        self.assertFalse(result['same_identity_set'])

    def test_identity_crosscheck_confirms_exactly_matching_sets(self):
        result = probe.identity_crosscheck(['2', '1', '2'], ['1', '2'])
        self.assertEqual(2, result['shared'])
        self.assertEqual(0, result['widget_only'])
        self.assertEqual(0, result['feed_only'])
        self.assertTrue(result['same_identity_set'])

    def test_pin_id_shape_summary_reports_only_counts_and_lengths(self):
        summary = probe.pin_id_shape_summary([
            '12345', '12_34', 'abc-9', 'unsafe:id', 'e1_' + 'A' * 52,
        ])
        self.assertEqual({
            'total': 5, 'numeric': 1, 'e1_prefixed': 1, 'numeric_delimited': 1,
            'alphanumeric': 2, 'other': 1, 'min_length': 5, 'max_length': 55,
        }, summary)
        self.assertNotIn('ids', summary)

    def test_pin_image_key_accepts_only_https_pinimg_renditions(self):
        self.assertEqual('image_123', probe.image_key({'images': {'orig': {
            'url': 'https://i.pinimg.com/originals/a/image_123.jpg'}}}))
        self.assertIsNone(probe.image_key({'images': {'orig': {
            'url': 'https://notpinimg.com/a/image_123.jpg'}}}))
        self.assertIsNone(probe.image_key({'images': {'orig': {
            'url': 'http://i.pinimg.com/a/image_123.jpg'}}}))

    def test_image_key_crosscheck_uses_duplicate_aware_multiset(self):
        result = probe.image_key_crosscheck(['a', 'a', 'b'], ['a', 'b', 'b'])
        self.assertEqual(2, result['shared_image_occurrences'])
        self.assertEqual(1, result['feed_only_image_occurrences'])
        self.assertEqual(1, result['widget_only_image_occurrences'])
        self.assertFalse(result['same_image_multiset'])

    def test_current_app_resource_request_uses_production_path_and_handler_shape(self):
        class Response:
            code = 200

            def __enter__(self):
                return self

            def __exit__(self, *_args):
                return False

            def read(self, _limit):
                return (b'{"resource_response":{"data":[],"bookmarks":[]},'
                        b'"resource":{"options":{"bookmarks":[]}}}')

        sample = {'username': 'u', 'slug': 'b', 'app_version': 'abc'}
        board_path = '/u/b/'
        board_options = {
            'board_id': '99', 'field_set_key': 'react_grid_pin', 'prepend': False,
            'board_url': board_path, 'page_size': 50, 'bookmarks': [],
            'currentFilter': -1, 'filter_section_pins': True, 'sort': 'default',
            'layout': 'default', 'redux_normalize_feed': True,
        }
        with patch.object(probe, 'request', return_value=Response()) as request:
            report, rows, bookmarks = probe._resource_page(
                sample, 'BoardFeed', board_options, 'app-current')
        url, headers = request.call_args.args
        parsed = urllib.parse.urlsplit(url)
        query = urllib.parse.parse_qs(parsed.query)
        self.assertEqual('/resource/BoardFeedResource/get/', parsed.path)
        self.assertEqual(board_path, query['source_url'][0])
        self.assertEqual(board_options, json.loads(query['data'][0])['options'])
        self.assertEqual('www/pin/[id].js', headers['X-Pinterest-PWS-Handler'])
        self.assertEqual('page-returned', report['result'])
        self.assertEqual([], rows)
        self.assertEqual([], bookmarks)

    def test_rss_summary_crosschecks_public_photo_metadata_without_exposing_ids(self):
        xml = b'''<rss><channel>
          <item><link>https://www.pinterest.com/pin/e1_AAAAAAAAAAAAAAAAAAAA/</link>
            <description>&lt;img src="https://i.pinimg.com/originals/a/image_abc.jpg"&gt;</description></item>
          <item><link>http://www.pinterest.com/pin/123/</link>
            <description>&lt;img src="https://notpinimg.com/a/image_xyz.jpg"&gt;</description></item>
          <item><link>https://www.pinterest.com/pin/opaque-title--456/</link>
            <description>no image</description></item>
        </channel></rss>'''
        result, unsupported_ids = probe.parse_rss_summary(
            xml, ['e1_AAAAAAAAAAAAAAAAAAAA', 'e1_BBBBBBBBBBBBBBBBBBBB'],
            ['123'], ['image_abc'], ['image_abc', 'image_xyz'])
        self.assertEqual({
            'listed_items': 3, 'valid_pin_links': 1, 'unique_pin_links': 1,
            'photo_items': 1, 'items_without_photo': 2,
            'link_kinds': {'e1_pin': 1, 'external_or_missing': 1, 'other_pinterest_path': 1},
            'other_pinterest_path_shapes': {'/pin/opaque-other': 1},
            'numeric_slug_pin_items': 1, 'unique_photo_image_keys': 1,
            'feed_pin_id_overlap': 1, 'widget_pin_id_overlap': 0,
            'feed_image_key_overlap': 1, 'widget_image_key_overlap': 1,
        }, result)
        self.assertEqual(['456'], unsupported_ids)
        self.assertNotIn('e1_AAAAAAAAAAAAAAAAAAAA', str(result))
        self.assertNotIn('456', str(result))

    def test_rss_summary_rejects_dtd_and_entity_payloads(self):
        result, numeric_ids = probe.parse_rss_summary(
            b'<!DOCTYPE rss [<!ENTITY x "bad">]><rss><channel/></rss>', [], [], [], [])
        self.assertEqual({'stopped': 'unsafe-rss-response'}, result)
        self.assertEqual([], numeric_ids)

    def test_pin_detail_probe_returns_membership_signals_without_pin_id(self):
        class Response:
            code = 200

            def __enter__(self):
                return self

            def __exit__(self, *_args):
                return False

            def read(self, _limit):
                return (b'{"resource_response":{"data":{"id":"123","type":"pin",'
                        b'"board":{"id":"99","url":"https://www.pinterest.com/u/b/"},'
                        b'"images":{"orig":{}},"is_video":false}}}')

        sample = {'path': '/u/b/', 'app_version': 'abc'}
        with patch.object(probe, 'request', return_value=Response()) as request:
            result = probe.pin_detail_probe(sample, '123', '99')
        self.assertEqual('pin-detail-returned', result['result'])
        self.assertTrue(result['id_matches_request'])
        self.assertTrue(result['board_id_match'])
        self.assertTrue(result['board_path_match'])
        self.assertEqual(1, result['image_renditions'])
        self.assertNotIn('id', result)
        url, headers = request.call_args.args
        parsed = urllib.parse.urlsplit(url)
        query = urllib.parse.parse_qs(parsed.query)
        payload = json.loads(query['data'][0])
        self.assertEqual('/pin/123/', query['source_url'][0])
        self.assertEqual({}, payload['context'])
        self.assertEqual('www/pin/[id].js', headers['X-Pinterest-PWS-Handler'])
        self.assertIn('/resource/PinResource/get/', url)

    def test_gallery_dl_pin_detail_uses_its_public_request_contract(self):
        class Response:
            code = 404

            def __enter__(self):
                return self

            def __exit__(self, *_args):
                return False

        with patch.object(probe, 'request', return_value=Response()) as request:
            result = probe.pin_detail_probe({}, '123', '99', contract='public-gallery-dl')
        url, headers = request.call_args.args
        query = urllib.parse.parse_qs(urllib.parse.urlsplit(url).query, keep_blank_values=True)
        payload = json.loads(query['data'][0])
        self.assertEqual('', query['source_url'][0])
        self.assertNotIn('context', payload)
        self.assertEqual('www/[username].js', headers['X-Pinterest-PWS-Handler'])
        self.assertEqual({'http': 404, 'stopped': 'http-refusal'}, result)

    def test_pin_detail_probe_rejects_non_numeric_ids_before_request(self):
        with patch.object(probe, 'request') as request:
            result = probe.pin_detail_probe({'path': '/u/b/'}, 'not-an-id', '99')
        self.assertEqual({'result': 'invalid-pin-id'}, result)
        request.assert_not_called()

    def test_unmatched_widget_summary_only_exposes_safe_booleans_and_counts(self):
        pins = [
            {'id': '1', 'type': 'pin', 'images': {'orig': {'url': 'https://i.pinimg.com/x/a.jpg'}},
             'board': {'id': '99', 'url': 'https://www.pinterest.com/u/b/'}, 'is_video': False},
            {'id': '2', 'type': 'pin', 'images': {'orig': {'url': 'https://i.pinimg.com/x/z.jpg'}},
             'board': {'id': '99', 'url': 'https://www.pinterest.com/u/b/'}, 'is_video': True},
        ]
        summary = probe.unmatched_widget_metadata(['a'], pins, '99', '/u/b/')
        self.assertEqual(1, len(summary))
        self.assertEqual({
            'type': 'pin', 'board_id_match': True, 'board_path_match': True,
            'has_image': True, 'image_renditions': 1, 'is_video': True,
            'story_pages': 0, 'has_embed': False, 'has_link': False,
        }, summary[0])
        self.assertNotIn('id', summary[0])


if __name__ == '__main__':
    unittest.main()
