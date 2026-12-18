import unittest
from apk_identity import certificate_digest


class ApkIdentityTest(unittest.TestCase):
    def test_extracts_verified_signer(self):
        digest = "aB" * 32
        self.assertEqual("ab" * 32, certificate_digest("Signer #1 certificate DN: CN=Android Debug\nSigner #1 certificate SHA-256 digest: " + digest))

    def test_rejects_incomplete_or_wrong_digest(self):
        for text in ("", "Signer #1 certificate SHA-1 digest: " + "a" * 64,
                     "Signer #1 certificate SHA-256 digest: " + "a" * 40):
            with self.assertRaises(ValueError):
                certificate_digest(text)
