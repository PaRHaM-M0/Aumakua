"""Ordinary official-page rendering diagnosis, NOT successful-account-login evidence.
No credentials, cookies, input values, response bodies, CAPTCHA solving or TLS override.
"""
import json
import shutil
import time
import urllib.parse


def main():
    from selenium import webdriver
    from selenium.webdriver.chrome.options import Options
    from selenium.webdriver.chrome.service import Service
    result = {'sample': 'official-instagram-login-form', 'account_login_verified': False}
    driver = None
    try:
        options = Options()
        options.add_argument('--headless=new')
        options.add_argument('--no-sandbox')
        options.add_argument('--disable-dev-shm-usage')
        options.add_argument('--window-size=430,900')
        options.set_capability('goog:loggingPrefs', {'performance': 'ALL', 'browser': 'ALL'})
        service = Service(shutil.which('chromedriver')) if shutil.which('chromedriver') else Service()
        driver = webdriver.Chrome(service=service, options=options)
        driver.set_page_load_timeout(35)
        driver.get('https://www.instagram.com/accounts/login/')
        # No resubmission or alternate-origin requests after a main-frame refusal.
        for _ in range(20):
            statuses = []
            for entry in driver.get_log('performance'):
                try:
                    message = json.loads(entry['message'])['message']
                    p = message.get('params', {})
                    if message.get('method') == 'Network.responseReceived' and p.get('type') == 'Document':
                        r = p.get('response', {})
                        url = urllib.parse.urlsplit(r.get('url', ''))
                        if url.hostname in ('www.instagram.com', 'instagram.com'):
                            statuses.append(int(r['status']))
                except (ValueError, KeyError):
                    pass
            result.setdefault('document_statuses', []).extend(statuses)
            if any(s in (401, 403, 429, 451) for s in statuses):
                result['result'] = 'official-http-refusal-stopped'
                return
            data = driver.execute_script("""const visible=e=>{const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.display!=='none';};
                return {passwordFields:[...document.querySelectorAll('input[type=password]')].filter(visible).length,
                  usernameFields:[...document.querySelectorAll('input[name=username],input[autocomplete=username]')].filter(visible).length,
                  bodyCharacters:(document.body?.innerText||'').trim().length,
                  frames:[...document.querySelectorAll('iframe')].filter(visible).length,
                  readyState:document.readyState};""")
            result['render'] = data
            path = urllib.parse.urlsplit(driver.current_url)
            result['official_origin'] = path.scheme == 'https' and path.hostname == 'www.instagram.com'
            if result['official_origin'] and data['passwordFields'] and data['usernameFields']:
                result['result'] = 'official-login-form-visible-not-authenticated'
                return
            text = driver.find_element('tag name', 'body').text.lower()
            if any(s in text for s in ('verify you are human', 'too many requests', 'please wait a few minutes', 'access denied')):
                result['result'] = 'official-refusal-or-challenge-stopped'
                return
            time.sleep(1)
        result['result'] = 'official-login-form-not-visible'
    except Exception as error:
        result.update(result='render-or-transport-unavailable', error_type=type(error).__name__)
    finally:
        if driver is not None:
            try: driver.quit()
            except Exception: pass
        print(json.dumps(result, sort_keys=True), flush=True)


if __name__ == '__main__':
    main()
