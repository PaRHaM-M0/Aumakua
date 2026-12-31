"""Android bridge for pinned Streamrip metadata adapters and SoundCloud originals.
Deezer operations expose metadata search/resolve only; the Deezer download API is never called.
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
MAX_METADATA_RESPONSE = 1024 * 1024
MAX_DEEZER_METADATA_REQUESTS = 16  # search plus five tracks, each with track/artist/album metadata lookups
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


def _allowed_deezer_url(url: str) -> bool:
    parsed = urllib.parse.urlsplit(url)
    return (parsed.scheme == "https" and parsed.hostname == "api.deezer.com" and
            parsed.username is None and parsed.password is None and parsed.port is None)


class _DeezerRedirects(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        absolute = urllib.parse.urljoin(req.full_url, newurl)
        if not _allowed_deezer_url(absolute):
            raise urllib.error.URLError("Deezer metadata redirect host not allowed")
        return super().redirect_request(req, fp, code, msg, headers, absolute)


_DEEZER_OPENER = urllib.request.build_opener(_DeezerRedirects())


class _RequestsHTTPError(Exception): pass
class _RequestsConnectionError(Exception): pass
class _RequestsTimeout(Exception): pass


class _DeezerResponse:
    def __init__(self, body, status):
        self._body, self.status_code = body, status

    def json(self):
        return json.loads(self._body.decode("utf-8"))


class _DeezerSession:
    """Minimal requests-shaped adapter restricted to public Deezer metadata endpoints."""
    def __init__(self, *_, **__):
        self.calls = 0

    def get(self, url, params=None, headers=None, timeout=20, **_):
        self.calls += 1
        if self.calls > MAX_DEEZER_METADATA_REQUESTS:
            raise _RequestsHTTPError("Deezer metadata request limit exceeded")
        parsed = urllib.parse.urlsplit(url)
        path = parsed.path or "/"
        if not _allowed_deezer_url(url) or not (
            path == "/search/track" or re.fullmatch(r"/track/[0-9]{1,20}", path) or
            re.fullmatch(r"/artist/[0-9]{1,20}", path) or
            re.fullmatch(r"/album/[0-9]{1,20}(?:/tracks)?", path)
        ):
            raise ValueError("Deezer metadata endpoint not allowed")
        query = dict(params or {})
        if set(query) - {"q", "index", "limit", "strict", "order"}:
            raise ValueError("Deezer metadata parameters not allowed")
        if path == "/search/track":
            term = str(query.get("q") or "").strip()
            try:
                limit = int(query.get("limit", 5))
                index = int(query.get("index", 0))
            except (TypeError, ValueError):
                raise ValueError("Invalid Deezer search bounds")
            if not term or len(term) > 300 or not 1 <= limit <= 5 or index != 0:
                raise ValueError("Invalid Deezer search bounds")
        request_url = url
        if query:
            request_url += ("&" if parsed.query else "?") + urllib.parse.urlencode(query)
        request = urllib.request.Request(request_url, headers=headers or {})
        try:
            response = _DEEZER_OPENER.open(request, timeout=min(max(int(timeout), 1), 20))
        except urllib.error.HTTPError as error:
            raise _RequestsHTTPError("Deezer metadata request refused") from error
        except (urllib.error.URLError, TimeoutError) as error:
            raise _RequestsConnectionError("Deezer metadata unavailable") from error
        with response:
            if not _allowed_deezer_url(response.geturl()):
                raise ValueError("Deezer metadata final host not allowed")
            body = response.read(MAX_METADATA_RESPONSE + 1)
            if len(body) > MAX_METADATA_RESPONSE:
                raise ValueError("Deezer metadata response too large")
            return _DeezerResponse(body, response.status)


# deezer-py expects requests, but this bridge deliberately supplies only a
# metadata-only implementation above; no cookie or download methods are exposed.
requests = types.ModuleType("requests")
requests.Session = _DeezerSession
requests.ConnectionError = _RequestsConnectionError
requests.Timeout = _RequestsTimeout
requests.HTTPError = _RequestsHTTPError
requests.exceptions = types.SimpleNamespace(
    ConnectionError=_RequestsConnectionError, Timeout=_RequestsTimeout, HTTPError=_RequestsHTTPError
)
requests.cookies = types.SimpleNamespace(create_cookie=lambda **_: None)
sys.modules["requests"] = requests


class _DisabledAES:
    MODE_ECB = 1
    @staticmethod
    def new(*_, **__):
        raise RuntimeError("Deezer download crypto is disabled in metadata bridge")


cryptodome = types.ModuleType("Cryptodome")
cipher_mod = types.ModuleType("Cryptodome.Cipher")
cipher_mod.AES = _DisabledAES
cryptodome.Cipher = cipher_mod
sys.modules["Cryptodome"] = cryptodome
sys.modules["Cryptodome.Cipher"] = cipher_mod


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

# Load only the pinned SoundCloud and Deezer clients; Streamrip's CLI, provider
# dispatcher, conversion stack, and account/configuration modules stay excluded.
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
class AuthenticationError(Exception): pass
class MissingCredentialsError(Exception): pass
exceptions_mod.NonStreamableError = NonStreamableError
exceptions_mod.AuthenticationError = AuthenticationError
exceptions_mod.MissingCredentialsError = MissingCredentialsError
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
class DeezerDownloadable:
    def __init__(self, *_, **__):
        raise RuntimeError("Deezer downloads are disabled in metadata bridge")
downloadable_mod.Downloadable = Downloadable
downloadable_mod.SoundcloudDownloadable = SoundcloudDownloadable
downloadable_mod.DeezerDownloadable = DeezerDownloadable
sys.modules["streamrip.client.downloadable"] = downloadable_mod

from streamrip.client.soundcloud import SoundcloudClient  # noqa: E402
from streamrip.client.deezer import DeezerClient  # noqa: E402


def _new_client(client_id="", app_version=""):
    soundcloud = types.SimpleNamespace(client_id=client_id, app_version=app_version, quality=0)
    downloads = types.SimpleNamespace(requests_per_minute=30, verify_ssl=True)
    session = types.SimpleNamespace(soundcloud=soundcloud, downloads=downloads)
    file = types.SimpleNamespace(soundcloud=types.SimpleNamespace(client_id="", app_version=""))
    config = types.SimpleNamespace(session=session, file=file)
    return SoundcloudClient(config)


def _new_deezer_client():
    deezer_config = types.SimpleNamespace(arl="")
    downloads = types.SimpleNamespace(verify_ssl=True, requests_per_minute=30)
    config = types.SimpleNamespace(session=types.SimpleNamespace(deezer=deezer_config, downloads=downloads))
    return DeezerClient(config)


def _metadata_key_summary(value):
    if not isinstance(value, dict):
        return "none"
    keys = [str(key) for key in value if re.fullmatch(r"[A-Za-z0-9_]{1,24}", str(key))]
    return ",".join(sorted(keys)[:6]) or "none"


def _cover_field_diagnostics(album):
    if not isinstance(album, dict):
        return "none"
    statuses = []
    aliases = {"cover_xl": "xl", "cover_big": "big", "cover_medium": "med", "cover": "cover",
               "picture_xl": "pxl", "picture_big": "pbig", "picture_medium": "pmed", "picture": "pic"}
    for key, alias in aliases.items():
        if key not in album:
            continue
        value = str(album.get(key) or "")
        if not value:
            status = "empty"
        elif len(value) > 2048:
            status = "long"
        else:
            try:
                parsed = urllib.parse.urlsplit(value)
                if parsed.scheme != "https": status = "scheme"
                elif parsed.username is not None or parsed.password is not None: status = "auth"
                elif parsed.port is not None: status = "port"
                elif parsed.hostname not in {"e-cdns-images.dzcdn.net", "cdns-images.dzcdn.net", "cdn-images.dzcdn.net"}: status = "host"
                elif not parsed.path.startswith("/images/"): status = "path"
                else: status = "valid"
            except (TypeError, ValueError):
                status = "bad"
        statuses.append(f"{alias}-{status}")
    return ",".join(statuses) or "none"


def _safe_deezer_cover(value):
    if not value or len(value) > 2048:
        return False
    try:
        parsed = urllib.parse.urlsplit(value)
        return (parsed.scheme == "https" and parsed.hostname in
                {"e-cdns-images.dzcdn.net", "cdns-images.dzcdn.net", "cdn-images.dzcdn.net"} and parsed.username is None and
                parsed.password is None and parsed.port is None and parsed.path.startswith("/images/"))
    except (TypeError, ValueError):
        return False


def _public_deezer_track(raw, source="deezer.search"):
    track_id = str(raw.get("id", ""))
    title = str(raw.get("title") or "").strip()
    artist_obj = raw.get("artist") or {}
    artist = str(artist_obj.get("name") or "").strip() if isinstance(artist_obj, dict) else ""
    album_obj = raw.get("album") or {}
    cover = ""
    cover_source = ""
    if isinstance(album_obj, dict):
        for key in ("cover_xl", "cover_big", "cover_medium", "cover", "picture_xl", "picture_big", "picture_medium", "picture"):
            candidate = str(album_obj.get(key) or "")
            if _safe_deezer_cover(candidate):
                cover, cover_source = candidate, f"{source}.album.{key}"
                break
    metadata_sources = {
        "title": f"{source}.title" if title else f"unavailable:{source}.title-empty",
        "artist": f"{source}.artist.name" if artist else f"unavailable:{source}.artist-name-empty",
        "cover": cover_source or f"unavailable:{source}.album-cover-empty-or-untrusted",
    }
    if not re.fullmatch(r"[0-9]{1,20}", track_id) or not title:
        return None
    preview = str(raw.get("preview") or "")
    parsed_preview = urllib.parse.urlsplit(preview)
    preview_host = (parsed_preview.hostname or "").lower()
    try:
        preview_has_no_port = parsed_preview.port is None
    except ValueError:
        preview_has_no_port = False
    valid_preview = (
        parsed_preview.scheme == "https" and parsed_preview.username is None and
        parsed_preview.password is None and preview_has_no_port and
        ((re.fullmatch(r"cdns-preview-[a-z0-9-]+\.dzcdn\.net", preview_host) and
          parsed_preview.path.startswith("/stream/") and parsed_preview.path.lower().endswith(".mp3")) or
         (preview_host == "cdnt-preview.dzcdn.net" and parsed_preview.path.startswith("/") and
          ".." not in parsed_preview.path.split("/"))) and len(preview) <= 2048
    )
    return {"id": track_id, "title": title[:500], "artist": artist[:300],
            "cover": cover or None, "metadata_sources": metadata_sources,
            "metadata_debug": {"artist_keys": _metadata_key_summary(artist_obj),
                               "album_keys": _metadata_key_summary(album_obj),
                               "album_cover_fields": _cover_field_diagnostics(album_obj)},
            "preview": preview if valid_preview else None,
            "url": f"https://www.deezer.com/track/{track_id}"}


async def _enrich_deezer_search_track(client, track):
    """Use bounded public track, artist and album metadata lookups; never request audio."""
    if track["artist"] and track["cover"]:
        return track, False, False
    try:
        raw = await asyncio.to_thread(client.client.api.get_track, track["id"])
    except Exception:
        for field in ("artist", "cover"):
            if not track[field]:
                track["metadata_sources"][field] = "unavailable:deezer.track-detail-lookup-failed"
        return track, True, False
    detail = _public_deezer_track(raw, source="deezer.track") if isinstance(raw, dict) else None
    search_debug = track.get("metadata_debug") or {}
    debug = {
        "search_artist_keys": search_debug.get("artist_keys", "none"),
        "search_album_keys": search_debug.get("album_keys", "none"),
        "search_cover_fields": search_debug.get("album_cover_fields", "none"),
        "track_artist_keys": _metadata_key_summary(raw.get("artist")) if isinstance(raw, dict) else "none",
        "track_album_keys": _metadata_key_summary(raw.get("album")) if isinstance(raw, dict) else "none",
        "track_cover_fields": _cover_field_diagnostics(raw.get("album")) if isinstance(raw, dict) else "none",
        "artist_lookup_keys": "not-requested", "album_lookup_keys": "not-requested",
        "album_lookup_cover_fields": "not-requested",
    }
    track["metadata_debug"] = debug
    if detail is None:
        for field in ("artist", "cover"):
            if not track[field]:
                track["metadata_sources"][field] = "unavailable:deezer.track-detail-empty"
        return track, True, False
    recovered = False
    if not track["artist"] and detail["artist"]:
        track["artist"] = detail["artist"]
        track["metadata_sources"]["artist"] = detail["metadata_sources"]["artist"]
        recovered = True
    if not track["cover"] and detail["cover"]:
        track["cover"] = detail["cover"]
        track["metadata_sources"]["cover"] = detail["metadata_sources"]["cover"]
        recovered = True

    artist_obj = raw.get("artist") if isinstance(raw, dict) else None
    artist_id = str(artist_obj.get("id", "")) if isinstance(artist_obj, dict) else ""
    artist_lookup = "not-attempted"
    if not track["artist"] and re.fullmatch(r"[0-9]{1,20}", artist_id):
        artist_lookup = "empty"
        try:
            artist_detail = await asyncio.to_thread(client.client.api.get_artist, artist_id)
            debug["artist_lookup_keys"] = _metadata_key_summary(artist_detail)
            artist_name = str(artist_detail.get("name") or "").strip() if isinstance(artist_detail, dict) else ""
            if artist_name:
                track["artist"] = artist_name[:300]
                track["metadata_sources"]["artist"] = "deezer.artist.name"
                recovered = True
            else:
                artist_lookup = "empty"
        except Exception:
            artist_lookup = "failed"

    album_obj = raw.get("album") if isinstance(raw, dict) else None
    album_id = str(album_obj.get("id", "")) if isinstance(album_obj, dict) else ""
    album_lookup = "not-attempted"
    if not track["cover"] and re.fullmatch(r"[0-9]{1,20}", album_id):
        album_lookup = "empty"
        try:
            album_detail = await asyncio.to_thread(client.client.api.get_album, album_id)
            debug["album_lookup_keys"] = _metadata_key_summary(album_detail)
            debug["album_lookup_cover_fields"] = _cover_field_diagnostics(album_detail)
            if isinstance(album_detail, dict):
                album_track = _public_deezer_track({"id": track["id"], "title": track["title"],
                    "artist": {}, "album": album_detail}, source="deezer")
                if album_track and album_track["cover"]:
                    track["cover"] = album_track["cover"]
                    track["metadata_sources"]["cover"] = album_track["metadata_sources"]["cover"]
                    recovered = True
                else:
                    album_lookup = "empty-or-untrusted"
        except Exception:
            album_lookup = "failed"

    if not track["artist"]:
        reason = "artist-id-missing" if artist_lookup == "not-attempted" else f"artist-lookup-{artist_lookup}"
        track["metadata_sources"]["artist"] = (
            f"unavailable:deezer.{reason}:search={debug['search_artist_keys']}:track={debug['track_artist_keys']}:lookup={debug['artist_lookup_keys']}")
    if not track["cover"]:
        reason = "album-id-missing" if album_lookup == "not-attempted" else f"album-lookup-{album_lookup}"
        track["metadata_sources"]["cover"] = (
            f"unavailable:deezer.{reason}:cover-fields={debug['search_cover_fields']}/{debug['track_cover_fields']}/{debug['album_lookup_cover_fields']}:"
            f"keys={debug['search_album_keys']}/{debug['track_album_keys']}/{debug['album_lookup_keys']}")
    return track, True, recovered


async def _deezer_search(query):
    client = _new_deezer_client()
    pages = await client.search("track", query, limit=5)
    rows = pages[0].get("data", []) if pages else []
    tracks = []
    seen = set()
    incomplete_count = 0
    detail_attempts = 0
    detail_failures = 0
    recovered_artists = 0
    recovered_covers = 0
    for row in rows[:5]:
        if not isinstance(row, dict):
            incomplete_count += 1
            continue
        track = _public_deezer_track(row)
        if track is None:
            incomplete_count += 1
            continue
        if track["id"] not in seen:
            seen.add(track["id"])
            if not track["artist"] or not track["cover"]:
                track, attempted, recovered = await _enrich_deezer_search_track(client, track)
                detail_attempts += int(attempted)
                detail_failures += int(attempted and not recovered)
                recovered_artists += int(track["metadata_sources"].get("artist") == "deezer.track.artist.name")
                recovered_covers += int(track["metadata_sources"].get("cover", "").startswith("deezer.track.album."))
            tracks.append(track)
    total = pages[0].get("total", len(tracks)) if pages else 0
    return {"ok": True, "source": "deezer", "total": int(total) if isinstance(total, int) else len(tracks),
            "incomplete_count": incomplete_count,
            "metadata_enrichment": {"attempted": detail_attempts, "failed": detail_failures,
                                    "recovered_artists": recovered_artists, "recovered_covers": recovered_covers},
            "results": tracks}


async def _deezer_resolve(track_id):
    client = _new_deezer_client()
    raw = await client.get_metadata(track_id, "track")
    track = _public_deezer_track(raw, source="deezer.track")
    return {"ok": True, "source": "deezer", "total": 1 if track else 0,
            "results": [track] if track else []}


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
        if not _safe_deezer_cover("https://e-cdns-images.dzcdn.net/images/cover/ok.jpg") or \
                not _safe_deezer_cover("https://cdn-images.dzcdn.net/images/cover/ok.jpg") or \
                _safe_deezer_cover("https://user@e-cdns-images.dzcdn.net/images/cover/bad.jpg") or \
                _safe_deezer_cover("https://e-cdns-images.dzcdn.net:444/images/cover/bad.jpg") or \
                _safe_deezer_cover("https://e-cdns-images.dzcdn.net/redirect/bad.jpg") or \
                _cover_field_diagnostics({"cover_xl": "", "cover": "http://example.invalid/a"}) != "xl-empty,cover-scheme":
            raise RuntimeError("Deezer artwork host/path/empty-field diagnostics self-test failed")
        fixture_track = _public_deezer_track({
            "id": 123, "title": "Metadata fixture", "artist": {}, "album": {},
            "preview": "https://cdns-preview-7.dzcdn.net/stream/fixture.mp3"})
        async def search_fixture(*_args, **_kwargs):
            return [fixture_track]
        fixture_client = types.SimpleNamespace(
            search=search_fixture,
            client=types.SimpleNamespace(api=types.SimpleNamespace(
                get_track=lambda track_id: {"id": 123, "title": "Metadata fixture",
                    "artist": {"id": 456}, "album": {"id": 789}},
                get_artist=lambda artist_id: {"id": 456, "name": "Fixture artist"},
                get_album=lambda album_id: {"id": 789,
                    "cover_xl": "https://e-cdns-images.dzcdn.net/images/cover/fixture.jpg"})))
        enriched, attempted, recovered = await _enrich_deezer_search_track(fixture_client, fixture_track)
        result = {"total": 1, "results": [enriched], "metadata_enrichment": {
            "attempted": int(attempted), "recovered_covers": int(enriched["metadata_sources"].get("cover", "").startswith("deezer.album."))}}
        public = result["results"][0]
        if result.get("total") != 1 or not attempted or not recovered or public["id"] != "123" or \
                public.get("artist") != "Fixture artist" or \
                public.get("cover") != "https://e-cdns-images.dzcdn.net/images/cover/fixture.jpg" or \
                public.get("metadata_sources", {}).get("artist") != "deezer.artist.name" or \
                public.get("metadata_sources", {}).get("cover") != "deezer.album.cover_xl" or \
                result.get("metadata_enrichment", {}).get("recovered_covers") != 1 or \
                public.get("preview") != "https://cdns-preview-7.dzcdn.net/stream/fixture.mp3":
            raise RuntimeError("Streamrip Deezer search enrichment metadata-only self-test failed")
        _emit({"ok": True, "library": "streamrip", "version": "2.2.0",
               "mode": "soundcloud-original+deezer-metadata-only-search-enrichment"})
        return
    if len(args) == 2 and args[0] in {"deezer-search", "deezer-resolve"}:
        operation, value = args
        if operation == "deezer-search":
            query = value.strip()
            if not query or len(query) > 300 or re.match(r"(?i)^(?:https?://|www\.)", query):
                raise ValueError("Invalid Deezer metadata query")
            _emit(await _deezer_search(query))
        else:
            if not re.fullmatch(r"[0-9]{1,20}", value):
                raise ValueError("Invalid Deezer track ID")
            _emit(await _deezer_resolve(value))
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
