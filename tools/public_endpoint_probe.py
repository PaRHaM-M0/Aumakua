"""Fixed public regression samples; schema-only diagnostics, no account credentials or proxies.
Run manually in CI because the coding sandbox cannot reach these providers.
Never prints response bodies, cookies, signed URLs or extracted media addresses.
"""
import http.cookiejar
import json
import re
import time
import urllib.error
import urllib.parse
import urllib.request


class Refused(Exception):
    pass


class Guest:
    def __init__(self, provider):
        self.provider = provider
        self.stopped = False
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def get(self, label, url):
        if self.stopped:
            raise Refused()
        req = urllib.request.Request(url, headers={
            'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36',
            'Accept': 'text/html,application/json', 'X-Requested-With': 'XMLHttpRequest',
            'Referer': 'https://www.pinterest.com/' if self.provider == 'pinterest' else 'https://www.instagram.com/',
        })
        try:
            with self.opener.open(req, timeout=25) as response:
                raw = response.read(16 * 1024 * 1024 + 1)
                if len(raw) > 16 * 1024 * 1024:
                    raise Refused()
                print(json.dumps({'probe': label, 'http': response.status}))
                return json.loads(raw)
        except urllib.error.HTTPError as error:
            print(json.dumps({'probe': label, 'http': error.code}))
            if error.code in (401, 403, 429):
                self.stopped = True
            raise Refused() from None
        except (ValueError, OSError):
            print(json.dumps({'probe': label, 'result': 'non-json-or-transport-error'}))
            raise Refused() from None

    def resource(self, label, resource, options, source='/'):
        query = urllib.parse.urlencode({'source_url': source, 'data': json.dumps({'options': options, 'context': {}})})
        root = self.get(label, f'https://www.pinterest.com/resource/{resource}Resource/get/?{query}')
        response = root.get('resource_response') or {}
        error = response.get('error') or {}
        if error:
            status = error.get('http_status')
            print(json.dumps({'probe': label, 'resource_error_http': status}))
            if status in (401, 403, 429):
                self.stopped = True
            raise Refused()
        return response.get('data')


def schema(pin):
    def kind(value):
        return 'null' if value is None else type(value).__name__
    story = pin.get('story_pin_data') or {}
    embed = pin.get('embed') or {}
    images = pin.get('images') or {}
    return {'keys': sorted(pin), 'video': pin.get('is_video'),
            'story_keys': sorted(story), 'story_id_type': kind(story.get('id')),
            'story_id_empty': story.get('id') in (None, '', 'null'),
            'story_pages': len(story.get('pages') or []),
            'embed_src_type': kind(embed.get('src')),
            'embed_host': urllib.parse.urlparse(embed.get('src') or '').hostname,
            'images': [{'key': key, 'width': value.get('width'), 'height': value.get('height')}
                       for key, value in images.items() if isinstance(value, dict)]}


def pinterest():
    guest = Guest('pinterest')
    source = '/Parhamofficial/cool-crafts/'
    try:
        root = guest.get('widget', 'https://widgets.pinterest.com/v3/pidgets/boards' + source + 'pins/')
        pins = root['data']['pins']
        print(json.dumps({'probe': 'widget', 'count': len(pins)}))
        suspects = []
        for index, pin in enumerate(pins):
            shape = schema(pin)
            print(json.dumps({'probe': f'widget-item-{index}', **shape}))
            story = pin.get('story_pin_data') or {}
            if story.get('id') not in (None, '', 'null') and not story.get('pages'):
                suspects.append((index, pin))
        # Three items maximum, fixed field sets, no retries and no invented pin IDs.
        for index, pin in suspects[:3]:
            pin_id = str(pin.get('id', ''))
            if not re.fullmatch(r'[0-9]+', pin_id):
                continue
            for fields in ('detailed', 'unauth_react_main_pin'):
                try:
                    data = guest.resource(f'detail-{index}-{fields}', 'Pin', {'id': pin_id, 'field_set_key': fields}, f'/pin/{pin_id}/')
                    if isinstance(data, dict):
                        print(json.dumps({'probe': f'detail-{index}-{fields}', **schema(data)}))
                except Refused:
                    if guest.stopped:
                        return
                time.sleep(1)
    except Refused:
        pass


