"""Normal credential-free Chromium navigation. No login, proxies, challenge handling,
endpoint guessing or fingerprint modifications. Only sanitized counts are emitted.
"""
import io
import json
import time
import urllib.request
from selenium import webdriver
from selenium.webdriver.chrome.options import Options
from PIL import Image


def main():
    options = Options()
    options.add_argument("--headless=new")
    options.add_argument("--no-sandbox")
    options.add_argument("--disable-dev-shm-usage")
    driver = webdriver.Chrome(options=options)
    driver.set_page_load_timeout(35)
    try:
        for username in ("nasa", "natgeo", "instagram"):
            result = {"sample": "chromium-public-post-covers", "username": username, "authenticated": False}
            try:
                driver.get("https://www.instagram.com/" + username + "/")
                time.sleep(5)
                if "/accounts/" in driver.current_url or "/challenge/" in driver.current_url:
                    result["result"] = "login-or-challenge-stopped"
                    print(json.dumps(result), flush=True)
                    break
                images = driver.execute_script("""return Array.from(document.querySelectorAll('a[href]')).filter(a=>/^\\/(p|reel)\\/[A-Za-z0-9_-]+\\//.test(a.getAttribute('href'))).map(a=>({path:a.getAttribute('href').split('?')[0],url:a.querySelector('img')?.currentSrc||a.querySelector('img')?.src})).filter(x=>x.url?.startsWith('https://')).slice(0,6);""")
                unique = list({item["path"]: item for item in images}.values())
                result["post_cover_links"] = len(unique)
                if not unique:
                    result["result"] = "no-public-post-links-stopped"
                    print(json.dumps(result), flush=True)
                    break
                decoded = []
                for item in unique:
                    request = urllib.request.Request(item["url"], headers={"Referer": "https://www.instagram.com/"})
                    with urllib.request.urlopen(request, timeout=25) as response:
                        raw = response.read(8_000_001)
                        if len(raw) > 8_000_000:
                            raise ValueError("bounded-cover-size")
                    with Image.open(io.BytesIO(raw)) as image:
                        image.load()
                        decoded.append([image.width, image.height])
                result.update(result="real-post-links-and-covers-decoded", decoded_covers=decoded)
                print(json.dumps(result), flush=True)
                time.sleep(3)
            except Exception as error:
                result.update(result="unavailable-stopped", error_type=type(error).__name__)
                print(json.dumps(result), flush=True)
                break
    finally:
        driver.quit()


if __name__ == "__main__":
    main()
