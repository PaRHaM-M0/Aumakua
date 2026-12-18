"""SoundCloud-only Android bridge around Streamrip's pinned SoundcloudClient.
The bridge exposes only creator-enabled original downloads; it never uses Streamrip
for another provider or falls back to its public HLS stream.
"""
from __future__ import annotations

import asyncio
import json
import os
import re
import sys
import types
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

MAX_RESPONSE = 12 * 1024 * 1024
MAX_AUDIO = 512 * 1024 * 1024


def _allowed_host(host: str | None) -> bool:
    if not host:
        return False
    host = host.lower().rstrip(".")
    return host == "soundcloud.com" or host.endswith(".soundcloud.com") or host == "sndcdn.com" or host.endswith(".sndcdn.com")


class _Redirects(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        absolute = urllib.parse.urljoin(req.full_url, newurl)
        parsed = urllib.parse.urlsplit(absolute)
        if parsed.scheme != "https" or not _allowed_host(parsed.hostname):
            raise urllib.error.URLError("SoundCloud redirect host not allowed")
        return super().redirect_request(req, fp, code, msg, headers, absolute)


_OPENER = urllib.request.build_opener(_Redirects())


def _read_response(url: str, params=None, headers=None, limit=MAX_RESPONSE):
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme != "https" or not _allowed_host(parsed.hostname):
        raise ValueError("SoundCloud host not allowed")
    if params:
        query = urllib.parse.urlencode(params, doseq=True)
        url += ("&" if parsed.query else "?") + query
    request = urllib.request.Request(url, headers=headers or {})
    try:
        response = _OPENER.open(request, timeout=35)
    except urllib.error.HTTPError as response:
        pass
    with response:
        final = urllib.parse.urlsplit(response.geturl())
        if final.scheme != "https" or not _allowed_host(final.hostname):
            raise ValueError("SoundCloud final host not allowed")
        body = response.read(limit + 1)
        if len(body) > limit:
            raise ValueError("SoundCloud response too large")
        return response.status, response.headers, body


class _Content:
    def __init__(self, body):
        self._body = body

    async def read(self):
        return self._body


class _ResponseContext:
    def __init__(self, url, params=None, headers=None):
        self.url, self.params, self.headers = url, params, headers

    async def __aenter__(self):
        self.status, self.headers_out, body = await asyncio.to_thread(
            _read_response, self.url, self.params, self.headers
        )
        self._body = body
        self.content = _Content(body)
        return self

    async def __aexit__(self, *_):
        return False

    async def json(self):
        return json.loads(self._body.decode("utf-8"))

    async def text(self, encoding="utf-8"):
        return self._body.decode(encoding, errors="replace")


class _Session:
    def __init__(self, *_, **__):
        pass

    def get(self, url, params=None, headers=None, **_):
        return _ResponseContext(url, params, headers)


# Streamrip's SoundCloud client only needs an aiohttp-shaped GET context. The
# Android app uses stdlib TLS/urllib and restricts redirects to SoundCloud hosts.
aiohttp = types.ModuleType("aiohttp")
aiohttp.ClientSession = _Session
aiohttp.TCPConnector = lambda **_: None
sys.modules["aiohttp"] = aiohttp

aiolimiter = types.ModuleType("aiolimiter")
class _Limiter:
    def __init__(self, *_): pass
    async def __aenter__(self): return self
    async def __aexit__(self, *_): return False
aiolimiter.AsyncLimiter = _Limiter
sys.modules["aiolimiter"] = aiolimiter

# Load the exact upstream SoundCloud client without importing unrelated Streamrip
# providers/configuration (or its Deezer crypto/conversion code).
streamrip = types.ModuleType("streamrip")
streamrip.__path__ = [str(Path(__file__).resolve().parent / "streamrip")]
sys.modules["streamrip"] = streamrip
client_pkg = types.ModuleType("streamrip.client")
client_pkg.__path__ = [str(Path(__file__).resolve().parent / "streamrip" / "client")]
sys.modules["streamrip.client"] = client_pkg
config_mod = types.ModuleType("streamrip.config")
config_mod.Config = object
sys.modules["streamrip.config"] = config_mod
exceptions_mod = types.ModuleType("streamrip.exceptions")
class NonStreamableError(Exception): pass
exceptions_mod.NonStreamableError = NonStreamableError
sys.modules["streamrip.exceptions"] = exceptions_mod
utils_pkg = types.ModuleType("streamrip.utils")
utils_pkg.__path__ = []
sys.modules["streamrip.utils"] = utils_pkg
ssl_mod = types.ModuleType("streamrip.utils.ssl_utils")
ssl_mod.get_aiohttp_connector_kwargs = lambda **_: {}
sys.modules["streamrip.utils.ssl_utils"] = ssl_mod

# Streamrip's downloader module also contains unrelated service crypto and HLS
# code. Only its data carrier is needed: downloads below use its authorized
# /tracks/{id}/download URL and preserve the uploaded bytes unchanged.
downloadable_mod = types.ModuleType("streamrip.client.downloadable")
class Downloadable: pass
class SoundcloudDownloadable:
    def __init__(self, session, info):
        self.session = session
        self.url = info["url"]
        self.file_type = info["type"]
downloadable_mod.Downloadable = Downloadable
downloadable_mod.SoundcloudDownloadable = SoundcloudDownloadable
sys.modules["streamrip.client.downloadable"] = downloadable_mod

from streamrip.client.soundcloud import SoundcloudClient  # noqa: E402


def _new_client(client_id="", app_version=""):
    soundcloud = types.SimpleNamespace(client_id=client_id, app_version=app_version, quality=0)
    downloads = types.SimpleNamespace(requests_per_minute=30, verify_ssl=True)
    session = types.SimpleNamespace(soundcloud=soundcloud, downloads=downloads)
    file = types.SimpleNamespace(soundcloud=types.SimpleNamespace(client_id="", app_version=""))
    config = types.SimpleNamespace(session=session, file=file)
    return SoundcloudClient(config)


def _public_track(raw):
    user = raw.get("user") or {}
    duration = raw.get("duration")
    return {
        "id": str(raw.get("id", "")).split("|", 1)[0],
        "title": str(raw.get("title") or ""),
        "artist": str(user.get("username") or raw.get("publisher_metadata", {}).get("artist") or ""),
        "duration_ms": int(duration) if isinstance(duration, (int, float)) else 0,
        "thumbnail": str(raw.get("artwork_url") or ""),
        "description": str(raw.get("description") or ""),
        "license": str(raw.get("license") or ""),
        "downloadable": raw.get("downloadable") is True and raw.get("has_downloads_left") is True,
        "streamable": raw.get("streamable") is True and raw.get("policy") != "BLOCK",
        "has_drm": raw.get("has_drm") is True,
    }


async def _resolve(url, client_id="", app_version=""):
    client = _new_client(client_id, app_version)
    await client.login()
    raw = await client.resolve_url(url)
    if raw.get("kind") != "track":
        raise ValueError("SoundCloud track URL required")
    result = _public_track(raw)
    result["client_id"] = client.config.client_id
    result["app_version"] = client.config.app_version
    return client, raw, result


def _emit(obj):
    print(json.dumps(obj, ensure_ascii=False, separators=(",", ":")), flush=True)


def _download_original(url, path):
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme != "https" or not _allowed_host(parsed.hostname):
        raise ValueError("SoundCloud download host not allowed")
    request = urllib.request.Request(url, headers={"User-Agent": "Aumakua SoundCloud authorized transfer"})
    temp = path + ".part"
    total = 0
    try:
        with _OPENER.open(request, timeout=40) as response, open(temp, "wb") as out:
            final = urllib.parse.urlsplit(response.geturl())
            if final.scheme != "https" or not _allowed_host(final.hostname):
                raise ValueError("SoundCloud download redirect not allowed")
            content_type = (response.headers.get("Content-Type") or "").split(";", 1)[0].lower()
            if content_type and not (content_type.startswith("audio/") or content_type in ("application/octet-stream", "binary/octet-stream")):
                raise ValueError("SoundCloud original is not an audio file")
            length = int(response.headers.get("Content-Length") or "0")
            if length > MAX_AUDIO:
                raise ValueError("SoundCloud original too large")
            while True:
                chunk = response.read(256 * 1024)
                if not chunk:
                    break
                total += len(chunk)
                if total > MAX_AUDIO:
                    raise ValueError("SoundCloud original too large")
                out.write(chunk)
        if total <= 0:
            raise ValueError("SoundCloud original empty")
        os.replace(temp, path)
        disposition = response.headers.get("Content-Disposition", "")
        name = re.search(r"filename\*?=(?:UTF-8''|\")?([^\";]+)", disposition, re.I)
        ext = Path(urllib.parse.unquote(name.group(1))).suffix.lower().lstrip(".") if name else ""
        if ext not in {"mp3", "flac", "wav", "aiff", "aif", "m4a", "aac", "ogg", "opus"}:
            ext = {"audio/mpeg": "mp3", "audio/flac": "flac", "audio/wav": "wav", "audio/x-wav": "wav", "audio/aiff": "aiff", "audio/mp4": "m4a"}.get(content_type, "bin")
        return total, ext
    finally:
        try: os.remove(temp)
        except FileNotFoundError: pass


async def main(args):
    if args == ["self-test"]:
        sample = {"id": 123, "media": {"transcodings": []}, "streamable": True,
                  "policy": "ALLOW", "downloadable": True, "has_downloads_left": True}
        custom_id = SoundcloudClient._get_custom_id(sample)
        if custom_id != "123|_original_download":
            raise RuntimeError("Streamrip SoundCloud client smoke test failed")
        _emit({"ok": True, "library": "streamrip", "version": "2.2.0", "mode": "soundcloud-original"})
        return
    if len(args) < 2 or len(args) > 5:
        raise ValueError("Invalid Streamrip bridge arguments")
    operation, url = args[0], args[1]
    if operation not in {"probe", "download"}:
        raise ValueError("Invalid Streamrip operation")
    if operation == "download" and len(args) not in (3, 5):
        raise ValueError("Invalid Streamrip download arguments")
    if operation == "probe" and len(args) not in (2, 4):
        raise ValueError("Invalid Streamrip probe arguments")
    output = args[2] if operation == "download" else None
    token_index = 3 if operation == "download" else 2
    client_id = args[token_index] if len(args) > token_index else ""
    app_version = args[token_index + 1] if len(args) > token_index + 1 else ""
    client, raw, info = await _resolve(url, client_id, app_version)
    # All media is denied unless the creator enabled SoundCloud's own download
    # and the track is streamable and not DRM-protected.
    if not info["streamable"] or info["has_drm"]:
        raise ValueError("SoundCloud media unavailable")
    if operation == "probe":
        _emit({"ok": True, "track": info, "client_id": client.config.client_id,
               "app_version": client.config.app_version})
        return
    if not info["downloadable"]:
        raise ValueError("Creator-enabled SoundCloud download required")
    # resolve_url() already applied Streamrip's custom-id marker.
    custom_id = str(raw.get("id", ""))
    if not custom_id.endswith("|" + SoundcloudClient.ORIGINAL_DOWNLOAD):
        raise ValueError("Creator-enabled SoundCloud original unavailable")
    item = await client.get_downloadable(custom_id, 0)
    if item.file_type != "original":
        raise ValueError("Streamrip did not return the creator original")
    size, extension = await asyncio.to_thread(_download_original, item.url, output)
    _emit({"ok": True, "bytes": size, "extension": extension, "track": info,
           "client_id": client.config.client_id, "app_version": client.config.app_version})


if __name__ == "__main__":
    try:
        asyncio.run(main(sys.argv[1:]))
    except Exception as exc:
        # Do not print upstream exception text: it may contain a signed URL.
        _emit({"ok": False, "error": type(exc).__name__})
        raise SystemExit(2)
