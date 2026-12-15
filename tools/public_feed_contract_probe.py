"""Bounded credential-free official feed schema check. Never logs HTML, tokens or media URLs."""
import http.cookiejar
import json
import re
import urllib.error
import urllib.parse
import urllib.request


def main():
    result = {"sample": "public-profile-feed", "username": "nasa", "authenticated": False}
    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    def request(path, fields=None):
        headers = {"User-Agent": "Mozilla/5.0", "X-IG-App-ID": "936619743392459", "Referer": "https://www.instagram.com/nasa/"}
        data = urllib.parse.urlencode(fields).encode() if fields else None
        with opener.open(urllib.request.Request("https://www.instagram.com" + path, data=data, headers=headers), timeout=25) as response:
            raw = response.read(4_000_001)
            if len(raw) > 4_000_000:
                raise ValueError("bounded-response-size")
            if response.url.startswith("https://www.instagram.com/accounts/"):
                raise ValueError("login-wall-stopped")
            return raw.decode()
    def walk(value):
        if isinstance(value, dict):
            yield value
            for child in value.values():
                yield from walk(child)
        elif isinstance(value, list):
            for child in value:
                yield from walk(child)
    try:
        html = request("/nasa/")
        nodes = []
        for script in re.findall(r"<script\b[^>]*>(.*?)</script>", html, re.S | re.I):
            try:
                value, _ = json.JSONDecoder().raw_decode(script.strip())
                nodes.extend(walk(value))
            except (ValueError, RecursionError):
                pass
        users = [n for n in nodes if isinstance(n.get("xig_user_by_username"), dict)]
        result["relay_profile_records"] = len(users)
        matching = [n["xig_user_by_username"] for n in users if n["xig_user_by_username"].get("username") == "nasa"]
        result["matching_profile_keys"] = sorted({k for n in matching for k in n})
        connections = [n for n in nodes if isinstance(n.get("edges"), list) and isinstance(n.get("page_info"), dict)]
        result["embedded_connections"] = [{"edge_count": len(n["edges"]), "node_keys": sorted({k for e in n["edges"][:2] for k in (e.get("node") or {})})} for n in connections[:8]]
        relay = next((n.get("id") for n in matching if n.get("id") and str(n.get("id")) != str(n.get("pk"))), None)
        if relay and not connections:
            variables = {"id": relay, "after": None, "before": None, "first": 12, "last": None,
                         "__relay_internal__pv__PolarisSEOIsCrawlerrelayprovider": False}
            fields = {"doc_id": "28904005159232689", "variables": json.dumps(variables), "fb_api_caller_class": "RelayModern",
                      "fb_api_req_friendly_name": "PolarisLoggedOutDesktopWWWProfilePostsTabContentQuery_connection", "server_timestamps": "true"}
            token = re.search(r'"LSD",\[\],\{"token":"([^"\n]+)"', html)
            if token:
                fields["lsd"] = token[1]
            response = json.loads(request("/api/graphql", fields))
            result["feed_root_keys"] = sorted(response)
            data = response.get("data") or {}
            result["feed_data_keys"] = sorted(data)
            result["feed_connections"] = [len(n["edges"]) for n in walk(data) if isinstance(n.get("edges"), list)]
            result["errors"] = [{"code": e.get("code"), "summary": str(e.get("summary", ""))[:120]} for e in response.get("errors", [])[:3]]
        result["result"] = "schema-inspected-not-account-verification"
    except urllib.error.HTTPError as error:
        result.update(result="http-refusal-stopped", http=error.code)
    except Exception as error:
        result.update(result="unavailable", error_type=type(error).__name__)
        if isinstance(error, ValueError) and str(error) in {"bounded-response-size", "login-wall-stopped"}:
            result["reason"] = str(error)
    print(json.dumps(result, sort_keys=True), flush=True)
    # Read linked public source only. Do not execute JS or guess service endpoints.
    review = {"sample": "public-provider-feed-source", "authenticated": False}
    try:
        from html.parser import HTMLParser
        class Scripts(HTMLParser):
            def __init__(self): super().__init__(); self.urls = []
            def handle_starttag(self, tag, attrs):
                if tag == "script":
                    value = dict(attrs).get("src", "")
                    if value: self.urls.append(urllib.parse.urljoin("https://storynavigation.com/", value))
        req = urllib.request.Request("https://storynavigation.com/en/user/realrudyreyes", headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(req, timeout=25) as response:
            page = response.read(3_000_001).decode()
        parser = Scripts(); parser.feed(page)
        paths = set()
        snippets = []
        for url in [u for u in parser.urls if urllib.parse.urlsplit(u).netloc == "storynavigation.com"][:3]:
            with urllib.request.urlopen(url, timeout=20) as response:
                raw = response.read(3_000_001)
                if len(raw) > 3_000_000: continue
                code = raw.decode()
            paths.update(re.findall(r"/mystorysaver-data/[A-Za-z0-9_/-]+", code))
            for match in list(re.finditer(r"get-user-post|userPosts|user-posts|loadPosts", code, re.I))[:4]:
                snippets.append(code[max(0, match.start()-120):match.end()+180])
        review.update(paths=sorted(paths), post_contract_snippets=snippets[:8])
    except Exception as error:
        review["unavailable"] = type(error).__name__
    print(json.dumps(review, sort_keys=True), flush=True)


if __name__ == "__main__":
    main()
