"""Credential-free, no-transfer comparison of Pinterest's public resource request shapes.

Compares the app and gallery-dl contracts with pinterest-dl's board-feed options on one
reported five-section board and one known-readable mixed board. It never retries a
challenge/rate-limit, downloads media, logs cookies, or prints response bodies/URLs with
query strings. A 404 is evidence about that request only, not a reason to bypass access.
"""
import http.cookiejar
import json
import re
import urllib.error
import urllib.parse
import urllib.request
import uuid

UA = ('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36')
ALLOWED_HOSTS = {'pin.it', 'pinterest.com', 'www.pinterest.com', 'api.pinterest.com'}
SAMPLES = (
    # User-provided public five-section board; diagnostics never transfer its media.
    ('user-public-five-section', 'https://pin.it/jEvDHcdap', 'jEvDHcdap'),
    ('five-section-control', 'https://pin.it/35bsZ6sJQ', '35bsZ6sJQ'),
    ('mixed-control', 'https://www.pinterest.com/Parhamofficial/cool-crafts/', '3SS11K4sJ'),
    # gallery-dl's own regression fixture for a public board with sections.
    ('section-control', 'https://www.pinterest.com/g1952849/stuff/', None),
)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


jar = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(NoRedirect(), urllib.request.HTTPCookieProcessor(jar))


def request(url, headers=None):
    req = urllib.request.Request(url, headers={
        'User-Agent': UA,
        'Accept': 'application/json, text/javascript, */*, q=0.01',
        **(headers or {}),
    })
    try:
        return opener.open(req, timeout=25)
    except urllib.error.HTTPError as exc:
        return exc


def safe_host_path(url):
    parts = urllib.parse.urlsplit(url)
    if parts.scheme != 'https' or parts.hostname not in ALLOWED_HOSTS or parts.port not in (None, 443) or parts.username or parts.password:
        raise ValueError('redirect-host-rejected')
    return parts


def page_board_signals(pws, username, slug):
    """Inspect only board identity/count fields from server-rendered public page data."""
    if not isinstance(pws, (dict, list)):
        return {'root_keys': [], 'exact_slug_nodes': 0, 'exact_owner_slug_nodes': 0,
                'nodes_with_pin_count': 0, 'nodes_with_section_count': 0}
    root_keys = sorted(key for key in pws if isinstance(key, str)) if isinstance(pws, dict) else []
    stack = [pws]
    visited = 0
    exact_slug = 0
    exact_owner_slug = 0
    with_pin_count = 0
    with_section_count = 0
    while stack and visited < 100_000:
        value = stack.pop()
        visited += 1
        if isinstance(value, dict):
            node_slug = value.get('slug')
            node_owner = value.get('username') or value.get('owner_username')
            if isinstance(node_slug, str) and node_slug.casefold() == slug.casefold():
                exact_slug += 1
                if isinstance(node_owner, str) and node_owner.casefold() == username.casefold():
                    exact_owner_slug += 1
                    if isinstance(value.get('pin_count'), int):
                        with_pin_count += 1
                    if isinstance(value.get('section_count'), int):
                        with_section_count += 1
            stack.extend(child for child in value.values() if isinstance(child, (dict, list)))
        elif isinstance(value, list):
            stack.extend(child for child in value if isinstance(child, (dict, list)))
    return {'root_keys': root_keys[:80], 'exact_slug_nodes': exact_slug,
            'exact_owner_slug_nodes': exact_owner_slug,
            'nodes_with_pin_count': with_pin_count,
            'nodes_with_section_count': with_section_count,
            'node_scan_limit_hit': bool(stack)}


def resolve_board(start):
    url = start
    for _ in range(6):
        with request(url, {'Referer': 'https://www.pinterest.com/'}) as response:
            if response.code in (301, 302, 303, 307, 308):
                target = urllib.parse.urljoin(url, response.headers.get('Location', ''))
                safe_host_path(target)
                url = target
                continue
            if response.code == 429:
                return {'stopped': 'rate-limited-before-board-page'}
            if response.code >= 400:
                return {'stopped': f'board-page-http-{response.code}'}
            raw = response.read(8_000_001)
            if len(raw) > 8_000_000:
                return {'stopped': 'board-page-size-limit'}
            path = urllib.parse.unquote(urllib.parse.urlsplit(url).path).strip('/')
            pieces = path.split('/')
            if len(pieces) < 2:
                return {'stopped': 'resolved-url-not-board-path'}
            html = raw.decode('utf-8', 'replace')
            match = re.search(
                r'''<script\b[^>]*\bid=["']__PWS_DATA__["'][^>]*>(.*?)</script>''',
                html, re.S)
            pws = None
            version = None
            if match:
                try:
                    pws = json.loads(match.group(1))
                    version = pws.get('appVersion')
                except (ValueError, AttributeError):
                    pass
            canonical = re.search(
                r'''<link\b[^>]*rel=["']canonical["'][^>]*href=["']([^"']+)''', html, re.I)
            canonical_path = None
            if canonical:
                try:
                    canonical_path = urllib.parse.urlsplit(canonical.group(1)).path
                except ValueError:
                    pass
            page_info = {
                'http': response.code,
                'title_present': bool(re.search(r'<title\b[^>]*>[^<]+</title>', html, re.I)),
                'og_title_present': bool(re.search(r'''<meta\b[^>]*property=["']og:title["']''', html, re.I)),
                'canonical_matches_resolved_path': canonical_path is None or canonical_path.rstrip('/') == ('/' + '/'.join(pieces[:2])),
                'pws_data_present': pws is not None,
                'pws_board_signals': page_board_signals(pws, pieces[0], pieces[1]),
            }
            return {'path': '/' + '/'.join(pieces[:2]) + '/',
                    'username': pieces[0], 'slug': pieces[1], 'page_info': page_info,
                    'app_version': version if isinstance(version, str) and re.fullmatch(r'[A-Za-z0-9._-]{1,100}', version) else None}
    return {'stopped': 'short-link-redirect-limit'}



def shortener_redirect(short_code):
    """Read one official Pinterest URL-shortener response without following arbitrary hosts."""
    url = f'https://api.pinterest.com/url_shortener/{short_code}/redirect/'
    with request(url, {'Referer': 'https://www.pinterest.com/'}) as response:
        result = {'http': response.code}
        if response.code == 429:
            result['stopped'] = 'rate-limited-no-retry'
            return result
        location = response.headers.get('Location')
        if location and response.code in (301, 302, 303, 307, 308):
            target = urllib.parse.urljoin(url, location)
            parts = safe_host_path(target)
            result.update(redirect_host=parts.hostname, redirect_path=parts.path, _target=target)
        elif response.code >= 400:
            result['stopped'] = 'shortener-http-refusal'
        else:
            result['result'] = 'no-http-redirect'
        return result

def csrf_token():
    for cookie in jar:
        if cookie.name == 'csrftoken' and cookie.domain.lstrip('.').endswith('pinterest.com'):
            return cookie.value
    # Same anonymous public-client bootstrap behavior as the app/gallery-dl; never an account token.
    token = uuid.uuid4().hex
    jar.set_cookie(http.cookiejar.Cookie(
        version=0, name='csrftoken', value=token, port=None, port_specified=False,
        domain='.pinterest.com', domain_specified=True, domain_initial_dot=True,
        path='/', path_specified=True, secure=True, expires=None, discard=True,
        comment=None, comment_url=None, rest={}, rfc2109=False))
    return token


