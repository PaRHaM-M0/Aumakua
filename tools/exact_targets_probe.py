"""Source-reviewed public Storynavigation contract; no Instagram account or proxies.
Public Laravel session/CSRF stays only at this origin in memory. Refusals stop.
Source: m0hx65/The_Watcher3.0 storynavigation.py blob2ef1e311 (MIT), independently implemented.
"""
import base64
import http.cookiejar
from html.parser import HTMLParser
import json
import re
import urllib.error
import urllib.parse
import urllib.request
from anonymous_story_browser_probe import media_probe

BASE = 'https://storynavigation.com'
HIGHLIGHT = '17924033100182948'
STORY = '4051165640632907614'


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        raise ValueError('redirect-stopped')


def main():
    result = {'sample': 'storynavigation-exact-highlight', 'instagram_login': False}
    jar = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(NoRedirect(), urllib.request.HTTPCookieProcessor(jar))
    def request(path, payload=None, token=None):
        headers = {'User-Agent': 'Mozilla/5.0', 'Accept': 'application/json,text/html', 'Referer': BASE + '/', 'Origin': BASE}
        if token: headers['X-CSRF-TOKEN'] = token
        if payload is not None:
            headers.update({'Content-Type': 'application/json', 'X-Requested-With': 'XMLHttpRequest'})
        with opener.open(urllib.request.Request(BASE + path, data=json.dumps(payload).encode() if payload is not None else None, headers=headers), timeout=30) as response:
            raw = response.read(3_000_001)
            if len(raw) > 3_000_000: raise ValueError('size-limit')
            return raw.decode('utf-8')
    try:
        page = request('/')
        if re.search(r'Just a moment|cf-chl-|verify you are human|challenge-platform', page, re.I):
            result['result'] = 'challenge-stopped'
            return
        token = re.search(r'<meta\s+name=[\"\']csrf-token[\"\']\s+content=[\"\']([^\"\']+)', page)
        if token is None:
            result['result'] = 'public-csrf-not-issued'
            return
        token = token.group(1)
        data = json.loads(request('/get-highlight-stories', {'highlightId': 'highlight:' + HIGHLIGHT}, token))
        result['root_type'] = type(data).__name__
        if not isinstance(data, list):
            result.update(result='unexpected-schema', root_keys=sorted(data)[:20] if isinstance(data, dict) else [])
            return
        result.update(result='schema-not-media-proof', items=len(data), item_keys=sorted({key for item in data if isinstance(item, dict) for key in item})[:35])
        result['requested_media_id_present'] = any(str(item.get(key, '')).split('_')[0] == '3970819258341071671' for item in data if isinstance(item, dict) for key in ('id', 'pk', 'media_id'))
        def decode(value):
            if not isinstance(value, str) or len(value) > 20000: return None
            if value.startswith('https://'): return value
            try:
                return base64.b64decode(value, validate=True).decode('ascii')
            except (ValueError, UnicodeError): return None
        # CDN poster cache keys may identify original media even if JSON omits it.
        # Protocol observation reviewed in KatantDev/saver_backend blob802ab39.
        cache_ids = []
        for item in data:
            if not isinstance(item, dict): continue
            poster = decode(item.get('thumbnailUrl'))
            if not poster: continue
            key = urllib.parse.parse_qs(urllib.parse.urlsplit(poster).query).get('ig_cache_key', [''])[0].split('.')[0]
            if not key or len(key) > 128: continue
            try:
                identity = base64.urlsafe_b64decode(key + '=' * (-len(key) % 4)).decode('ascii')
                if re.fullmatch(r'\d{1,24}(?:_\d{1,24})?', identity): cache_ids.append(identity.split('_')[0])
            except (ValueError, UnicodeError): pass
        result['highlight_verified_cache_ids'] = cache_ids
        result['highlight_selected_cache_matches'] = cache_ids.count('3970819258341071671')
        result['highlight_exact_nealsoltani_cache_matches'] = cache_ids.count(STORY)
        videos = [decode(x.get('videoUrl')) for x in data if isinstance(x, dict) and x.get('type') == 'video']
        images = [decode(x.get('thumbnailUrl')) for x in data if isinstance(x, dict)]
        if any(videos): result['video_transfer'] = media_probe(next(x for x in videos if x))
        if any(images): result['image_transfer'] = media_probe(next(x for x in images if x))
        # Public profile HTML may expose the actual numeric ID for the supplied story owner.
        profile = request('/en/user/nealsoltani')
        result['story_username_in_page'] = 'nealsoltani' in profile.lower()
        result['same_origin_scripts'] = [s for s in re.findall(r'<script[^>]+src=[\"\']([^\"\']+)', profile) if s.startswith('/') and not s.startswith('//')][:8]
        ids = re.findall(r'(?:instagramUserId|instagram_user_id)[\"\']?\s*[:=]\s*[\"\']?(\d{1,24})', profile)
        class Attributes(HTMLParser):
            def __init__(self): super().__init__(); self.values = []
            def handle_starttag(self, tag, attrs): self.values.extend(attrs)
        attrs = Attributes(); attrs.feed(profile)
        result['profile_identifying_attribute_names'] = sorted({k for k, v in attrs.values if any(s in k.lower() for s in ('user', 'private'))})[:30]
        for k, v in attrs.values:
            if k.lower().lstrip(':') in ('user-id', 'instagram-user-id', 'instagramuserid', 'data-user-id', 'data-instagram-user-id') and v and re.fullmatch(r'\d{1,24}', v): ids.append(v)
        # Numeric public identity in embedded app state; no cookies/tokens/HTML retained.
        ids.extend(re.findall(r'(?:userId|user_id)[\"\']?\s*[:=]\s*[\"\']?(\d{1,24})', profile))
        for k, v in attrs.values:
            if k.lstrip(':').endswith('user-info-prop') and v:
                try: info = json.loads(v)
                except ValueError: continue
                result['profile_user_info_type'] = type(info).__name__
                if isinstance(info, dict):
                    result['profile_user_info_keys'] = sorted(info)[:40]
                    result['story_owner_matches'] = str(info.get('username', '')).lower() == 'nealsoltani'
                    result['story_owner_private'] = info.get('isPrivate') if isinstance(info.get('isPrivate'), bool) else None
                    if not result['story_owner_matches'] or result['story_owner_private'] is not False:
                        raise ValueError('story-owner-or-privacy-not-verified')
                    for key in ('id', 'pk', 'userId', 'instagramUserId'):
                        value = str(info.get(key, ''))
                        if re.fullmatch(r'\d{1,24}', value): ids.append(value)
        result['story_profile_id_candidates'] = len(set(ids))
        if len(set(ids)) == 1:
            stories = json.loads(request('/get-user-last-stories', {'userName': 'nealsoltani', 'isPrivate': '', 'instagramUserId': int(ids[0])}, token))
            result['stories_root_type'] = type(stories).__name__
            if isinstance(stories, dict):
                result['stories_root_keys'] = sorted(stories)[:30]
                result['stories_nested_schema'] = {k: sorted(v)[:20] if isinstance(v, dict) else {'count': len(v), 'item_keys': sorted({a for x in v if isinstance(x, dict) for a in x})[:25]} for k,v in stories.items() if isinstance(v, (dict, list))}
                lists = [v for k,v in stories.items() if k in ('stories', 'items', 'data', 'lastStories') and isinstance(v, list)]
                if len(lists) == 1: stories = lists[0]
            if isinstance(stories, list):
                result['stories_count'] = len(stories)
                result['story_item_keys'] = sorted({k for x in stories if isinstance(x, dict) for k in x})[:40]
                result['story_numeric_ids'] = [str(x.get('id')) for x in stories if isinstance(x, dict) and re.fullmatch(r'\d{1,24}(?:_\d{1,24})?', str(x.get('id', '')))][:30]
                result['story_canonical_url_matches'] = sum(STORY in str(x.get('url', '')) for x in stories if isinstance(x, dict))
                matches = [x for x in stories if isinstance(x, dict) and any(str(x.get(k, '')).split('_')[0] == STORY for k in ('id', 'pk', 'media_id'))]
                result['exact_story_matches'] = len(matches)
                result['exact_story_owner_matches'] = len(matches) == 1 and str(matches[0].get('owner_id', '')) == ids[0]
                if result['exact_story_owner_matches']:
                    url = decode(matches[0].get('videoUrl') or matches[0].get('thumbnailUrl'))
                    if url: result['exact_story_transfer'] = media_probe(url)
                else:
                    alternate = json.loads(request('/mystorysaver-data/get-user-last-stories', {'userName': 'nealsoltani', 'isPrivate': False, 'instagramUserId': int(ids[0])}, token))
                    result['alternate_root_keys'] = sorted(alternate)[:20] if isinstance(alternate, dict) else []
                    alt_items = alternate.get('lastStories', []) if isinstance(alternate, dict) else alternate
                    if isinstance(alt_items, list):
                        result['alternate_stories_count'] = len(alt_items)
                        matched = [x for x in alt_items if isinstance(x, dict) and any(str(x.get(k, '')).split('_')[0] == STORY for k in ('id', 'pk', 'media_id'))]
                        result['alternate_exact_story_matches'] = len(matched)
                        if len(matched) == 1:
                            result['alternate_owner_matches'] = str(matched[0].get('owner_id', '')) == ids[0]
                            media_url = decode(matched[0].get('videoUrl') or matched[0].get('thumbnailUrl'))
                            if media_url and result['alternate_owner_matches']: result['alternate_exact_story_transfer'] = media_probe(media_url)
    except urllib.error.HTTPError as error:
        result.update(result='http-refusal-stopped', http=error.code)
    except Exception as error:
        result.update(result='transport-or-protocol-unavailable', error_type=type(error).__name__)
    finally:
        print(json.dumps(result, sort_keys=True), flush=True)


if __name__ == '__main__':
    main()
