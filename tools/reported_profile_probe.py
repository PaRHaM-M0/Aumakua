"""Bounded schema checks for user-reported public links. No account cookies or secrets.
Site-issued CSRF cookies stay in this origin's in-memory jar. Never logs bodies/media URLs.
"""
import base64
import urllib.parse
import http.cookiejar
import json
import re
import urllib.request
import urllib.error
from html.parser import HTMLParser
from exact_targets_probe import NoRedirect

BASE = 'https://storynavigation.com'
USER = 'nazanin.aygani'
EXACT = '4052080003335373681'
HIGHLIGHT = '18045354923250558'

class Attributes(HTMLParser):
    def __init__(self): super().__init__(); self.values = []
    def handle_starttag(self, tag, attrs): self.values.extend(attrs)

def main():
    opener = urllib.request.build_opener(NoRedirect(), urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def request(path, body=None, token=None, limit=3_000_000):
        headers = {'User-Agent':'Mozilla/5.0', 'Accept':'application/json,text/html', 'Origin':BASE, 'Referer':BASE+'/'}
        if token: headers['X-CSRF-TOKEN'] = token
        if body is not None: headers.update({'Content-Type':'application/json', 'X-Requested-With':'XMLHttpRequest'})
        with opener.open(urllib.request.Request(BASE+path, data=json.dumps(body).encode() if body is not None else None, headers=headers), timeout=30) as response:
            raw = response.read(limit+1)
            if len(raw) > limit: raise ValueError('size')
            text = raw.decode()
            if re.search(r'cf-chl-|challenge-platform|<title>Just a moment', text, re.I): raise ValueError('challenge-stopped')
            return text
    result = {'sample':'reported-nazanin-profile', 'authenticated':False}
    try:
        page = request('/en/user/'+USER)
        parser = Attributes(); parser.feed(page)
        info = next(json.loads(v) for k,v in parser.values if k in (':user-info-prop','v-bind:user-info-prop'))
        result['profile_type'] = type(info).__name__
        result['profile_keys'] = sorted(info) if isinstance(info,dict) else []
        result['prop_names'] = sorted({k for k,v in parser.values if 'prop' in k})
        if not info:
            token = re.search(r'<meta\s+name=["\']csrf-token["\']\s+content=["\']([^"\']+)', page).group(1)
            lazy = json.loads(request('/mystorysaver-data/get-user-profile', {'userName':USER}, token))
            result['lazy_keys'] = sorted(lazy)
            result['lazy_found'] = lazy.get('found')
            result['lazy_private'] = lazy.get('isPrivate')
            info = lazy.get('accountInfo') or {}
            result['lazy_account_keys'] = sorted(info) if isinstance(info,dict) else []
            result['lazy_username_matches'] = isinstance(info,dict) and info.get('username','').lower() == USER
            if not isinstance(info,dict): info = {}
        owner = str(info.get('id','')) if isinstance(info,dict) else ''
        if isinstance(info,dict) and info:
            if info.get('username','').lower() != USER or info.get('isPrivate') is not False: raise ValueError('owner-privacy')
        if not re.fullmatch(r'\d{1,24}',owner):
            try:
                req = urllib.request.Request('https://www.instagram.com/api/v1/users/web_profile_info/?username='+USER,
                    headers={'User-Agent':'Mozilla/5.0','X-IG-App-ID':'936619743392459'})
                with urllib.request.build_opener(NoRedirect()).open(req, timeout=20) as response:
                    user = json.loads(response.read(2_000_000))['data']['user']
                if user.get('username','').lower() == USER and user.get('is_private') is False:
                    owner = str(user.get('id',''))
                result['official_public_identity_available'] = bool(re.fullmatch(r'\d{1,24}',owner))
            except Exception as exc: result['official_identity_error'] = type(exc).__name__
        if not re.fullmatch(r'\d{1,24}',owner):
            # This public owner suffix is explicitly in the user's supplied highlight
            # item link; it is a diagnostic hint, NOT an app identity/privacy fallback.
            owner = '1136775254'
            result['owner_source'] = 'reported-shared-item-suffix-unverified'
        result['script_sources'] = [v for k,v in parser.values if k == 'src' and v and '.js' in v][:8]
        for path in [v for k,v in parser.values if k == 'src' and v and '.js' in v and (v.startswith('/') or v.startswith(BASE))][:3]:
            if path.startswith(BASE): path = path[len(BASE):]
            if not path.startswith('/') or path.startswith('//'): continue
            try:
                bundle = request(path, limit=8_000_000)
                result.setdefault('bundle_sizes', []).append(len(bundle))
                for pattern in [r'66:[^,}]{1,120}', r'\.u=.{0,1000}', r'js/chunks.{0,120}']:
                    result.setdefault('runtime_contract',[]).extend(re.findall(pattern, bundle)[:2])
                matches = list(re.finditer(r'get-user|mystorysaver|parseUserInfo:function|getUserInfo:function|loadUserInfo:function|needToParseUserInfo\)', bundle))[:25]
                result.setdefault('public_contract_snippets',[]).extend(bundle[max(0,m.start()-100):m.end()+400] for m in matches)
            except Exception as exc: result.setdefault('bundle_errors',[]).append(type(exc).__name__)
        token = re.search(r'<meta\s+name=["\']csrf-token["\']\s+content=["\']([^"\']+)', page).group(1)
        for kind,path,body in [
            ('stories','/mystorysaver-data/get-user-last-stories',{'userName':USER,'isPrivate':False,'instagramUserId':owner}),
            ('highlights','/mystorysaver-data/get-user-highlights',{'userName':USER,'userId':owner}),
            ('direct-highlight','/get-highlight-stories',{'highlightId':'highlight:'+HIGHLIGHT})]:
            row = {'sample':'reported-nazanin-'+kind}
            if kind != 'direct-highlight' and not re.fullmatch(r'\d{1,24}',owner):
                row['error'] = 'verified-owner-unavailable'; print(json.dumps(row)); continue
            try:
                data = json.loads(request(path,body,token))
                row['root_type'] = type(data).__name__
                if isinstance(data,dict): row['root_keys'] = sorted(data)
                items = data.get('lastStories') if kind == 'stories' and isinstance(data,dict) else data
                if isinstance(items,list):
                    row['count'] = len(items)
                    row['item_keys'] = sorted({k for x in items if isinstance(x,dict) for k in x})
                    row['exact_story_present'] = any(str(x.get('id','')).split('_')[0] == EXACT for x in items if isinstance(x,dict))
                    row['shared_highlight_present'] = any(str(x.get('id','')).removeprefix('highlight:') == HIGHLIGHT for x in items if isinstance(x,dict))
                    if kind == 'stories':
                        mismatches = 0
                        for item in items:
                            if not isinstance(item,dict): continue
                            raw = item.get('thumbnailUrl','')
                            try:
                                image = raw if raw.startswith('https://') else base64.b64decode(raw).decode()
                                cache = urllib.parse.parse_qs(urllib.parse.urlsplit(image).query).get('ig_cache_key',[])
                                if cache:
                                    encoded = cache[0].split('.')[0]
                                    media_id = base64.urlsafe_b64decode(encoded+'='*(-len(encoded)%4)).decode().split('_')[0]
                                    mismatches += media_id != str(item.get('id','')).split('_')[0]
                            except Exception: pass
                        row['poster_identity_mismatches'] = mismatches
                        exact = next((x for x in items if str(x.get('id','')).split('_')[0] == EXACT),None)
                        if exact:
                            row['exact_type'] = exact.get('type')
                            raw = exact.get('videoUrl') if exact.get('type') == 'video' else exact.get('thumbnailUrl')
                            try:
                                url = raw if raw.startswith('https://') else base64.b64decode(raw).decode()
                                host = urllib.parse.urlsplit(url).hostname or ''
                                if any(host == h or host.endswith('.'+h) for h in ('cdninstagram.com','fbcdn.net')):
                                    with urllib.request.build_opener(NoRedirect()).open(urllib.request.Request(url,
                                        headers={'Range':'bytes=0-65535','User-Agent':'Mozilla/5.0','Referer':'https://www.instagram.com/'}),timeout=20) as media:
                                        row['exact_media_prefix_bytes'] = len(media.read(65536))
                                        row['exact_media_content_type'] = media.headers.get_content_type()
                            except Exception as exc: row['media_error'] = type(exc).__name__
                    row['owner_mismatches'] = sum(str(x.get('owner_id','')) != owner for x in items if isinstance(x,dict)) if kind == 'stories' else None
                    row['field_types'] = {k:sorted({type(x.get(k)).__name__ for x in items if isinstance(x,dict)}) for k in ('id','owner_id','type','thumbnailUrl','imageThumbnail','image','videoUrl')}
                else: row['collection_type'] = type(items).__name__
            except Exception as exc: row['error'] = type(exc).__name__; row['http'] = getattr(exc,'code',None)
            print(json.dumps(row))
    except Exception as exc: result.update(error=type(exc).__name__,http=getattr(exc,'code',None))
    print(json.dumps(result))

if __name__ == '__main__': main()
