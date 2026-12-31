"""Credential-free structural enumeration probe for the two fixed public Pinterest boards.
No media downloads, proxies, challenge retries or secret/signed URL output. The probe
records board/section counters and cursor traversal only; it never claims app transfer
or ZIP acceptance.
"""
import http.cookiejar
import json
import re
import urllib.error
import urllib.parse
import urllib.request


class ProbeStop(Exception):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


cookies = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(NoRedirect(), urllib.request.HTTPCookieProcessor(cookies))
UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'


def get(url, extra_headers=None):
    headers = {'User-Agent': UA, 'Accept': 'application/json,text/html', 'Referer': 'https://www.pinterest.com/'}
    headers.update(extra_headers or {})
    req = urllib.request.Request(url, headers=headers)
    try:
        response = opener.open(req, timeout=30)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        body = response.read(8_000_001)
        if len(body) > 8_000_000:
            raise ProbeStop('response-size-limit')
        return response.code, response.headers, body


def main():
    samples = (
        ('five-section', 'https://pin.it/35bsZ6sJQ'),
        ('mixed', 'https://www.pinterest.com/Parhamofficial/cool-crafts/'),
    )
    for label, start_url in samples:
        result = {'sample': label, 'authenticated': False, 'redirects': []}
        try:
            url = start_url
            for _ in range(6):
                status, headers, body = get(url)
                if status not in (301, 302, 303, 307, 308):
                    break
                target = urllib.parse.urljoin(url, headers.get('Location', ''))
                parts = urllib.parse.urlsplit(target)
                result['redirects'].append({'status': status, 'host': parts.hostname, 'path': parts.path})
                if parts.scheme != 'https' or parts.hostname not in ('pin.it', 'www.pinterest.com', 'pinterest.com', 'api.pinterest.com'):
                    raise ProbeStop('unreviewed-redirect')
                url = target
            result['http_status'] = status
            if status in (301, 302, 303, 307, 308):
                raise ProbeStop('redirect-limit')
            if status >= 400:
                raise ProbeStop(f'http-{status}')
            parts = urllib.parse.urlsplit(url)
            path = urllib.parse.unquote(parts.path).strip('/')
            result['resolved_path'] = path
            bits = path.split('/')
            if len(bits) < 2:
                raise ProbeStop('not-board-path')
            match = re.search(r'<script\b[^>]*\bid=["\']__PWS_DATA__["\'][^>]*>(.*?)</script>', body.decode('utf-8'), re.S)
            app_version = json.loads(match.group(1)).get('appVersion') if match else None
            result['app_version_present'] = bool(app_version)

            def resource(name, options):
                query = urllib.parse.urlencode({'source_url': '/' + path + '/',
                    'data': json.dumps({'options': options, 'context': {}})})
                request_headers = {'X-Requested-With': 'XMLHttpRequest', 'X-Pinterest-AppState': 'active',
                    'Referer': urllib.parse.urlunsplit(('https', 'www.pinterest.com', parts.path, '', '')),
                    'X-Pinterest-PWS-Handler': 'www/[username]/[slug].js'}
                if app_version:
                    request_headers['X-App-Version'] = app_version
                csrf = next((c.value for c in cookies if c.name == 'csrftoken' and c.domain.endswith('pinterest.com')), None)
                if csrf:
                    request_headers['X-CSRFToken'] = csrf
                code, _, raw = get('https://www.pinterest.com/resource/' + name + 'Resource/get/?' + query, request_headers)
                if code >= 400:
                    raise ProbeStop(f'{name}-http-{code}')
                root = json.loads(raw)
                response = root.get('resource_response') or {}
                if response.get('error'):
                    raise ProbeStop(f'{name}-resource-refusal')
                paging = (root.get('resource') or {}).get('options') or {}
                paging = dict(paging)
                paging['bookmark'] = response.get('bookmark') or next(
                    iter(response.get('bookmarks') or paging.get('bookmarks') or []), None)
                return response.get('data'), paging

            board_rows, _ = resource('Board', {'username': bits[0], 'slug': bits[1], 'field_set_key': 'detailed'})
            if not isinstance(board_rows, dict) or not board_rows.get('id'):
                raise ProbeStop('Board-shape-or-id')
            board_id = board_rows['id']
            expected = board_rows.get('pin_count')
            section_expected = board_rows.get('section_count', 0)
            if not isinstance(expected, int) or not isinstance(section_expected, int):
                raise ProbeStop('board-count-missing')
            result['board'] = {'id_present': bool(board_id), 'pin_count': expected,
                               'section_count': section_expected}

            sections, section_cursors = [], set()
            section_cursor = None
            section_pages = 0
            section_stage = None
            if section_expected > 0:
                while True:
                    opts = {'board_id': board_id, 'page_size': 100, 'board_url': '/' + path + '/',
                            'isPrefetch': False, 'redux_normalize_feed': True}
                    if section_cursor:
                        opts['bookmarks'] = [section_cursor]
                    try:
                        rows, paging = resource('BoardSections', opts)
                    except ProbeStop as error:
                        section_stage = str(error)
                        break
                    section_pages += 1
                    if not isinstance(rows, list):
                        section_stage = 'BoardSections-shape'
                        break
                    for row in rows:
                        if isinstance(row, dict) and row.get('id') and all(s.get('id') != row['id'] for s in sections):
                            sections.append(row)
                    next_cursor = paging.get('bookmark')
                    if not next_cursor or next_cursor == '-end-' or str(next_cursor).startswith('Y2JOb25lO'):
                        break
                    if next_cursor in section_cursors or section_pages >= 20:
                        section_stage = 'BoardSections-pagination-stalled-or-bound'
                        break
                    section_cursors.add(next_cursor)
                    section_cursor = next_cursor
            result['section_listing'] = {
                'advertised': section_expected, 'seen': len(sections), 'pages': section_pages,
                'cursors_consumed': len(section_cursors),
                'complete': section_stage is None and len(sections) == section_expected,
            }
            if section_stage:
                result['section_listing']['stopped_at'] = section_stage

            identities, feeds = set(), []
            feed_specs = [('BoardSectionPins', {'section_id': section.get('id'),
                            'currentFilter': -1, 'redux_normalize_feed': True}, section)
                          for section in sections]
            feed_specs.append(('BoardFeed', {}, None))
            for name, identity, section in feed_specs:
                feed_result = {'resource': name, 'section_id_present': bool(section),
                               'advertised_pins': section.get('pin_count') if section else None,
                               'pages': 0, 'unique_pins': 0}
                pins, cursors = set(), set()
                opts = dict(identity, board_id=board_id, board_url='/' + path + '/',
                            field_set_key='react_grid_pin', prepend=False)
                if section:
                    opts['section_id'] = section['id']
                stage = None
                while True:
                    try:
                        rows, paging = resource(name, opts)
                    except ProbeStop as error:
                        stage = str(error)
                        break
                    feed_result['pages'] += 1
                    if not isinstance(rows, list):
                        stage = name + '-shape'
                        break
                    for pin in rows:
                        if isinstance(pin, dict) and pin.get('type') == 'pin' and pin.get('id'):
                            pins.add(str(pin['id']))
                            identities.add(str(pin['id']))
                    cursor = paging.get('bookmark')
                    if not cursor or cursor == '-end-' or str(cursor).startswith('Y2JOb25lO'):
                        break
                    if cursor in cursors or feed_result['pages'] >= 20:
                        stage = name + '-pagination-stalled-or-bound'
                        break
                    cursors.add(cursor)
                    opts['bookmarks'] = [cursor]
                feed_result.update(unique_pins=len(pins), cursors_consumed=len(cursors),
                                   result='stopped' if stage else 'enumerated')
                if section and isinstance(section.get('pin_count'), int):
                    feed_result['counter_matches'] = len(pins) == section['pin_count']
                if stage:
                    feed_result['stopped_at'] = stage
                feeds.append(feed_result)
            result['feeds'] = feeds
            result['unique_board_pins'] = len(identities)
            result['board_counter_matches'] = isinstance(expected, int) and len(identities) == expected
            result['all_section_counters_match'] = all(
                f.get('counter_matches', True) for f in feeds if f['resource'] == 'BoardSectionPins')
            result['result'] = 'complete' if (
                result['section_listing']['complete'] and result['board_counter_matches'] and
                result['all_section_counters_match'] and all(f['result'] == 'enumerated' for f in feeds)
            ) else 'incomplete'
        except Exception as error:
            result['result'] = 'stopped'
            result['stopped_at'] = str(error)[:100] if isinstance(error, ProbeStop) else type(error).__name__
        print('::notice title=Phone Pinterest enumeration::' + json.dumps(result), flush=True)


if __name__ == '__main__':
    main()