def board_resource(sample, contract):
    path = sample['path']
    options = {'username': sample['username'], 'slug': sample['slug'], 'field_set_key': 'detailed'}
    if contract == 'app-current':
        source_url = path
        data = {'options': options, 'context': {}}
        handler = 'www/[username]/[slug].js'
        version = sample['app_version'] or 'a89153f'
    else:
        # Public gallery-dl BoardResource contract: source_url="", options only,
        # and its documented PWS handler. No private session or alternate host.
        source_url = ''
        data = {'options': options}
        handler = 'www/[username].js'
        version = 'a89153f'
    query = urllib.parse.urlencode({
        'source_url': source_url,
        'data': json.dumps(data, separators=(',', ':')),
    })
    endpoint = 'https://www.pinterest.com/resource/BoardResource/get/?' + query
    headers = {
        'Referer': 'https://www.pinterest.com' + path,
        'X-Requested-With': 'XMLHttpRequest',
        'X-Pinterest-AppState': 'active',
        'X-Pinterest-PWS-Handler': handler,
        'X-App-Version': version,
        'X-CSRFToken': csrf_token(),
    }
    with request(endpoint, headers) as response:
        result = {'contract': contract, 'http': response.code}
        if response.code == 429:
            result['stopped'] = 'rate-limited-no-retry'
            return result
        if response.code >= 400:
            result['stopped'] = 'http-refusal'
            return result
        raw = response.read(4_000_001)
        if len(raw) > 4_000_000:
            result['stopped'] = 'response-size-limit'
            return result
        try:
            root = json.loads(raw)
        except ValueError:
            result['stopped'] = 'non-json-response'
            return result
        envelope = root.get('resource_response') if isinstance(root, dict) else None
        if not isinstance(envelope, dict):
            result['stopped'] = 'resource-envelope-missing'
            return result
        error = envelope.get('error')
        if isinstance(error, dict):
            result['stopped'] = 'resource-error'
            result['resource_http'] = error.get('http_status') if isinstance(error.get('http_status'), int) else None
            return result
        board = envelope.get('data')
        if not isinstance(board, dict):
            result['stopped'] = 'board-data-missing'
            return result
        board_id = str(board.get('id', ''))
        section_count = board.get('section_count')
        result.update(
            board_id_present=bool(re.fullmatch(r'\d+', board_id)),
            pin_count=board.get('pin_count') if isinstance(board.get('pin_count'), int) else None,
            section_count=section_count if isinstance(section_count, int) else None,
            secret=board.get('is_secret') if isinstance(board.get('is_secret'), bool) else None,
            result='board-metadata-returned',
            # Keep IDs transient for the bounded control-feed comparison; main() strips them.
            _board_id=board_id if re.fullmatch(r'\d+', board_id) else None,
            _section_count=section_count if isinstance(section_count, int) else None,
        )
        return result


def _resource_page(sample, name, options, contract):
    """Issue one no-transfer BoardFeed/Sections request and report only shape/counts."""
    board_path = '/' + sample['username'] + '/' + sample['slug'] + '/'
    app_contract = contract == 'app-current'
    pinterest_contract = contract == 'pinterest-dl-options'
    if app_contract and name == 'Board':
        source_url = board_path
    elif app_contract and name == 'BoardFeed' and options.get('board_url') == board_path:
        source_url = board_path
    elif app_contract and name == 'BoardSectionPins':
        source_url = f"/board/section/{options.get('section_id', '')}/"
    elif app_contract:
        source_url = '/'
    elif pinterest_contract and name == 'BoardFeed':
        source_url = board_path
    elif pinterest_contract and name == 'BoardSectionPins':
        source_url = f"/board/section/{options.get('section_id', '')}/"
    elif pinterest_contract:
        source_url = '/'
    else:
        source_url = ''
    payload = {'options': options}
    if app_contract or pinterest_contract:
        payload['context'] = {}
    query = urllib.parse.urlencode({
        'source_url': source_url,
        'data': json.dumps(payload, separators=(',', ':')),
    })
    endpoint = f'https://www.pinterest.com/resource/{name}Resource/get/?{query}'
    headers = {
        'Referer': 'https://www.pinterest.com' + (source_url or '/'),
        'X-Requested-With': 'XMLHttpRequest',
        'X-Pinterest-AppState': 'active',
        'X-Pinterest-PWS-Handler': ('www/[username]/[slug].js' if app_contract and name == 'Board' else
                                    'www/pin/[id].js' if app_contract or pinterest_contract else
                                    'www/[username].js'),
        'X-App-Version': sample['app_version'] or 'a89153f' if app_contract else 'a89153f',
        'X-CSRFToken': csrf_token(),
    }
    with request(endpoint, headers) as response:
        report = {'http': response.code}
        if response.code == 429:
            report['stopped'] = 'rate-limited-no-retry'
            return report, None, None
        if response.code >= 400:
            report['stopped'] = 'http-refusal'
            return report, None, None
        raw = response.read(4_000_001)
        if len(raw) > 4_000_000:
            report['stopped'] = 'response-size-limit'
            return report, None, None
    try:
        root = json.loads(raw)
        envelope = root.get('resource_response') or {}
        if envelope.get('error'):
            report['stopped'] = 'resource-error'
            report['resource_http'] = envelope['error'].get('http_status')
            return report, None, None
        data = envelope.get('data')
        rows = data.get('results') if isinstance(data, dict) else data
        if not isinstance(rows, list):
            report['stopped'] = 'unexpected-data-shape'
            return report, None, None
        resource_options = ((root.get('resource') or {}).get('options') or {})
        bookmarks = resource_options.get('bookmarks') or envelope.get('bookmarks') or []
        if isinstance(bookmarks, str):
            bookmarks = [bookmarks]
        if not isinstance(bookmarks, list):
            bookmarks = []
        single_bookmark = envelope.get('bookmark')
        if isinstance(single_bookmark, str):
            bookmarks.append(single_bookmark)
        bookmarks = list(dict.fromkeys(value for value in bookmarks if isinstance(value, str)))
        pins = [row for row in rows if isinstance(row, dict) and row.get('type') == 'pin']
        pin_ids = [str(row.get('id')) for row in pins if row.get('id') is not None]
        report.update(result='page-returned', rows=len(rows), pin_rows=len(pins),
                      unique_pin_ids=len(set(pin_ids)), duplicate_pin_ids=len(pin_ids) - len(set(pin_ids)),
                      next_cursor=bool(bookmarks and not any(value == '-end-' or
                                       value.startswith('Y2JOb25lO') for value in bookmarks)))
        return report, rows, bookmarks
    except (ValueError, TypeError, AttributeError):
        report['stopped'] = 'invalid-resource-response'
        return report, None, None


