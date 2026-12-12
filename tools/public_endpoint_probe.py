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
            for item in items:
                text = item.findtext('description', '')
                for _ in range(3):
                    text = html.unescape(text)
                if re.search(r'https://i\.pinimg\.com/[^\s<>"\']+', text):
                    photos += 1
            print(json.dumps({'probe': 'rss-' + slug, 'http': 200, 'items': len(items), 'photos': photos, 'without_photo': len(items) - photos, 'bytes': len(raw)}))
        except urllib.error.HTTPError as error:
            print(json.dumps({'probe': 'rss-' + slug, 'http': error.code}))
            if error.code == 429:
                break
        except (ValueError, OSError, ET.ParseError):
            print(json.dumps({'probe': 'rss-' + slug, 'result': 'parse-or-transport-error'}))


if __name__ == '__main__':
    rss()
