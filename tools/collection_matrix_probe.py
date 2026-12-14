"""Credential-free fixed regression matrix. Aggregate schemas only, no media URLs."""
import json, http.cookiejar, urllib.request, urllib.error, re
from html.parser import HTMLParser
from exact_targets_probe import NoRedirect
BASE='https://storynavigation.com'
class Attrs(HTMLParser):
    def __init__(self): super().__init__(); self.attrs={}
    def handle_starttag(self,tag,attrs):
        for k,v in attrs:
            if k in ('v-bind:user-info-prop',':user-info-prop'): self.attrs[k]=v
for username,exact in [('maneliaygani','4051570549670178876'),('nazanin.aygani','4052080003335373681'),('realrudyreyes','')]:
    row={'sample':'collection-matrix-'+username}
    opener=urllib.request.build_opener(NoRedirect(),urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def request(path,body=None,csrf=None):
        headers={'User-Agent':'Mozilla/5.0','Origin':BASE,'Referer':BASE+'/','Accept':'application/json,text/html'}
        if body is not None: headers.update({'Content-Type':'application/json','X-Requested-With':'XMLHttpRequest','X-CSRF-TOKEN':csrf})
        with opener.open(urllib.request.Request(BASE+path,data=json.dumps(body).encode() if body is not None else None,headers=headers),timeout=90) as r:
            data=r.read(3_000_001)
            if len(data)>3_000_000:raise ValueError('size')
            return data.decode()
    try:
        html=request('/en/user/'+username);p=Attrs();p.feed(html)
        csrf=re.search(r'<meta\s+name=["\']csrf-token["\']\s+content=["\']([^"\']+)',html).group(1)
        info=json.loads(next(iter(p.attrs.values()),'null'))
        row['embedded_type']=type(info).__name__
        if not isinstance(info,dict) or not info:
            root=json.loads(request('/mystorysaver-data/get-user-profile',{'userName':username},csrf))
            row.update(found=root.get('found'),private=root.get('isPrivate'))
            info=root.get('accountInfo') or {}
        row['returned_username']=info.get('username');row['profile_keys']=sorted(info);row['owner_matches']=info.get('username','').lower()==username
        if not row['owner_matches']:
            root=json.loads(request('/mystorysaver-data/get-user-profile',{'userName':username},csrf))
            info=root.get('accountInfo') or {}
            row['lazy_returned_username']=info.get('username');row['lazy_found']=root.get('found');row['lazy_private']=root.get('isPrivate')
        prefix='/mystorysaver-data'
        if info.get('username','').lower()!=username:
            alternate=json.loads(request('/get-user-profile',{'userName':username},csrf))
            row['alternate_found']=alternate.get('found');row['alternate_private']=alternate.get('isPrivate')
            alt=alternate.get('accountInfo') or {};row['alternate_username']=alt.get('username')
            if alt.get('username','').lower()==username and alternate.get('isPrivate') is False and alternate.get('found') is True:
                info=alt;prefix=''
        if info.get('username','').lower()!=username:
            import urllib.parse
            form=urllib.parse.urlencode({'url':username,'scope':'storyDownloader','locale':'en','viewerVersion':'profile-r3'}).encode()
            req=urllib.request.Request('https://snapinsta.im/process',data=form,headers={'User-Agent':'Mozilla/5.0','Content-Type':'application/x-www-form-urlencoded','Origin':'https://snapinsta.im','Referer':'https://snapinsta.im/','X-Requested-With':'XMLHttpRequest'})
            try:
                with urllib.request.build_opener(NoRedirect()).open(req,timeout=90) as r:
                    alt=r.read(3_000_001).decode()
                row['alternate_viewer_owner_matches']=bool(re.search(r'data-viewer-username=["\']'+re.escape(username)+r'["\']',alt,re.I))
                row['alternate_highlights']=len(re.findall('data-highlight-id=',alt))
                row['alternate_media_cards']=len(re.findall('data-profile-play=',alt))
            except urllib.error.HTTPError as exc: row['alternate_http']=exc.code
        if info.get('username','').lower()!=username or info.get('isPrivate') is not False:raise ValueError('privacy-owner')
        owner=str(info['id'])
        stories=json.loads(request(prefix+'/get-user-last-stories',{'userName':username,'isPrivate':False,'instagramUserId':owner},csrf))
        row['story_root_type']=type(stories).__name__;row['story_keys']=sorted(stories) if isinstance(stories,dict) else []
        items=stories.get('lastStories',[]) if isinstance(stories,dict) else stories
        row['stories']=len(items);row['exact_present']=any(str(x.get('id','')).split('_')[0]==exact for x in items)
        row['story_types']=sorted({str(x.get('type')) for x in items});row['owner_mismatches']=sum(str(x.get('owner_id',''))!=owner for x in items)
        tray=json.loads(request(prefix+'/get-user-highlights',{'userName':username,'userId':owner},csrf))
        row['highlight_type']=type(tray).__name__;row['highlights']=len(tray)
        row['highlight_item_keys']=sorted(tray[0]) if isinstance(tray,list) and tray else []
        if isinstance(tray,list) and tray:
            playlist=json.loads(request(prefix+'/get-highlight-stories',{'highlightId':'highlight:'+str(tray[0]['id']).removeprefix('highlight:')},csrf))
            row['first_highlight_items']=len(playlist);row['playlist_keys']=sorted(playlist[0]) if playlist else []
    except Exception as e:row['error']=type(e).__name__
    print(json.dumps(row))
