"""Ordinary fresh Chromium playback of the reported public Short, then a bounded
transfer ONLY if the official page returns an OK player and a direct muxed URL.
No login, cookies export, alternate identities, proxy or CAPTCHA/token services.
Only allowlisted counts/statuses are logged; never page content or CDN URLs.
"""
import json
import pathlib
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
        driver = webdriver.Chrome(options=options)
        driver.set_page_load_timeout(40)
        driver.get('https://www.youtube.com/watch?v=AVgcB5JUAAA')
        response = WebDriverWait(driver, 20).until(lambda d: d.execute_script('return window.ytInitialPlayerResponse || null'))
        status = (response.get('playabilityStatus') or {}).get('status')
        result['player_status'] = status if status in ('OK', 'LOGIN_REQUIRED', 'UNPLAYABLE', 'ERROR') else 'other'
        if status != 'OK':
            result['result'] = 'not-publicly-playable-stopped'
            return
        result['browser_video'] = driver.execute_script('''const v = document.querySelector('video');
            if (!v) return {present:false}; v.muted=true; v.play().catch(()=>{});
            return {present:true, ready:v.readyState, time:Math.floor(v.currentTime)};''')
        formats = (response.get('streamingData') or {}).get('formats') or []
        usable = [f for f in formats if f.get('url') and f.get('audioQuality') and 0 < f.get('height', 0) <= 720]
        result['direct_muxed_formats'] = len(usable)
        if not usable:
            result['result'] = 'no-public-direct-muxed-format'
            return
        item = min(usable, key=lambda f: f.get('height', 9999))
        url = urllib.parse.urlsplit(item['url'])
        if (url.scheme != 'https' or url.username or url.port not in (None, 443)
                or not (url.hostname or '').endswith('.googlevideo.com') or url.path != '/videoplayback'):
            result['result'] = 'unexpected-media-origin-stopped'
            return
        user_agent = driver.execute_script('return navigator.userAgent')
        request = urllib.request.Request(item['url'], headers={'User-Agent': user_agent, 'Referer': 'https://www.youtube.com/'})
        with tempfile.TemporaryDirectory(prefix='public-browser-media-') as directory:
            target = pathlib.Path(directory) / 'sample.mp4'
            with urllib.request.urlopen(request, timeout=30) as stream, target.open('wb') as output:
                total = 0
                while True:
                    block = stream.read(65536)
                    if not block:
                        break
                    total += len(block)
                    if total > 32 * 1024 * 1024:
                        raise ValueError('transfer-limit')
                    output.write(block)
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
