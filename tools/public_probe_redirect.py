"""Ordinary canonical GET navigation only; no cross-origin/POST/challenge redirects."""
import urllib.parse
import urllib.request


class PublicPageRedirect(urllib.request.HTTPRedirectHandler):
    max_redirections = 4
    max_repeats = 1

    def __init__(self, host): self.host = host

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        old = urllib.parse.urlsplit(req.full_url)
        new = urllib.parse.urlsplit(newurl)
        if (req.get_method() != 'GET' or old.hostname != self.host or
                new.scheme != 'https' or new.hostname != self.host or
                new.port not in (None, 443) or new.username or new.password or
                new.query or any(k in new.path.lower() for k in ('challenge', 'captcha', 'checkpoint', 'verify', 'login'))):
            raise ValueError('redirect-stopped')
        return super().redirect_request(req, fp, code, msg, headers, newurl)