def pagination_contract_probe(sample, board_id):
    """Compare the app and gallery-dl contracts for a bounded first page only."""
    board_url = '/' + sample['username'] + '/' + sample['slug'] + '/'
    output = {}
    for contract in ('app-current', 'public-gallery-dl', 'pinterest-dl-options'):
        app_contract = contract == 'app-current'
        pinterest_contract = contract == 'pinterest-dl-options'
        board_options = {'board_id': board_id, 'field_set_key': 'react_grid_pin', 'prepend': False}
        sections_options = {'board_id': board_id}
        if app_contract:
            board_options.update(board_url=board_url, page_size=50, bookmarks=[],
                                 currentFilter=-1, filter_section_pins=True, sort='default',
                                 layout='default', redux_normalize_feed=True)
            sections_options.update(page_size=50, bookmarks=[], redux_normalize_feed=True)
        elif pinterest_contract:
            board_options.update(board_url=board_url, page_size=50, bookmarks=None,
                                 currentFilter=-1, filter_section_pins=True, sort='default',
                                 layout='default', redux_normalize_feed=True)
        else:
            board_options['bookmarks'] = None
        board_feed, _, _ = _resource_page(sample, 'BoardFeed', board_options, contract)
        sections, section_rows, _ = _resource_page(sample, 'BoardSections', sections_options, contract)
        if section_rows is not None:
            sections['section_pin_counts'] = [row.get('pin_count') for row in section_rows
                                              if isinstance(row, dict) and isinstance(row.get('pin_count'), int)]
        entry = {'BoardFeed': board_feed, 'BoardSections': sections}
        if board_feed.get('stopped') == 'rate-limited-no-retry' or sections.get('stopped') == 'rate-limited-no-retry':
            output[contract] = entry
            return output
        section_id = None
        if section_rows:
            first = section_rows[0]
            if isinstance(first, dict) and re.fullmatch(r'\d+', str(first.get('id', ''))):
                section_id = str(first['id'])
        if section_id:
            section_options = {'section_id': section_id}
            if app_contract:
                section_options.update(field_set_key='react_grid_pin',
                                       redux_normalize_feed=True)
            elif pinterest_contract:
                section_options.update(page_size=50, bookmarks=None,
                                       field_set_key='react_grid_pin', redux_normalize_feed=True)
            section_pins, _, _ = _resource_page(sample, 'BoardSectionPins', section_options, contract)
            entry['BoardSectionPins'] = section_pins
        else:
            entry['BoardSectionPins'] = {'result': 'no-section-id-to-test'}
        output[contract] = entry
    return output


def full_listing_probe(sample, board_id, expected_pins, expected_sections, contract):
    """Enumerate IDs only, with bounded cursor traversal and no media downloads."""
    board_path = '/' + sample['username'] + '/' + sample['slug'] + '/'
    app_contract = contract == 'app-current'
    pinterest_contract = contract == 'pinterest-dl-options'

    def walk(name, base_options):
        ids = set()
        image_keys = []
        story_pin_data_ids = set()
        cursors = set()
        pages = 0
        duplicate_rows = 0
        identifier_field_shapes = {}
        cursor = None
        bookmark_window = []
        while pages < 30:
            options = dict(base_options)
            if app_contract:
                options['bookmarks'] = list(bookmark_window)
            elif cursor is not None:
                options['bookmarks'] = [cursor]
            page, rows, bookmark = _resource_page(sample, name, options, contract)
            pages += 1
            if page.get('stopped'):
                return {'stopped': page['stopped'], 'pages': pages, '_image_keys': image_keys,
                        'identifier_field_shapes': identifier_field_shapes,
                        '_story_pin_data_ids': sorted(story_pin_data_ids)}, ids
            for row in rows or []:
                if not isinstance(row, dict) or row.get('type') != 'pin':
                    continue
                for field, value in row.items():
                    if not isinstance(field, str) or not re.fullmatch(r'[A-Za-z][A-Za-z0-9_]{0,39}', field) or 'id' not in field.casefold():
                        continue
                    if isinstance(value, int):
                        value_kind = 'integer'
                    elif isinstance(value, str) and re.fullmatch(r'\d{1,32}', value):
                        value_kind = 'numeric_string'
                    elif isinstance(value, str):
                        value_kind = 'opaque_string'
                    elif value is None:
                        value_kind = 'null'
                    else:
                        value_kind = 'non_scalar'
                    kinds = identifier_field_shapes.setdefault(field, {})
                    kinds[value_kind] = kinds.get(value_kind, 0) + 1
                story_id = row.get('story_pin_data_id')
                if isinstance(story_id, (str, int)) and re.fullmatch(r'\d{1,32}', str(story_id)):
                    story_pin_data_ids.add(str(story_id))
                pin_id = str(row.get('id', ''))
                if not pin_id:
                    continue
                key = image_key(row)
                if key is not None:
                    image_keys.append(key)
                if pin_id in ids:
                    duplicate_rows += 1
                ids.add(pin_id)
            returned = bookmark if isinstance(bookmark, list) else [bookmark] if bookmark else []
            if not returned or any(value == '-end-' or str(value).startswith('Y2JOb25lO')
                                   for value in returned):
                return {'pages': pages, 'duplicates': duplicate_rows, '_image_keys': image_keys,
                        'identifier_field_shapes': identifier_field_shapes,
                        '_story_pin_data_ids': sorted(story_pin_data_ids)}, ids
            fresh = [value for value in returned if value not in cursors]
            if not fresh:
                return {'stopped': 'cursor-repeated', 'pages': pages,
                        'duplicates': duplicate_rows,
                        'identifier_field_shapes': identifier_field_shapes,
                        '_story_pin_data_ids': sorted(story_pin_data_ids)}, ids
            cursors.update(fresh)
            if app_contract:
                bookmark_window = (bookmark_window + fresh)[-3:]
            else:
                cursor = fresh[-1]
        return {'stopped': 'page-limit-hit', 'pages': pages,
                'duplicates': duplicate_rows, '_image_keys': image_keys,
                        'identifier_field_shapes': identifier_field_shapes,
                        '_story_pin_data_ids': sorted(story_pin_data_ids)}, ids

    section_options = {'board_id': board_id}
    if app_contract:
        section_options.update(page_size=50, bookmarks=[], redux_normalize_feed=True)
    sections = []
    section_cursors = set()
    section_pages = 0
    section_cursor = None
    section_bookmark_window = []
    section_stop = None
    while section_pages < 30:
        options = dict(section_options)
        if app_contract:
            options['bookmarks'] = list(section_bookmark_window)
        elif section_cursor is not None:
            options['bookmarks'] = [section_cursor]
        page, rows, bookmark = _resource_page(sample, 'BoardSections', options, contract)
        section_pages += 1
        if page.get('stopped'):
            section_stop = page['stopped']
            break
        for row in rows or []:
            if isinstance(row, dict) and re.fullmatch(r'\d+', str(row.get('id', ''))):
                section_id = str(row['id'])
                if all(existing['id'] != section_id for existing in sections):
                    sections.append({'id': section_id, 'pin_count': row.get('pin_count')
                                     if isinstance(row.get('pin_count'), int) else None})
        returned = bookmark if isinstance(bookmark, list) else [bookmark] if bookmark else []
        if not returned or any(value == '-end-' or str(value).startswith('Y2JOb25lO')
                               for value in returned):
            break
        fresh = [value for value in returned if value not in section_cursors]
        if not fresh:
            section_stop = 'cursor-repeated'
            break
        section_cursors.update(fresh)
        if app_contract:
            section_bookmark_window = (section_bookmark_window + fresh)[-3:]
        else:
            section_cursor = fresh[-1]
    else:
        section_stop = 'page-limit-hit'

    base_feed = {'board_id': board_id, 'field_set_key': 'react_grid_pin', 'prepend': False}
    if app_contract:
        base_feed.update(board_url=board_path, page_size=50, bookmarks=[],
                         currentFilter=-1, filter_section_pins=True, sort='default',
                         layout='default', redux_normalize_feed=True)
    elif pinterest_contract:
        base_feed.update(board_url=board_path, page_size=50, bookmarks=None,
                         currentFilter=-1, filter_section_pins=True, sort='default',
                         layout='default', redux_normalize_feed=True)
    else:
        base_feed['bookmarks'] = None
    board_result, board_ids = walk('BoardFeed', base_feed)
    board_image_keys = board_result.pop('_image_keys', [])
    board_story_pin_data_ids = board_result.pop('_story_pin_data_ids', [])
    section_results = []
    all_ids = set(board_ids)
    for section in sections:
        section_feed = {'section_id': section['id']}
        if app_contract:
            section_feed.update(page_size=50, bookmarks=[],
                                field_set_key='react_grid_pin', redux_normalize_feed=True)
        elif pinterest_contract:
            section_feed.update(page_size=50, bookmarks=None,
                                field_set_key='react_grid_pin', redux_normalize_feed=True)
        stats, section_ids = walk('BoardSectionPins', section_feed)
        stats.pop('_story_pin_data_ids', None)
        all_ids.update(section_ids)
        section_results.append({
            'expected': section['pin_count'], 'seen': len(section_ids),
            'matches': section['pin_count'] == len(section_ids)
                       if section['pin_count'] is not None else None,
            **stats,
        })
    section_expected_total = sum(section['pin_count'] for section in sections
                                 if isinstance(section.get('pin_count'), int))
    advertised_feed_total = expected_pins + section_expected_total if isinstance(expected_pins, int) else None
    individual_feeds_match = (board_result.get('stopped') is None and
                              board_result.get('duplicates') == 0 and
                              len(board_ids) == expected_pins and
                              all(row.get('matches') is True for row in section_results))
    return {
        'expected_pins': expected_pins, 'expected_sections': expected_sections,
        'advertised_section_pin_total': section_expected_total,
        'advertised_board_plus_sections': advertised_feed_total,
        'sections_seen': len(sections), 'sections_pages': section_pages,
        'section_stopped': section_stop, 'board_feed': board_result,
        'board_feed_unique_ids': len(board_ids), 'section_feeds': section_results,
        'union_unique_ids': len(all_ids),
        'board_count_matches_union': len(all_ids) == expected_pins if expected_pins is not None else None,
        'advertised_feeds_each_match': individual_feeds_match,
        'union_matches_advertised_feed_total': len(all_ids) == advertised_feed_total
            if advertised_feed_total is not None else None,
        'section_count_matches': len(sections) == expected_sections if expected_sections is not None else None,
        # Private transient set for comparing independent public widget and BoardFeed identities.
        # main() removes this before producing any CI annotation.
        '_board_pin_ids': sorted(board_ids),
        '_board_image_keys': sorted(board_image_keys),
        '_board_story_pin_data_ids': board_story_pin_data_ids,
    }


