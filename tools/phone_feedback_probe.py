"""Fixed user-reported public Pinterest redirect/section contracts. No account,
credential capture, arbitrary targets, proxies or challenge retries. Only structural
fields are emitted; no CDN URLs, cookie values or redirect query values.
"""
import json
import urllib.request
import urllib.parse
import urllib.error
import http.cookiejar
import re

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
            raise ValueError('response-size')
        return response.code, response.headers, body

def main():
    for short in ('66SqBdVxY', '35bsZ6sJQ'):
        result = {'sample': short, 'authenticated': False, 'redirects': []}
        url = 'https://pin.it/' + short
        try:
            for _ in range(6):
                status, headers, body = get(url)
                if status not in (301,302,303,307,308): break
                target = urllib.parse.urljoin(url, headers.get('Location', ''))
                parts = urllib.parse.urlsplit(target)
                result['redirects'].append({'status':status, 'host':parts.hostname,'path':parts.path,
                    'query_keys': sorted(urllib.parse.parse_qs(parts.query))})
                if parts.scheme != 'https' or parts.hostname not in ('pin.it','www.pinterest.com','pinterest.com','api.pinterest.com'):
                    raise ValueError('unreviewed-redirect')
                url = target
            result['status'] = status
            if status == 429 or status >= 400:
                raise ValueError('http-refusal-stopped')
            parts = urllib.parse.urlsplit(url)
            path = urllib.parse.unquote(parts.path).strip('/')
            result['resolved_path'] = path
            bits = path.split('/')
            if len(bits) < 2: raise ValueError('not-board')
            match = re.search(r'<script\b[^>]*\bid=["\']__PWS_DATA__["\'][^>]*>(.*?)</script>', body.decode('utf-8'), re.S)
            app_version = json.loads(match.group(1)).get('appVersion') if match else None
            result['app_version_present'] = bool(app_version)
            def resource(name, opts):
                query = urllib.parse.urlencode({'source_url':'/'+path+'/', 'data':json.dumps({'options':opts,'context':{}})})
                headers = {'X-Requested-With':'XMLHttpRequest', 'X-Pinterest-AppState':'active',
                           'Referer':urllib.parse.urlunsplit(('https','www.pinterest.com',parts.path,'','')),
                           'X-Pinterest-PWS-Handler':'www/[username]/[slug].js'}
                if app_version: headers['X-App-Version'] = app_version
                csrf = next((c.value for c in cookies if c.name == 'csrftoken' and c.domain.endswith('pinterest.com')), None)
                if csrf: headers['X-CSRFToken'] = csrf
                status, _, data = get('https://www.pinterest.com/resource/'+name+'Resource/get/?'+query, headers)
                if status >= 400: raise ValueError('resource-http-'+str(status))
                root = json.loads(data)
                response = root.get('resource_response') or {}
                if response.get('error'): raise ValueError('resource-refusal')
                paging = (root.get('resource') or {}).get('options') or {}
                paging = dict(paging)
                paging['bookmark'] = response.get('bookmark') or next(iter(response.get('bookmarks') or paging.get('bookmarks') or []), None)
                return response.get('data'), paging
            board, _ = resource('Board', {'username':bits[0],'slug':bits[1],'field_set_key':'detailed'})
            result['board'] = {k:board.get(k) for k in ('id','pin_count','section_count','url')}
            sections = []
            if board.get('section_count',0):
                sections, _ = resource('BoardSections', {'board_id':board['id'],'page_size':100,'isPrefetch':False,'redux_normalize_feed':True})
                result['sections'] = [{k:s.get(k) for k in ('id','slug','pin_count')} for s in sections]
            identities = set()
            board_url = '/' + path + '/'
            # Probe each independent section feed before BoardFeed: one refused
            # resource must not hide whether section-level pagination still works.
            feeds = [('BoardSectionPins', {'board_id':board['id'],'board_url':board_url,
                     'section_id':s['id'],'currentFilter':-1,'redux_normalize_feed':True}) for s in sections]
            feeds.append(('BoardFeed', {'board_id':board['id'],'board_url':board_url}))
            result['feeds'] = []
            for name, identity in feeds:
                seen_cursors, pins, dimensions, videos, pages = set(), set(), [], 0, 0
                opts = dict(identity, field_set_key='react_grid_pin', prepend=False)
                feed_result = {'resource':name,'section_id':identity.get('section_id'),'pages':0,'pins':0}
                try:
                    while True:
                        rows, paging = resource(name, opts)
                        pages += 1
                        if not isinstance(rows, list): raise ValueError('feed-shape')
                        for pin in rows:
                            if pin.get('type') != 'pin': continue
                            key = pin.get('id')
                            if not key: raise ValueError('pin-id')
                            pins.add(key)
                            identities.add(key)
                            variants = [v for v in (pin.get('images') or {}).values() if isinstance(v,dict)]
                            dimensions.append(max((int(v.get('width') or 0)*int(v.get('height') or 0) for v in variants),default=0))
                            videos += bool(pin.get('videos') or pin.get('is_video'))
                        cursor = paging.get('bookmark')
                        if not cursor or cursor == '-end-' or cursor.startswith('Y2JOb25lO'): break
                        if cursor in seen_cursors or pages >= 20: raise ValueError('pagination-stalled-or-bound')
                        seen_cursors.add(cursor)
                        opts['bookmarks'] = [cursor]
                    feed_result.update(result='enumerated',pages=pages,pins=len(pins),
                        video_entries=videos,images_at_least_1mp=sum(d >= 1000000 for d in dimensions))
                except Exception as error:
                    feed_result.update(result='stopped',error_type=type(error).__name__)
                    if isinstance(error,ValueError): feed_result['stage'] = str(error)[:100]
                result['feeds'].append(feed_result)
            result['unique_pins'] = len(identities)
            complete_feeds = all(feed.get('result') == 'enumerated' for feed in result['feeds'])
            result['result'] = 'enumerated' if complete_feeds and len(identities) >= board.get('pin_count',0) else 'incomplete'
        except Exception as error:
            result['result'] = 'stopped'
            result['error_type'] = type(error).__name__
            if isinstance(error,ValueError): result['stage'] = str(error)[:100]
        print('::notice title=Phone Pinterest feedback::'+json.dumps(result), flush=True)

if __name__ == '__main__': main()
