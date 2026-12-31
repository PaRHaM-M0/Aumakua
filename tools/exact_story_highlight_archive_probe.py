"""Look for the exact public story ID in the owner's public highlight archive.
Current site contract reviewed from Storynavigation's user-page bundle. No account,
ID guessing, substituted media, retries, challenge handling or external script execution.
"""
import base64
import http.cookiejar
import json
import re
import time
import urllib.error
import urllib.request
from html.parser import HTMLParser
from exact_targets_probe import NoRedirect
from exact_story_indown_probe import identity
from anonymous_story_browser_probe import media_probe

BASE = 'https://storynavigation.com'
WANTED = '4051165640632907614'
# Completed exact collection, plus explicit empty responses in run49295219786.
# Never request these again while examining the remaining archive entries.
ALREADY_INSPECTED = {'17924033100182948', '18445143160131672', '18149629162594703',
                     '18124132405851334', '18066523676525539', '18024869876738900'}


def main():
    result = {'sample': 'exact-nealsoltani-public-highlight-archive', 'account_login_verified': False}
    deadline = time.monotonic() + 180
    opener = urllib.request.build_opener(NoRedirect(), urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def request(path, payload=None, csrf=None):
        headers = {'User-Agent': 'Mozilla/5.0', 'Origin': BASE, 'Referer': BASE + '/', 'Accept': 'application/json,text/html'}
        if payload is not None: headers['Content-Type'] = 'application/json'; headers['X-Requested-With'] = 'XMLHttpRequest'
        if csrf: headers['X-CSRF-TOKEN'] = csrf
        remaining = deadline - time.monotonic()
        if remaining <= 0: raise TimeoutError('bounded-archive-scan')
        with opener.open(urllib.request.Request(BASE + path, data=json.dumps(payload).encode() if payload is not None else None, headers=headers), timeout=min(25, remaining)) as response:
            raw = response.read(3_000_001)
            if len(raw) > 3_000_000: raise ValueError('size-limit')
            result['last_response'] = {'path': path, 'bytes': len(raw), 'content_type': response.headers.get_content_type()}
            text = raw.decode()
            if re.search(r'Just a moment|cf-chl-|challenge-platform|verify you are human', text, re.I): raise PermissionError('challenge-stopped')
            return text
    class Attributes(HTMLParser):
        def __init__(self): super().__init__(); self.values = []
        def handle_starttag(self, tag, attrs): self.values.extend(attrs)
    def decode(value):
        if not isinstance(value, str) or len(value) > 20000: return ''
        return value if value.startswith('https://') else base64.b64decode(value, validate=True).decode('ascii')
    try:
        page = request('/en/user/nealsoltani')
        parser = Attributes(); parser.feed(page)
        info = next(json.loads(v) for k,v in parser.values if k in ('v-bind:user-info-prop', ':user-info-prop'))
        if info.get('username', '').lower() != 'nealsoltani' or info.get('isPrivate') is not False: raise ValueError('owner-or-privacy')
        owner = str(info.get('id', ''))
        if not re.fullmatch(r'\d{1,24}', owner): raise ValueError('owner-id')
        csrf = re.search(r'<meta\s+name=[\"\']csrf-token[\"\']\s+content=[\"\']([^\"\']+)', page).group(1)
        tray = json.loads(request('/mystorysaver-data/get-user-highlights', {'userName': 'nealsoltani', 'userId': owner}, csrf))
        if not isinstance(tray, list): raise ValueError('tray-schema')
        result.update(tray_count=len(tray), previously_inspected=0, attempted_collections=0, scanned_collections=0, scanned_items=0, exact_matches=0, empty_collections=[])
        matches = []
        for highlight in tray[:20]:
            if not isinstance(highlight, dict): raise ValueError('tray-item')
            if 'username' in highlight and str(highlight['username']).lower() != 'nealsoltani': raise ValueError('tray-owner')
            if 'user_id' in highlight and str(highlight['user_id']) != owner: raise ValueError('tray-owner-id')
            reel = str(highlight.get('id', '')).removeprefix('highlight:')
            if not re.fullmatch(r'\d{1,24}', reel): raise ValueError('tray-id')
            if reel in ALREADY_INSPECTED:
                result['previously_inspected'] += 1
                continue
            raw_items = request('/mystorysaver-data/get-highlight-stories', {'highlightId': highlight['id']}, csrf)
            result['attempted_collections'] += 1
            if not raw_items.strip():
                result['empty_collections'].append(reel)
                continue  # Explicit empty successful response; not a retry or substitute.
            items = json.loads(raw_items)
            if not isinstance(items, list): raise ValueError('playlist-schema')
            result['scanned_collections'] += 1
            result['scanned_items'] += len(items)
            for item in items:
                poster = decode(item.get('thumbnailUrl'))
                if identity(poster) == WANTED:
                    matches.append((reel, decode(item.get('videoUrl')) if item.get('type') == 'video' else poster))
        result.update(result='archive-inspected', exact_matches=len(matches), scan_complete=result['attempted_collections'] + result['previously_inspected'] == len(tray),
            matching_highlights=[reel for reel, _ in matches])
        if len(matches) == 1: result['exact_transfer'] = media_probe(matches[0][1])
    except urllib.error.HTTPError as error: result.update(result='http-refusal-stopped', http=error.code)
    except Exception as error: result.update(result='protocol-or-transport-unavailable', error_type=type(error).__name__)
    finally: print(json.dumps(result, sort_keys=True), flush=True)


if __name__ == '__main__': main()