def pin_id_shape_summary(pin_ids):
    ids = [str(pin_id) for pin_id in pin_ids if pin_id]
    lengths = [len(pin_id) for pin_id in ids]
    return {
        'total': len(ids),
        'numeric': sum(bool(re.fullmatch(r'\d{1,32}', pin_id)) for pin_id in ids),
        'e1_prefixed': sum(pin_id.startswith('e1_') for pin_id in ids),
        'numeric_delimited': sum(bool(re.fullmatch(r'[0-9_-]{1,64}', pin_id)) and
                                 not re.fullmatch(r'\d{1,32}', pin_id) for pin_id in ids),
        'alphanumeric': sum(bool(re.fullmatch(r'[A-Za-z0-9_-]{1,64}', pin_id)) and
                            not re.fullmatch(r'[0-9_-]{1,64}', pin_id) for pin_id in ids),
        'other': sum(not re.fullmatch(r'[A-Za-z0-9_-]{1,64}', pin_id) for pin_id in ids),
        'min_length': min(lengths) if lengths else None,
        'max_length': max(lengths) if lengths else None,
    }


def identity_crosscheck(feed_ids, widget_ids):
    feed = set(feed_ids)
    widget = set(widget_ids)
    return {
        'board_feed_unique': len(feed),
        'widget_unique': len(widget),
        'shared': len(feed & widget),
        'widget_only': len(widget - feed),
        'feed_only': len(feed - widget),
        'same_identity_set': feed == widget,
    }


def image_key(pin):
    images = pin.get('images') if isinstance(pin, dict) else None
    if not isinstance(images, dict):
        return None
    for rendition in images.values():
        if not isinstance(rendition, dict):
            continue
        parts = urllib.parse.urlsplit(str(rendition.get('url') or ''))
        host = (parts.hostname or '').lower().rstrip('.')
        if (parts.scheme == 'https' and (host == 'pinimg.com' or host.endswith('.pinimg.com'))):
            key = parts.path.rsplit('/', 1)[-1].rsplit('.', 1)[0]
            if key and re.fullmatch(r'[A-Za-z0-9_-]{1,160}', key):
                return key
    return None


def image_key_crosscheck(feed_keys, widget_keys):
    from collections import Counter
    feed = Counter(feed_keys)
    widget = Counter(widget_keys)
    shared = sum((feed & widget).values())
    return {
        'board_feed_image_keys': sum(feed.values()),
        'widget_image_keys': sum(widget.values()),
        'shared_image_occurrences': shared,
        'feed_only_image_occurrences': sum((feed - widget).values()),
        'widget_only_image_occurrences': sum((widget - feed).values()),
        'same_image_multiset': feed == widget,
    }


def unmatched_widget_rows(feed_keys, pins):
    from collections import Counter
    available = Counter(feed_keys)
    unmatched = []
    for pin in pins:
        key = image_key(pin)
        if key is None:
            continue
        if available[key] > 0:
            available[key] -= 1
        else:
            unmatched.append(pin)
    return unmatched


def unmatched_widget_metadata(feed_keys, pins, expected_board_id, expected_path):
    unmatched = []
    for pin in unmatched_widget_rows(feed_keys, pins):
        board = pin.get('board') if isinstance(pin.get('board'), dict) else {}
        board_id = str(board.get('id') or '')
        board_path = urllib.parse.urlsplit(str(board.get('url') or '')).path.rstrip('/')
        story = pin.get('story_pin_data') if isinstance(pin.get('story_pin_data'), dict) else {}
        pages = story.get('pages') if isinstance(story.get('pages'), list) else []
        images = pin.get('images') if isinstance(pin.get('images'), dict) else {}
        pin_type = str(pin.get('type') or 'missing')
        if not re.fullmatch(r'[A-Za-z0-9_-]{1,32}', pin_type):
            pin_type = 'other'
        unmatched.append({
            'type': pin_type,
            'board_id_match': board_id == expected_board_id if board_id else None,
            'board_path_match': board_path.casefold() == expected_path.rstrip('/').casefold() if board_path else None,
            'has_image': bool(images),
            'image_renditions': len(images),
            'is_video': bool(pin.get('is_video')),
            'story_pages': len(pages),
            'has_embed': bool(pin.get('embed')),
            'has_link': bool(pin.get('link')),
        })
    return unmatched


