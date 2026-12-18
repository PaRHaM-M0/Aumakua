import unittest
import urllib.request
from public_probe_redirect import PublicPageRedirect


class PublicRedirectTest(unittest.TestCase):
    def test_canonical_get_is_allowed_without_cookie_or_auth_forwarding(self):
        request = urllib.request.Request('https://indown.io/reels/')
        target = PublicPageRedirect('indown.io').redirect_request(request, None, 301, 'canonical', {}, 'https://indown.io/en/reels/')
        self.assertEqual('https://indown.io/en/reels/', target.full_url)
        self.assertIsNone(target.get_header('Cookie'))
        self.assertIsNone(target.get_header('Authorization'))

    def test_post_cross_origin_and_security_redirects_stop(self):
        cases = [('GET', 'https://evil.test/'), ('GET', 'http://indown.io/'),
            ('GET', 'https://indown.io/challenge'), ('GET', 'https://indown.io/?token=private'),
            ('POST', 'https://indown.io/download'), ('GET', 'https://user:pass@indown.io/'),
            ('GET', 'https://indown.io:8443/')]
        for method, url in cases:
            request = urllib.request.Request('https://indown.io/reels/', method=method)
            with self.assertRaises(ValueError):
                PublicPageRedirect('indown.io').redirect_request(request, None, 302, 'redirect', {}, url)


if __name__ == '__main__': unittest.main()
