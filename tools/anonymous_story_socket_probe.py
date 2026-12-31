"""One public Socket.IO lookup identified in MIT skyhong2002/chumei source.
New anonymous service session only; no Instagram credentials, no copied keys,
no retries after a refusal, bounded polling, no tokens/URLs/bodies in output.
"""
import http.cookiejar
import json
import re
import time
import urllib.error
import urllib.parse
import urllib.request

from anonymous_story_browser_probe import media_probe

BASE = "https://insta-stories-viewer.com"


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        raise ValueError("redirect-stopped")


def main():
    result = {"sample": "insta-stories-viewer-socket", "instagram_login": False}
    opener = urllib.request.build_opener(NoRedirect(), urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    deadline = time.monotonic() + 90
    def request(path, data=None):
        if time.monotonic() >= deadline:
            raise TimeoutError()
        req = urllib.request.Request(BASE + path, data=data.encode() if data is not None else None, headers={
            "User-Agent": "Mozilla/5.0", "Origin": BASE, "Referer": BASE + "/realrudyreyes/",
            "Accept": "application/json,text/plain,*/*", "Content-Type": "text/plain;charset=UTF-8",
        })
        with opener.open(req, timeout=12) as response:
            raw = response.read(2_000_001)
            if len(raw) > 2_000_000:
                raise ValueError("size")
            return raw.decode("utf-8")
    try:
        token = json.loads(request("/connect/"))["token"]
        root = "/socket.io/?EIO=4&transport=polling"
        info_handshake = request(root)
        if not info_handshake.startswith("0"): raise ValueError("handshake")
        info_sid = json.loads(info_handshake[1:])["sid"]
        if not isinstance(info_sid, str) or not re.fullmatch(r"[A-Za-z0-9_-]{1,256}", info_sid): raise ValueError("handshake")
        info_path = root + "&sid=" + info_sid
        request(info_path, "40")
        request(info_path)
        request(info_path, "42" + json.dumps(["search", {"username": "realrudyreyes", "date": int(time.time()*1000), "token": token, "serverType": "user-info"}], separators=(",", ":")))
        for _ in range(6):
            packets = request(info_path).split("\x1e")
            info_done = False
            for packet in packets:
                if packet == "2": request(info_path, "3"); continue
                if not packet.startswith("42"): continue
                event = json.loads(packet[2:])
                if event[0] != "searchResult": continue
                info = event[1].get("data") or {}
                owner = info.get("user") or {}
                result.update(profile_username_matches=owner.get("username") == "realrudyreyes",
                    profile_id_matches=str(owner.get("id") or owner.get("pk")) == "1428711664",
                    profile_private=owner.get("is_private"), profile_schema=sorted(owner.keys())[:30])
                info_done = True
            if info_done: break
        handshake = request(root)
        if not handshake.startswith("0"):
            raise ValueError("handshake")
        sid = json.loads(handshake[1:])["sid"]
        if not isinstance(sid, str) or not isinstance(token, str) or len(sid) > 256 or len(token) > 2048:
            raise ValueError("handshake")
        path = root + "&sid=" + urllib.parse.quote(sid, safe="")
        request(path, "40")
        request(path)
        event = ["search", {"username": "realrudyreyes", "date": int(time.time() * 1000), "token": token, "serverType": "stories"}]
        request(path, "42" + json.dumps(event, separators=(",", ":")))
        result["result"] = "no-verified-result"
        for _ in range(6):
            packets = request(path).split("\x1e")
            for packet in packets:
                if packet == "2":
                    request(path, "3")
                    continue
                if not packet.startswith("42"):
                    continue
                event = json.loads(packet[2:])
                if not isinstance(event, list) or len(event) < 2 or event[0] != "searchResult":
                    continue
                data = event[1]["data"]
                if data.get("status") != "success":
                    result["result"] = "service-denied-or-unavailable"
                    return
                user = data.get("user") or {}
                reels = user.get("reels")
                if not isinstance(reels, list):
                    raise ValueError("payload")
                hosts = set()
                for reel in reels:
                    for field in ("video_url", "display_url", "thumbnail_src"):
                        value = reel.get(field)
                        if isinstance(value, str):
                            host = urllib.parse.urlsplit(value).hostname
                            if host and re.fullmatch(r"[a-z0-9.-]{1,253}", host): hosts.add(host)
                ids = [x.get("id") for x in reels]
                result.update(story_username_matches=user.get("username") == "realrudyreyes",
                    story_privacy_known=isinstance(user.get("is_private"), bool),
                    story_private=user.get("is_private"), public_item_ids=[v for v in ids[:3] if isinstance(v, str) and re.fullmatch(r"[A-Za-z0-9_-]{1,30}", v)],
                    public_rendition_filenames=[{k: v for k, v in reel.items() if k in ("video_url_filename", "display_url_filename") and isinstance(v, str) and re.fullmatch(r"[A-Za-z0-9_.-]{1,160}", v)} for reel in reels[:2]],
                    id_shapes=[{"type": type(value).__name__, "length": len(str(value)),
                    "decimal": bool(re.fullmatch(r"[0-9]+(?:_[0-9]+)?", str(value))),
                    "shortcode": bool(re.fullmatch(r"[A-Za-z0-9_-]{5,20}", str(value))),
                    "has_colon": ":" in str(value), "has_equals": "=" in str(value),
                    "has_space": " " in str(value)} for value in ids[:3]], media_hosts=sorted(hosts),
                    reel_keys=sorted(key for key in (reels[0] if reels else {}) if key.isidentifier() and len(key) < 60),
                    result="public-result-not-yet-media-proof", items=len(reels),
                    video_items=sum(str(x.get("is_video")).lower() == "true" for x in reels),
                    items_with_video_url=sum(bool(x.get("video_url")) for x in reels),
                    items_with_image_url=sum(bool(x.get("display_url") or x.get("thumbnail_src")) for x in reels))
                if reels:
                    first = reels[0]
                    url = first.get("video_url") if str(first.get("is_video")).lower() == "true" else first.get("display_url") or first.get("thumbnail_src")
                    if isinstance(url, str) and len(url) <= 20000:
                        if not url.startswith("https://"):
                            url = "https://cdn.iqsaved.com/img2.php?url=" + urllib.parse.quote(url, safe="")
                        result["first_transfer"] = media_probe(url)
                    else: result["first_transfer"] = "rendition-missing"
                    poster = first.get("display_url") or first.get("thumbnail_src")
                    if isinstance(poster, str) and len(poster) <= 20000 and not (
                        isinstance(result.get("first_transfer"), dict) and result["first_transfer"].get("http") in (401, 403, 429)):
                        # This exact public proxy contract is in the reviewed MIT
                        # client; opaque response handles are not direct CDN URLs.
                        result["poster_transfer"] = media_probe("https://cdn.iqsaved.com/img2.php?url=" + urllib.parse.quote(poster, safe=""))
                    page = request("/realrudyreyes/")
                    scripts = re.findall(r'<script[^>]+src=[\"\']([^\"\']+)', page, re.I)
                    endpoints, surfaces = set(), set()
                    for src in scripts[:6]:
                        target = urllib.parse.urlsplit(urllib.parse.urljoin(BASE, src))
                        if target.scheme != "https" or target.hostname != "insta-stories-viewer.com": continue
                        script = request(target.path + ("?" + target.query if target.query else ""))
                        endpoints.update(re.findall(r'cdn\.iqsaved\.com/([a-zA-Z0-9/_.-]+)', script))
                        surfaces.update(re.findall(r'serverType\s*:\s*[\"\']([a-zA-Z_-]{1,30})', script))
                    result["public_cdn_endpoint_paths"] = sorted(endpoints)
                    result["public_server_types"] = sorted(surfaces)
                return
    except urllib.error.HTTPError as error:
        result.update(http=error.code, result="http-refusal-stopped")
    except Exception as error:
        result.update(result="transport-or-protocol-unavailable", error_type=type(error).__name__)
    finally:
        print(json.dumps(result, sort_keys=True))


if __name__ == "__main__":
    main()