def widget_probe(sample, feed_image_keys=None):
    """Check the logged-out Pinterest embed endpoint using only identity/count fields."""
    path = f"{sample['username']}/{sample['slug']}"
    endpoint = f"https://widgets.pinterest.com/v3/pidgets/boards/{path}/pins/"
    with request(endpoint, {'Referer': 'https://www.pinterest.com' + sample['path']}) as response:
        result = {'http': response.code}
        if response.code == 429:
            result['stopped'] = 'rate-limited-no-retry'
            return result
        if response.code >= 400:
            result['stopped'] = f'widget-http-{response.code}'
            return result
        raw = response.read(4_000_001)
        if len(raw) > 4_000_000:
            result['stopped'] = 'widget-response-size-limit'
            return result
    try:
        root = json.loads(raw)
    except ValueError:
        result['stopped'] = 'widget-non-json-response'
        return result
    data = root.get('data') if isinstance(root, dict) else None
    if not isinstance(data, dict):
        result['stopped'] = 'widget-data-missing'
        return result
    board = data.get('board') if isinstance(data.get('board'), dict) else {}
    pins = data.get('pins') if isinstance(data.get('pins'), list) else []
    board_url = urllib.parse.urlsplit(str(board.get('url') or '')).path.rstrip('/')
    result.update(
        board_id_present=bool(re.fullmatch(r'\d+', str(board.get('id', '')))),
        board_path_matches=board_url.casefold() == sample['path'].rstrip('/').casefold(),
        pin_count=board.get('pin_count') if isinstance(board.get('pin_count'), int) else None,
        section_count=board.get('section_count') if isinstance(board.get('section_count'), int) else None,
        pins_returned=len(pins),
        numeric_pin_ids=sum(1 for pin in pins if isinstance(pin, dict) and re.fullmatch(r'\d+', str(pin.get('id', '')))),
        unique_pin_ids=len({str(pin.get('id')) for pin in pins if isinstance(pin, dict) and re.fullmatch(r'\d+', str(pin.get('id', '')))}),
        duplicate_pin_rows=sum(1 for pin in pins if isinstance(pin, dict) and re.fullmatch(r'\d+', str(pin.get('id', '')))) -
                            len({str(pin.get('id')) for pin in pins if isinstance(pin, dict) and re.fullmatch(r'\d+', str(pin.get('id', '')))}),
        result='widget-metadata-returned',
        # Keep IDs transient for exact cross-listing only; main() strips this field.
        _pin_ids=sorted({str(pin.get('id')) for pin in pins if isinstance(pin, dict)
                         and re.fullmatch(r'[A-Za-z0-9_-]{1,64}', str(pin.get('id', '')))}),
        _image_keys=sorted(key for pin in pins if (key := image_key(pin)) is not None),
    )
    if feed_image_keys:
        result['_unmatched_metadata'] = unmatched_widget_metadata(
            feed_image_keys, pins, str(board.get('id') or ''), sample['path'])
        result['_unmatched_pin_ids'] = [str(pin.get('id')) for pin in
            unmatched_widget_rows(feed_image_keys, pins)
            if isinstance(pin, dict) and re.fullmatch(r'\d{1,32}', str(pin.get('id', '')))]
    return result


def parse_rss_summary(raw, feed_ids, widget_ids, feed_image_keys, widget_image_keys):
    import html
    import xml.etree.ElementTree as ET
    if len(raw) > 4_000_000 or re.search(rb'<!\s*(?:DOCTYPE|ENTITY)', raw, re.IGNORECASE):
        return {'stopped': 'unsafe-rss-response'}, []
    try:
        root = ET.fromstring(raw)
    except ET.ParseError:
        return {'stopped': 'invalid-rss-xml'}, []
    if root.tag != 'rss':
        return {'stopped': 'not-rss'}, []
    channels = root.findall('./channel')
    if len(channels) != 1:
        return {'stopped': 'invalid-rss-channel-count'}, []
    items = channels[0].findall('./item')
    pin_ids = []
    image_keys = []
    valid_photo_items = 0
    link_kinds = {}
    other_path_shapes = {}
    numeric_slug_pin_ids = []
    items_without_photo = 0
    for item in items:
        link = html.unescape(item.findtext('link', '') or '')
        parsed = urllib.parse.urlsplit(link)
        match = re.fullmatch(r'/pin/([0-9]+|e1_[A-Za-z0-9_-]{16,256})/?', parsed.path)
        valid_pinterest_host = (parsed.scheme == 'https' and
                                parsed.hostname in {'www.pinterest.com', 'pinterest.com'} and
                                not parsed.username and not parsed.password and parsed.port in (None, 443))
        if valid_pinterest_host and match:
            pin_id = match.group(1)
            pin_ids.append(pin_id)
            link_kind = 'e1_pin' if pin_id.startswith('e1_') else 'numeric_pin'
        elif valid_pinterest_host:
            link_kind = 'other_pinterest_path'
            slug_match = re.fullmatch(r'/pin/[A-Za-z0-9_-]{1,160}--([0-9]{1,32})/?', parsed.path)
            if slug_match:
                numeric_slug_pin_ids.append(slug_match.group(1))
            shape = []
            for segment in parsed.path.strip('/').split('/') if parsed.path.strip('/') else []:
                if segment in ('pin', 'sent'):
                    shape.append(segment)
                elif segment.isdigit():
                    shape.append('numeric')
                elif re.fullmatch(r'e1_[A-Za-z0-9_-]{16,256}', segment):
                    shape.append('opaque-e1')
                else:
                    shape.append('opaque-other')
            path_shape = '/' + '/'.join(shape)
            other_path_shapes[path_shape] = other_path_shapes.get(path_shape, 0) + 1
        else:
            link_kind = 'external_or_missing'
        link_kinds[link_kind] = link_kinds.get(link_kind, 0) + 1
        description = item.findtext('description', '') or ''
        for _ in range(3):
            description = html.unescape(description)
        image_urls = re.findall(r"""<img\b[^>]*\bsrc\s*=\s*['"]([^'"]+)['"]""", description, re.IGNORECASE)
        keys = [image_key({'images': {'orig': {'url': url}}}) for url in image_urls]
        keys = [key for key in keys if key is not None]
        if keys:
            valid_photo_items += 1
            image_keys.extend(keys)
        else:
            items_without_photo += 1
    rss_pins = set(pin_ids)
    rss_images = set(image_keys)
    return {
        'listed_items': len(items), 'valid_pin_links': len(pin_ids),
        'unique_pin_links': len(rss_pins), 'photo_items': valid_photo_items,
        'items_without_photo': items_without_photo, 'link_kinds': link_kinds,
        'other_pinterest_path_shapes': other_path_shapes,
        'numeric_slug_pin_items': len(numeric_slug_pin_ids),
        'unique_photo_image_keys': len(rss_images),
        'feed_pin_id_overlap': len(rss_pins & set(feed_ids)),
        'widget_pin_id_overlap': len(rss_pins & set(widget_ids)),
        'feed_image_key_overlap': len(rss_images & set(feed_image_keys)),
        'widget_image_key_overlap': len(rss_images & set(widget_image_keys)),
    }, numeric_slug_pin_ids


