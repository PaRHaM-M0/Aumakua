"""Explicit public phone fixtures, anonymous only. Schema/status output, never bodies,
page tokens, cookies, signed URLs or arbitrary exception messages. Stop on restrictions.
"""
import http.cookiejar
import json
import re
import urllib.error
import urllib.parse
import urllib.request

SAMPLES = [
    ('story-original', 'https://www.instagram.com/stories/realrudyreyes/4051383904723512573?utm_source=ig_story_item_share&gwpx=MXhoZDdrZzI4dnIxcA=='),
    ('story-clean', 'https://www.instagram.com/stories/realrudyreyes/4051383904723512573'),
    ('profile', 'https://www.instagram.com/realrudyreyes/'),
    ('carousel-original', 'https://www.instagram.com/p/DY13c0zgAM2/?img_index=5&fqnt=aWdidjFrem94N3N1'),
    ('carousel-clean', 'https://www.instagram.com/p/DY13c0zgAM2?img_index=5'),
    ('highlight-original', 'https://www.instagram.com/s/aGlnaGxpZ2h0OjE4MTQ5NjI5MTYyNTk0NzAz?story_media_id=3990429674982398820_1428711664&bqrl=dW1rMjQzMWp0YTkz'),
    ('highlight-clean', 'https://www.instagram.com/s/aGlnaGxpZ2h0OjE4MTQ5NjI5MTYyNTk0NzAz?story_media_id=3990429674982398820_1428711664'),
]


class RestrictedRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        url = urllib.parse.urlparse(newurl)
        if url.scheme != 'https' or url.hostname not in ('www.instagram.com', 'instagram.com'):
            raise ValueError('origin')
        if url.path.startswith(('/challenge', '/accounts/login', '/accounts/consent')):
            raise PermissionError('restricted')
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def main():
    opener = urllib.request.build_opener(RestrictedRedirect(), urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    for label, url in SAMPLES:
        request = urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36',
            'Accept': 'text/html,application/xhtml+xml', 'Accept-Language': 'en-US,en;q=0.9'})
        try:
            with opener.open(request, timeout=25) as response:
                raw = response.read(20 * 1024 * 1024 + 1)
                if len(raw) > 20 * 1024 * 1024:
                    raise ValueError('size')
                html = raw.decode('utf-8', errors='replace')
                print(json.dumps({'sample': label, 'http': response.status, 'bytes': len(raw),
                    'login_shell': '"is_logged_in":false' in html or '"viewer":null' in html,
                    'has_profile_payload': 'xig_user_by_username' in html,
                    'has_reel_payload': 'xdt_api__v1__feed__reels_media' in html,
                    'has_post_payload': 'xdt_shortcode_media' in html,
                    'linked_bundles': len(re.findall(r'<script[^>]+src=', html)),
                    'image_candidate_arrays': html.count('image_versions2'),
                    'display_urls': html.count('display_url'), 'thumbnail_srcs': html.count('thumbnail_src')}))
        except urllib.error.HTTPError as error:
            print(json.dumps({'sample': label, 'http': error.code}))
            if error.code in (401, 403, 429):
                print(json.dumps({'result': 'restricted-stopped-no-authenticated-success-claim'}))
                break
        except PermissionError:
            print(json.dumps({'sample': label, 'result': 'official-login-or-challenge-required'}))
            break
        except (ValueError, OSError):
            print(json.dumps({'sample': label, 'result': 'transport-or-response-refusal'}))
            break


if __name__ == '__main__':
    main()
