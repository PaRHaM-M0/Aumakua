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


if __name__ == '__main__':
    unittest.main()
