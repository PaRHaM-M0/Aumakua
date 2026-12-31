import unittest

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


if __name__ == '__main__':
    unittest.main()
