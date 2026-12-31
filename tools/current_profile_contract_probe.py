"""Reviewed current public user-page protocol; fixed fixture only, no account cookies."""
import http.cookiejar
import base64
import urllib.parse
import json
import re
import urllib.error
import urllib.request
from html.parser import HTMLParser
from exact_targets_probe import NoRedirect
from anonymous_story_browser_probe import media_probe


def main():
    result = {'sample': 'current-realrudy-profile-contract', 'account_login_verified': False}
    opener = urllib.request.build_opener(NoRedirect(), urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def request(path, body=None, token=None):
        headers = {'User-Agent': 'Mozilla/5.0', 'Accept': 'application/json,text/html', 'Origin': 'https://storynavigation.com', 'Referer': 'https://storynavigation.com/'}
        if token: headers['X-CSRF-TOKEN'] = token
        if body is not None: headers.update({'Content-Type': 'application/json', 'X-Requested-With': 'XMLHttpRequest'})
        with opener.open(urllib.request.Request('https://storynavigation.com' + path, data=json.dumps(body).encode() if body is not None else None, headers=headers), timeout=30) as response:
            raw = response.read(3_000_001)
            if len(raw) > 3_000_000: raise ValueError('size-limit')
            return raw.decode()
    class Attributes(HTMLParser):
        def __init__(self): super().__init__(); self.values = []
        def handle_starttag(self, tag, attrs): self.values.extend(attrs)
    try:
        page = request('/en/user/realrudyreyes')
        if re.search(r'cf-chl-|challenge-platform|Just a moment', page, re.I): raise ValueError('challenge-stopped')
        parser = Attributes(); parser.feed(page)
        info = next(json.loads(v) for k,v in parser.values if k in ('v-bind:user-info-prop', ':user-info-prop'))
        if info.get('username', '').lower() != 'realrudyreyes' or info.get('isPrivate') is not False: raise ValueError('owner-or-privacy')
        owner = str(info.get('id', ''))
        if not re.fullmatch(r'\d{1,24}', owner): raise ValueError('owner-id')
        token = re.search(r'<meta\s+name=[\"\']csrf-token[\"\']\s+content=[\"\']([^\"\']+)', page).group(1)
        stories = json.loads(request('/mystorysaver-data/get-user-last-stories', {'userName': 'realrudyreyes', 'isPrivate': False, 'instagramUserId': owner}, token)).get('lastStories')
        result['story_count'] = len(stories) if isinstance(stories, list) else None
        if isinstance(stories, list):
            matches = [x for x in stories if str(x.get('id', '')).split('_')[0] == '4051471733541466264' and str(x.get('owner_id')) == owner]
            result['exact_realrudy_matches'] = len(matches)
            if len(matches) == 1:
                from exact_targets_probe import base64
                url = matches[0].get('videoUrl') or matches[0].get('thumbnailUrl')
                if not url.startswith('https://'): url = base64.b64decode(url, validate=True).decode('ascii')
                result['exact_media_transfer'] = media_probe(url)
        tray = json.loads(request('/mystorysaver-data/get-user-highlights', {'userName': 'realrudyreyes', 'userId': owner}, token))
        result['tray_type'] = type(tray).__name__
        result['tray_keys'] = sorted(tray)[:20] if isinstance(tray, dict) else []
        if isinstance(tray, dict):
            for key, value in tray.items():
                if isinstance(value, list):
                    result['tray_' + key] = {'count': len(value), 'item_keys': sorted({k for item in value if isinstance(item, dict) for k in item})[:25]}
        elif isinstance(tray, list):
            result['tray_count'] = len(tray)
            result['tray_first_value_types'] = {k: type(v).__name__ for k, v in tray[0].items()} if tray and isinstance(tray[0], dict) else {}
            result['tray_first_nested_keys'] = {k: sorted(v)[:15] for k,v in tray[0].items() if isinstance(v, dict)} if tray and isinstance(tray[0], dict) else {}
            covers = []
            for item in tray:
                value = item.get('imageThumbnail') or item.get('image')
                row = {'type': type(value).__name__}
                if isinstance(value, str):
                    row['raw_host'] = urllib.parse.urlsplit(value).hostname
                    try:
                        decoded = base64.b64decode(value, validate=True).decode('ascii')
                        row['decoded_host'] = urllib.parse.urlsplit(decoded).hostname
                    except (ValueError, UnicodeError): pass
                covers.append(row)
            result['cover_shapes'] = covers

            result['tray_item_keys'] = sorted({k for item in tray if isinstance(item, dict) for k in item})[:25]
        result['result'] = 'schema-inspected'
    except urllib.error.HTTPError as error: result.update(result='http-refusal-stopped', http=error.code)
    except Exception as error: result.update(result='protocol-or-transport-unavailable', error_type=type(error).__name__)
    print(json.dumps(result, sort_keys=True), flush=True)


if __name__ == '__main__': main()