def rss():
    import html
    import xml.etree.ElementTree as ET
    for slug in ('cool-crafts', 'cute-actresses', 'my-type'):
        url = f'https://www.pinterest.com/Parhamofficial/{slug}.rss'
        request = urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36'})
        try:
            with urllib.request.urlopen(request, timeout=25) as response:
                raw = response.read(4 * 1024 * 1024 + 1)
            if len(raw) > 4 * 1024 * 1024 or b'<!DOCTYPE' in raw.upper() or b'<!ENTITY' in raw.upper():
                raise ValueError('unsafe XML')
            root = ET.fromstring(raw)
            items = root.findall('./channel/item')
            photos = 0
            shapes = []
            for item in items:
                text = item.findtext('description', '')
                for _ in range(3):
                    text = html.unescape(text)
                if re.search(r'https://i\.pinimg\.com/[^\s<>"\']+', text):
                    photos += 1
                pin = urllib.parse.urlparse(item.findtext('link', ''))
                urls = re.findall(r"<img\b[^>]*\bsrc\s*=\s*['\"]([^'\"]+)['\"]", text, re.I)
                shapes.append({'link_scheme': pin.scheme, 'link_host': pin.hostname,
                               'path_shape': '/'.join(s if s in ('', 'pin', 'sent') else 'numeric' if s.isdigit() else 'opaque-e1' if re.fullmatch(r'e1_[A-Za-z0-9_-]{16,256}', s) else 'other' for s in pin.path.split('/')),
                               'numeric_pin_path': bool(re.fullmatch(r'/pin/[0-9]+/?', pin.path)),
                               'slug_pin_path': bool(re.fullmatch(r'/pin/[^/]+--[0-9]+/?', pin.path)),
                               'img_count': len(urls), 'img_schemes': sorted(set(urllib.parse.urlparse(u).scheme for u in urls)),
                               'img_hosts': sorted(set(urllib.parse.urlparse(u).hostname or '' for u in urls))})
            print(json.dumps({'probe': 'rss-' + slug, 'http': 200, 'items': len(items), 'photos': photos, 'without_photo': len(items) - photos, 'bytes': len(raw), 'shapes': shapes}))
        except urllib.error.HTTPError as error:
            print(json.dumps({'probe': 'rss-' + slug, 'http': error.code}))
            if error.code == 429:
                break
        except (ValueError, OSError, ET.ParseError):
            print(json.dumps({'probe': 'rss-' + slug, 'result': 'parse-or-transport-error'}))


