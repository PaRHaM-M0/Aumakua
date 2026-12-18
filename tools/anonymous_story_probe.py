"""Bounded, credential-free probes of endpoints explicitly found in reviewed OSS.
No copied service secrets, signature bypass, CAPTCHA solving, login, proxy rotation,
or arbitrary input. A service's refusal ends that service's probe. Bodies/URLs,
cookies and exception messages are never printed. Operational success is not media success.
"""
import json
import urllib.error
import urllib.request
import urllib.parse

SAMPLES = [
    ("instory-storiesig", "https://api.storiesig.com/stories/realrudyreyes"),
    ("storiesig-wrapper-profile", "https://storiesig.info/api/ig/userInfoByUsername/realrudyreyes"),
    ("anonyig-public-page", "https://anonyig.com/"),
    ("official-login-page", "https://www.instagram.com/accounts/login/"),
    ("official-profile-page", "https://www.instagram.com/realrudyreyes/"),
]


class SameOrigin(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        old, new = urllib.parse.urlsplit(req.full_url), urllib.parse.urlsplit(newurl)
        if new.scheme != "https" or new.hostname != old.hostname or new.port not in (None, 443):
            raise ValueError("redirect-origin")
        if any(x in new.path for x in ("challenge", "checkpoint", "consent")):
            raise PermissionError("restriction")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def schema(value, depth=0):
    if depth > 3:
        return type(value).__name__
    if isinstance(value, dict):
        return {k: schema(v, depth + 1) for k, v in list(value.items())[:24] if k.isidentifier()}
    if isinstance(value, list):
        return {"length": len(value), "first": schema(value[0], depth + 1) if value else None}
    return type(value).__name__


def main():
    opener = urllib.request.build_opener(SameOrigin())
    for label, url in SAMPLES:
        result = {"sample": label, "authenticated": False}
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0", "Accept": "application/json,text/html"})
            with opener.open(req, timeout=20) as response:
                data = response.read(2_000_001)
                result.update(http=response.status, bytes=len(data), content_type=response.headers.get_content_type())
                if len(data) > 2_000_000:
                    result["result"] = "size-limit"
                else:
                    try:
                        body = json.loads(data)
                        result.update(schema=schema(body), result="json-response-not-media-proof")
                    except (ValueError, UnicodeDecodeError):
                        text = data.decode("utf-8", errors="replace").lower()
                        result.update(result="html-not-media-proof", has_password_input='type="password"' in text,
                            has_login_shell='"is_logged_in":false' in text,
                            has_challenge=any(x in text for x in ("cf-chl-", "challenge_required", "captcha")),
                            script_tags=text.count("<script"), form_tags=text.count("<form"))
        except urllib.error.HTTPError as error:
            result.update(http=error.code, result="service-refused" if error.code in (401, 403, 429) else "http-error")
        except (PermissionError, ValueError):
            result["result"] = "redirect-or-challenge-stopped"
        except OSError:
            result["result"] = "transport-failed"
        print(json.dumps(result, sort_keys=True))


if __name__ == "__main__":
    main()
