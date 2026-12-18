"""Independent site-issued public CSRF transport, no Instagram account.
Reviewed xIKRATOSx/Ikratos-MD-v1 blob8643196a. Unlike that client, never invent
session cookies or strip CSRF bytes. No external JS, proxy, challenge or retry.
"""
import base64
import http.cookiejar
import json
import re
import urllib.error
import urllib.parse
import urllib.request
from exact_story_link_probe import TARGET
from public_probe_redirect import PublicPageRedirect
from anonymous_story_browser_probe import media_probe

BASE = 'https://instasupersave.com'


def main():
    result = {'sample': 'supersave-exact-nealsoltani', 'account_login_verified': False}
    jar = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(PublicPageRedirect("instasupersave.com"), urllib.request.HTTPCookieProcessor(jar))
    def request(path, payload=None, csrf=None):
        headers = {'User-Agent': 'Mozilla/5.0', 'Accept': 'application/json,text/html', 'Origin': BASE, 'Referer': BASE + '/en/instagram-stories/'}
        if csrf: headers['X-XSRF-TOKEN'] = csrf
        if payload is not None: headers['Content-Type'] = 'application/json'
        with opener.open(urllib.request.Request(BASE + path, data=json.dumps(payload).encode() if payload is not None else None, headers=headers), timeout=25) as response:
            data = response.read(3_000_001)
            if len(data) > 3_000_000: raise ValueError('size-limit')
            return data.decode()
    try:
        page = request('/en/instagram-stories/')
        if re.search(r'Just a moment|cf-chl-|challenge-platform|verify you are human', page, re.I):
            result['result'] = 'challenge-stopped'; return
        tokens = [urllib.parse.unquote(c.value) for c in jar if c.name == 'XSRF-TOKEN' and c.domain.lstrip('.') == 'instasupersave.com']
        if len(tokens) != 1 or not 1 <= len(tokens[0]) <= 8192:
            result['result'] = 'public-csrf-not-issued'; return
        data = json.loads(request('/api/convert', {'url': TARGET}, tokens[0]))
        result['root_type'] = type(data).__name__
        result['root_keys'] = sorted(data)[:25] if isinstance(data, dict) else []
        candidates = data if isinstance(data, list) else [data] if isinstance(data, dict) else []
        result['candidate_count'] = len(candidates)
        result['candidate_keys'] = sorted({k for x in candidates if isinstance(x, dict) for k in x})[:30]
        matches = []
        for item in candidates:
            if not isinstance(item, dict): continue
            identity = str(item.get('id') or item.get('pk') or item.get('media_id') or '').split('_')[0]
            urls = []
            for v in [item.get('sd'), item.get('thumb')]:
                url = v.get('url') if isinstance(v, dict) else v
                if isinstance(url, str): urls.append(url)
            for url in urls:
                key = urllib.parse.parse_qs(urllib.parse.urlsplit(url).query).get('ig_cache_key', [''])[0].split('.')[0]
                if key and len(key) <= 128:
                    try:
                        decoded = base64.urlsafe_b64decode(key + '=' * (-len(key) % 4)).decode('ascii').split('_')[0]
                        if re.fullmatch(r'\d{1,24}', decoded): identity = decoded
                    except (ValueError, UnicodeError): pass
            if identity == '4051165640632907614': matches.append(urls)
        result.update(result='schema-not-exact-media-proof', exact_matches=len(matches))
        if len(matches) == 1 and matches[0]: result['exact_transfer'] = media_probe(matches[0][0])
    except urllib.error.HTTPError as error: result.update(result='http-refusal-stopped', http=error.code)
    except Exception as error: result.update(result='transport-or-protocol-unavailable', error_type=type(error).__name__)
    finally: print(json.dumps(result, sort_keys=True), flush=True)


if __name__ == '__main__': main()