def bootstrapped_board():
    """Test browser-style guest bootstrap; no proxy, account, retry or media URL logging."""
    jar = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
    source = '/Parhamofficial/cool-crafts/'
    base = 'https://www.pinterest.com'
    headers = {'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36'}
    def read(label, url, request_headers):
        with opener.open(urllib.request.Request(url, headers=request_headers), timeout=25) as response:
            raw = response.read(16 * 1024 * 1024 + 1)
            if len(raw) > 16 * 1024 * 1024:
                raise ValueError('oversize')
            print(json.dumps({'probe': label, 'http': response.status, 'bytes': len(raw)}))
            return raw.decode('utf-8')
    try:
        page = read('bootstrap-board-html', base + source, headers)
        match = re.search(r'<script[^>]+id="__PWS_DATA__"[^>]*>(.*?)</script>', page, re.S)
        version = json.loads(match.group(1)).get('appVersion') if match else None
        csrf = next((cookie.value for cookie in jar if cookie.name == 'csrftoken'), None)
        print(json.dumps({'probe': 'bootstrap-context', 'version_present': bool(version), 'csrf_present': bool(csrf), 'cookie_count': len(jar)}))
        xhr = dict(headers, **{'Accept': 'application/json, text/javascript, */*, q=0.01', 'X-Requested-With': 'XMLHttpRequest',
                             'X-Pinterest-AppState': 'active', 'X-Pinterest-PWS-Handler': 'www/[username]/[slug].js', 'Referer': base + source})
        if version:
            xhr['X-App-Version'] = str(version)
        if csrf:
            xhr['X-CSRFToken'] = csrf
        def resource(label, name, options):
            query = urllib.parse.urlencode({'source_url': source, 'data': json.dumps({'options': options, 'context': {}})})
            root = json.loads(read(label, base + '/resource/' + name + 'Resource/get/?' + query, xhr))
            response = root.get('resource_response') or {}
            if response.get('error'):
                print(json.dumps({'probe': label, 'resource_error_http': response['error'].get('http_status')}))
                raise Refused()
            return root, response
        _, board_response = resource('bootstrap-board-id', 'Board', {'username': 'Parhamofficial', 'slug': 'cool-crafts', 'field_set_key': 'detailed'})
        board = board_response.get('data') or {}
        board_id = str(board.get('id', ''))
        if not board_id.isdigit():
            raise ValueError('no board')
        expected = board.get('pin_count')
        seen = set()
        cursor = None
        for page_index in range(3):
            options = {'board_id': board_id, 'board_url': source, 'field_set_key': 'react_grid_pin', 'page_size': 250,
                       'gated': False, 'filter_section_pins': False, 'prepend': False}
            if cursor:
                options['bookmarks'] = [cursor]
            root, feed = resource('bootstrap-feed-' + str(page_index), 'BoardFeed', options)
            pins = feed.get('data') or []
            if not isinstance(pins, list):
                raise ValueError('feed shape')
            from collections import Counter
            modules = [p for p in pins if isinstance(p, dict) and p.get('type') != 'pin']
            nested = []
            def collect(value):
                if isinstance(value, list):
                    for node in value: collect(node)
                elif isinstance(value, dict):
                    if value.get('type') == 'pin': nested.append(value)
                    elif 'objects' in value: collect(value['objects'])
            for module in modules: collect(module.get('objects'))
            print(json.dumps({'probe': 'bootstrap-entry-types', 'types': dict(Counter(str(p.get('type')) for p in pins if isinstance(p, dict))),
                              'module_object_types': [type(m.get('objects')).__name__ for m in modules],
                              'nested_pins': len(nested), 'nested_matching_board': sum(str((p.get('board') or {}).get('id')) == board_id for p in nested)}))
            pins = [p for p in pins if isinstance(p, dict) and p.get('type') == 'pin']
            print(json.dumps({'probe': 'bootstrap-media-shapes', 'pin_count': len(pins),
                'story_pages': [len((p.get('story_pin_data') or {}).get('pages') or []) for p in pins],
                'video_lists': sum(bool(p.get('videos')) for p in pins),
                'nested_unique_new': len({str(p.get('id')) for p in nested if str((p.get('board') or {}).get('id')) == board_id} - {str(p.get('id')) for p in pins})}))
            seen.update(str(p.get('id')) for p in pins)
            bookmarks = feed.get('bookmarks') or root.get('resource', {}).get('options', {}).get('bookmarks') or []
            next_cursor = feed.get('bookmark') or (bookmarks[0] if len(bookmarks) == 1 else None)
            print(json.dumps({'probe': 'bootstrap-feed-summary', 'page': page_index, 'pins': len(pins), 'seen': len(seen), 'expected': expected,
                              'cursor_present': bool(next_cursor), 'ended': next_cursor == '-end-',
                              'story_refs_without_pages': sum(bool(p.get('story_pin_data', {}).get('id')) and not bool(p.get('story_pin_data', {}).get('pages')) for p in pins if p.get('story_pin_data'))}))
            if not next_cursor or next_cursor == '-end-' or next_cursor == cursor:
                break
            cursor = next_cursor
            time.sleep(1)
        widget = json.loads(read('bootstrap-widget', 'https://widgets.pinterest.com/v3/pidgets/boards/Parhamofficial/cool-crafts/pins/', headers)).get('data') or {}
        widget_pins = widget.get('pins') or []
        def cover_key(pin):
            images = pin.get('images') or {}
            for image in images.values():
                url = image.get('url') if isinstance(image, dict) else None
                if url:
                    return urllib.parse.urlparse(url).path.rsplit('/', 1)[-1].rsplit('.', 1)[0]
            return None
        from collections import Counter
        available = Counter(cover_key(p) for p in pins)
        missing = []
        for pin in widget_pins:
            key = cover_key(pin)
            if key and available[key] > 0: available[key] -= 1
            else: missing.append(pin)
        print(json.dumps({'probe': 'bootstrap-widget-compare', 'widget_count': len(widget_pins), 'extra_count': len(missing),
                          'board_match': str((widget.get('board') or {}).get('id')) == board_id}))
        for index, pin in enumerate(missing[:3]):
            pin_id = str(pin.get('id', ''))
            if not pin_id.isdigit(): continue
            _, detail_response = resource('bootstrap-extra-detail-' + str(index), 'Pin', {'id': pin_id, 'field_set_key': 'detailed'})
            if index == 0:
                pin_source = '/pin/' + pin_id + '/'
                query = urllib.parse.urlencode({'source_url': pin_source, 'data': json.dumps({'options': {'id': pin_id, 'field_set_key': 'detailed'}, 'context': {}})})
                pin_headers = dict(xhr, **{'X-Pinterest-PWS-Handler': 'www/pin/[id].js', 'Referer': base + pin_source})
                json.loads(read('exact-app-pin-context', base + '/resource/PinResource/get/?' + query, pin_headers))
            detail = detail_response.get('data') or {}
            print(json.dumps({'probe': 'bootstrap-extra-shape', 'index': index, 'matches_id': str(detail.get('id')) == pin_id,
                              'has_images': bool(detail.get('images')), 'has_videos': bool(detail.get('videos')),
                              'video_keys': sorted((detail.get('videos') or {}).keys()), 'is_video': detail.get('is_video'),
                              'video_list_count': len((detail.get('videos') or {}).get('video_list') or {}),
                              'story_keys': sorted((detail.get('story_pin_data') or {}).keys()),
                              'embed_src_type': type((detail.get('embed') or {}).get('src')).__name__,
                              'image_url_count': sum(bool(i.get('url')) for i in (detail.get('images') or {}).values() if isinstance(i, dict)),
                              'story_pages': len((detail.get('story_pin_data') or {}).get('pages') or []),
                              'deleted': bool(detail.get('is_deleted')), 'type': detail.get('type'),
                              'pages': [{'keys': sorted(page.keys()), 'video_keys': sorted((page.get('video') or {}).keys()),
                                         'image_keys': sorted((page.get('image') or {}).keys()),
                                         'blocks': [{'keys': sorted(block.keys()), 'video_keys': sorted((block.get('video') or {}).keys()),
                                                     'image_keys': sorted((block.get('image') or {}).keys())} for block in page.get('blocks', []) if isinstance(block, dict)]}
                                        for page in (detail.get('story_pin_data') or {}).get('pages') or []]}))
    except urllib.error.HTTPError as error:
        print(json.dumps({'probe': 'bootstrap-refused', 'http': error.code}))
    except (ValueError, OSError, Refused):
        print(json.dumps({'probe': 'bootstrap-parse-or-transport-failure'}))


