"""Independent ordinary public form probe from reviewed indown.io contract.
Reference KatantDev/saver_backend blob802ab39; no source imported/executed.
No proxies, invented cookies, CDN hostname rewriting, chronology guessing,
JavaScript execution, challenge solving, or retries after a refusal.
"""
import base64
import http.cookiejar
import json
import re
import urllib.error
import urllib.parse
import urllib.request
from html.parser import HTMLParser
from exact_story_link_probe import TARGET
from public_probe_redirect import PublicPageRedirect
from anonymous_story_browser_probe import media_probe

BASE = 'https://indown.io'


class Form(HTMLParser):
    def __init__(self): super().__init__(); self.fields = {}; self.links = []
    def handle_starttag(self, tag, attributes):
        values = dict(attributes)
        if tag == 'input' and values.get('name') in ('_token', 'referer'):
            self.fields[values['name']] = values.get('value', '')
        for key in ('href', 'src', 'data-src'):
            if values.get(key): self.links.append(values[key])


def identity(url):
    parsed = urllib.parse.urlsplit(url)
    host = parsed.hostname or ''
    if parsed.scheme != 'https' or parsed.username or parsed.password or parsed.port not in (None, 443): return None
    if not any(host == h or host.endswith('.' + h) for h in ('cdninstagram.com', 'fbcdn.net')): return None
    keys = urllib.parse.parse_qs(parsed.query).get('ig_cache_key', [])
    if len(keys) != 1: return None
    encoded = keys[0].split('.')[0]
    if not 1 <= len(encoded) <= 128: return None
    try:
        value = base64.urlsafe_b64decode(encoded + '=' * (-len(encoded) % 4)).decode('ascii')
        return value.split('_')[0] if re.fullmatch(r'\d{1,24}(?:_\d{1,24})?', value) else None
    except (ValueError, UnicodeError): return None


def main():
    result = {'sample': 'indown-exact-nealsoltani', 'account_login_verified': False}
    opener = urllib.request.build_opener(PublicPageRedirect("indown.io"), urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def request(path, fields=None):
        headers = {'User-Agent': 'Mozilla/5.0', 'Origin': BASE, 'Referer': BASE + '/reels/', 'Accept': 'text/html'}
        if fields is not None: headers['Content-Type'] = 'application/x-www-form-urlencoded'
        with opener.open(urllib.request.Request(BASE + path, data=urllib.parse.urlencode(fields).encode() if fields is not None else None, headers=headers), timeout=25) as response:
            raw = response.read(3_000_001)
            if len(raw) > 3_000_000: raise ValueError('size-limit')
            return raw.decode()
    try:
        page = request('/reels/')
        if re.search(r'Just a moment|cf-chl-|challenge-platform|verify you are human', page, re.I):
            result['result'] = 'challenge-stopped'; return
        form = Form(); form.feed(page)
        if not all(form.fields.get(k) for k in ('_token', 'referer')):
            result['result'] = 'public-form-not-issued'; return
        fields = dict(form.fields, link=TARGET, locale='en')
        html = request('/download', fields)
        if re.search(r'Just a moment|cf-chl-|challenge-platform|verify you are human', html, re.I):
            result['result'] = 'challenge-stopped'; return
        result['not_found_or_private'] = any(t in html for t in ('Not Found', 'Private Video'))
        parsed = Form(); parsed.feed(html)
        direct = set()
        for link in parsed.links:
            if identity(link): direct.add(link)
            url = urllib.parse.urlsplit(urllib.parse.urljoin(BASE, link))
            if url.hostname != 'indown.io' or url.path != '/fetch': continue
            # Inspect the public wrapper's literal target, never fetch its proxy.
            for target in urllib.parse.parse_qs(url.query).get('url', []):
                if identity(target): direct.add(target)
        ids = sorted({identity(url) for url in direct})
        result.update(result='schema-not-exact-media-proof', original_ids=ids,
            exact_matches=sum(value == '4051165640632907614' for value in ids))
        exact = [url for url in direct if identity(url) == '4051165640632907614']
        if len(exact) == 1: result['exact_poster_transfer'] = media_probe(exact[0])
    except urllib.error.HTTPError as error: result.update(result='http-refusal-stopped', http=error.code)
    except Exception as error: result.update(result='transport-or-protocol-unavailable', error_type=type(error).__name__)
    finally: print(json.dumps(result, sort_keys=True), flush=True)


if __name__ == '__main__': main()
