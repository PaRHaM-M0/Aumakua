import unittest
from instrumentation_report import convert, safe_diagnostic


def run(code=0, final=True):
    return ('INSTRUMENTATION_STATUS: class=Example\nINSTRUMENTATION_STATUS: test=one\n'
            'INSTRUMENTATION_STATUS_CODE: 1\nINSTRUMENTATION_STATUS: class=Example\n'
            f'INSTRUMENTATION_STATUS: test=one\nINSTRUMENTATION_STATUS_CODE: {code}\n' +
            ('INSTRUMENTATION_CODE: -1\n' if final else ''))


class InstrumentationReportTest(unittest.TestCase):
    def test_safe_diagnostics_do_not_include_upstream_urls(self):
        self.assertEqual('Device failure code=public-profile-http-403',
                         safe_diagnostic('PublicAccessBlocked(stage=public-profile-http-403)'))
        self.assertNotIn('https', safe_diagnostic('java.lang.Exception: https://example.com/?secret=x'))

    def test_success(self):
        self.assertTrue(convert(run())[1])

    def test_failure_even_when_runner_finishes(self):
        self.assertFalse(convert(run(-2))[1])

    def test_skipped_not_a_passed_test(self):
        xml, passed = convert(run(-3))
        self.assertTrue(passed)
        self.assertEqual('1', xml.get('skipped'))

    def test_crash_and_truncation(self):
        for text in ('', run(final=False), run() + 'INSTRUMENTATION_FAILED: crash'):
            self.assertFalse(convert(text)[1])


if __name__ == '__main__':
    unittest.main()
