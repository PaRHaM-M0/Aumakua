"""One bounded, credential-free probe using yt-dlp's supported Android VR client.
No proxies, cookies, PO-token providers, external plugins or challenge bypasses.
Logs only allowlisted results; a metadata result alone is not download acceptance.
"""
import json
import pathlib
import shutil
import subprocess
import tempfile

import yt_dlp


def main():
    result = {'sample': 'reported-short', 'video_id': 'AVgcB5JUAAA',
              'client': 'android_vr', 'engine': yt_dlp.version.__version__, 'authenticated': False}
    class Logger:
        def debug(self, message): pass
        def warning(self, message): pass
        def error(self, message): pass
    try:
        with tempfile.TemporaryDirectory(prefix='public-short-') as directory:
            options = {'quiet': True, 'logger': Logger(), 'noplaylist': True,
                       'socket_timeout': 25, 'retries': 0, 'extractor_retries': 0,
                       'fragment_retries': 0, 'cachedir': False,
                       'extractor_args': {'youtube': {'player_client': ['android_vr']}},
                       'format': 'b[height<=720][acodec!=none]/bv[height<=720]+ba',
                       'max_filesize': 32 * 1024 * 1024,
                       'outtmpl': directory + '/sample.%(ext)s'}
            with yt_dlp.YoutubeDL(options) as engine:
                info = engine.extract_info('https://www.youtube.com/watch?v=AVgcB5JUAAA', download=True)
                result['returned_formats'] = len(info.get('formats') or [])
            files = [path for path in pathlib.Path(directory).iterdir()
                     if path.is_file() and path.suffix in ('.mp4', '.mkv', '.webm')]
            if len(files) != 1 or files[0].stat().st_size <= 0:
                raise ValueError('missing-output')
            if not shutil.which('ffprobe'):
                raise ValueError('validator-unavailable')
            process = subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'stream=codec_type',
                                      '-of', 'json', str(files[0])], capture_output=True, timeout=30)
            if process.returncode:
                raise ValueError('decode-failed')
            streams = json.loads(process.stdout).get('streams') or []
            video = any(stream.get('codec_type') == 'video' for stream in streams)
            audio = any(stream.get('codec_type') == 'audio' for stream in streams)
            result.update(result='transferred-and-tracks-validated' if video and audio else 'missing-tracks',
                          video=video, audio=audio, bytes=files[0].stat().st_size)
    except Exception as error:
        text = str(error).lower()
        code = ('verification' if 'not a bot' in text or 'sign in to confirm' in text else
                'token-required' if 'po token' in text or 'po_token' in text else
                'rate-limit' if '429' in text else
                'format-unavailable' if 'format' in text else 'extractor-or-access')
        result.update(result='unavailable-stopped', code=code)
    print('::notice title=Supported YouTube client::' + json.dumps(result), flush=True)


if __name__ == '__main__':
    main()
