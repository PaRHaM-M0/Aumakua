"""Independent ordinary-form probe of a reviewed Snapinsta.to story contract.
Source rifsxd606/shurafmt blob7177a37e. No got-scraping, JS/VM execution,
CAPTCHA solving, TLS changes, Instagram cookies, static credentials or retries.
"""
import http.cookiejar
import json
import re
import urllib.error
import urllib.parse
import urllib.request
from html.parser import HTMLParser
from anonymous_story_browser_probe import media_probe

BASE = 'https://snapinsta.to'
TARGET = 'https://www.instagram.com/stories/nealsoltani/4051165640632907614/'


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs): raise ValueError('redirect-stopped')


class Links(HTMLParser):
    def __init__(self): super().__init__(); self.links = []
    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if tag == 'a' and attrs.get('href'): self.links.append((attrs.get('class', ''), attrs['href']))


def main():
    result = {'sample': 'snapinsta-to-exact-nealsoltani', 'instagram_login': False}
    opener = urllib.request.build_opener(NoRedirect(), urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def request(path, fields=None):
        headers = {'User-Agent': 'Mozilla/5.0', 'Accept': '*/*', 'Origin': BASE, 'Referer': BASE + '/en2', 'X-Requested-With': 'XMLHttpRequest'}
        if fields is not None: headers['Content-Type'] = 'application/x-www-form-urlencoded'
        with opener.open(urllib.request.Request(BASE + path, data=urllib.parse.urlencode(fields).encode() if fields is not None else None, headers=headers), timeout=30) as response:
            data = response.read(3_000_001)
            if len(data) > 3_000_000: raise ValueError('size-limit')
            return data.decode('utf-8')
    try:
        page = request('/en2')
        if re.search(r'just a moment|cf-chl-|challenge-platform', page, re.I):
            result['result'] = 'challenge-stopped'; return
        config = re.search(r'k_ver=[\"\']([^\"\']+)', page)
        version = config.group(1) if config else 'v2'
        if not re.fullmatch(r'[A-Za-z0-9._-]{1,30}', version): raise ValueError('invalid-public-config')
        verified = json.loads(request('/api/userverify', {'url': TARGET}))
        if not isinstance(verified, dict) or verified.get('success') is not True or not isinstance(verified.get('token'), str):
            result.update(result='public-verification-not-issued', root_keys=sorted(verified)[:20] if isinstance(verified, dict) else [])
            return
        token = verified['token']
        if not 1 <= len(token) <= 8192: raise ValueError('invalid-public-token')
        response = json.loads(request('/api/ajaxSearch', {'q': TARGET, 't': 'media', 'v': version, 'lang': 'en', 'cftoken': token, 'html': ''}))
        result['root_keys'] = sorted(response)[:20] if isinstance(response, dict) else []
        if not isinstance(response, dict) or response.get('status') != 'ok':
            result['result'] = 'no-successful-extraction'; return
        html = response.get('data') or response.get('html') or ''
        if not isinstance(html, str): raise ValueError('unexpected-html-type')
        parser = Links(); parser.feed(html)
        result.update(result='schema-not-media-proof', html_bytes=len(html.encode()), script_execution_required=('eval(' in html), exact_id_in_html='4051165640632907614' in html, owner_in_html='nealsoltani' in html.lower())
        candidates = []
        for cls, url in parser.links:
            u = urllib.parse.urlsplit(url)
            host = u.hostname or ''
            if u.scheme != 'https' or u.username or u.password or u.port not in (None, 443): continue
            if any(host == h or host.endswith('.' + h) for h in ('cdninstagram.com', 'fbcdn.net')):
                candidates.append(url)
        result['reviewed_direct_cdn_candidates'] = len(set(candidates))
        if len(set(candidates)) == 1: result['transfer'] = media_probe(candidates[0])
        result['download_hostnames'] = sorted({urllib.parse.urlsplit(url).hostname or '' for _, url in parser.links if url.startswith('https://')})[:15]
    except urllib.error.HTTPError as error:
        result.update(result='http-refusal-stopped', http=error.code)
    except Exception as error:
        result.update(result='transport-or-protocol-unavailable', error_type=type(error).__name__)
    finally:
        print(json.dumps(result, sort_keys=True), flush=True)


if __name__ == '__main__': main()