def pinterest_rss_probe(sample, board_id, feed_ids, widget_ids, feed_image_keys, widget_image_keys):
    url = f"https://www.pinterest.com/{sample['username']}/{sample['slug']}.rss"
    headers = {'Accept': 'application/rss+xml, application/xml, text/xml, */*',
               'Referer': 'https://www.pinterest.com' + sample['path']}
    with request(url, headers) as response:
        if response.code == 429:
            return {'http': response.code, 'stopped': 'rate-limited-no-retry'}
        if response.code >= 400:
            return {'http': response.code, 'stopped': 'http-refusal'}
        raw = response.read(4_000_001)
        if len(raw) > 4_000_000:
            return {'http': response.code, 'stopped': 'response-size-limit'}
    summary, numeric_slug_pin_ids = parse_rss_summary(
        raw, feed_ids, widget_ids, feed_image_keys, widget_image_keys)
    if summary.get('stopped'):
        return {'http': 200, **summary}
    detail_checks = []
    for pin_id in numeric_slug_pin_ids[:5]:
        check = pin_detail_probe(sample, pin_id, board_id, contract='public-gallery-dl')
        detail_checks.append(check)
        if check.get('stopped') == 'rate-limited-no-retry':
            break
    result = {'http': 200, **summary,
              'unsupported_rss_item_detail_checks': detail_checks}
    if any(check.get('stopped') == 'rate-limited-no-retry' for check in detail_checks):
        result['stopped'] = 'rate-limited-no-retry'
    return result


def pin_detail_probe(sample, pin_id, expected_board_id, contract='app-current'):
    """Check public PinResource metadata for one transient numeric pin ID."""
    app_contract = contract == 'app-current'
    if not re.fullmatch(r'\d{1,32}', str(pin_id)):
        return {'result': 'invalid-pin-id'}
    source_url = f"/pin/{pin_id}/" if app_contract else ''
    payload = {'options': {'id': str(pin_id), 'field_set_key': 'detailed'}}
    if app_contract:
        payload['context'] = {}
    query = urllib.parse.urlencode({
        'source_url': source_url,
        'data': json.dumps(payload, separators=(',', ':')),
    })
    endpoint = f"https://www.pinterest.com/resource/PinResource/get/?{query}"
    headers = {
        'Referer': 'https://www.pinterest.com' + (source_url or '/'),
        'X-Requested-With': 'XMLHttpRequest',
        'X-Pinterest-AppState': 'active',
        'X-Pinterest-PWS-Handler': 'www/pin/[id].js' if app_contract else 'www/[username].js',
        'X-App-Version': (sample['app_version'] or 'a89153f') if app_contract else 'a89153f',
        'X-CSRFToken': csrf_token(),
    }
    with request(endpoint, headers) as response:
        status = response.code
        if status == 429:
            return {'http': status, 'stopped': 'rate-limited-no-retry'}
        if status >= 400:
            return {'http': status, 'stopped': 'http-refusal'}
        raw = response.read(1_000_001)
        if len(raw) > 1_000_000:
            return {'http': status, 'stopped': 'response-size-limit'}
    try:
        root = json.loads(raw)
        envelope = root.get('resource_response') or {}
        pin = envelope.get('data')
        if envelope.get('error') or not isinstance(pin, dict):
            return {'http': status, 'result': 'pin-detail-unavailable'}
        board = pin.get('board') if isinstance(pin.get('board'), dict) else {}
        board_id = str(board.get('id') or pin.get('board_id') or '')
        board_url = urllib.parse.urlsplit(str(board.get('url') or '')).path.rstrip('/')
        images = pin.get('images') if isinstance(pin.get('images'), dict) else {}
        pin_type = str(pin.get('type') or 'missing')
        if not re.fullmatch(r'[A-Za-z0-9_-]{1,32}', pin_type):
            pin_type = 'other'
        returned_id = str(pin.get('id') or '')
        return {
            'http': status, 'result': 'pin-detail-returned',
            'id_matches_request': returned_id == str(pin_id) if returned_id else None,
            'board_id_match': board_id == expected_board_id if board_id else None,
            'board_path_match': board_url.casefold() == sample['path'].rstrip('/').casefold() if board_url else None,
            'type': pin_type, 'image_renditions': len(images),
            'is_video': bool(pin.get('is_video')),
        }
    except (ValueError, TypeError, AttributeError):
        return {'result': 'invalid-pin-detail-response'}


def boards_resource(username, wanted_slug, app_version):
    """Check Pinterest's normal owner BoardsResource listing for the exact slug.

    This is not a substitute pin feed: only an exact username+slug match can be used
    as evidence that the BoardResource lookup shape, rather than the board itself,
    caused the miss. Page limits and refusal are reported explicitly.
    """
    options = {
        'sort': 'last_pinned_to', 'field_set_key': 'profile_grid_item',
        'filter_stories': False, 'username': username, 'page_size': 25,
        'include_archived': True,
    }
    seen_cursors = set()
    matched = None
    board_count = 0
    pages = 0
    while pages < 20:
        query = urllib.parse.urlencode({
            'source_url': '',
            'data': json.dumps({'options': options}, separators=(',', ':')),
        })
        endpoint = 'https://www.pinterest.com/resource/BoardsResource/get/?' + query
        headers = {
            'Referer': 'https://www.pinterest.com/',
            'X-Requested-With': 'XMLHttpRequest',
            'X-Pinterest-AppState': 'active',
            'X-Pinterest-PWS-Handler': 'www/[username].js',
            'X-App-Version': app_version or 'a89153f',
            'X-CSRFToken': csrf_token(),
        }
        with request(endpoint, headers) as response:
            pages += 1
            if response.code == 429:
                return {'stopped': 'rate-limited-no-retry', 'pages': pages}
            if response.code >= 400:
                return {'stopped': f'Boards-http-{response.code}', 'pages': pages}
            raw = response.read(4_000_001)
            if len(raw) > 4_000_000:
                return {'stopped': 'Boards-response-size-limit', 'pages': pages}
        try:
            root = json.loads(raw)
            envelope = root.get('resource_response') or {}
            if envelope.get('error'):
                status = envelope['error'].get('http_status')
                return {'stopped': 'Boards-resource-error',
                        'resource_http': status if isinstance(status, int) else None,
                        'pages': pages}
            data = envelope.get('data')
            rows = data.get('results') if isinstance(data, dict) else data
            if not isinstance(rows, list):
                return {'stopped': 'Boards-shape', 'pages': pages}
            board_count += len(rows)
            for board in rows:
                if not isinstance(board, dict):
                    continue
                slug = board.get('slug')
                path = urllib.parse.urlsplit(str(board.get('url') or '')).path.strip('/').split('/')
                if (slug == wanted_slug or len(path) >= 2 and path[0].casefold() == username.casefold()
                        and path[1] == wanted_slug):
                    matched = board
                    break
            if matched:
                break
            resource_options = ((root.get('resource') or {}).get('options') or {})
            bookmarks = resource_options.get('bookmarks') or envelope.get('bookmarks') or []
            cursor = bookmarks[0] if isinstance(bookmarks, list) and bookmarks else bookmarks
            if not cursor or cursor == '-end-' or str(cursor).startswith('Y2JOb25lO'):
                break
            if cursor in seen_cursors:
                return {'stopped': 'Boards-cursor-repeated', 'pages': pages,
                        'boards_seen': board_count}
            seen_cursors.add(cursor)
            options['bookmarks'] = [cursor]
        except (ValueError, TypeError, AttributeError):
            return {'stopped': 'Boards-invalid-response', 'pages': pages}
    report = {'pages': pages, 'boards_seen': board_count,
              'page_limit_hit': pages >= 20 and matched is None}
    if matched is None:
        report.update(result='exact-board-slug-not-listed')
    else:
        report.update(
            result='exact-board-slug-listed',
            board_id_present=bool(re.fullmatch(r'\d+', str(matched.get('id', '')))),
            pin_count=matched.get('pin_count') if isinstance(matched.get('pin_count'), int) else None,
            section_count=matched.get('section_count') if isinstance(matched.get('section_count'), int) else None,
        )
    return report


