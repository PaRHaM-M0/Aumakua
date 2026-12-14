"""Fixed, bounded probes of source-reviewed no-user-login collection clients.
No imported scraper code, credentials, copied keys, CAPTCHA handling or TLS override.
Only aggregate/schema evidence is persisted; no cookies/tokens/full media URLs.
"""
import json
import re
import urllib.error
import urllib.parse
import urllib.request
from html.parser import HTMLParser

STORY = 'https://www.instagram.com/stories/realrudyreyes/4051471733541466264'
HIGHLIGHT = 'https://www.instagram.com/stories/highlights/17924033100182948/'


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        raise ValueError('redirect-stopped')


class Schema(HTMLParser):
    def __init__(self):
        super().__init__()
        self.attrs = []
        self.scripts = []
    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        self.attrs.append((tag, values))
        if tag == 'script' and values.get('src'):
            self.scripts.append(values['src'])


def main():
    stopped = set()
    opener = urllib.request.build_opener(NoRedirect())
    def request(url, form=None):
        origin = urllib.parse.urlsplit(url).netloc
        if origin in stopped:
            raise ValueError('origin-already-refused')
        req = urllib.request.Request(url, data=urllib.parse.urlencode(form).encode() if form else None, headers={
            'User-Agent': 'Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Mobile Safari/537.36',
            'Accept': '*/*', 'Referer': 'https://' + origin + '/', 'Origin': 'https://' + origin,
            'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8', 'X-Requested-With': 'XMLHttpRequest',
        })
        try:
            with opener.open(req, timeout=18) as response:
                raw = response.read(3_000_001)
                if len(raw) > 3_000_000:
                    raise ValueError('size-limit')
                return raw.decode('utf-8'), response.headers.get_content_type()
        except urllib.error.HTTPError as error:
            if error.code in (401, 403, 429, 451): stopped.add(origin)
            raise
    samples = [
        ('instacognito-page', 'https://instacognito.com/en/story-viewer', None),
        ('instacognito-profile', 'https://instacognito.com/api/profile', {'_u': 'nealsoltani'}),
        ('fabula-highlight', 'https://api-ig.storiesig.info/api/highlightStories/17924033100182948', None),
        ('fabula-story-link', 'https://api-ig.storiesig.info/api/story?' + urllib.parse.urlencode({'url': STORY}), None),
        ('fabula-tray', 'https://api-ig.storiesig.info/api/highlights/1428711664', None),
        ('snapinsta-profile', 'https://snapinsta.im/process', {'url': 'realrudyreyes', 'scope': 'storyDownloader', 'locale': 'en', 'viewerVersion': 'profile-r3'}),
        ('snapinsta-exact-story', 'https://snapinsta.im/process', {'url': STORY, 'scope': 'storyDownloader', 'locale': 'en', 'viewerVersion': 'profile-r3'}),
        ('snapinsta-nealsoltani-story', 'https://snapinsta.im/process', {'url': 'https://www.instagram.com/stories/nealsoltani/4051165640632907614/', 'scope': 'storyDownloader', 'locale': 'en', 'viewerVersion': 'profile-r3'}),
        ('snapinsta-invalid-story-control', 'https://snapinsta.im/process', {'url': 'https://www.instagram.com/stories/realrudyreyes/1000000000000000000/', 'scope': 'storyDownloader', 'locale': 'en', 'viewerVersion': 'profile-r3'}),
        ('snapinsta-direct-highlight', 'https://snapinsta.im/process', {'url': HIGHLIGHT, 'scope': 'storyDownloader', 'locale': 'en', 'viewerVersion': 'profile-r3'}),
        ('saveig-highlight', 'https://saveig.app/api/ajaxSearch', {'q': HIGHLIGHT, 't': 'media', 'lang': 'en'}),
        ('instanon-page', 'https://www.insta-stories.com/en/realrudyreyes', None),
        ('snapinsta-page', 'https://snapinsta.im/', None),
        ('saveclip-page', 'https://saveclip.app/en9/instagram-highlights-download', None),
        ('igexport-page', 'https://igexport.com/en/instagram-highlights-downloader/', None),
    ]
    for name, url, form in samples:
        result = {'sample': name, 'instagram_login': False}
        try:
            body, mime = request(url, form)
            result.update(content_type=mime, bytes=len(body.encode()))
            if 'cf-chl-' in body.lower() or '<title>just a moment' in body.lower():
                stopped.add(urllib.parse.urlsplit(url).netloc)
                result['result'] = 'challenge-stopped'
                continue
            html = body
            try:
                data = json.loads(body)
                result['json_type'] = type(data).__name__
                if isinstance(data, dict):
                    result['root_keys'] = sorted(data)[:25]
                    if isinstance(data.get('data'), str): html = data['data']
                    for key in ('result', 'data', 'items', 'reels', 'tray'):
                        child = data.get(key)
                        if isinstance(child, dict): result[key + '_keys'] = sorted(child)[:25]
                        elif isinstance(child, list): result[key + '_count'] = len(child)
            except ValueError:
                pass
            parser = Schema()
            parser.feed(html)
            attrs = parser.attrs
            result.update(result='schema-not-media-proof',
                highlight_buttons=sum('data-highlight-id' in a for _, a in attrs),
                media_cards=sum('snap-profile-card' in a.get('class', '') for _, a in attrs),
                download_anchors=sum(tag == 'a' and ('download' in a or 'download' in a.get('class', '').lower()) for tag, a in attrs),
                data_attribute_names=sorted({k for _, a in attrs for k in a if k.startswith('data-')})[:60],
                exact_story_group=any(a.get('data-profile-group') == '4051471733541466264' or a.get('data-story-id') == '4051471733541466264' for _, a in attrs))
            routes = set()
            origin = urllib.parse.urlsplit(url)
            script_paths = []
            for src in parser.scripts:
                target = urllib.parse.urlsplit(urllib.parse.urljoin(url, src))
                if target.scheme != 'https' or target.netloc != origin.netloc: continue
                if any(x in target.path.lower() for x in ('google', 'ads', 'analytics', 'jquery', 'bootstrap')): continue
                if len(script_paths) >= 4: break
                script_paths.append(target.path)
                script, _ = request(urllib.parse.urlunsplit(target))
                routes.update(re.findall(r'[\"\'](/(?:api/|profile/|process|ajax)[a-zA-Z0-9_./-]{0,100})[\"\']', script))
            result['same_origin_scripts'] = script_paths
            result['public_routes'] = sorted(routes)
            if name in ('snapinsta-exact-story', 'snapinsta-invalid-story-control', 'snapinsta-nealsoltani-story', 'snapinsta-direct-highlight'):
                result['target_numeric_id_in_html'] = bool(re.search(r'(?<!\d)4051471733541466264(?!\d)', html))
                result['media_owner_values'] = [a['data-media-owner'] for _, a in attrs if re.fullmatch(r'[A-Za-z0-9_.]{1,50}', a.get('data-media-owner', ''))]
                playback = [a.get('data-playback-url', '') for _, a in attrs if a.get('data-profile-play') == 'video']
                result['video_count'] = len(playback)
                if playback:
                    target = urllib.parse.urlsplit(playback[0])
                    host = target.hostname or ''
                    if target.scheme == 'https' and not target.username and not target.password and not target.port and any(host == h or host.endswith('.' + h) for h in ('cdninstagram.com', 'fbcdn.net')):
                        with opener.open(urllib.request.Request(playback[0], headers={'Range': 'bytes=0-65535', 'Referer': 'https://snapinsta.im/'}), timeout=18) as response:
                            prefix = response.read(65536)
                            result['media_probe'] = 'mp4-prefix-only' if prefix[4:8] == b'ftyp' else 'not-mp4-prefix'
                            result['media_prefix_bytes'] = len(prefix)
                            import hashlib
                            result['media_prefix_sha256'] = hashlib.sha256(prefix).hexdigest()
            if name == 'snapinsta-profile':
                viewers = [a for _, a in attrs if a.get('data-viewer-username', '').lower() == 'realrudyreyes']
                if len(viewers) != 1:
                    raise ValueError('ambiguous-profile')
                session = viewers[0].get('data-viewer-session', '')
                if not session:
                    raise ValueError('missing-public-viewer-session')
                # The site's reviewed profile-viewer script uses this exact public form.
                # Session is provider-issued, ephemeral and never printed or persisted.
                tray_ids = list(dict.fromkeys(a['data-highlight-id'] for _, a in attrs if re.fullmatch(r'\d{1,24}', a.get('data-highlight-id', ''))))
                result['highlight_ids'] = tray_ids
                for section, highlight_id in [('stories', ''), ('highlight', '17924033100182948')]:
                    section_body, _ = request('https://snapinsta.im/viewer-api', {
                        'username': 'realrudyreyes', 'session': session, 'section': section,
                        'highlightId': highlight_id, 'cursor': '', 'locale': 'en', 'format': 'html',
                    })
                    section_json = json.loads(section_body)
                    section_parser = Schema()
                    section_parser.feed(section_json.get('html', ''))
                    section_attrs = section_parser.attrs
                    groups = [a.get('data-profile-group', '') for _, a in section_attrs if 'data-profile-group' in a]
                    result[section + '_groups_count'] = len(groups)
                    result[section + '_numeric_groups'] = [g for g in groups if re.fullmatch(r'\d+(?:_\d+)?', g)][:100]
                    result[section + '_cursor_present'] = any(a.get('data-profile-cursor') for _, a in section_attrs)
                    playback = [a.get('data-playback-url', '') for _, a in section_attrs if a.get('data-profile-play') == 'video']
                    result[section + '_video_count'] = len(playback)
                    if playback:
                        target = urllib.parse.urlsplit(playback[0])
                        host = target.hostname or ''
                        allowed = any(host == h or host.endswith('.' + h) for h in ('cdninstagram.com', 'fbcdn.net'))
                        if target.scheme != 'https' or target.username or target.password or target.port or not allowed:
                            result[section + '_media_probe'] = 'host-not-reviewed'
                        else:
                            media_req = urllib.request.Request(playback[0], headers={'Range': 'bytes=0-65535', 'Referer': 'https://snapinsta.im/'})
                            with opener.open(media_req, timeout=18) as response:
                                prefix = response.read(65536)
                                result[section + '_media_probe'] = 'mp4-prefix-only' if prefix[4:8] == b'ftyp' else 'not-mp4-prefix'
                                result[section + '_media_prefix_bytes'] = len(prefix)
                                result[section + '_media_content_type'] = response.headers.get_content_type()
        except urllib.error.HTTPError as error:
            # Refusal headers decide whether a bounded, polite retry is even
            # protocol-possible (never credentials or session values).
            result.update(result='http-refusal', http=error.code,
                retry_after=error.headers.get('Retry-After'),
                viewer_retry_reason=error.headers.get('X-Viewer-Retry-Reason'),
                viewer_session_expired=error.headers.get('X-Viewer-Session-Expired'),
                cf_ray=bool(error.headers.get('CF-RAY')),
                content_type_header=error.headers.get('Content-Type'))
        except Exception as error:
            result.update(result='transport-or-protocol-unavailable', error_type=type(error).__name__)
        finally:
            evidence = json.dumps(result, sort_keys=True)
            print(evidence, flush=True)
            # Also expose redacted evidence via Checks API when log downloads are unavailable.
            import os
            if os.environ.get('GITHUB_ACTIONS') == 'true':
                escaped = evidence.replace('%', '%25').replace('\r', '%0D').replace('\n', '%0A')
                print('::notice title=Public collection schema::' + escaped, flush=True)


if __name__ == '__main__':
    main()
