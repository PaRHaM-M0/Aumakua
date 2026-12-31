"""Ordinary, credential-free Chromium UI probes of reviewed anonymous viewers.
No stealth patches, CAPTCHA interaction, signature extraction, stored login cookies,
proxies, certificate overrides or arbitrary input. Print aggregate evidence only.
A displayed challenge/refusal stops the service; no retry or alternate endpoint.
"""
import json
import shutil
import subprocess
import tempfile
import time
import urllib.parse
import urllib.error
import urllib.request

USERNAME = "realrudyreyes"
SAMPLES = [
    ("anonyig-browser", "https://anonyig.com/en/iganony/"),
    ("storiesig-browser", "https://storiesig.info/en1/"),
    ("instanavigation-browser", "https://instanavigation.com/user-profile/realrudyreyes/"),
]


def refused(driver):
    title = driver.title.lower()
    text = driver.find_element("tag name", "body").text.lower()[:5000]
    return any(x in title + " " + text for x in (
        "just a moment", "verify you are human", "access denied", "too many requests",
        "checking your browser", "performing security verification", "captcha", "403 forbidden", "429 too many",
    ))


def media_probe(url):
    parsed = urllib.parse.urlsplit(url)
    allowed = ("cdninstagram.com", "fbcdn.net", "anonyig.com", "storiesig.info", "instanavigation.com", "cdn.iqsaved.com")
    if parsed.scheme != "https" or parsed.username or parsed.password or parsed.port not in (None, 443) or not any(
        parsed.hostname == host or (parsed.hostname or "").endswith("." + host) for host in allowed
    ):
        return "media-host-not-reviewed"
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, *args, **kwargs):
            raise ValueError("redirect-stopped")
    opener = urllib.request.build_opener(NoRedirect())
    try:
        with opener.open(urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0", "Accept": "*/*",
            "Referer": "https://insta-stories-viewer.com/" if parsed.hostname == "cdn.iqsaved.com" else "https://www.instagram.com/"}), timeout=25) as response:
            mime = response.headers.get_content_type()
            if not mime.startswith(("image/", "video/")):
                return "non-media-content-type"
            data = response.read(30_000_001)
            if not data or len(data) > 30_000_000:
                return "media-size-limit"
        with tempfile.NamedTemporaryFile() as target:
            target.write(data)
            target.flush()
            probe = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "stream=codec_type,width,height", "-of", "json", target.name],
                capture_output=True, text=True, timeout=20)
            valid = probe.returncode == 0 and any(x.get("width", 0) > 0 and x.get("height", 0) > 0 for x in json.loads(probe.stdout).get("streams", []))
        return {"validated": valid, "bytes": len(data), "content_type": mime}
    except urllib.error.HTTPError as error:
        return {"validated": False, "http": error.code, "reason": "media-http-refusal"}
    except Exception as error:
        return {"validated": False, "reason": "media-transfer-failed", "error_type": type(error).__name__}


def main():
    from selenium import webdriver
    from selenium.webdriver.chrome.options import Options
    from selenium.webdriver.chrome.service import Service
    from selenium.webdriver.common.by import By
    from selenium.webdriver.support.ui import WebDriverWait
    for name, url in SAMPLES:
        result = {"sample": name, "instagram_login": False}
        driver = None
        try:
            options = Options()
            options.add_argument("--headless=new")
            options.set_capability("goog:loggingPrefs", {"performance": "ALL"})
            options.add_argument("--no-sandbox")
            options.add_argument("--disable-dev-shm-usage")
            options.add_argument("--window-size=1280,1000")
            service = Service(shutil.which("chromedriver")) if shutil.which("chromedriver") else Service()
            driver = webdriver.Chrome(service=service, options=options)
            driver.set_page_load_timeout(30)
            driver.get(url)
            statuses = []
            frame = driver.execute_cdp_cmd("Page.getFrameTree", {})["frameTree"]["frame"]["id"]
            for entry in driver.get_log("performance"):
                message = json.loads(entry["message"])["message"]
                params = message.get("params", {})
                if message.get("method") == "Network.responseReceived" and params.get("type") == "Document" and params.get("frameId") == frame:
                    statuses.append(int(params["response"]["status"]))
            result["main_document_statuses"] = statuses
            if any(code in (401, 403, 429) for code in statuses):
                result["result"] = "service-http-refusal-stopped"
                continue
            WebDriverWait(driver, 20).until(lambda d: refused(d) or d.find_elements(By.CSS_SELECTOR,
                "form.search-form input.search-form__input, input.search[placeholder='@username or link'], .profile-media-list a.download-btn[href]"))
            if refused(driver):
                result["result"] = "service-challenge-stopped"
                continue
            actual = urllib.parse.urlsplit(driver.current_url)
            expected = urllib.parse.urlsplit(url).hostname
            if actual.scheme != "https" or actual.hostname != expected:
                result["result"] = "cross-origin-navigation-stopped"
                continue
            search = driver.find_elements(By.CSS_SELECTOR, "form.search-form input.search-form__input, input.search[placeholder='@username or link']")
            result["search_fields"] = len(search)
            if search:
                search[0].send_keys(USERNAME)
                submit = driver.find_elements(By.CSS_SELECTOR, "button.search-form__button")
                if not submit:
                    result["result"] = "search-submit-missing"
                    continue
                submit[0].click()
                WebDriverWait(driver, 30).until(lambda d: refused(d) or d.find_elements(By.CSS_SELECTOR, "button.tabs-component__button, .error-message__text"))
                if refused(driver):
                    result["result"] = "service-challenge-stopped"
                    continue
                tabs = driver.find_elements(By.CSS_SELECTOR, "button.tabs-component__button")
                stories = [tab for tab in tabs if tab.text.strip().lower() == "stories"]
                if not stories or not stories[0].is_enabled():
                    result["result"] = "stories-tab-unavailable"
                    continue
                stories[0].click()
                WebDriverWait(driver, 30).until(lambda d: refused(d) or d.find_elements(By.CSS_SELECTOR, ".profile-media-list a.download-btn[href], .error-message__text"))
            if refused(driver):
                result["result"] = "service-challenge-stopped"
                continue
            links = driver.find_elements(By.CSS_SELECTOR, ".profile-media-list a.download-btn[href], .profile-media-list a.button__download[href]")
            result.update(result="media-links-found" if links else "no-verified-media", media_links=len(links))
            if links:
                result["first_transfer"] = media_probe(links[0].get_attribute("href"))
        except Exception as error:
            result.update(result="browser-or-service-unavailable", error_type=type(error).__name__)
        finally:
            if driver:
                driver.quit()
            print(json.dumps(result, sort_keys=True))


if __name__ == "__main__":
    main()
