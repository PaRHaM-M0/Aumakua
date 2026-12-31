"""Bounded public-service highlight probe, no Instagram credentials or bypasses.
Source-reviewed contract: AGPL Mohammad-Momeni/InstaStore@114b4b8 main.py.
No source code reused. Site-issued anonymous cookies stay in memory at this origin.
Never log cookies, URLs, bodies or user content. Stop any refusal/challenge.
"""
import http.cookiejar
import json
import urllib.error
import urllib.request
from anonymous_story_browser_probe import media_probe

BASE = 'https://stealthgram.com'


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        raise ValueError('redirect-stopped')


def main():
    result = {'sample': 'stealthgram-public-highlight', 'instagram_login': False}
    jar = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(NoRedirect(), urllib.request.HTTPCookieProcessor(jar))
    def request(path, payload=None):
        req = urllib.request.Request(BASE + path, data=json.dumps(payload).encode() if payload else None, headers={
            'User-Agent': 'Mozilla/5.0', 'Referer': BASE + '/', 'Origin': BASE,
            'Content-Type': 'application/json', 'Accept': 'application/json,text/html',
        })
        with opener.open(req, timeout=18) as response:
            raw = response.read(2_000_001)
            if len(raw) > 2_000_000: raise ValueError('size')
            return raw.decode('utf-8')
    try:
        page = request('/')
        if any(text in page.lower() for text in ('verify you are human', 'just a moment', 'cf-chl-', 'access denied')):
            result['result'] = 'public-service-challenge-stopped'
            return
        names = {cookie.name for cookie in jar if cookie.domain.lstrip('.') == 'stealthgram.com'}
        if not {'access-token', 'refresh-token'}.issubset(names):
            result['result'] = 'public-session-not-issued'
            return
        root = json.loads(request('/api/apiData', {'body': {'ids': ['18149629162594703']}, 'url': 'highlight/get_stories'}))
        body = (root.get('response') or {}).get('body') or {}
        reel = (body.get('reels') or {}).get('highlight:18149629162594703')
        if not isinstance(reel, dict) or not isinstance(reel.get('items'), list):
            result.update(result='no-verified-highlight', root_keys=sorted(root)[:20])
            return
        items = reel['items']
        owner = reel.get('user') or {}
        result.update(result='highlight-json-not-media-proof', items=len(items), owner_matches=str(owner.get('pk') or owner.get('id')) == '1428711664',
            requested_item_present=any(str(x.get('pk') or x.get('id')).split('_')[0] == '3990429674982398820' for x in items))
        if items:
            item = items[0]
            candidates = item.get('video_versions') or (item.get('image_versions2') or {}).get('candidates') or []
            if candidates and isinstance(candidates[0].get('url'), str):
                result['first_transfer'] = media_probe(candidates[0]['url'])
    except urllib.error.HTTPError as error:
        result.update(result='public-http-refusal-stopped', http=error.code)
    except Exception as error:
        result.update(result='public-transport-or-protocol-unavailable', error_type=type(error).__name__)
    finally:
        print(json.dumps(result, sort_keys=True))


if __name__ == '__main__':
    main()