def safe_listing_summary(listings):
    summary = {}
    for contract, listing in listings.items():
        board = listing.get('board_feed', {})
        sections = listing.get('section_feeds', [])
        summary[contract] = {
            'expected_pins': listing.get('expected_pins'),
            'expected_sections': listing.get('expected_sections'),
            'advertised_section_pin_total': listing.get('advertised_section_pin_total'),
            'advertised_board_plus_sections': listing.get('advertised_board_plus_sections'),
            'sections_seen': listing.get('sections_seen'),
            'sections_pages': listing.get('sections_pages'),
            'section_stopped': listing.get('section_stopped'),
            'section_count_matches': listing.get('section_count_matches'),
            'board_feed_unique_ids': listing.get('board_feed_unique_ids'),
            'board_feed_pages': board.get('pages'),
            'board_feed_stopped': board.get('stopped'),
            'board_feed_duplicates': board.get('duplicates'),
            'advertised_feeds_each_match': listing.get('advertised_feeds_each_match'),
            'union_unique_ids': listing.get('union_unique_ids'),
            'board_count_matches_union': listing.get('board_count_matches_union'),
            'union_matches_advertised_feed_total': listing.get('union_matches_advertised_feed_total'),
            'section_feeds': [{
                'expected': section.get('expected'), 'seen': section.get('seen'),
                'matches': section.get('matches'), 'pages': section.get('pages'),
                'stopped': section.get('stopped'), 'duplicates': section.get('duplicates'),
            } for section in sections if isinstance(section, dict)],
        }
    return summary


def safe_pagination_summary(pagination):
    summary = {}
    for contract, resources in pagination.items():
        summary[contract] = {
            name: {key: value for key, value in report.items() if key in
                   ('http', 'result', 'stopped', 'resource_http', 'rows', 'pin_rows',
                    'unique_pin_ids', 'duplicate_pin_ids', 'next_cursor', 'section_pin_counts')}
            for name, report in resources.items() if isinstance(report, dict)
        }
    return summary


def safe_public_diagnostic_summary(result):
    widget = result.get('public-widget', {})
    return {
        'sample': result.get('sample'),
        'result': result.get('result'),
        'pin_it_resolution': result.get('pin-it-resolution'),
        'board_resource': [{
            'resolution': row.get('resolution'), 'path': row.get('path'),
            'requests': [{key: request.get(key) for key in
                          ('contract', 'http', 'result', 'stopped', 'pin_count', 'section_count',
                           'board_id_present', 'board_path_matches') if key in request}
                         for request in row.get('requests', [])],
        } for row in result.get('board_resource', [])],
        'pagination_contracts': safe_pagination_summary(result.get('pagination-contracts', {})),
        'full_listing': safe_listing_summary(result.get('control-full-listing', {})),
        'public_widget': {key: widget.get(key) for key in
                          ('http', 'stopped', 'result', 'board_id_present', 'board_path_matches',
                           'pin_count', 'section_count', 'pins_returned', 'numeric_pin_ids',
                           'unique_pin_ids', 'duplicate_pin_rows', 'identity_crosscheck',
                           'image_crosscheck', 'story_pin_data_id_crosscheck') if key in widget},
        'owner_board_listing': result.get('owner_board_listing'),
    }


