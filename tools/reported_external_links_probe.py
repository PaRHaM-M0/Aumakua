"""Bounded probes of the two user-reported public links. No account, proxies,
challenge solvers, cookie exports, signed URLs or upstream stderr in logs."""
import json
import urllib.request
import urllib.parse
import http.cookiejar
import urllib.error
import yt_dlp

UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36'


def main():
    result = {'sample': 'reported-pinterest-board', 'authenticated': False}
    jar = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
    def get(url):
        request = urllib.request.Request(url, headers={'User-Agent': UA, 'Accept':'application/json,text/html', 'Referer':'https://www.pinterest.com/'})
        with opener.open(request, timeout=30) as response:
            raw = response.read(8_000_001)
            if len(raw) > 8_000_000: raise ValueError('size')
            return response.url, raw
    try:
        url, _ = get('https://pin.it/4qgNPmofs')
        parts = urllib.parse.urlsplit(url)
        if parts.hostname not in ('www.pinterest.com', 'pinterest.com'): raise ValueError('host')
        path = parts.path.strip('/')
        result['resolved_path'] = path
        owner, slug = path.split('/')[:2]
        def resource(name, options):
            query = urllib.parse.urlencode({'source_url':'/'+path+'/', 'data':json.dumps({'options':options,'context':{}})})
            _, raw = get('https://www.pinterest.com/resource/'+name+'Resource/get/?'+query)
            root = json.loads(raw).get('resource_response') or {}
            error = root.get('error')
            if error: raise ValueError('resource-refusal')
            return root.get('data')
        board = resource('Board', {'username':owner,'slug':slug,'field_set_key':'detailed'})
        result['board_keys'] = sorted(board)
        result['pin_count'] = board.get('pin_count')
        feed = resource('BoardFeed', {'board_id':board['id'],'board_url':'/'+path+'/', 'page_size':250,'field_set_key':'react_grid_pin','gated':False,'filter_section_pins':False,'prepend':False})
        result['feed_count'] = len(feed) if isinstance(feed,list) else None
        result['feed_media_keys'] = sorted({k for pin in feed if isinstance(pin,dict) for k in pin}) if isinstance(feed,list) else []
        _, raw = get('https://widgets.pinterest.com/v3/pidgets/boards/'+path+'/pins/')
        widget = json.loads(raw).get('data') or {}
        result['widget_board_fields'] = {k:v for k,v in (widget.get('board') or {}).items() if k in ('id','name','pin_count','url')}
        result['widget_pin_count'] = len(widget.get('pins') or [])
        result['widget_image_sizes'] = [sorted((pin.get('images') or {}).keys()) for pin in (widget.get('pins') or [])[:3]]
        result['result']='schema-inspected'
    except urllib.error.HTTPError as error:
        result.update(result='http-refusal-stopped', http=error.code)
    except Exception as error:
        result.update(result='unavailable-stopped', error_type=type(error).__name__)
    print("::notice title=Reported external link::" + json.dumps(result), flush=True)
    # The public embed is an independent listing, not a resource-API retry.
    # Inspect its declared count before considering it a full-board source.
    widget_result = {'sample':'reported-pinterest-public-embed','authenticated':False}
    try:
        _, raw = get('https://widgets.pinterest.com/v3/pidgets/boards/Parhamofficial/blue/pins/')
        data = json.loads(raw).get('data') or {}
        widget_result['board'] = {k:v for k,v in (data.get('board') or {}).items() if k in ('id','pin_count','url','name')}
        widget_result['pins'] = len(data.get('pins') or [])
        widget_result['pin_keys'] = sorted({k for pin in data.get('pins') or [] for k in pin})
        widget_result['image_sizes'] = [sorted((pin.get('images') or {}).keys()) for pin in (data.get('pins') or [])[:3]]
        pins = data.get('pins') or []
        widget_result['video_pin_count'] = sum(bool(p.get('is_video')) for p in pins)
        widget_result['empty_image_pin_count'] = sum(not p.get('images') for p in pins)
        widget_result['story_pin_count'] = sum(bool((p.get('story_pin_data') or {}).get('pages')) for p in pins)
        widget_result['embed_pin_count'] = sum(bool((p.get('embed') or {}).get('src')) for p in pins)
        # Compare actual bytes from three same-hash CDN originals. Never log CDN
        # addresses, infer dimensions from a URL, or count HTTP metadata as decode.
        import io
        import re
        from PIL import Image
        samples = []
        for pin in [p for p in pins if p.get('images') and not p.get('is_video')][:3]:
            renditions = list(pin['images'].values())
            best = max(renditions, key=lambda i: (i.get('width') or 0)*(i.get('height') or 0))
            candidate = re.sub(r'^https://i\.pinimg\.com/[0-9]+x(?:[0-9]+)?/', 'https://i.pinimg.com/originals/', best.get('url') or '')
            sample = {'served_width':best.get('width'),'served_height':best.get('height')}
            try:
                _, raw = get(candidate)
                with Image.open(io.BytesIO(raw)) as image:
                    image.load()
                    sample.update(result='transferred-and-decoded',width=image.width,height=image.height,bytes=len(raw))
            except Exception as error:
                sample.update(result='unavailable',error_type=type(error).__name__)
            samples.append(sample)
        widget_result['original_transfers'] = samples
        widget_result['result'] = 'schema-inspected'
    except urllib.error.HTTPError as error:
        widget_result.update(result='http-refusal-stopped',http=error.code)
    except Exception as error:
        widget_result.update(result='unavailable',error_type=type(error).__name__)
    print('::notice title=Reported external link::'+json.dumps(widget_result),flush=True)
    class Logger:
        def debug(self, message): pass
        def warning(self, message): pass
        def error(self, message): pass
    result={'sample':'reported-youtube-short','id':'AVgcB5JUAAA','authenticated':False,'engine':yt_dlp.version.__version__}
    try:
        with yt_dlp.YoutubeDL({'quiet':True,'logger':Logger(),'noplaylist':True,'socket_timeout':25,'retries':0,'extractor_retries':0,'skip_download':True}) as engine:
            info = engine.extract_info('https://www.youtube.com/shorts/AVgcB5JUAAA', download=False)
            formats=info.get('formats') or []
            result.update(result='metadata-returned',formats=len(formats),video_formats=sum(x.get('vcodec') not in (None,'none') for x in formats),audio_formats=sum(x.get('acodec') not in (None,'none') for x in formats))
    except Exception as error:
        text=str(error).lower()
        code='verification' if 'not a bot' in text or 'sign in to confirm' in text else 'javascript' if 'javascript' in text else 'unavailable'
        result.update(result='refusal-stopped',code=code)
    print("::notice title=Reported external link::" + json.dumps(result), flush=True)


if __name__ == '__main__': main()
