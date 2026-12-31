"""Reviewed ordinary form protocol, independently implemented.
Source Masterolic/Insta-Downloader blob5715f24, stories branch.
No external Python execution, arbitrary JS evaluation, bypasses or retries.
"""
import json
import urllib.error
import urllib.parse
import urllib.request
from exact_story_link_probe import NoRedirect, Links, TARGET


def main():
    result = {'sample': 'saveig-exact-nealsoltani', 'account_login_verified': False}
    try:
        request = urllib.request.Request('https://saveig.app/api/ajaxSearch',
            data=urllib.parse.urlencode({'q': TARGET, 't': 'media', 'lang': 'en'}).encode(),
            headers={'User-Agent': 'Mozilla/5.0', 'Origin': 'https://saveig.app', 'Referer': 'https://saveig.app/en',
                'X-Requested-With': 'XMLHttpRequest', 'Content-Type': 'application/x-www-form-urlencoded'})
        with urllib.request.build_opener(NoRedirect()).open(request, timeout=30) as response:
            raw = response.read(3_000_001)
            if len(raw) > 3_000_000: raise ValueError('size-limit')
        data = json.loads(raw)
        result['root_keys'] = sorted(data)[:20] if isinstance(data, dict) else []
        if not isinstance(data, dict): raise ValueError('unexpected-schema')
        result['successful_response'] = data.get('status') == 'ok'
        html = data.get('data', '')
        if not isinstance(html, str): raise ValueError('unexpected-data')
        parser = Links(); parser.feed(html)
        result.update(result='schema-only-not-exact-media-proof', link_count=len(parser.links),
            exact_id_in_html='4051165640632907614' in html,
            script_execution_required='eval(' in html,
            download_hostnames=sorted({urllib.parse.urlsplit(url).hostname or '' for _, url in parser.links if url.startswith('https://')})[:15])
    except urllib.error.HTTPError as error:
        result.update(result='http-refusal-stopped', http=error.code)
    except Exception as error:
        result.update(result='transport-or-protocol-unavailable', error_type=type(error).__name__)
    print(json.dumps(result, sort_keys=True), flush=True)


if __name__ == '__main__': main()