def latest_boards():
    """The two phone-reported board shares, using the app's resource options.
    Print schema/counts only; do not log response bodies or media addresses.
    """
    import uuid
    for sample, short in enumerate(('https://pin.it/3XEB6YUNw', 'https://pin.it/7pL57llg8'), 1):
        jar = http.cookiejar.CookieJar()
        opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
        headers = {'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36'}
        try:
            with opener.open(urllib.request.Request(short, headers=headers), timeout=25) as response:
                final = urllib.parse.urlparse(response.url)
            parts = final.path.strip('/').split('/')
            if final.hostname not in ('pinterest.com', 'www.pinterest.com') or len(parts) != 2:
                print(json.dumps({'sample': sample, 'result': 'not-board'})); continue
            source = '/' + '/'.join(parts) + '/'
            csrf = next((c.value for c in jar if c.name == 'csrftoken'), uuid.uuid4().hex)
            xhr = dict(headers, **{'Accept': 'application/json, text/javascript, */*, q=0.01',
                'Cookie': 'csrftoken=' + csrf, 'X-CSRFToken': csrf, 'X-App-Version': 'a89153f',
                'X-Requested-With': 'XMLHttpRequest', 'X-Pinterest-AppState': 'active',
                'X-Pinterest-PWS-Handler': 'www/[username]/[slug].js', 'Referer': 'https://www.pinterest.com' + source})
            def resource(name, options):
                query = urllib.parse.urlencode({'source_url': source, 'data': json.dumps({'options': options, 'context': {}})})
                request = urllib.request.Request('https://www.pinterest.com/resource/' + name + 'Resource/get/?' + query, headers=xhr)
                with opener.open(request, timeout=25) as response:
                    raw = response.read(16 * 1024 * 1024 + 1)
                if len(raw) > 16 * 1024 * 1024: raise ValueError('size')
                root = json.loads(raw).get('resource_response') or {}
                if root.get('error'): raise Refused()
                return root
            board = resource('Board', {'username': parts[0], 'slug': parts[1], 'field_set_key': 'detailed'}).get('data') or {}
            board_id = str(board.get('id', ''))
            if not board_id.isdigit(): raise ValueError('id')
            cursor = None
            seen = set()
            for page in range(5):
                options = {'board_id': board_id, 'board_url': source, 'page_size': 250, 'field_set_key': 'react_grid_pin',
                    'gated': False, 'filter_section_pins': False, 'prepend': False}
                if cursor: options['bookmarks'] = [cursor]
                response = resource('BoardFeed', options)
                data = response.get('data') or []
                pins = data.get('results', []) if isinstance(data, dict) else data
                types = sorted(set(str(p.get('type')) for p in pins if isinstance(p, dict)))
                actual = [p for p in pins if isinstance(p, dict) and p.get('type') == 'pin']
                seen.update(str(p.get('id')) for p in actual)
                cursor = response.get('bookmark')
                print(json.dumps({'sample': sample, 'page': page, 'expected': board.get('pin_count'), 'entries': len(pins),
                    'pins': len(actual), 'seen': len(seen), 'types': types, 'bookmark_present': bool(cursor),
                    'terminal': not cursor or cursor == '-end-' or cursor.startswith('Y2JOb25lO'),
                    'image_counts': [len(p.get('images') or {}) for p in actual],
                    'video_counts': [len((p.get('videos') or {}).get('video_list') or {}) for p in actual],
                    'story_counts': [len((p.get('story_pin_data') or {}).get('pages') or []) for p in actual],
                    'story_shapes': [[{'page_keys': sorted(pg), 'image_keys': sorted(pg.get('image') or {}),
                        'blocks': [{'keys': sorted(b), 'type': b.get('type'), 'image_keys': sorted(b.get('image') or {}),
                                    'video_keys': sorted(b.get('video') or {}),
                                    'image_has_url': bool((b.get('image') or {}).get('url'))}
                                   for b in pg.get('blocks', []) if isinstance(b, dict)]}
                                     for pg in (p.get('story_pin_data') or {}).get('pages') or []] for p in actual]}))
                if sample == 2:
                    for pin_index, pin in enumerate(actual):
                        for pg in (pin.get('story_pin_data') or {}).get('pages') or []:
                            for block in pg.get('blocks') or []:
                                images = (block.get('image') or {}).get('images') or {}
                                candidates = sorted(((k, v) for k, v in images.items() if isinstance(v, dict)),
                                    key=lambda pair: int(pair[1].get('width') or 0) * int(pair[1].get('height') or 0), reverse=True)
                                for key, image in candidates[:2]:
                                    url = image.get('url') or ''
                                    parsed = urllib.parse.urlparse(url)
                                    if parsed.scheme != 'https' or not (parsed.hostname or '').endswith('.pinimg.com'): continue
                                    try:
                                        req = urllib.request.Request(url, headers=dict(headers, Referer='https://www.pinterest.com/'))
                                        with urllib.request.urlopen(req, timeout=20) as media_response:
                                            print(json.dumps({'sample': sample, 'pin': pin_index, 'rendition': key, 'http': media_response.status,
                                                'type': media_response.headers.get('Content-Type'), 'size': media_response.headers.get('Content-Length')}))
                                    except urllib.error.HTTPError as error:
                                        print(json.dumps({'sample': sample, 'pin': pin_index, 'rendition': key, 'http': error.code}))
                                    except OSError:
                                        print(json.dumps({'sample': sample, 'pin': pin_index, 'rendition': key, 'transport': 'failed'}))
                if not cursor or cursor == '-end-' or cursor.startswith('Y2JOb25lO'): break
        except urllib.error.HTTPError as error:
            print(json.dumps({'sample': sample, 'http': error.code}))
            if error.code == 429: break
        except (ValueError, OSError, Refused):
            print(json.dumps({'sample': sample, 'result': 'schema-or-transport-refusal'}))


if __name__ == '__main__':
    latest_boards()
