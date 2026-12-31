"""Offline checks for the narrowly scoped Maven rate-limit retry wrapper."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).with_name('gradle_ci.sh').resolve()


class GradleRetryTest(unittest.TestCase):
    def run_fixture(self, body):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            gradle = root / 'gradlew'
            gradle.write_text('#!/bin/bash\necho x >> calls\n' + body)
            gradle.chmod(0o755)
            sleep = root / 'sleep'
            sleep.write_text('#!/bin/sh\nexit 0\n')
            sleep.chmod(0o755)
            result = subprocess.run(['bash', str(SCRIPT), 'build.log', 'test'], cwd=root,
                                    env={**os.environ, 'PATH': str(root) + ':' + os.environ['PATH']},
                                    capture_output=True, text=True, timeout=10)
            return result.returncode, len((root / 'calls').read_text().splitlines())

    def test_success_is_not_retried(self):
        self.assertEqual((0, 1), self.run_fixture('exit 0\n'))

    def test_test_failure_is_not_retried(self):
        self.assertEqual((7, 1), self.run_fixture('echo "AssertionError: expected true"\nexit 7\n'))

    def test_rate_limit_retries_are_bounded(self):
        self.assertEqual((9, 3), self.run_fixture('echo "Could not GET dependency: Received status code 429 from server"\nexit 9\n'))

    def test_rate_limit_can_recover(self):
        self.assertEqual((0, 2), self.run_fixture('if [ "$(wc -l < calls)" -eq 1 ]; then\necho "Could not resolve dependency: Received status code 429 from server"\nexit 9\nfi\nexit 0\n'))
