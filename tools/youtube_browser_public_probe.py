"""Ordinary fresh Chromium playback of the reported public Short, then a bounded
transfer ONLY if the official page returns an OK player and a direct muxed URL.
No login, cookies export, alternate identities, proxy or CAPTCHA/token services.
Only allowlisted counts/statuses are logged; never page content or CDN URLs.
"""
import json
import base64
import pathlib
import re
import subprocess
import tempfile
import urllib.parse
import urllib.request

from selenium import webdriver
from selenium.webdriver.chrome.options import Options
from selenium.webdriver.support.ui import WebDriverWait


def main():
    result = {'sample': 'youtube-normal-browser-public-transfer', 'id': 'AVgcB5JUAAA', 'authenticated': False}
    driver = None
    try:
        options = Options()
        for option in ('--headless=new', '--no-sandbox', '--disable-dev-shm-usage'):
            options.add_argument(option)
        options.set_capability('goog:loggingPrefs', {'performance': 'ALL'})
        driver = webdriver.Chrome(options=options)
        driver.set_script_timeout(60)
        driver.set_page_load_timeout(40)
        driver.get('https://www.youtube.com/watch?v=AVgcB5JUAAA')
        response = WebDriverWait(driver, 20).until(lambda d: d.execute_script('return window.ytInitialPlayerResponse || null'))
        status = (response.get('playabilityStatus') or {}).get('status')
        result['player_status'] = status if status in ('OK', 'LOGIN_REQUIRED', 'UNPLAYABLE', 'ERROR') else 'other'
        if status != 'OK':
            result['result'] = 'not-publicly-playable-stopped'
            return
        driver.execute_script("const v=document.querySelector('video'); if(v){v.muted=true;v.play().catch(()=>{});}")
        try:
            WebDriverWait(driver, 30).until(lambda d: d.execute_script("const v=document.querySelector('video'); return !!v && v.currentTime > 0.1 && v.readyState >= 2"))
        except Exception:
            pass
        result['browser_video'] = driver.execute_script("const v=document.querySelector('video'); return v ? {present:true,ready:v.readyState,time:Math.floor(v.currentTime)} : {present:false}")
        served = []
        for log in driver.get_log('performance'):
            message = json.loads(log['message']).get('message') or {}
            if message.get('method') != 'Network.responseReceived':
                continue
            response_info = message.get('params', {}).get('response') or {}
            candidate = urllib.parse.urlsplit(response_info.get('url') or '')
            if (candidate.scheme == 'https' and (candidate.hostname or '').endswith('.googlevideo.com')
                    and candidate.path == '/videoplayback' and response_info.get('status') in (200, 206)):
                served.append(response_info['url'])
        result['successful_browser_media_responses'] = len(served)
        formats = (response.get('streamingData') or {}).get('formats') or []
        usable = [f for f in formats if f.get('url') and f.get('audioQuality') and 0 < f.get('height', 0) <= 720]
        result['direct_muxed_formats'] = len(usable)
        # Prefer a URL the official player actually fetched over an untransformed
        # URL in its initial response. Both must belong to an OK public player.
        muxed_itags = {str(f.get('itag')) for f in formats}
        selected = next((u for u in served if urllib.parse.parse_qs(urllib.parse.urlsplit(u).query).get('itag', [''])[0] in muxed_itags), None)
        if selected is None and usable:
            selected = min(usable, key=lambda f: f.get('height', 9999))['url']
        if selected is None:
            result['result'] = 'no-public-direct-muxed-format'
            return
        url = urllib.parse.urlsplit(selected)
        if (url.scheme != 'https' or url.username or url.port not in (None, 443)
                or not (url.hostname or '').endswith('.googlevideo.com') or url.path != '/videoplayback'):
            result['result'] = 'unexpected-media-origin-stopped'
            return
        # Normal in-page fetch, with no cookies. This is not a CAPTCHA handler and
        # never runs when playability requires login/verification.
        transfer = driver.execute_async_script("""const url=arguments[0],done=arguments[arguments.length-1];
            (async()=>{const r=await fetch(url,{credentials:'omit'});
            if(!r.ok){done({status:r.status});return;}
            const reader=r.body.getReader(),chunks=[];let size=0;
            while(true){const x=await reader.read();if(x.done)break;size+=x.value.length;
                if(size>33554432){await reader.cancel();done({limited:true});return;}chunks.push(x.value);}
            const blob=new Blob(chunks),f=new FileReader();f.onload=()=>done({status:r.status,contentRange:r.headers.get('Content-Range'),data:f.result.split(',')[1]});
            f.readAsDataURL(blob);})().catch(()=>done({networkError:true}));""", selected)
        result['browser_fetch_status'] = transfer.get('status')
        if not transfer.get('data'):
            result['result'] = 'public-browser-transfer-unavailable'
            result['size_limited'] = bool(transfer.get('limited'))
            return
        with tempfile.TemporaryDirectory(prefix='public-browser-media-') as directory:
            target = pathlib.Path(directory) / 'sample.mp4'
            media_bytes = base64.b64decode(transfer['data'], validate=True)
            if not media_bytes or len(media_bytes) > 32 * 1024 * 1024:
                raise ValueError('invalid-media-size')
            total = len(media_bytes)
            expected = next((int(f['contentLength']) for f in formats
                             if str(f.get('itag')) == urllib.parse.parse_qs(url.query).get('itag', [''])[0]
                             and str(f.get('contentLength', '')).isdigit()), None)
            content_range = re.fullmatch(r'bytes ([0-9]+)-([0-9]+)/([0-9]+)', transfer.get('contentRange') or '')
            ranged_url = 'range' in urllib.parse.parse_qs(url.query)
            if content_range:
                complete = (int(content_range[1]) == 0 and int(content_range[2]) + 1 == int(content_range[3]) == total)
            elif expected is not None:
                complete = total == expected
            else:
                complete = transfer.get('status') == 200 and not ranged_url
            if not complete:
                result.update(result='partial-response-not-accepted', bytes=total)
                return
            target.write_bytes(media_bytes)
            process = subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'stream=codec_type',
                                      '-of', 'json', str(target)], capture_output=True, timeout=30)
            streams = json.loads(process.stdout).get('streams') or [] if process.returncode == 0 else []
            video = any(s.get('codec_type') == 'video' for s in streams)
            audio = any(s.get('codec_type') == 'audio' for s in streams)
            result.update(result='transferred-and-tracks-validated' if video and audio else 'invalid-or-missing-tracks',
                          video=video, audio=audio, bytes=total)
    except Exception as error:
        result.update(result='unavailable-stopped', error_type=type(error).__name__)
    finally:
        if driver is not None:
            try:
                driver.quit()
            except Exception:
                pass
        print(json.dumps(result), flush=True)


if __name__ == '__main__':
    main()
