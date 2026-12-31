"""Reviewed public page state, independently implemented, no browser/challenge bypass.
Reference zeedslowy/OpenApi blob e4fa98176acbe2be1e19c8c9687c980d78a85f0a.
No JS is executed. Only schema and exact public target-match counts are emitted.
"""
import json
import re
import urllib.error
import urllib.request
from html.parser import HTMLParser
from public_probe_redirect import PublicPageRedirect
from exact_story_indown_probe import identity


class State(HTMLParser):
    def __init__(self): super().__init__(); self.active = False; self.parts = []
    def handle_starttag(self, tag, attributes):
        self.active = tag == 'script' and dict(attributes).get('id') == '__NEXT_DATA__'
    def handle_endtag(self, tag):
        if tag == 'script': self.active = False
    def handle_data(self, text):
        if self.active: self.parts.append(text)


def main():
    result = {'sample': 'storiesdown-exact-nealsoltani-page', 'account_login_verified': False}
    try:
        request = urllib.request.Request('https://storiesdown.com/users/nealsoltani', headers={'User-Agent': 'Mozilla/5.0', 'Accept': 'text/html'})
        with urllib.request.build_opener(PublicPageRedirect('storiesdown.com')).open(request, timeout=30) as response:
            data = response.read(3_000_001)
            if len(data) > 3_000_000: raise ValueError('size-limit')
            page = data.decode()
        if re.search(r'Just a moment|cf-chl-|challenge-platform|verify you are human', page, re.I):
            result['result'] = 'challenge-stopped'; return
        parser = State(); parser.feed(page)
        if not parser.parts: result['result'] = 'public-state-not-issued'; return
        root = json.loads(''.join(parser.parts))
        props = root.get('props', {}).get('pageProps')
        result['page_props_type'] = type(props).__name__
        if isinstance(props, dict):
            result['page_props_keys'] = sorted(props)[:30]
            result['nested_schema'] = {k: sorted(v)[:30] if isinstance(v, dict) else {'count': len(v), 'item_keys': sorted({key for x in v if isinstance(x, dict) for key in x})[:30]} for k,v in props.items() if isinstance(v, (dict, list))}
        nodes = []
        def visit(value, depth=0):
            if depth > 12 or len(nodes) >= 2500: return
            if isinstance(value, dict):
                nodes.append(value)
                for child in value.values(): visit(child, depth + 1)
            elif isinstance(value, list):
                for child in value[:1000]: visit(child, depth + 1)
        visit(props)
        result['exact_numeric_id_nodes'] = sum(any(str(x.get(k, '')).split('_')[0] == '4051165640632907614' for k in ('id', 'pk', 'media_id')) for x in nodes)
        result['exact_poster_cache_matches'] = sum(identity(v) == '4051165640632907614' for x in nodes for v in x.values() if isinstance(v, str) and v.startswith('https://'))
        result['result'] = 'schema-inspected-not-media-proof'
    except urllib.error.HTTPError as error: result.update(result='http-refusal-stopped', http=error.code)
    except Exception as error: result.update(result='transport-or-protocol-unavailable', error_type=type(error).__name__)
    finally: print(json.dumps(result, sort_keys=True), flush=True)


if __name__ == '__main__': main()