def main():
    for label, url, short_code in SAMPLES:
        result = {'sample': label, 'authenticated': False}
        try:
            target = None
            if short_code:
                short = shortener_redirect(short_code)
                target = short.pop('_target', None)
                result['official_shortener'] = short
                if short.get('stopped') == 'rate-limited-no-retry':
                    result.update(result='stopped', stopped_at='rate-limited-no-retry')
                    print('::notice title=Pinterest BoardResource contract::' + json.dumps(result, sort_keys=True), flush=True)
                    return

            primary = resolve_board(url)
            if primary.get('stopped'):
                result.update(result='stopped', stopped_at=primary['stopped'])
                print('::notice title=Pinterest BoardResource contract::' + json.dumps(result, sort_keys=True), flush=True)
                continue
            result['pin-it-resolution'] = {'path': primary['path'], 'page': primary['page_info']}
            candidates = [('pin-it', primary)]
            if target:
                official = resolve_board(target)
                if official.get('stopped') == 'rate-limited-before-board-page':
                    result.update(result='stopped', stopped_at='rate-limited-no-retry')
                    print('::notice title=Pinterest BoardResource contract::' + json.dumps(result, sort_keys=True), flush=True)
                    return
                if not official.get('stopped'):
                    result['official-shortener-resolution'] = {
                        'path': official['path'], 'page': official['page_info']}
                    if official['path'] != primary['path']:
                        candidates.append(('official-shortener', official))

            comparisons = []
            control_board_id = None
            control_expected_pins = None
            control_expected_sections = None
            for resolution, sample in candidates:
                observations = []
                for contract in ('app-current', 'public-gallery-dl'):
                    observation = board_resource(sample, contract)
                    returned_board_id = observation.pop('_board_id', None)
                    observation.pop('_section_count', None)
                    if control_board_id is None and returned_board_id:
                        control_board_id = returned_board_id
                        control_expected_pins = observation.get('pin_count')
                        control_expected_sections = observation.get('section_count')
                    observations.append(observation)
                    if observation.get('stopped') == 'rate-limited-no-retry':
                        break
                comparisons.append({'resolution': resolution, 'path': sample['path'],
                                    'requests': observations})
                if any(row.get('stopped') == 'rate-limited-no-retry' for row in observations):
                    result['board_resource'] = comparisons
                    result.update(result='stopped', stopped_at='rate-limited-no-retry')
                    print('::notice title=Pinterest BoardResource contract::' + json.dumps(result, sort_keys=True), flush=True)
                    return
            result['board_resource'] = comparisons
            control_feed_ids = []
            control_feed_image_keys = []
            control_story_pin_data_ids = []
            if control_board_id:
                result['pagination-contracts'] = pagination_contract_probe(primary, control_board_id)
                listings = {
                    contract: full_listing_probe(primary, control_board_id, control_expected_pins,
                                                 control_expected_sections, contract)
                    for contract in ('app-current', 'public-gallery-dl', 'pinterest-dl-options')
                }
                control_feed_ids = listings.get('app-current', {}).pop('_board_pin_ids', [])
                control_feed_image_keys = listings.get('app-current', {}).pop('_board_image_keys', [])
                control_story_pin_data_ids = listings.get('app-current', {}).pop(
                    '_board_story_pin_data_ids', [])
                for listing in listings.values():
                    listing.pop('_board_pin_ids', None)
                    listing.pop('_board_image_keys', None)
                    listing.pop('_board_story_pin_data_ids', None)
                result['control-full-listing'] = listings
            widget = widget_probe(primary, control_feed_image_keys)
            widget_ids = widget.pop('_pin_ids', [])
            widget_image_keys = widget.pop('_image_keys', [])
            unmatched_metadata = widget.pop('_unmatched_metadata', [])
            unmatched_pin_ids = widget.pop('_unmatched_pin_ids', [])
            if control_feed_ids and widget_ids:
                widget['identity_crosscheck'] = identity_crosscheck(control_feed_ids, widget_ids)
                widget['feed_pin_id_shape'] = pin_id_shape_summary(control_feed_ids)
                widget['widget_pin_id_shape'] = pin_id_shape_summary(widget_ids)
                story_ids = set(control_story_pin_data_ids)
                widget_id_set = set(widget_ids)
                widget['story_pin_data_id_crosscheck'] = {
                    'board_story_id_count': len(story_ids),
                    'widget_id_overlap': len(story_ids & widget_id_set),
                }
            if control_feed_image_keys and widget_image_keys:
                widget['image_crosscheck'] = image_key_crosscheck(control_feed_image_keys, widget_image_keys)
                widget['unmatched_pin_summaries'] = unmatched_metadata
                numeric_control_id = next((pin_id for pin_id in control_feed_ids
                                           if re.fullmatch(r'\d{1,32}', str(pin_id))), None)
                if numeric_control_id is not None:
                    widget['board_pin_detail_control'] = pin_detail_probe(
                        primary, numeric_control_id, str(control_board_id or ''))
                else:
                    widget['board_pin_detail_control'] = {'result': 'no-numeric-control-pin-id'}
                detail_checks = []
                control_check = widget.get('board_pin_detail_control', {})
                if control_check.get('stopped') != 'rate-limited-no-retry':
                    for pin_id in unmatched_pin_ids[:5]:
                        check = pin_detail_probe(primary, pin_id, str(control_board_id or ''))
                        detail_checks.append(check)
                        if check.get('stopped') == 'rate-limited-no-retry':
                            break
                widget['unmatched_pin_detail_checks'] = detail_checks
                if not any(check.get('stopped') == 'rate-limited-no-retry'
                           for check in detail_checks + [control_check]):
                    numeric_widget_ids = [pin_id for pin_id in widget_ids
                                          if re.fullmatch(r'\d{1,32}', str(pin_id))]
                    if numeric_widget_ids:
                        widget['widget_pin_detail_control_gallery'] = pin_detail_probe(
                            primary, numeric_widget_ids[0], str(control_board_id or ''),
                            contract='public-gallery-dl')
                        gallery_checks = []
                        if widget['widget_pin_detail_control_gallery'].get('stopped') != 'rate-limited-no-retry':
                            for pin_id in unmatched_pin_ids[:5]:
                                check = pin_detail_probe(primary, pin_id, str(control_board_id or ''),
                                                         contract='public-gallery-dl')
                                gallery_checks.append(check)
                                if check.get('stopped') == 'rate-limited-no-retry':
                                    break
                        widget['unmatched_pin_detail_checks_gallery'] = gallery_checks
                    else:
                        widget['widget_pin_detail_control_gallery'] = {'result': 'no-numeric-widget-pin-id'}
                        widget['unmatched_pin_detail_checks_gallery'] = []
            result['public-widget'] = widget
            detail_checks = list(result['public-widget'].get('unmatched_pin_detail_checks', []))
            detail_checks += list(result['public-widget'].get('unmatched_pin_detail_checks_gallery', []))
            detail_checks += [result['public-widget'].get('board_pin_detail_control', {}),
                              result['public-widget'].get('widget_pin_detail_control_gallery', {})]
            if any(check.get('stopped') == 'rate-limited-no-retry' for check in detail_checks):
                result.update(result='stopped', stopped_at='rate-limited-no-retry')
                print('::notice title=Pinterest BoardResource contract::' + json.dumps(result, sort_keys=True), flush=True)
                return
            if result['public-widget'].get('stopped') == 'rate-limited-no-retry':
                result.update(result='stopped', stopped_at='rate-limited-no-retry')
                print('::notice title=Pinterest BoardResource contract::' + json.dumps(result, sort_keys=True), flush=True)
                return
            result['owner_board_listing'] = boards_resource(
                primary['username'], primary['slug'], primary['app_version'])
            if result['owner_board_listing'].get('stopped') == 'rate-limited-no-retry':
                result.update(result='stopped', stopped_at='rate-limited-no-retry')
                print('::notice title=Pinterest BoardResource contract::' + json.dumps(result, sort_keys=True), flush=True)
                return
            if label == 'mixed-control':
                result['public-rss-image-crosscheck'] = pinterest_rss_probe(
                    primary, str(control_board_id or ''), control_feed_ids, widget_ids,
                    control_feed_image_keys, widget_image_keys)
                if result['public-rss-image-crosscheck'].get('stopped') == 'rate-limited-no-retry':
                    result.update(result='stopped', stopped_at='rate-limited-no-retry')
                    print('::notice title=Pinterest BoardResource contract::' + json.dumps(result, sort_keys=True), flush=True)
                    return
            result['result'] = 'request-contracts-compared'
            widget_result = result.get('public-widget', {})
            if widget_result.get('unmatched_pin_detail_checks') is not None:
                print('::notice title=Pinterest widget-only pin checks::' + json.dumps({
                    'sample': result.get('sample'),
                    'image_crosscheck': widget_result.get('image_crosscheck'),
                    'identity_crosscheck': widget_result.get('identity_crosscheck'),
                    'feed_pin_id_shape': widget_result.get('feed_pin_id_shape'),
                    'widget_pin_id_shape': widget_result.get('widget_pin_id_shape'),
                    'story_pin_data_id_crosscheck': widget_result.get('story_pin_data_id_crosscheck'),
                    'feed_identifier_field_shapes': result.get('control-full-listing', {}).get(
                        'app-current', {}).get('board_feed', {}).get('identifier_field_shapes'),
                    'board_pin_detail_control': widget_result.get('board_pin_detail_control'),
                    'widget_pin_detail_control_gallery': widget_result.get('widget_pin_detail_control_gallery'),
                    'unmatched_pin_detail_checks': widget_result.get('unmatched_pin_detail_checks'),
                    'unmatched_pin_detail_checks_gallery': widget_result.get(
                        'unmatched_pin_detail_checks_gallery'),
                    'public_rss_image_crosscheck': result.get('public-rss-image-crosscheck'),
                }, sort_keys=True), flush=True)
        except ValueError as exc:
            code = str(exc) if str(exc) in {'redirect-host-rejected'} else 'value-error'
            result.update(result='probe-error', error_type=type(exc).__name__, error_code=code)
        except Exception as exc:
            result.update(result='probe-error', error_type=type(exc).__name__)
        if label == 'user-public-five-section':
            compact = safe_public_diagnostic_summary(result)
            print('::notice title=User board diagnostic summary::' +
                  json.dumps(compact, sort_keys=True), flush=True)
        print('::notice title=Pinterest BoardResource contract::' + json.dumps(result, sort_keys=True), flush=True)


if __name__ == '__main__':
    main()
