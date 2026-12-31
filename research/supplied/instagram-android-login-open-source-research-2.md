# Instagram Login on Android: An Open-Source Implementation Study

**Research question:** how do real open-source applications get a user from "tap Log in" to "an authorized Instagram content request actually succeeds with that identity", and what should an Android team implement?

**Date of investigation:** 2026-12-13
**Method:** source inspection of 12 pinned repositories (13 cloned) + 6 controlled (synthetic-response) test suites executed in an isolated sandbox + issue/maintenance review. No live Instagram account was used, and no credentials were requested or handled.

**Contents:** [1 Summary](#1-executive-summary) · [2 Scope](#2-scope-and-definition-of-successful-login) · [3 Method](#3-research-methodology-and-evidence-labels) · [4 Candidates](#4-candidate-project-comparison) · [5 Source walkthroughs](#5-detailed-source-code-walkthroughs) · [6 Strategies](#6-authentication-strategy-comparison) · [7 WebView lifecycle](#7-webview-and-browser-lifecycle-findings) · [8 Identity & transfer](#8-identity-verification-and-session-transfer-findings) · [9 Silent failures](#9-silent-failure-analysis) · [10 Security & risk](#10-security-and-account-risk-assessment) · [11 Tests](#11-tests-performed-and-observed-results) · [12 Architecture](#12-recommended-android-architecture) · [13 Roadmap](#13-implementation-roadmap-and-acceptance-criteria) · [14 Rejected](#14-rejected-approaches) · [15 Unknowns](#15-remaining-unknowns-and-targeted-experiments) · [16 Sources](#16-sources-and-pinned-implementation-references)

---

## Evidence labels used throughout

| Label | Meaning |
| --- | --- |
| **[SV]** Source-verified | I read the implementation at the pinned commit and quote the file/function. |
| **[CT]** Controlled-test verified | I executed the *real code* (or the exact serialisation/parse contract it depends on) against a local synthetic server. Proves behaviour on synthetic inputs only. |
| **[AIT]** Android integration-test verified | Would require an emulator/device run. **None were executed in this study** (see §11.4). |
| **[LVT]** Live authenticated-test verified | Would require a provisioned, authorised real account. **None were executed.** |
| **[DC]** Documented claim only | The project (or a third party) asserts it; I did not verify it. |
| **[UNV]** Unverified | Plausible but not established by any evidence I collected. |
| **[BROKEN]** Known broken or obsolete | Evidence that the approach no longer works, or the project is dead. |
| **[RT]** Reference-implementation test | Executed assertions against the reference lifecycle shipped with this study (`test-artifacts/reference/kotlin/`), not against a third-party project. |

Convention: a section headed *Observation* contains only what the evidence shows. A section headed *Hypothesis* contains interpretation, and is written so it can be falsified.

---

## 1. Executive summary

1. **There is no credible, widely-used, production-grade open-source Android Instagram login implementation.** The Android candidates that implement in-app Instagram login are small, recent, or abandoned: the most complete Android implementation found has **0 stars, 17 commits and a five-day development window** (Sept 2026); the most popular Android app in the sample (162 stars) deliberately has **no login at all**; the historically strongest Android client (**Barinsta**) was taken down by a Meta cease-and-desist in July 2021 and is dead. The engineering evidence for *what actually works* lives in the Python/CLI ecosystem — **instaloader**, **instagrapi**, **yt-dlp**, **gallery-dl** — which is where every Android project's ideas ultimately come from.

2. **"Login worked" is routinely confused with four different things, and every inspected Android project conflates at least two of them.** A cookie named `sessionid` appearing, a page navigating to `/`, a stored username, and a successfully authenticated identity are four distinct facts. The strongest implementations keep them separate, and the weakest store a cookie string and call it a session.

3. **The reliable architecture is: guest-first anonymous requests → app-owned WebView login → *identity-verifying* validation against an authenticated endpoint → attribute-preserving encrypted persistence → a separate authenticated client instance → bounded retry with cooldown → explicit invalidation.** That is the shape of the best implementation in the sample (`charleswoo1/video_downloader_android`), which is also the only one I found that refuses to mark a session `ACTIVE` without a username *and* a numeric user id from the server, and that treats an HTTP 429 as "keep the state you had" rather than "expire the user".

4. **The single most useful validation endpoint found in maintained code** is the authenticated web "edit profile" bootstrap: `GET https://www.instagram.com/api/v1/accounts/edit/web_form_data/` with `X-IG-App-ID: 936619743392459`. It is valuable because it returns *identity fields the server asserts* (`form_data.username`, a numeric id), not merely 200 OK. `current_user/?edit=true` (used by another project) is a second candidate. Neither is a stable contract — treat both as swappable strategies behind an interface **[SV]**.

5. **Login is not permission.** Capturing a session proves the app is holding the user's cookies; it does not authorise access to any particular account's stories or highlights. Applications must model *feature authorisation* bound to an identity (and re-evaluate it per target), and disclose that a third-party automated client is acting as the user. Every project that "supports stories and highlights after login" is relying on the session's ambient permissions, not on a grant.

6. **The "nothing happens" class of bug is real, reproducible from source, and almost never diagnosed.** Two causes are source-visible in *every* Android project in the sample: (a) **no `WebChromeClient.onCreateWindow` / `setSupportMultipleWindows`** anywhere in 12 repositories, so any `target=_blank`/popup step — including the Facebook-based sign-in path and some challenge flows — silently does nothing; (b) **no `onRenderProcessGone`** anywhere, so a WebView renderer kill leaves the login screen loading forever with no recovery. Both are cheap to fix and are in the recommendation (§12).

7. **Official APIs cannot replace this flow.** The Instagram Basic Display API was shut off on **2024-12-04**; its replacement, *Instagram API with Instagram Login*, is scoped to **Instagram professional (Business/Creator) accounts** and to that account's own publishing/comments/insights/messages. It cannot read another account's private media, and Meta documents no Stories/highlights read surface. Recommending OAuth here would produce a compliant app that cannot do the job (§5.6).

8. **The recommended strategy is defensible only with explicit risk handling.** WebView session capture is the only approach in the sample that actually reaches private media, stories and highlights — and it is the approach that Instagram's Terms of Service prohibit, that has produced documented account restrictions (Barinsta, instagrapi, yt-dlp issue reports), and that broke repeatedly in 2026 alone. The recommendation in §12 therefore couples the flow to hard product limits: guest-first, single explicit action per target, no bulk enumeration, per-feature disclosure, cooldown, and a "stop" path when challenged.

9. **Executing the two strongest implementations changed three conclusions [CT].** Source reading said “challenge is classified separately, transient failures are retained, and the validator returns a status”. Running the unmodified code against 29 scripted responses (§11.7) showed: **any `302` expires the session** — including a `302` with no `Location` (B27); **a challenge *demotes* a verified session** to `CONFIGURED` (B17), as does a `200` with no identity fields (B23), even though 429/5xx/404/malformed JSON are correctly retained (B13/B14/B20/B21); and `validateSession` returns **`Result.success` while the state is `EXPIRED`** (B9/B22), so `isSuccess` is not a login check. The same provider **verifies identity and then stores none of it** (§5.5). In the Python reference, `test_login()` resolves the lookup id from the `ds_user_id` cookie, issues zero requests without it, and returns whatever username the server sends **without cross-checking it against the account the user believes they signed into** (C1/C4/C6). Identity binding is therefore something every client must do itself — which is exactly what the reference lifecycle implements and asserts (§11.8, 46 executable checks).

---

## 2. Scope and definition of "successful login"

### 2.1 In scope

The complete lifecycle, for an Android application that must make *authenticated* Instagram requests after the user signs in:

open login → official Instagram web authentication (password, 2FA, challenge) → authenticated identity established → secure persistence → application recognises *which* account → subsequent authorized content requests use *that* session → restoration after process death → expiry/recovery/account switching/logout.

Out of scope: media selection UX, download plumbing, DRM/format questions, and anything requiring bypassing private-account authorisation.

### 2.2 The definition this report uses

Login is **successful** only when all six of the following are independently observable and independently recorded. Any implementation that collapses them into one boolean is treated as not having a login state machine at all.

| # | State | Observable proof | What it does **not** prove |
| --- | --- | --- | --- |
| S1 | Browser opened | Login screen activity visible, first navigation committed | Nothing about authentication |
| S2 | Authentication completed | The credential-bearing navigation finished on an authenticated surface (not `/accounts/login/`, not `/challenge/`, not `/two_factor/`) | Nothing about identity or validity |
| S3 | Identity verified | A server-issued identity assertion (username **and** numeric id) was returned *for the captured cookies* | Nothing about downstream feature permission |
| S4 | Session persisted | Encrypted record written, keyed by platform + numeric id, with attribute snapshot | Nothing about it still working later |
| S5 | Session restored | After cold start the store is read **and** re-validated before any "logged in" UI | Nothing about expiry mid-use |
| S6 | Authorized content retrieved | A target-specific authenticated request returned the target's content **and** the app can name the acting identity | Nothing about other targets or features |

Public-data caveat used throughout: a 200 from a public profile, embed page, or `oembed` endpoint proves the *network path*, not the session. Several inspected projects (InstaDownload, Damian-Bicocchi/InstaDownloader) intentionally serve public content with **no** cookies, which is good engineering but is not evidence of authenticated access.

---

## 3. Research methodology and evidence labels

### 3.1 Procedure actually followed

1. **Broad search** (web + GitHub topic/repo search) for Instagram login implementations across: native Android downloaders with login, WebView/browser-auth Android apps, Python libraries, CLI tools with session persistence, browser automation, web-session clients, mobile/private-API clients, and maintained forks of dead projects.
2. **Cloning, not skimming.** 13 repositories were cloned and pinned to a commit SHA (shallow clone of the default branch at investigation time). README claims were treated as untrusted marketing text and re-derived from code.
3. **Path tracing.** For each candidate: login entry → navigation policy → capture/detection → validation → persistence → downstream request construction → logout. Function names and line ranges recorded in §16.
4. **Fork/derivative separation.** `barinsta-AndroidBuilds/barinsta` was identified as the archived fork of the removed Barinsta repo; `InstaDownload` (Orang-Studio) and its fork `instampl0/InstaDownload-Plus` were identified as the same codebase; `Mone`, `InstaLoaderApp` and `InstaDownload` all delegate the actual extraction to an external engine (yt-dlp / instaloader), so their "login" is only a credential-acquisition layer.
5. **Maintenance review.** Commit spans, last-push dates, licence status, and logged issues about login/challenge/429 were checked via the GitHub API.
6. **Controlled testing.** Six suites were executed (§11) against a local synthetic server, using the projects' real code where it can run off-device. Nothing was sent to Instagram; no real cookie values appear anywhere in the artefacts.
7. **Rejected-approach logging.** Every approach I declined to recommend, with the reason (§14).

### 3.2 What this study deliberately did not do

* No live login, no test account, no credential handling. The task prohibits asking for or handling credentials, and prohibits using other people's sessions.
* No Android emulator run (§11.4 explains why and gives the procedure).
* No CAPTCHA/challenge circumvention, no rate-limit evasion, no private-account bypass — and no recommendation that an implementer do any of these.
* No attempt to verify Instagram-side behaviour that requires an authenticated account (e.g., whether a given cookie appears before login completes). Those items are marked **[UNV]** or **[DC]** and turned into targeted experiments in §15.

### 3.3 Known limitations of the evidence base

* Several Android findings come from very small projects. Their *code* is inspectable; their *field reliability* is not demonstrated. Star counts, CI badges and screenshots were not accepted as evidence.
* The Android projects' own test suites were **not** executed (they require the Android SDK/Gradle toolchain and, for the interesting parts, a device). Where a project asserts tests pass, that is **[DC]**.
* Synthetic tests prove classification and persistence contracts; they cannot prove that Instagram behaves as synthetic responses do. That gap is enumerated in §11 and §15 rather than glossed over.

---

## 4. Candidate project comparison

Pinned references: shallow clones of the default branch; SHAs are the exact trees inspected. "Auth method" is what the code does, not what the README says.

| # | Project (repository) | Licence | Lang / platform | Commit inspected | Recent maintenance | Auth method | App sees credentials? | Third-party backend? | Identity verification | Persistence / restore | Downstream reuse | Evidence level |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | **instaloader** `instaloader/instaloader` v4.16.1 | MIT | Python CLI+lib | `1edcfb49` | 100 commits spanning 2025-01→2026-11; active | Web login AJAX (`/api/v1/web/accounts/login/ajax/`) with `enc_password`, 2FA endpoint; also cookie/session import | **Yes** (password in process; `#PWD_INSTAGRAM_BROWSER:0:<ts>:<pw>` encoding) | No | **Yes** — `test_login()`: requires `fb_dtsg` token to exist, then resolves `ds_user_id` through a GraphQL profile `doc_id` and returns the `username` | Pickle file of `{name: value}` cookie dict (`save_session_to_file`) | Session is the single `requests.Session`; cookies unscoped after load (CT-2) | **[SV]+[CT]** |
| 2 | **instagrapi** `subzeroid/instagrapi` 3.2.26 | MIT (LICENSE text) | Python lib | `1cfc2879` | 100 commits 2026-10→2026-12; very active | Mobile private API: Bloks CAA login, legacy fallback, `login_by_sessionid` | **Yes** | No | **Yes** — `account_info()` / `user_info_v1(pk)` after `login_by_sessionid` | Plaintext JSON settings bundle: `cookies`, `authorization_data`, `uuids`, `device_settings`, UA (CT-6) | Reuses bundle for `IGT:2` `Authorization` + private headers | **[SV]+[CT]** |
| 3 | **yt-dlp** `yt-dlp/yt-dlp` | Unlicense | Python CLI | `95d5e79d` | Instagram extractor reworked 2026-06-28 (`#17075`), cookie-invalidation detection 2026-07-03 (`#17126`), logged-in fix 2026-07-21 (`#17278`) | **Cookies only** (browser import / `--cookies`); credential login removed | No | No | **No** — `_is_logged_in` is `sessionid` cookie presence | `cookiejar` (`MozillaCookieJar` subclass) | Guest-first, authenticated fallback; clears `sessionid` on login-redirect evidence | **[SV]** |
| 4 | **gallery-dl** `mikf/gallery-dl` 1.32.22 | GPL-2.0 | Python CLI | `ba971ee3` | 100 commits 2026-03→2026-12; active | **Cookies only**; `_login_impl` literally logs "Login with username & password is no longer supported. Use browser cookies instead." | No | No | **No** — `cookies_names = ("sessionid",)` gate | `cookies` cache, `.instagram.com`, 90-day cache expiry | Redirect classification: `/accounts/login/`, `/challenge/`, "home" | **[SV]** |
| 5 | **video_downloader_android** `charleswoo1/…` | GPL-3.0 | Kotlin/Android (Compose) | `b322d93e` | 17 commits 2026-09-17→09-23, tagged `v1.0.0`, then silent | App WebView (own screen) → allowlisted cookie capture → validator | No (WebView) | No | **Yes** — `accounts/edit/web_form_data/`, requires `form_data.username` **and** numeric id (or credible `ds_user_id`) | Keystore AES-256-GCM encrypted prefs; `SessionState` machine (ACTIVE/CONFIGURED/EXPIRED) | Separate guest jar + authenticated session provider; Netscape handoff to yt-dlp with wipe | **[SV]+[CT]**; live operation **[DC]** |
| 6 | **InstaDownloader** `Damian-Bicocchi/…` | **No LICENSE file** | Kotlin/Android | `5d85ba7` | 11 commits 2026-09-07→11-01 | App WebView → `sessionid` substring → save | No | No | **Weak**: `current_user/?edit=true` is called *after* save, and failure still reports "Logged in" if cookies exist | EncryptedSharedPreferences (AES256-SIV/GCM, Keystore master key); local 30-day expiry | OkHttp `CookieJar` rebuilt host-only; private-API with `IGT:2` **Bearer** + web fallback | **[SV]+[CT]** |
| 7 | **ig_downloader** `bidabrain/ig_downloader` | GPL-3.0 | Kotlin/Android | `6e80ec3` | 48 commits 2026-06→11; F-Droid metadata | WebView is the *client*: extraction runs as in-page JS, plus native GraphQL fallback | No | No | **No** | Nothing persisted by the app; relies on WebView cookie store | In-page `fetch()` inherits cookies + LSD/DTSG tokens | **[SV]** |
| 8 | **Mone** `AMREESHAYS/Mone` | GPL-3.0 | Kotlin/Android (yt-dlp engine) | `957782f` | 19 commits 2026-07→12; releases | App WebView → Netscape `cookies.txt` → yt-dlp `--cookies` | No | No | **No** | `filesDir/cookies.txt`, hardcoded expiry `4102444800` | yt-dlp consumes the file | **[SV]+[CT]** |
| 9 | **InstaLoaderApp** `AzeemIdrisi/InstaLoaderApp` | GPL-3.0 | Kotlin/Android + Chaquopy (instaloader) | `d9d8b80` | 52 commits 2023-04→2026-05; 131★, 31 forks | Username/password **in-app**, incl. 2FA screen | **Yes** (Python layer) | No | **Implemented but not wired**: `test_session()` compares `loader.test_login() == username`, yet login state is `sessionStore.username != null` | Pickle session file in app-private `sessions/`; username in EncryptedSharedPreferences | Every download reloads the session file | **[SV]** |
| 10 | **InstagramDownloader** `mhchofficial/…` | **No LICENSE file** | Kotlin/Android (Compose) | `7670f3f` | 4 commits total, last 2024-10; effectively abandoned | WebView → `CookieManager.getCookie(target)` | No | **Hardcoded `http://bumsun.ir` base URL present in `Base.kt`** (plaintext HTTP third party) | **No** | `SharedPreferences("Autologin")`, **plaintext cookie string** | Cookie string pasted into requests | **[SV]** — **REJECTED** |
| 11 | **Barinsta** `Android-Builds/barinsta` (archive of removed original) | GPL-3.0 | Java/Kotlin Android | `52d53c5` (2021-07-22) | **Dead**; original repo removed after Facebook C&D 2021-07-26 | WebView → `ds_user_id` cookie gate → Room-stored per-account cookies | No | No | **Partly** — derives `uid` from `ds_user_id`, then `userRepository.getUserInfo(uid)` to bind username | Room DB, plaintext, multi-account | Full **process rebirth** after login so all clients rebuild | **[SV]** **[BROKEN]** |
| 12 | **InstaDownload** `Orang-Studio/InstaDownload` | GPL-3.0 | Kotlin/Android (Compose) | `54eda32` | 100 commits 2026-07→12; Play/F-Droid | **No login** (public content only) | No | No | n/a | n/a | Public extraction only | **[SV]** — baseline for guest-first |
| — | `dilame/instagram-private-api` | MIT | TypeScript | `3a153c4` (2024-03) | Last push 2024-08; 6.5k★ but stale | Mobile private API | Yes | No | n/a | JSON session | n/a | **Excluded from deep inspection**: no release activity in >2 years relative to Instagram's 2026 interface churn; listed for completeness only |

### 4.1 Independence and lineage notes

* **Not independent of each other:** `InstaLoaderApp` is a Chaquopy wrapper around `instaloader` (project 1); `Mone` is a wrapper around `yt-dlp` (project 3); `InstaDownload`'s login variant (per its README) shares the same backend approach as project 6. Treat their *login* behaviour as one data point each, not three.
* **Not comparable by popularity:** project 11 had thousands of stars and a real user base, and is dead; projects 5, 6 and 8 have 0–8 stars. Popularity in this domain tracks *distribution*, not engineering quality.
* **Distinct genuinely-independent Android work:** projects 5, 6, 7, 8, 9, 11. Of these, only 5 and 6 combine WebView login with a *server-side* validation call.

### 4.2 Candidate ranking by usefulness as engineering evidence

1. **instaloader** — the only mature codebase with credential login **and** 2FA **and** a real identity assertion **and** explicit rate-limit machinery.
2. **charleswoo1/video_downloader_android** — the only Android implementation with a genuine login **state machine** and identity-gated `ACTIVE` classification.
3. **yt-dlp** — best evidence of what happens when cookies silently die, and of guest-first design.
4. **instagrapi** — best evidence on device-state consistency and challenge handling (and on why the mobile API path is a maintenance trap).
5. **gallery-dl** — best evidence that credential login is no longer the direction of travel.
6. **InstaDownloader (Damian-Bicocchi)** — best *compact* Android example of WebView capture → encrypted store → API reuse, with instructive gaps.
7. **ig_downloader** — best evidence for the "keep everything inside the WebView" model and its interstitial handling.
8. **InstaLoaderApp** — best evidence of the *user-facing* 2FA flow in Android, and of how login state gets mis-modelled.
9. **Mone** — best evidence of the cookie-file handoff contract with yt-dlp (and its expiry pitfalls).
10. **Barinsta** — historical: strongest Android client ever shipped, now dead; still the only sample with multi-account + process-rebirth semantics.
11. **InstaDownload** — guest-only control case.
12. **mhchofficial/InstagramDownloader** — negative reference; useful only to illustrate specific anti-patterns.

---

## 5. Detailed source-code walkthroughs

Each walkthrough follows the same path: entry → navigation → detection → verification → persistence → downstream reuse → what breaks. Line numbers refer to the pinned commit.

### 5.1 instaloader 4.16.1 (`1edcfb49`) — the reference for credential login, 2FA and identity proof

**Login entry.** `InstaloaderContext.login()` (`instaloader/instaloadercontext.py:303`) does not touch a browser. It builds a fresh `requests.Session`, seeds it with **empty placeholder cookies** (`sessionid`, `mid`, `csrftoken`, `ds_user_id`, …), sets the default header set (including the iPad `User-Agent` from `:54`), performs `GET https://www.instagram.com/` purely to obtain `csrftoken`, mirrors it into `X-CSRFToken`, and then POSTs to `https://www.instagram.com/api/v1/web/accounts/login/ajax/` with

```python
enc_password = '#PWD_INSTAGRAM_BROWSER:0:{}:{}'.format(int(datetime.now().timestamp()), passwd)
data={'enc_password': enc_password, 'username': user}
```

This is the single most important structural fact in the whole study: **the credential-bearing request is a plain JSON POST to the same `/api/v1/web/...` surface the web app uses** — the WebView flow in §5.5 ends up with the same cookie set through a different door.

**Response classification** (`:340–372`) is a decision tree worth copying:

| Condition | Handling |
| --- | --- |
| `two_factor_required` | clone the session with CSRF cookie, store `(session, user, two_factor_identifier)`, raise `TwoFactorAuthRequiredException` |
| `checkpoint_url` | raise `LoginException` telling the operator to complete the checkpoint **in a browser**, then retry |
| `status != 'ok'` | `LoginException` with server message |
| `'authenticated' not in resp` | `LoginException` — comment: *"this might indicate a blocked IP"* |
| `authenticated == false` and `user == true` | `BadCredentialsException` (wrong password) |
| `authenticated == false` and `user == false` | `LoginException("User … does not exist")`, deliberately **not** `BadCredentials` so the UI does not re-prompt for a password |

**2FA** (`:389`): `POST /accounts/login/ajax/two_factor/` with `{username, verificationCode, identifier}`, re-reads the rotated `csrftoken`, and only then installs the session. Note that the pending session is a *separate* object — a correct pattern: nothing is persisted, and nothing is marked logged-in, before the second factor lands.

**Identity verification** (`test_login()`, `:274`) is the strongest in the sample:

```python
if self.user_id is None:            # user_id == ds_user_id cookie (:148)
    return None
if "fb_dtsg" not in self._web_api_tokens():   # start page has no fb_dtsg when logged out
    return None
user = self.doc_id_graphql_query('27937681195819736',
        {"id": self.user_id, "render_surface": "PROFILE", ...}, web_api=True)["data"]["user"]
return user.get("username") if user else None
```

Three separate proofs in one call: a token that only exists for authenticated sessions, a server-side lookup **keyed by the claimed `ds_user_id`**, and a returned username that the caller can compare to what it expects. It returns `None` (not an exception) on `AbortDownloadException`/`ConnectionException`/`BadResponseException`, so callers must treat "None" as indeterminate — a nuance most re-implementations miss.

**Persistence** (`:246–272`) is the weak point and is worth studying precisely because it is the mature project's weakest choice:

* `save_session()` → `requests.utils.dict_from_cookiejar(...)` → **name/value only**; `Domain`, `Path`, `Expires`, `Secure`, `HttpOnly` are discarded **[SV]**, confirmed by execution **[CT-2 #1]**.
* `save_session_to_file()` → `pickle.dump(...)`; the file on disk is a 117-byte pickle (`\x80\x04`) **[CT-2 #2]**. Unpickling a file that another local user can write is code execution; this is the subject of open issue **#2809** (CWE-377/CWE-502) **[DC, linked]**.
* `load_session()` → `cookiejar_from_dict` + default headers + `X-CSRFToken` read via `session.cookies.get_dict()['csrftoken']`, i.e. a **hard `KeyError`** if the file is partial or was written by an older version **[CT-2 #4]**.
* Because the reloaded cookies have no domain, **every request made by that `requests.Session` carries the Instagram session to any host** — including a test host in my sandbox and, in principle, any redirect target the code chooses to fetch **[CT-2 #3, #6]**. This is a genuinely dangerous property to copy into Android.

**Downstream reuse.** The same `_session` object serves every API call (`get_json`, `:531`), including `api/graphql` doc-id queries (`:682`) with `fb_dtsg`/`lsd`/`av` tokens scraped from the start page (`_web_api_tokens`, `:637`). Token scraping is cached **keyed by `sessionid`** — an elegant way to invalidate the cache when the session rotates.

**Failure handling.** `get_json()` retries `max_connection_attempts` times (default 3), calling `handle_429` (a computed wait, `:1062`) before each retry when the previous failure was a 429. `_raise_for_status` (`:494`) maps `400 + feedback_required|checkpoint_required|challenge_required` → `AbortDownloadException` (stop, do not retry), other 400 → `QueryReturnedBadRequestException`, 404 → `QueryReturnedNotFoundException`, 429 → `TooManyRequestsException`, everything else → `ConnectionException`. `_raise_if_login_redirect` (`:460`) turns a redirect to `/accounts/login` into `LoginRequiredException` (anonymous) or `AbortDownloadException("You've been logged out…")` (logged in).

**What breaks, from my execution [CT-1]:** `401`, `403`, `404` and `429` are all **retried three times**, and a redirect to `/challenge/` is *not* special-cased anywhere, so it falls through to the generic path and is also retried three times. Only the three named 400 messages are fail-fast. For a mobile app that means a challenged session can generate three requests per user action plus a multi-minute rate-controller wait.

### 5.2 instagrapi 3.2.26 (`1cfc2879`) — device-consistency and challenge machinery (and its cost)

**Login entry.** Three paths: `login()` (`mixins/auth.py:749`) which runs the current **Bloks "CAA"** flow, `login_legacy()` (`:860`), and `login_by_sessionid()` (`:702`).

`login()` first **validates any existing session** before reusing it:

```python
if self.user_id and not relogin:
    try:
        self.account_info()
    except LoginRequired:
        return self.login(relogin=True, verification_code=verification_code)
    return True
```

That is the "don't throw away a working session" behaviour the task asks about (§6 of the brief), implemented in three lines. It then requires a `bloks_versioning_id`, runs the Bloks login, extracts a two-step verification context (`TwoFactorRequired`), and — notably — **falls back to the legacy flow** when the response contains a `CAA_LOGIN_FALLBACK:` marker, re-raising the *initial* CAA evidence on failure (the code comments warn "Do not publish these raw attributes").

**Identity verification.** `login_by_sessionid()` asserts `len(sessionid) > 30` and `^\d+` (the session id embeds the numeric user id), sets `authorization_data = {ds_user_id, sessionid, should_use_header_over_cookies}`, then resolves the account with `user_info_v1(pk)`, falling back to `_user_short_from_private_stream` and `user_short_gql`, and only then sets `self.username` and the `Authorization` header. So identity comes from a **server call keyed by the id embedded in the cookie**, and the client repairs `ds_user_id` if the server disagrees.

**Post-login warm-up.** `login_flow()` (`:172`) performs `get_reels_tray_feed("cold_start")` and `get_timeline_feed(["cold_start_fetch"])` and returns `all(...)`. This is emulation of the mobile app's first-launch behaviour — and it is exactly the step that exposes sessions to challenge, see issue **#2890** ("CAA login succeeds but post-login warmup (reels_tray) hits challenge_required, session is discarded") **[DC, issue]**.

**Challenge handling.** `mixins/challenge.py` implements multi-step resolution (`challenge_resolve`, `challenge_resolve_contact_form`, `challenge_resolve_simple`, `challenge_code_or_raised` with polling for SMS/email codes, `challenge_resolve_new_password_form`). It is *automatic* — which is precisely why issue **#2874** complains that `challenge_required` triggers "automatic challenge-resolution (extra /challenge/ requests…)" **[DC, issue]**. For an Android app the lesson is the inverse: challenge handling must be **user-driven in the WebView**, never automated.

**Persistence.** `get_settings()` (`:1088`) returns a bundle of `uuids` (phone_id, uuid, client_session_id, advertising_id, android_device_id, request_id, tray_session_id), `mid`, `ig_u_rur`, `ig_www_claim`, `authorization_data`, `cookies`, `last_login`, `device_settings` (app_version, version_code, bloks_versioning_id, dpi, resolution, android_version/release, manufacturer, model), `user_agent`, locale/timezone, retry knobs and transport settings. `dump_settings()` (`:1185`) writes it as **plaintext JSON** — measured at 2 184 bytes, mode `0o644` in my run **[CT-6]**, containing `authorization_data` verbatim.

**The design lesson** is the bundle, not the file: cookies are meaningless without the device identity that minted them (uuids, `device_settings`, UA, app version). A client that changes UA per-request while reusing a mobile-API session is creating a mismatch it cannot observe.

**Why it is not the recommended path for a consumer Android app:** the Bloks/CAA flow, attestation (`mixins/attestation.py`), uTLS impersonation (`utls.py`, `transports.py`), and the fallback logic are a permanent maintenance programme, the session gives *full* app-like authority over the account, and the bundle contains no user-visible consent boundary. It is also the approach with the loudest account-restriction reports.

### 5.3 yt-dlp (`95d5e79d`) — what "cookies die" actually looks like

`InstagramBaseIE` (`yt_dlp/extractor/instagram.py`):

* `_AUTH_COOKIE_NAME = 'sessionid'` (`:50`), `_is_logged_in` = cookie presence (`:65`) — **presence, not validity, and not identity**; the code says so implicitly by *also* handling failure.
* `_real_extract` (`:436`): if logged in, try `GET {API_BASE}/media/{media_id}/info/` with `_api_headers` (`X-IG-App-ID`, `X-ASBD-ID: 359341`, `X-IG-WWW-Claim: 0`, `Origin`, `Accept`). If it raises and the cause is an `HTTPError` whose **final URL is a login redirect**, then and only then:

```python
self.report_warning('The provided Instagram account cookies are no longer valid')
for domain in self._COOKIE_DOMAINS:      # i./www./.i./.www./instagram.com/.instagram.com
    self.cookiejar.clear(domain=domain, path='/', name=self._AUTH_COOKIE_NAME)
self._real_initialize()                  # rebuild guest LSD token
```

Then it continues **as a guest**. Three properties deserve copying: (a) invalidation is triggered by *specific evidence* (login redirect), not by any error; (b) invalidation is *scoped* to the auth cookie of that domain list, not a global `clear()`; (c) the app degrades to guest instead of dying. Conversely §5.6 shows a project that clears cookies with no evidence at all, and §5.7 one that clears the user's cookie jar on *every* login attempt.

* Guest path: `api/v1/web/get_ruling_for_content/` gate, then a logged-out `api/graphql` doc-id query (`27130156389949648`) with `X-FB-LSD`, then a `__bbox` page scrape, then `raise_login_required(...)` with a human-readable explanation. The guest path is a *first-class* path, not an error fallback.
* Recent history is itself evidence: rework `#17075` (2026-06-28), "Detect when cookies are invalidated" `#17126` (2026-07-03), "Fix logged-in extraction" `#17278` (2026-07-21). The authenticated Instagram contract changed materially three times in three weeks in mid-2026.

### 5.4 gallery-dl 1.32.22 (`ba971ee3`) — redirect-based page classification, credential login retired

* `cookies_names = ("sessionid",)` (`:29`), `cookies_domain = ".instagram.com"` (`:28`), and `login()` (`:181`) **returns immediately if the cookie exists** — no validation call at all.
* The username/password branch survives only as a tombstone: `_login_impl` (`:193`) logs *"Login with username & password is no longer supported. Use browser cookies instead."* and returns `{}`.
* The genuinely useful mechanism is `request()` (`:153`): after any redirect chain, it classifies the final URL — `/accounts/login/` → **login**, `/challenge/` → **challenge**, else "home" (a 24–28 char path ending in `/`) — and raises `AbortExtraction("HTTP redirect to <page> page (…)")`. It also harvests `x-ig-set-www-claim` and refreshes `csrftoken` from response cookies (`:176`).
* Feature-gap detection is explicit: `reels_media()` raises `AuthRequired("authenticated cookies")` when the response lacks `reels_media` (`:951`). That is a **capability** check, not an identity check — exactly the distinction §2.2 draws.

### 5.5 charleswoo1/video_downloader_android (`b322d93e`) — the only real login state machine in the Android sample

This project is small (17 commits over five days, no releases) and its live behaviour is only claimed by its own author **[DC]**. It is nevertheless the only Android implementation in the sample that separates the six states of §2.2, and several of its mechanisms survive controlled testing unchanged (§CT-5).

**Entry and browser ownership.** `PlatformWebLoginScreen.kt` hosts the WebView inside the app (`:343–356`): `javaScriptEnabled`, `domStorageEnabled`, a WebChromeClient, and `userAgentString = WebViewCookieCapture.normalizeUserAgent(userAgentString)` (`:350`). It reports `onPageStarted`, `onPageFinished` and `doUpdateVisitedHistory` (`:380–397`) to the coordinator — *three* triggers, deliberately, because some flows finish without a clean page-finished callback.

**Pre-flight.** `PlatformWebLoginCoordinator.prepareFreshLogin()` (`:38`) scrubs cookies **before** loading the login URL, and only loads inside the scrub completion callback:

```kotlin
cookieScrubber.scrubCookies { _state.value = LoadingLogin; onReadyToLoad(config.loginUrl) }
```

`AndroidCookieScrubber` wraps `removeAllCookies { flush() }` — flushing inside the completion callback, which is the correct ordering that several other projects get wrong.

**Detection.** `onPageFinishedOrHistory()` (`:60`) is the whole detection policy:

1. `if (isValidating.get()) return` — **an `AtomicBoolean`, not a boolean**: duplicate page-finished/history events cannot start a second validation (`:61`, `:93`).
2. Classify intermediate pages first: `/challenge/` or `/two_factor` → `Challenge`; any other configured intermediate (`/accounts/login/`, `/accounts/onetap/`, `/accounts/password/`, `/accounts/suspended`, `/accounts/integrity/`, `/accounts/update_risky/`, `/verify/`, `security_check`) → `AwaitingUser`.
3. **Origin gate** before touching cookies: `isCandidateOrigin(url, platform)` compares parsed URI hosts (`instagram.com` or `*.instagram.com`), which defeats `instagram.com.evil.example` and `www.instagram.com@evil.example` **[CT-5 §C]**.
4. Probe cookies from the *native* `CookieManager` for the platform URL, then `extractCandidate()`: split, parse `name=value`, keep only the allowlist (`sessionid` required; `csrftoken`, `ds_user_id` optional), drop empty values, dedupe (last wins) **[CT-5 §A,B]**.
5. `isValidating.compareAndSet(false, true)` → `Validating` → import → `validateSession()`.

**Verification** (`AuthenticatedPlatformSessionProvider.validateSession`, `:190`) is the most careful classification I found:

| Server response | Classification | Why it matters |
| --- | --- | --- |
| body contains `checkpoint_required`/`challenge_required` | `CONFIGURED` (challenge) | challenge is not expiry; the user must act |
| `401`, or `403` **with** `login_required`/`user_has_logged_out`/login redirect, or `302` to `/accounts/login`, or body `login_required`/`user_has_logged_out` | `EXPIRED` | specific evidence only |
| `200` with `form_data.username` **and** a credible numeric id (from `form_data` or `ds_user_id`) | `ACTIVE` | identity proof, not status code |
| `200` valid JSON but no identity fields | `CONFIGURED` ("session obtained, not verified") | refuses to claim ACTIVE |
| malformed JSON, `429`, `5xx`, network error | retain previous state | **a rate limit never logs the user out** (`:306–320`) |

**Verified against the unmodified class (CT-B, §11.7).** Every row above was exercised by calling this exact `AuthenticatedPlatformSessionProvider.validateSession()` against 29 scripted responses. The logic is real; the peer is synthetic. Four findings refine the table:

* **`302` is over-broad.** The implementation tests `code == 302 || finalUrl.contains("/accounts/login")`, so *any* 302 - including one with no `Location` at all - is classified `EXPIRED` (B27). A CDN or maintenance redirect therefore logs the user out. This is a real false-expiry path, not a hypothetical.
* **A challenge demotes a verified session.** From `ACTIVE`, a `400 checkpoint_required` writes `CONFIGURED` (B17), as does a `200` whose body lacks identity fields (B23). A transient security interstitial is allowed to destroy the "verified" status; the previous state is retained only for 429/5xx/malformed-JSON/404 (B13, B14, B20, B21).
* **Retry behaviour is narrower than assumed.** `429` produced exactly one request (B12/B13); `500` produced three, i.e. only server errors go through `RetryPolicy` (B14).
* **`Result.success` is not success.** A classified rejection still returns `Result.success(PlatformSessionInfo(...))` with state `EXPIRED` (B9/B22). Any caller that checks `isSuccess` instead of `state` will treat a dead session as fine - the exact silent-failure class this report is about.

**Structural gap: identity is verified but never stored.** `PlatformSessionInfo` carries `state`, `cookieCount`, `lastUpdatedMs`, `details` - and no user id or username (`PlatformSessionStatus.kt:3-33`). The validator computes `username` and a credible numeric id, logs them into a diagnostic string, and discards them. Consequences: the app cannot show which account it is using, cannot detect an account switch between launches, and cannot bind downstream authorization to an identity. The reference design adds an identity field and treats "verified, but no identity recorded" as unverified (§12.3).

The validator request itself: `GET https://www.instagram.com/api/v1/accounts/edit/web_form_data/` with `X-IG-App-ID: 936619743392459`, `X-Requested-With: XMLHttpRequest`, `Accept: application/json`, `Referer: https://www.instagram.com/accounts/edit/` and an explicit `Cookie` header (`:209–220`).

**Persistence.** `EncryptedPlatformCredentialStore` encrypts each platform's cookie list with `AES/GCM/NoPadding`, 128-bit tag, key in `AndroidKeyStore` under alias `SocialVideoDownloaderMasterKey`; an `InMemoryPlatformCredentialStore` is provided for tests. `PlatformSessionInfo` carries `state`, `cookieCount`, `lastUpdatedMs`, `details`.

**Downstream reuse.** `PlatformHttpSession` holds a `PlatformCookieJar` **and** a separate `anonymousCookieJar`; `syncSessionCookies()` copies credentials only when `hasAuthenticatedSession(platform)` is true (`:31–40`, `:99`), so guest traffic structurally cannot inherit the account jar. `sanitizeLogText()` redacts cookie/session/token/`st`/`sig`/signed-URL query material and `--cookies` arguments. `YtDlpSessionHandoff` writes a Netscape file into `cacheDir`, zeroes it and deletes it in `finally`.

**Gaps I can prove from source:** the capture WebView normalises a *mobile* UA (`:350`) while the validator hardcodes `BrowserIdentity.DESKTOP` — Windows Chrome 134 with matching Client Hints (`BrowserIdentity.kt:15–21`), i.e. the session is minted by one browser identity and validated by another; there is **no `onCreateWindow` and no `setSupportMultipleWindows`** (§7.4); there is no `onRenderProcessGone`; the backup rules are empty elements, so the encrypted blob is backed up while its Keystore key is not — a restored device will hit an undecryptable blob (§10.5).

### 5.6 InstaDownloader (`5d85ba7`) — the compact WebView→API path, with four instructive flaws

**Capture.** `WebLoginActivity.kt`:

* `FLAG_SECURE` on the window (`:26`) — blocks screenshots/recents previews of the login page. Correct and rare.
* `setAcceptCookie(true)`, `setAcceptThirdPartyCookies(webView, true)` (`:36`); `javaScriptEnabled`, `domStorageEnabled`, `databaseEnabled`; `allowFileAccess=false`, `allowContentAccess=false`; `MIXED_CONTENT_NEVER_ALLOW` (`:40–48`). This is the best settings block in the sample.
* `shouldOverrideUrlLoading` returns `true` for any non-http(s) scheme (`:61–66`) — which blocks `intent://`, `market://`, `fb://` hand-offs. Good for control, but see §7.4 for what it breaks.
* Fresh-login hygiene: `removeAllCookies { loadUrl(LOGIN_URL) }` (`:70`).

**Detection.** `finishIfLoggedIn()` (`:77`) runs from both `onPageFinished` and `doUpdateVisitedHistory`:

```kotlin
val cookies = readSessionCookies() ?: return
if (!cookies.contains("sessionid=")) return
finishing = true; cookieManager.flush()
session.saveSession(cookies, userId = cookieValue(cookies,"ds_user_id") ?: "", username = "", fullName = "")
cookieManager.removeAllCookies(null); setResult(RESULT_OK); finish()
```

Four flaws, all source-verifiable:

1. **Substring, not cookie parse.** `contains("sessionid=")` also matches `x_sessionid=`, `sessionid= ` and a JS-set cookie of the same name on a non-Instagram origin if one were ever in the jar.
2. **No identity at save time.** The record is written with `username = ""`, and only *afterwards* does `MainActivity.finishWebLogin()` (`:147`) call `fetchCurrentUser()`. If that call fails, the code still reports success, because `session.isLoggedIn` is `!cookies.isNullOrBlank()` (`SessionStore.kt:73`):

```kotlin
} catch (e: Exception) {
    if (session.isLoggedIn) { setStatus("Logged in") } else { … }
```

So the app's own login state is cookie presence, and the identity fetch is cosmetic. This is the exact failure mode §2.2 S2/S3 exists to prevent.
3. **The cookie jar is destroyed one line after capture** (`removeAllCookies(null)` at `:91`). If verification fails, the user cannot retry against the still-live WebView session; they must log in again — a self-inflicted "existing valid session plus failed new attempt" case.
4. **Attribute loss on transfer.** The stored string is rebuilt as host-only, `path=/`, **non-Secure**, non-HttpOnly, session-scoped cookies **[CT-4 §A,B]**. Consequence measured: OkHttp *would* attach `csrftoken`, `sessionid`, `ds_user_id`, `mid` to a plaintext `http://www.instagram.com/...` request **[CT-4 §A2]** (mitigated in practice by Android 9+ cleartext blocking, but the jar itself offers no protection).

**Downstream reuse.** `InstagramCookieJar` attaches the string to `www.instagram.com` and `i.instagram.com` only, refuses look-alikes and unrelated hosts **[CT-4 §A]** and rejects cross-host redirect leakage **[CT-4 §E]**. But `isInstagramHost` (`:67`) omits the apex `instagram.com`, so any request to the apex goes out **anonymously without an error** — a silent guest-downgrade trap.

Requests use an iPad UA with `X-IG-App-ID: 124024574287414` plus a **`Bearer IGT:2:<base64>`** authorization built from `ds_user_id`+`sessionid` (`mobileAuthorization`, `:516`), with `IG-Intended-User-ID`, `IG-U-DS-USER-ID`, `X-MID`, `X-IG-Device-ID`. If any of that fails, `executeAuthenticated` (`:478`) silently retries **three times** (mobile headers → mobile host with web headers → web host with web headers). Three requests per logical call is a rate-limit amplifier, and the final exception the user sees is the last one, not the most informative one.

**Logout.** Best-effort `POST /accounts/logout/`, then local wipe + cookie wipe regardless (`MainActivity:190–215`), with the honest status "Logged out locally (server logout failed)". That is the right polarity. What it lacks: a per-feature/background-worker invalidation (§8.6) and a check that nothing in flight is still using the old jar.

### 5.7 ig_downloader (`6e80ec3`) — the "keep everything in the browser" model

**Architecture.** The WebView *is* the content client. `MainActivity` (`:278–400`) configures JS/DOM/DB, `MIXED_CONTENT_ALWAYS_ALLOW` (`:292`), a fixed `WEB_UA` (`:293`), a JS bridge exposing exactly three methods — `foundMedia(type,url)`, `foundAppId(id)`, `postData(key,data)` (`:142–157`) — and a `shouldInterceptRequest` hook that harvests CDN URLs during playback.

**Detection and interstitial handling** (`onPageFinished`, `:326–367`) is the most complete *interstitial* handling in the sample:

* `isSaveLoginPrompt(url)` = contains `instagram.com/accounts/onetap` (`:485`). When it fires: clear `justLoggedIn`, read the `next` query parameter, and navigate to `next` after 300 ms instead of waiting for the user.
* `isLoginPage(url)` = contains `accounts/login`, `/login`, `challenge`, `accounts/suspended` (`:488`). ⚠️ **This conflates a challenge with a login page** — the user is told to log in while actually needing to clear a checkpoint.
* `isAfterLogin(url)`: only for the exact home URL after a login-page sighting, and only if a pending target exists (`:492–500`).

**Authenticated extraction.** `InstagramHandler.onPageFinished` (`:48`) injects `inPageFetchJs(shortcode)` (`:267`): the script greps the page's `application/json` script tags for the LSD/DTSG/SiteData tokens, then performs the GraphQL/`api/v1` fetch **from inside the page**, so the request carries the real cookies *and* the page's anti-CSRF tokens, and posts the result back through the bridge. If the in-page path does not answer within 15 s, `fetchNativeThenScan()` runs a native `HttpURLConnection` GraphQL call using `CookieManager.getCookie("https://www.instagram.com")` and a hybrid UA (`"… Version/5.0 Chrome/117… Instagram 307.0.0.34.111"`, `:9–13`), then falls back to DOM scanning.

**Assessment.** This is the cheapest way to be *correct* about token handling (the page supplies its own LSD/DTSG), and it demonstrably avoids the cookie-transfer problem entirely. Its costs: no session object, no identity, no expiry, **no logout at all** (only `clearCache` on exit, `:889`), mixed content allowed, a JS bridge on a third-party page, and a hard dependence on page layout.

### 5.8 Mone (`957782f`) and the cookie-file handoff

`LoginActivity.kt` loads the login page in a WebView with a **Chrome UA built from the real device model/OS** (`:40–46`) — the comment claims *"a Chrome-style UA is used because Instagram blocks the raw WebView user-agent"* **[DC]**; the underlying claim is plausible but unverified here, and the code's other effect is real: Instagram's "new login" alert shows the user's own device. On every `onPageFinished`, if the cookie string contains `sessionid`, `saveCookies()` writes a Netscape file:

```
.instagram.com \t TRUE \t / \t TRUE \t 4102444800 \t <name> \t <value>
```

That is: **every cookie forced to domain `.instagram.com`, secure, and expiry 2100-01-01**. Controlled testing **[CT-3]** shows this is *parseable and functional* for the two consumer hosts — `MozillaCookieJar` (the base of yt-dlp's jar) sends them to `www.instagram.com` and `i.instagram.com` and not to unrelated hosts — and also that the export (a) broadens host-only cookies to the whole Instagram domain, (b) discards HttpOnly/expiry fidelity, (c) **silently truncates any value containing `;`** (`mid=has;semicolon` → `mid=has`), and (d) tells the consumer that a revoked session is valid until 2100. `Downloader.kt:108–115` then passes `--cookies <file>` to yt-dlp. Logout (`HomeActivity:104–112`) deletes the file — local only, no server logout, and no verification that the download worker is idle.

### 5.9 InstaLoaderApp (`d9d8b80`) — credentials in-app, on-device instaloader

The Python layer (`app/src/main/python/instaloader_service/session.py`) is a thin, correct wrapper:

```python
def login(username, password, session_dir):
    loader = instaloader.Instaloader(quiet=True)
    try: loader.login(username.strip(), password)
    except TwoFactorAuthRequiredException:
        _PENDING_LOADER = loader; raise          # pending state kept in memory only
    loader.save_session_to_file(_session_path(session_dir, username))

def test_session(username, session_dir) -> bool:
    loader.load_session_from_file(username, filename=session_file)
    return loader.test_login() == username.strip()      # ← real identity binding
```

`test_session` is the only place in the Android sample where a *returned* identity is compared against an *expected* identity — the canonical fix for account-mismatch. But the UI never uses it:

```kotlin
LoginUiState(isLoggedIn = sessionRepository.username != null)   // LoginViewModel.kt:31
```

and `SessionRepository.login()` writes the username **even when only 2FA is pending** (`if (error.toDownloadError() is TwoFactorRequired) { sessionStore.username = username }`, `:30–35`). Consequence **[SV]**: a user who abandons the 2FA screen and relaunches the app is shown as logged in, with no session file and no way to succeed. The session file is a **pickle** in app-private storage; `allowBackup` is `true`, and the encrypted prefs hold the username.

### 5.10 Barinsta (`52d53c5`, archived) — historical reference for multi-account and process rebirth

`Login.kt` (`:26–38`) implements a crude but real "don't capture too early" gate:

```kotlin
private var ready = false
onPageFinished(url) {
    val mainCookie = getCookie(url)
    if (mainCookie.isNullOrBlank() || !mainCookie.contains("; ds_user_id=")) { ready = true; return }
    if (mainCookie.contains("; ds_user_id=") && ready) returnCookieResult(mainCookie)
}
```

`ready` only becomes true after a page finished **without** an auth cookie, so the first capture requires a subsequent page load. `CookieUtils.getCookie()` (`:79–105`) collects cookies from up to nine host spellings and keeps the **longest** string (`getLongestCookie`) — a pragmatic hack that silently prefers whichever origin returned more. `setupCookies()` rewrites every cookie to domain `.instagram.com`, path `/`, version 0 (`:21–51`).

After capture, `MorePreferencesFragment.onActivityResult` (`:309–352`) parses `ds_user_id` from the cookie, calls `userRepository.getUserInfo(uid)` to resolve the username, stores an `Account(uid, username, cookie, fullName, profilePic)` row (Room, **plaintext cookie column**, `db/entities/Account.kt`), and then calls **`ProcessPhoenix.triggerRebirth(context)`** — a full process restart so every client/DI singleton is rebuilt around the new cookie. Crude, but it is the only project in the sample that acknowledges the "clients were constructed before login" hazard structurally. `IgErrorsInterceptor` (`:47–68`) treats `429` as throttle and a `302` to `/accounts/login/` as rate limiting, with user-visible dialogs; multi-account switching is a first-class feature (`AccountSwitcherDialogFragment`, `savedInstanceState`-safe).

### 5.11 What the abandoned/negative reference shows (`7670f3f`, 2024) — and why it matters

`mhchofficial/InstagramDownloader` is worth one paragraph only because it concentrates five anti-patterns that reviewers must be able to name:

1. **Session capture as a Compose side effect** (`WebViewIgScreen.kt:49–59`):
   ```kotlin
   if (!state.isLoading) { if (checkUrl(target)) { val session = CookieManager.getInstance().getCookie(target)
       Shared(...).save_session(session); Log.e("seession", session.toString()); navigate… } }
   ```
   This executes on **every recomposition while not loading** — i.e. repeatedly, during navigation, with no idempotence guard. It is the textbook "verification starts during navigation" bug.
2. **Cookie values written to logcat** (`Log.e("seession", …)`).
3. **Plaintext `SharedPreferences("Autologin")`** for the cookie string, with `allowBackup="true"`.
4. **No identity, no validation** — the downloader simply pastes the string into requests.
5. **A hardcoded plaintext-HTTP third-party base URL** remains in the source tree (`utils/Base.kt:9`, `http://bumsun.ir`). I did not exercise it and make no claim that it receives sessions; its presence alone disqualifies the codebase as a reference.

---

## 6. Authentication strategy comparison

### 6.1 What was actually found, and how well each works

| Strategy | Projects using it (pinned) | Android suitability | What it genuinely achieves | Credential exposure | Maintenance burden | Stable interfaces? | Verdict |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **Official-site login in an app-owned WebView**, cookie capture + validation | 5, 6, 8, 11 (+10 badly) | High — the only way to get cookies into the app sandbox | Full web session; reaches private media/stories/highlights on what the account may already see | App never sees the password; **app does hold a bearer-equivalent session** | Medium — cookie names, interstitials, endpoint contracts drift | No | **Recommended, with identity verification and limits** |
| **In-page fetch / extraction inside the WebView** | 7 | High | Same as above plus the page's own LSD/DTSG tokens; avoids transfer bugs | Same | Medium-high (DOM/token scraping) | No | Viable alternative for read-only extraction; keep the WebView as the only client |
| **Credential (username/password) login, in-app** | 1, 2, 9 | Medium-low | Same session, plus 2FA and challenge hooks | **App handles the password** — biggest blast radius; must be wiped, never logged | High (login endpoints change: yt-dlp issue #7328 "Login with credentials is broken") | No | **Not recommended for Android** |
| **Cookies imported from a browser / cookie string** | 3, 4 (desktop import); 2 (`login_by_sessionid`) | Low on Android (no browser cookie store access without root/ADB) | Same session if the user exports it | User operates outside the app | Low | No | **Fallback power-user path only** |
| **Session-file reuse (exported from elsewhere)** | 1, 2, 9 | Low | Same | Same | Low | No | Rejected for consumer use; pickle/plaintext risk |
| **Mobile/private API with device emulation** | 2 | Low | App-like authority; strong identity + device consistency | Password + full device identity | **Very high** (Bloks, attestation, uTLS) | No | Rejected for a product; useful as an *identity validator* design reference |
| **Official OAuth / platform APIs** | none in sample | High | **Does not reach third-party private content or stories** (§6.6) | Token, correctly scoped | Low | Yes | Rejected **for this feature**, correct for account-management features |

### 6.2 Why the WebView (not an external browser) is the only viable browser-based route

An external browser — including Chrome Custom Tabs — **cannot hand reusable authentication state back to the app**. The browser's cookie store belongs to the browser process; Android exposes no API for an app to read another app's cookies, and Custom Tabs deliberately provide no cookie or DOM access to the caller. The only return channel is a redirect to a URL the app already owns (the OAuth pattern), and Instagram does not offer such a redirect to third-party apps for this purpose. Evidence basis: Android platform behaviour and the Custom Tabs contract **[DC, official docs]**; corroborated in practice by the sample — **no** inspected project attempts external-browser login for Instagram, and the one project that targets external-browser reuse (`gallery-dl`, desktop-only) requires filesystem access to the browser profile, which is unavailable to an Android app.

Everything else follows: the WebView must live in the app, the app must own its lifecycle, and the app must be able to (a) block unsafe schemes, (b) survive renderer death, (c) handle popups/new windows, and (d) distinguish challenge pages from login pages.

### 6.3 Why "credential login" is worse *even though it looks cleaner*

It appears to avoid cookie plumbing. In reality it moves the secret from "a session the user can revoke from their phone" to "a password in the app's memory, logs, and crash reports", and it multiplies the number of interfaces that must be re-implemented as Instagram changes: `enc_password` encoding, the login AJAX endpoint, 2FA endpoint, checkpoint URL text, Bloks/CAA fallbacks. yt-dlp **removed** credential login (`#7328`), gallery-dl **retired** it with an error message, instaloader keeps it but documents checkpoint as "go do it in a browser", and instagrapi's CAA path needs a versioned `bloks_versioning_id` and falls back to legacy. For a native app the password buys nothing the WebView cannot do, and costs everything the WebView protects.

### 6.4 Login ≠ permission: how authorization should be modelled

Every project in the sample that "supports stories and highlights after login" is relying on the *ambient* permission of the account's session. That is a login, not a grant. The distinction the report insists on:

* **Authentication** (S2/S3): "this device holds a session for account *X*, and the server confirms *X*".
* **Capability** (feature availability): "the session can reach endpoint *E*" — evidenced by a real response (gallery-dl's `reels_media()` → `AuthRequired`, yt-dlp's `get_ruling_for_content` gate).
* **Authorization for a specific target**: "the user asked *X* to fetch target *T*, and *X* may view *T*". There is no Instagram-issued grant object for this; the honest implementation is: (a) require an explicit, per-target user action initiated from that account's own view (share-sheet/URL paste), (b) never enumerate targets automatically, (c) surface the outcome as "your account cannot access this" rather than retrying, and (d) record locally, bound to the identity id, that the user requested *T* at time *t* — so that switching accounts cannot silently inherit the previous account's request.

### 6.5 "Official Facebook-based sign-in"

Two distinct things are routinely conflated: the **Facebook Login SDK** (OAuth, returns a Facebook token — useless for Instagram content) and *"Log in with Facebook" inside Instagram's own login page* (which is still Instagram issuing Instagram cookies, possibly in a popup). Only the second is relevant here, and it is a **popup/new-window risk**, not an SDK integration (§7.4). No project in the sample integrates the Facebook SDK for Instagram session acquisition, and none should: it yields no Instagram cookie.

### 6.6 Official APIs — established, not assumed

| Question | Answer | Basis |
| --- | --- | --- |
| Is there an official API for *personal* Instagram accounts? | **No.** Basic Display API was deprecated on **2024-12-04**; all requests now return an error. | Meta changelog **[DC, linked]** |
| What replaced it? | *Instagram API with Instagram Login* (`graph.instagram.com`), for **Instagram professional (Business/Creator) accounts**, scopes `instagram_business_basic`, `instagram_business_content_publish`, `instagram_business_manage_comments`, `instagram_business_manage_messages`. | Meta docs **[DC, linked]** |
| Can it read arbitrary users' private media? | **No.** It reads the authorising professional account's own profile/media/insights/comments/mentions/messages. Business Discovery covers other *professional* accounts' public summary. | Meta docs **[DC, linked]** |
| Can it read Stories / highlights? | Meta documents no read surface for Stories or highlights (only publishing). Treat as **not available**. | Meta docs **[DC, linked]** (absence of a documented endpoint) |
| Does it require review/business verification? | Yes for Advanced Access and business verification. | Meta docs **[DC, linked]** |
| Does it satisfy a downloader's use case? | **No.** Recommending OAuth here would be a compliant app that cannot perform the task. | derived |

**Recommendation for the API question, stated plainly:** if the product requirement is "let a user access content their own account can already see", no official API path exists; the only mechanism is the user's own web session. If the requirement can be narrowed to "operate on the user's own professional account" (insights, publishing, comments), implement OAuth properly and drop the private-content feature. Do not ship OAuth as a fig leaf for a WebView flow.

---

## 7. WebView and browser lifecycle findings

### 7.1 Settings: essential, historical, and harmful

| Setting | Verdict | Evidence |
| --- | --- | --- |
| `javaScriptEnabled = true` | **Essential** — Instagram's login page is a JS application; nothing works without it | all 6 Android projects |
| `domStorageEnabled = true` | **Essential** — login state (and `localStorage`-based flags) are used by the page | 5, 6, 7, 8, 11 |
| `setAcceptCookie(true)` + `setAcceptThirdPartyCookies(view, true)` | **Essential in practice** — Instagram's login surface loads sub-resource flows; the projects that set third-party cookies explicitly do so in the WebView setup (6 `:36`, 7 `:299`, 8) and project 5 carries it as `allowThirdPartyCookies = true` in its login config | 5, 6, 7, 8 |
| `databaseEnabled = true` | Historical — WebSQL is gone; harmless but pointless | 6 (`:41`), 7 (`:286`) |
| Custom/overridden `userAgentString` | **Judgement call** — see §7.5; every Android project overrides it, with three different strategies and no shared evidence | 5, 6, 7, 8, 11 |
| `allowFileAccess`/`allowContentAccess = false` | **Correct hardening** | 6 only |
| `mixedContentMode = NEVER_ALLOW` | **Correct** (default on modern API levels) | 6 only |
| `mixedContentMode = ALWAYS_ALLOW` | **Harmful** — allows http sub-resources on an authenticated page | 7 (`:292`), 11 (`:88`) |
| `allowUniversalAccessFromFileURLs = true` | **Harmful and unnecessary** | 11 (`:87`) |
| `setWebContentsDebuggingEnabled(true)` | Debug-only; project 7 enables it whenever the app is debuggable, acceptable; never enable in release | 7 (`:282`) |
| `addJavascriptInterface(...)` | **Only with a minimal, read-only surface** — see §7.6 | 7 (`:302`) |

### 7.2 Navigation policy: what to allow and what to block

Observed policies:

* **Return `true` (block) for every non-`http(s)` scheme** — project 6 (`:61–66`). Blocks `intent://`, `market://`, `fb://`, `mailto:`. Safe, but see §7.4: blocking `intent://` without honouring `browser_fallback_url` breaks flows that expect an app hand-off.
* **Re-issue GETs inside the WebView** — project 7 (`:306–315`): if scheme is http(s) and method is GET and target ≠ current URL, `view.loadUrl(target, EXTRA_HEADERS)` and return `true`. This keeps everything in-process but loses request bodies on POST navigations (it returns `false` for non-GET, which is correct).
* **Strict origin gate before reading cookies** — project 5 (`isCandidateOrigin`, CT-5 §C) is the only implementation that validates the *parsed host* rather than applying a substring match, and it is the only one that resists `instagram.com.evil.example` and userinfo tricks. Project 7's `url.contains("instagram.com")` (`InstagramHandler.matches`, `:36`) would accept `https://evil.example/instagram.com/…` as an Instagram page.
* **Fail-closed** is absent everywhere: none of the projects specifies what to do when a navigation *off* the platform occurs mid-flow. Recommended: block, log the host (not the URL query), and show a recoverable state — never silently continue.

### 7.3 Redirects, subframes, CAPTCHA and challenge pages

* Redirect classification is the single most portable signal in the whole domain, and the sample converges on it independently: gallery-dl matches `/accounts/login/` and `/challenge/` (`:159–170`), project 5 matches nine intermediate patterns (`PlatformWebLoginConfig.kt:36–47`), project 7 matches `accounts/onetap` for the save-login interstitial (`:485`), project 6 matches nothing and relies on a cookie substring.
* `ig_downloader`'s `accounts/onetap` handling is the clearest evidence that **an interstitial between "session cookie exists" and "the flow is finished" is real**: after login Instagram may show "Save your login info?" at `/accounts/onetap/?next=…`; the code re-navigates to `next` itself (`:330–339`). An app that waits for a specific final URL, or that treats `/onetap` as "still logging in" forever, will hang here.
* `isLoginPage` in the same project folds `challenge` and `accounts/suspended` into "login page" (`:488`), which produces the misleading UX the brief calls out: *a challenge displayed as a generic login/network error*.
* Subframes: no project inspects `isForMainFrame` for anything except error reporting (project 7 does check it for `onReceivedError`/`onReceivedHttpError`, `:371–382`). Recommendation: classify only main-frame navigations; a subframe redirect to `/challenge/` is not proof that the top-level session is challenged.
* CAPTCHA: no project handles it, and none should attempt to. The correct behaviour is: detect the known challenge surfaces, stop automated work, hand control to the user, and resume only on a successful navigation back into the app's flow (§12.4).

### 7.4 Popups, `target=_blank`, and the "nothing happens" bug

**Finding [SV]:** across all 12 repositories, `grep -r "onCreateWindow\|setSupportMultipleWindows\|onCloseWindow\|window.open"` returns **zero matches**. Not one Android project implements multi-window support. Meanwhile the Instagram login surface is known to contain flows that open new windows (the Facebook sign-in path, some "Open in app"/help links), and the WebView default is `setSupportMultipleWindows(false)`, in which case a `target=_blank` navigation is **dropped silently**: `onPageFinished` never fires, no error is raised, and the button appears to do nothing.

This is the most likely mechanical explanation for the "Facebook sign-in or a popup appears to do nothing" symptom in the brief, and it is cheap to fix:

```kotlin
settings.setSupportMultipleWindows(true)
webChromeClient = object : WebChromeClient() {
    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
        // Option A: keep it in-flow — hand the popup's WebView to a second app-owned WebView and
        // adopt the resulting cookies (same CookieManager, so the session is shared).
        // Option B: refuse and surface a recovery state ("this step needs a popup;
        // open the login page again") instead of failing silently.
        return true // only if you actually created a window
    }
}
```

Caveat that must be stated: I have **not** verified that Instagram's current login flow requires a popup for the password path (my synthetic tests cannot reach that). What is verified is that the sample cannot handle one, and that the mechanism produces exactly the silent failure described. Classification: **cause verified as a mechanism; frequency [UNV]** (§15, experiment E3).

### 7.5 User-agent strategy: three incompatible approaches, no shared evidence

| Approach | Project | Exact value | Claimed reason | Evidence |
| --- | --- | --- | --- | --- |
| Fixed desktop Chrome | 6 (web headers) | `Mozilla/5.0 (Linux; Android 14; Pixel 8) … Chrome/126.0 Mobile Safari/537.36` | none stated | **[SV]** value; effect **[UNV]** |
| Device-derived Chrome UA | 8 (`:40–46`) | `Mozilla/5.0 (Linux; Android <release>; <Build.MODEL>) … Chrome/120.0.0.0 Mobile Safari/537.36` | *"Instagram blocks the raw WebView user-agent"* | **[DC]** — unverified claim, plausible |
| Normalise the default UA | 5 (`normalizeUserAgent`) | strips `; wv` and `Version/x.y` | *"ensuring Instagram does not detect an embedded browser"* | **[DC]**; CT-5 §F shows exactly what is removed |
| Fixed Chrome + app token hybrid | 7 | `… Chrome/117 … Instagram 307.0.0.34.111` | mirror of an in-app browser | **[SV]** |
| Fixed old Chrome | 11 | `Chrome/89.0.4389.105` (2021) | none | **[BROKEN]** — four-year-old UA string in a dead app |

**Judgement:** the only defensible position today is (a) keep UA *consistent within a session* — the UA that minted the cookies should be the UA that uses them; (b) use a plausible, current Chrome-on-Android UA derived from the device rather than a fabricated one; (c) do **not** claim UA is the cause of any failure without an A/B test (§15, E4). Project 5 violates (a) — mobile UA in the browser, desktop Chrome UA with Client Hints in the validator **[SV]** — which is a design inconsistency worth flagging even though I cannot show it causes failures.

### 7.6 JavaScript bridges

Only project 7 uses one (`AndroidBridge` with `foundMedia`, `foundAppId`, `postData`). No bridge in the sample exposes cookie access **to** JavaScript — I checked specifically, because the internal `HandlerContext.getCookie()` is *not* annotated `@JavascriptInterface`, so page JS cannot call it **[SV]**. Residual risk: page JS (including anything injected by the page) can call the three exposed methods, i.e. it can inject media URLs into the UI and post arbitrary bridge payloads. Mitigation: treat all bridge input as untrusted, validate URLs against an allowlist of hosts, and never let bridge data authorise a download.

### 7.7 Activity recreation, backgrounding, process death, renderer failure

* **Activity recreation.** Only project 5 persists enough state (`StateFlow` in a coordinator + `saveState`/`restoreState` concerns) to survive rotation mid-login, and even there the WebView instance is recreated. Project 11 handles `savedInstanceState` for the *target* URL, not for the login flow. Everything else loses the flow on rotation and simply reloads the login page — the user sees their password entry vanish, which reads as "login broken".
* **Process death.** Project 11 is the only one that reasons about it, and it does so in the opposite direction: it deliberately restarts the process *after* success. No project persists "login in progress" state, so process death mid-login always means starting over — acceptable, provided the *already-stored* session is not damaged (§6 of the brief).
* **Renderer failure.** `onRenderProcessGone` is implemented **nowhere**. On a low-memory device, a renderer kill during login leaves a blank WebView and, in project 6, a `finishIfLoggedIn()` that will never run — the activity sits forever with a progress spinner. Correct handling is to return `true` from `onRenderProcessGone`, destroy the WebView, and move the state machine to `BrowserLost` with a restart action.

### 7.8 Cancellation, back navigation, reload

* Project 6 steps back through history then finishes (`onBackPressed`, `:118–126`); it does **not** clean up cookies on cancel (unlike project 5, whose `onCancelOrExit` scrubs and then exits, `:153`).
* Project 5 additionally has an explicit redirect-loop escape hatch (`onRedirectLoopDetected` → `Error(canRetry = false)` plus a "manual cookie import" fallback, `:163`). That is the only implementation that anticipates Instagram refusing the embedded flow outright — and it is the correct shape: a non-retryable state with a documented alternative, not an infinite retry.
* Nobody implements a "cancel while validating" path. Since validation is a network call, the state machine must define what happens if the user backs out during `Validating`: the answer must be "the result is discarded, and the persisted record is only written if the import step already committed" (§12.7).

---

## 8. Identity verification and session-transfer findings

### 8.1 What triggers detection, in the projects that have any

| Trigger | Projects | Weakness observed |
| --- | --- | --- |
| `onPageFinished` only | 7, 8 | Misses SPA transitions that never fire a page-finished (Instagram's client-side routing); misses the session that arrives during a redirect chain |
| `onPageFinished` **+** `doUpdateVisitedHistory` | 5 (`:385`, `:392`), 6 (`:52`, `:57`) | Good: history events catch client-side navigations. But it means the check fires many times — requires the dedupe of §8.3 |
| Polling / delayed re-check | 7 (`ctx.postDelayed(1200){…}`, `:71`), 11 (manual "cookies" button) | Timing-sensitive; produces duplicate work |
| Cookie-change listening | **none** | `CookieManager` offers no change callback; every project polls or hooks page events instead |
| DOM inspection | 7 (script tags, media nodes), 5/6 (no DOM use) | Powerful but brittle (§5.7) |
| Compose recomposition side effect | 10 | **Broken by construction** — fires repeatedly during navigation (§5.11) |

**HttpOnly.** `sessionid` and `ds_user_id` are expected to be HttpOnly in a normal Instagram web jar **[UNV — this report did not inspect a live jar; see experiment E1]**. Every project obtains the full cookie string from `android.webkit.CookieManager.getCookie(url)`, which returns HttpOnly cookies to the app (the *page* still cannot read them). That is the mechanism the whole domain depends on, and it is an Android-platform behaviour **[DC, official docs]**; no project in the sample demonstrates it explicitly, and I could not test it without a device **[UNV → §15, E1]**.

**Can auth cookies appear before login finishes? [UNV — hypothesis]** There are three concrete, source-visible reasons an app can capture "too early" without this hypothesis being true: (a) the `/accounts/onetap/` interstitial arrives *after* the cookie but *before* the flow is complete (project 7 handles exactly this, `:330`); (b) a stale `sessionid` from a previous account is still in the jar when a new login starts — which is why project 5 scrubs before loading (`:38`) and project 6 scrubs before loading (`:70`), while project 10 scrubs **never**; (c) `contains("sessionid=")` matches cookies that are not the auth cookie. An implementer should assume (a)–(c) and design the state machine so early capture is harmless, rather than trying to prove a timing claim about Instagram.

### 8.2 How implementations avoid verifying during navigation

* Project 5 gates on **three** conditions: not already validating (atomic CAS), URL not an intermediate/login pattern, and **origin is the platform's**. Only then does it read cookies and validate.
* Project 6 has no gate at all beyond `finishing` (set once), so its first `onPageFinished` on the login page itself reads a possibly pre-existing cookie jar (mitigated only by the pre-load scrub).
* Projects 3/4 (CLI) sidestep the problem: validation is explicit and user-initiated.
* Project 11 waits for a page **without** an auth cookie once (`ready`), which is an explicit "the flow has at least started" gate.

### 8.3 Duplicate-verification and retry policy

| Project | Duplicate protection | Failure classification | Retry semantics | Verdict |
| --- | --- | --- | --- | --- |
| 5 | `AtomicBoolean.compareAndSet` + state check | ACTIVE / CONFIGURED / EXPIRED / transient-retain | Retry allowed from `Error(canRetry=true)`; challenge/expiry produce explicit states | **Best in sample** |
| 1 | `max_connection_attempts` loop, 429-aware | 400-challenge family → abort; 404/429/401/403 → retry | Retries auth-ish failures 3× (CT-1) | Over-retries auth rejections |
| 6 | `finishing` boolean only | none — success = cookie substring | No retry concept; jar wiped so retry requires re-login | Too coarse |
| 7 | `pendingShortcode` + 15 s watchdog | falls back to native, then DOM | Bounded per page | OK, per-target only |
| 10 | none | none | infinite (recomposition) | **Reject** |
| 11 | `ready` + explicit button | 429/302 classified at the HTTP layer | User-driven | Historic |
| 3 | bounded retries + login-redirect detection | login redirect → clear cookie once | Clears expired cookie, then guest | Strong policy, no identity |
| 4 | `cookies_check` only | redirect classification aborts extraction | none | No validation |

**The rule the sample implies:** *never* transition to a "logged out" state from an ambiguous failure, and *never* clear credentials because a *new* attempt failed while an old one is still valid. Only project 5 and yt-dlp do this correctly, and they do it in different ways: project 5 retains state on `429`/`5xx`/network errors (`:306–320`); yt-dlp clears only on a *login redirect* (`:450–453`).

### 8.4 Identity-verification mechanisms, compared

| Mechanism | Where found | Evidence of authentication it provides | Required state / headers | Failure modes | Response validation in the code | Identity-mismatch handling | Usable today? |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **`ds_user_id` cookie alone** | 1, 3, 4, 6, 11 (as a first step) | *Claim*, not proof — an expired session keeps the cookie | none | Stale cookie looks valid | none (except 11, which then verifies) | none | Insufficient alone |
| **`current_user/?edit=true`** | 6 (`:94`) | Server-asserted `user.pk` + `username` for the presented cookies | cookie jar incl. `sessionid`, `csrftoken`; `X-IG-App-ID` | 401/redirect when dead; shape changes | parses `user` object, throws if absent | **not used to gate state** (§5.6 flaw 2) | Plausible **[UNV]** |
| **`accounts/edit/web_form_data/`** | 5 (`:209`) | `form_data.username` + numeric id, plus challenge/login_required signals | `X-IG-App-ID: 936619743392459`, `X-Requested-With`, `Referer`, explicit `Cookie` | JSON shape change; 429; challenge body | requires username **and** credible numeric id; cross-checks `ds_user_id` | compares form id vs `ds_user_id`; retains `CONFIGURED` if unconvincing | Plausible; strongest Android evidence **[CT-5 coverage]** |
| **Authenticated bootstrap tokens (`fb_dtsg`, `lsd`) + GraphQL doc_id** | 1 (`test_login`, `_web_api_tokens`) | A token that does not exist for logged-out sessions, plus a profile lookup **by id** | start-page HTML scrape; `doc_id` (currently `27937681195819736`) | `doc_id` rotation; HTML shape change | token presence → lookup → `data.user.username` | returns the *actual* username for caller comparison | Strong, but doc_id-volatile |
| **Authenticated page bootstrap (`__bbox`/`RelayPrefetchedStreamCache`)** | 3 (guest path), 7 (in-page) | Page rendered as the logged-in user | valid cookies **and** page-context tokens | layout changes; ambiguous empty shells | traverses known keys | none by itself | Works for extraction; weak as identity proof |
| **`i.instagram.com/api/v1/media/{id}/info/` with `IGT:2` bearer** | 6 (`:516`) | Access to a private resource **implies** the session has it | `ds_user_id`+`sessionid` → base64 bearer; UA/device headers | 401/403/redirect; header drift | `items[]` presence | none (access, not identity) | Capability proof, not identity proof |
| **`web/get_ruling_for_content/`** | 3 | Gates *content access*, not identity | `X-IG-App-ID`, cookies | "Restricted Video" strings | status/message match | n/a | Capability only |
| **Public profile / embed / oembed 200** | 6 (public path), 12 | **Nothing** about login | none | — | — | — | Must never be used as login proof |
| **`account_info()`** (mobile API) | 2 (`mixins/account.py:56`) | Full account object for the session | mobile headers + `Authorization` | challenge on first call (issue #2890) | model parse | `login_by_sessionid` repairs id from server | Strong but heavy |

**What the fixtures actually showed (CT-A and CT-7, §11.7).** Reading the parsers is not enough; the *key names* are load-bearing:

* InstaDownloader's `fetchCurrentUser()` reads `JSONObject(body).optJSONObject("user")` and then Gson-maps that object onto `LoggedInUser(pk, username, full_name)` (`InstagramClient.kt:94-102`, `AuthModels.kt`). Feeding the real class seven response shapes: `pk` as a string and as a JSON number both parse and `pk` survives a 36-digit number without precision loss; **`user_id` instead of `pk` silently yields `pk = null`**; an empty `user` object parses to an all-null record; a `logged_in_user` wrapper throws `IOException("Session is not logged in")`. A renamed key upstream would therefore produce a *successful, empty* identity rather than an error.
* instaloader's `test_login()` derives the lookup id from the **`ds_user_id` cookie** and posts a hardcoded `doc_id` (`27937681195819736`); the username it returns is whatever `data.user.username` says (C1, C4) - it is never cross-checked against the username the caller declared when it adopted the cookie set. With no `ds_user_id` it issues **zero** requests and returns `None` (C6); with a start page lacking `fb_dtsg`/`lsd` it returns `None` before any lookup (C2, C8); a `400 checkpoint_required` on the lookup is reported by the caller as “not logged in” (C5).

**Conclusion (decisive):** the minimum acceptable identity proof is a **server-issued identity (username + numeric id for the presented cookies) that is cross-checked against the cookie-claimed id**, and the resulting record must be *bound* to that id. Cookie presence, `ds_user_id` alone, and public 200s are not proof; `media/{id}/info/` success is *capability* proof and should be recorded as such.

### 8.5 Session transfer from the browser to the content client

| Aspect | What the code does | What it should do |
| --- | --- | --- |
| **Cookie attributes** | Strings only (5,6,7,8,9,11). Domain/path/expiry/Secure/HttpOnly lost **[CT-2 #1, CT-4 §B, CT-3 §1]** | Persist attributes; never fabricate them |
| **Host-only vs domain** | 6 rebuilds host-only for the *target* host (so `www` and `i.` each get a copy) **[CT-4]**; 8/5/11 widen to `.instagram.com` | Keep host-only semantics where Instagram used them; allow an explicit, enumerated set of hosts |
| **UA consistency** | 5: mobile capture / desktop validate; 6: iPad UA for API vs Chrome UA for web; 8: device Chrome UA for both browser and yt-dlp; 11: fixed 2021 Chrome | Snapshot the UA with the session; use it for every request made with that session; expose a mismatch as a diagnostic |
| **CSRF** | 1/6 derive `X-CSRFToken` from `csrftoken`; 7/3 let the page supply `fb_dtsg`/`lsd`/`X-CSRFToken`; 4 refreshes `csrftoken` from response cookies | Never send a mutation without the paired CSRF header; refresh from `Set-Cookie` on every response |
| **Device state** | Only 2 persists uuids + device_settings + UA as a bundle **[CT-6]** | If you use web endpoints, keep the web fingerprint (UA + locale + `mid`/`ig_did` if present); do not mix mobile-authorization headers with a web-minted session unless you have live evidence it works |
| **Changing HTTP client** | 6 uses OkHttp with a rebuilt jar; 8 hands a file to a Python engine; 7 keeps everything in the WebView | Either keep one client or verify the transfer with an identity call **after** the transfer (not before) |
| **Web vs mobile session interchangeability** | 6 constructs `IGT:2` from a *web* session and calls `i.instagram.com`. Its README asserts this works ("Instaloader-style iPad headers and an IGT:2 session-authorization token"); I found **no independent evidence** | **[UNV]** — treat as an experiment (§15, E2), not an assumption. The safe default is the web host the cookie came from |
| **Silent guest downgrade** | 6's jar omits the apex `instagram.com` **[CT-4]**; 3 deliberately downgrades to guest on login redirect | Make "no cookies were attached" an assertion: fail loudly if an authenticated request is built with zero credential headers |
| **Guest/account separation** | 5: separate `anonymousCookieJar` + gate **[SV]**; 6: separate `publicClient` with **no** cookie jar **[SV]**; 8: yt-dlp has a cookie file only when logged in; 10/11/7: none | Two client instances, distinct jars, distinct caches; the guest client must be structurally incapable of reading the account jar |
| **Credential leakage on redirect** | 1: cross-host redirect not followed **[CT-1]**; 6: jar refuses non-Instagram hosts, `followRedirects(false)` on the authenticated client **[CT-4 §E]**; 5: allowlist; 7: `loadUrl` of any http(s) target | Same, plus: strip credentials when the redirect target's host ≠ the request host |

### 8.6 Downstream proof: does content actually arrive under the session?

Only two projects in the sample even attempt to prove it, and neither proves it *as an identity*:

* project 6 calls `media/{id}/info/` and `feed/reels_media/?reel_ids=highlight:<id>` with the captured session — this is a genuine **capability** proof for a specific target, and the only code path in the Android sample that retrieves stories/highlights through the app's own HTTP client **[SV]**;
* project 7 retrieves the same class of content but *from inside the page*, so the proof is really "the page could do it" **[SV]**.

Neither compares the returned owner identity with the logged-in identity. That comparison is what turns "a request succeeded" into "this session, acting as account *X*, can see target *T*" — and it is in the recommendation (§12.3, step 8).

### 8.7 Verifying identity without a browser: three contracts, executed

Three "who am I?" mechanisms were run against their unmodified upstream implementations (§11.7). The tables give the *decision* each implementation actually makes; the fixtures are synthetic, so this establishes the contract, never that Instagram answers this way today.

**Contract B - web form data probe (`AuthenticatedPlatformSessionProvider`, video_downloader_android `b322d93`)**

| Fixture | Session before | Result | Reading |
| --- | --- | --- | --- |
| `200` + `form_data.username` + numeric `user_id` | CONFIGURED | **ACTIVE** (1 request) | server-asserted identity required |
| `200` + `username` + numeric `pk` / numeric-as-number | CONFIGURED | **ACTIVE** | key set accepted, number coercion fine |
| `200` + `username` only | CONFIGURED | **ACTIVE** | id taken from the `ds_user_id` cookie (cross-check works) |
| `200` + `username` + non-numeric id, no `ds_user_id` | CONFIGURED | CONFIGURED | refuses to claim a session it cannot bind |
| `200` + `{"status":"ok"}` (no `form_data`) | CONFIGURED | CONFIGURED | a merely-accepted cookie is not a login |
| `200` + blank username, credible id | CONFIGURED | CONFIGURED | whitespace username rejected |
| `200` + conflicting `user_id` and `pk` | CONFIGURED | **ACTIVE** | `user_id` wins, `pk` ignored, mismatch unnoticed |
| `400 checkpoint_required` / `challenge_required` | CONFIGURED | CONFIGURED | challenge classified, **not** expiry |
| `401`, `403`+`login_required`, body `user_has_logged_out` | CONFIGURED / ACTIVE | **EXPIRED** | specific evidence only |
| `403` plain `forbidden` | CONFIGURED | CONFIGURED | ambiguous 403 does not expire the session |
| `302` with no `Location` | CONFIGURED | **EXPIRED** | *any* 302 expires - over-broad (§5.5) |
| `429` | CONFIGURED / ACTIVE | retained | no retry, no logout |
| `500` | CONFIGURED | retained (3 requests) | single retry path that actually retries |
| `200` HTML, `404`, network failure | ACTIVE | retained | transient, verified state survives |
| `400 checkpoint_required` | ACTIVE | **CONFIGURED** | challenge *demotes* verified state |
| `200` empty `form_data` | ACTIVE | **CONFIGURED** | any proof-less 200 demotes |
| no `sessionid` cookie | CONFIGURED | **EXPIRED**, 0 requests | local precondition fails fast, correctly |

**Contract C - bootstrap tokens + GraphQL doc_id (`instaloader` `1edcfb49`, `test_login`)**

| Fixture | Result | Reading |
| --- | --- | --- |
| start page with `fb_dtsg`+`lsd`+`av`, query returns `data.user.username` | returns that username; query variables carried **`id` = `ds_user_id` cookie**, `doc_id=27937681195819736` | identity is resolved *from the cookie id*, then the server names it |
| query returns a **different** username than the one declared when the cookies were adopted | returns the server's string verbatim | no cross-check against the declared username |
| start page without `fb_dtsg` | `None`, **0** lookups | the start page is the real gate |
| start page without `lsd` while "logged in" | `None`, `BadResponseException`, 0 lookups | token trio required |
| `data.user = null` / user without `username` | `None` | fails closed |
| `400 checkpoint_required` on the lookup | `None` + "Error when checking if logged in" | a challenge is reported as "not logged in" |
| `500` on the lookup | `None` + `ConnectionException` | idem |
| no `ds_user_id` cookie | `None`, **0** requests | cheap precondition |

**Contract A - response parsing (`InstaDownloader` `5d85ba7`, `fetchCurrentUser` + `LoggedInUser`)**

| Fixture (`user` object) | Parsed record | Reading |
| --- | --- | --- |
| `pk` as string / as number / 36-digit number | id preserved exactly | Gson coerces numbers to String without precision loss |
| `user_id` instead of `pk` | `pk = null`, username kept | **renamed key = silent identity loss** |
| `{}` | all null, no exception | empty identity accepted downstream |
| `logged_in_user` wrapper | `IOException("Session is not logged in")` | shape change fails loudly here |
| `{"status":"ok"}` only | `IOException` | absence of `user` fails loudly |

**The pattern across all three:** every implementation resolves identity by asking the server *about the id it already has in a cookie*, and every one of them trusts the answer's *username* without comparing it to an expectation. Binding is therefore a client-side obligation, not something a probe endpoint gives you for free.

---

## 9. Silent-failure analysis

Each row: symptom → plausible causes → the evidence that distinguishes them → safe diagnostic → recovery → regression test. Rows marked **present** are source-verified in at least one inspected project.

| # | Symptom | Plausible causes | Distinguishing evidence | Safe diagnostic (no secrets) | Recovery | Regression test |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | **Login button does nothing** — no browser, no error | (a) click handler gated on a not-yet-loaded config/handler (`currentHandler == null`); (b) activity start thrown and swallowed; (c) WebView already at same URL so no navigation event | Log an explicit `LoginTapped` event before any gating; assert the activity is `STARTED` within 500 ms | Log intent resolution result + activity lifecycle (no URLs with query) | Show "couldn't open login" with a retry | Instrumented test: tap → assert `LoginActivity` resumed within 1 s |
| 2 | **Popup / "Log in with Facebook" appears to do nothing** — **present elsewhere in the class** | `setSupportMultipleWindows(false)` (default) + no `onCreateWindow` → `target=_blank` dropped silently; or `shouldOverrideUrlLoading` returns `true` for the popup's scheme | If a `WebChromeClient.onCreateWindow` is never called but the page has `target=_blank` anchors, the drop is confirmed | Enable `onCreateWindow` logging (called/not called), count navigations | Implement §7.4 or surface a recovery state | Instrumented test with a local page containing `<a target="_blank">` → assert the app either renders it or reports "needs popup" |
| 3 | **"Continue" returns silently** because prerequisites are missing | state machine has no explicit preconditions; a `return` in a `when` branch with no state change | Add a state transition log; if no transition occurs on tap, the branch is the bug | Log state before/after every tap | Disable the control unless the state allows it, with a reason string | Unit test on the state machine: every event has a defined transition or an explicit `Illegal_state` |
| 4 | **Loading never finishes; recovery controls disabled** | renderer death (`onRenderProcessGone` unimplemented — **present in all 12**); or a page that never fires `onPageFinished`; or validation hanging with no timeout | `onRenderProcessGone` callback, plus a client-side timer | Watchdog timer with `page_id`; log elapsed time per navigation | Force state `BrowserLost` / `ValidationTimeout`, re-enable controls | Instrumented test: `webView.loadUrl("about:blank")` then kill renderer via `WebViewRenderProcess` API; assert recovery UI |
| 5 | **Verification starts during navigation and loses JS state** | recomposition effect (`:49–59` project 10); `onPageFinished` used as "ready" while JS is still running | Duplicate capture events with identical cookie hashes; logs showing validation starting before the final commit | Count validations per login attempt (should be 1) | Atomic CAS guard + origin gate | Unit/instrumented: fire `onPageFinished` and `doUpdateVisitedHistory` 5× → exactly one validation |
| 6 | **Session permanently blacklisted after one transient failure** | code writes `EXPIRED` on any exception (no classification) | The stored state vs the last HTTP status/body classification | Persist `lastClassification` + `lastHttpStatus` (no body) | Retain previous state on 429/5xx/network; re-validate on next foreground | Unit test: ACTIVE + 429 → stays ACTIVE (project 5 has this test: `AuthenticatedPlatformSessionProviderTest.kt:445`) |
| 7 | **A stale or rotated session is saved** | cookie string captured mid-rotation; `CookieManager` merges two accounts; capture fired on a page from an old account | Compare `ds_user_id` in the captured jar to the identity returned by validation | Log cookie **names** and a hash of the id-bearing values only | Save only after identity validation; if ids differ, discard and re-run the flow | Unit test: jar with `ds_user_id=A` + validator returning `username` with id `B` → rejected |
| 8 | **A valid existing session is erased when a new attempt fails** | pre-login `removeAllCookies` (§5.6/§5.7 both do this) combined with saving only on success; or `clearIfExpired` on startup with a bad clock | Old record's `savedAt`/identity vs the failure reason | Log "existing session preserved/cleared" with reasons | Snapshot the existing record before a new attempt; restore it if the new attempt ends in cancel/error | Unit test: valid session + failed new login → old session still usable |
| 9 | **Login succeeds but the UI never transitions** | waiting for a URL that never arrives (`https://www.instagram.com/` vs `https://www.instagram.com`); `/accounts/onetap/` interstitial never handled; success callback on a state that was replaced | Final URL after credential submission (project 7: `isAfterLogin` compares `trimEnd('/')`, `:494`) | Log the final URL *path* (no query) and the classification | Treat onetap/`next` as intermediate; success on *identity validation*, never on a URL | Unit test the classifier with a table of real-world URL shapes |
| 10 | **App transitions but the authenticated client is not enabled** | clients constructed before login (DI singletons holding a guest jar); no re-init after capture | Ask the content client for its cookie count/hash and compare with the store | Log "client jar size + session epoch" at request time | Epoch/revision counter; clients read credentials per request; or process rebirth (project 11) | Unit test: login → assert content client sees epoch N+1 |
| 11 | **A challenge is displayed as a generic network error** | no `/challenge/`, `checkpoint_required`, `two_factor` classification; `isLoginPage` conflating challenge with login (project 7 `:488`) | HTTP status + body markers (`checkpoint_required`, `challenge_required`); or final URL path `/challenge/` | Log classification enum + matched marker | Move to `Challenge` state, stop automated requests, hand over to the user | Unit test: 400 `{"message":"checkpoint_required"}` → `CHALLENGE`, not `ERROR`/`EXPIRED` |
| 12 | **Rate limit causes repeated automated requests** | retry loops (project 6: three endpoints per call; instaloader CT-1: three attempts on 401/403/404/429); re-validation on every page event | Request count per user action (instrument at the OkHttp interceptor) | Count requests per logical operation; log 429 count | Exponential backoff + per-session cooldown; disable auto-retry on 429 | Unit test: 429 → exactly one HTTP request; state retains; cooldown set |
| 13 | **Logout clears one store while another client stays authenticated** | app wiped `SessionStore` but not the WebView jar (project 11 wipes both, `MainActivity:190–215`), or not the yt-dlp cookie file (project 8 deletes file only), or not the guest client's cache | After logout, ask **each** client for credentials and assert zero; then perform one authenticated call and expect 401 | Log per-store credential counts after logout | Logout = invalidate UI + store + every jar + every background worker, then verify | Instrumented test: logout → background download attempt → assert it fails as guest, not as the account |
| 14 | **Credential-bearing request redirected to an unrelated host** | custom `CookieJar` without host allowlist; `followRedirects(true)` on the authenticated client | The `Cookie` header seen by a non-platform host (CT-4 §A/E shows safe behaviour when the allowlist exists) | Interceptor that asserts request host ∈ allowlist *after* redirects | Strip credentials on cross-host redirect; fail the request | Unit test: 302 to `evil.example` → no `Cookie` header, request aborted |
| 15 | **The app reports "logged in" with no usable session** | login state derived from a stored username (project 9 `LoginViewModel.kt:31`) or from cookie presence (project 6 `SessionStore.kt:73`) | Your own state machine's last classified state vs the UI | Log the state enum that produced the UI | Derive UI from the state machine only; never from store non-emptiness | Unit test: username present + no session file → state must be `LoggedOut` (project 9 fails this) |

| 16 | **The app logs the user out after an unrelated redirect** — **present** in the strongest Android validator | a redirect classifier that treats *any* `302` as a login redirect (`AuthenticatedPlatformSessionProvider.kt:239`) | Response status + `Location` header of the request that ended the session; a 302 to a non-login path | Log `http_status`, `location_path` (path only) and the classification enum | Classify on `Location` host+path, not on status alone; treat a `302` without `Location` as transient | CT-B style unit test: `302` no `Location`, `302 -> /accounts/login`, `302 -> /legal/` must classify differently |
| 17 | **A verified session silently loses its verified status during a security interstitial** — **present** | challenge branch writes `CONFIGURED` unconditionally, ignoring the previous state (`:246-252`); a `200` with no identity fields does the same (`:300`) | Previous state vs state after the challenge; the diagnostic string records `ds_user_id_present` but not the prior state | Store `previousState` in the transition event | Keep `LAST_VERIFIED` separately from `current`, so a challenge pauses authorization without erasing what was proven | Unit test: ACTIVE + `checkpoint_required` → `LAST_VERIFIED` intact, `current = CHALLENGE` |
| 18 | **"Logged in" but the account name and id are blank** | the identity parser is key-name dependent: `pk` vs `user_id` (CT-A), or the record stores no identity at all (project 5) | Compare the parsed identity with the `ds_user_id` cookie; if the record has no identity field, that is the cause | Log `identity_present`, `id_source` (`form_data` / `cookie` / `response.pk`) - never the values | Treat a missing identity as unverified; re-run the probe; never render an empty account as success | Parser test table over key-name variants (CT-A) |
| 19 | **Test instrumentation believes it is offline while the client talks to the real host** — observed during this study (§11.9) | the client replaces its HTTP transport (instagrapi mounts `_CurlH2Adapter`, `transports.py:21`), so patching `requests`' adapter silently does nothing | A **negative control**: issue a request you expect to be intercepted and assert it arrived at the local server; assert the socket target | Interceptor that hard-fails on any non-loopback destination | Abort the run on the first unexpected destination; block egress at the OS/host level, not only in-process | Every harness starts with a "guard fires" test that must fail when the guard is removed |

Two rows deserve emphasis because they are the *most* misdiagnosed in practice: **#2** (popups) and **#5** (verification during navigation). Both produce "nothing happens" with no exception, and both are structural, not environmental.

---

## 10. Security and account-risk assessment

### 10.1 Findings by project

| Project | Finding | Severity | Evidence |
| --- | --- | --- | --- |
| 10 (mhchofficial) | Cookie string written to logcat (`Log.e("seession", …)`) | **High** | **[SV]** `WebViewIgScreen.kt:54` |
| 10 | Cookie string in plaintext `SharedPreferences`, `allowBackup=true` | **High** | **[SV]** `data/Shared.kt:8–13`; manifest |
| 10 | Hardcoded plaintext-HTTP third-party base URL in source | **High** (codebase disqualifier) | **[SV]** `utils/Base.kt:9` |
| 10 | Capture inside composable body → repeated capture during navigation | Medium | **[SV]** `:49–59` |
| 9 (InstaLoaderApp) | Login state from stored username; 2FA-abandoned login shows "logged in" | Medium (functional/security confusion) | **[SV]** `LoginViewModel.kt:31`, `SessionRepository.kt:30–35` |
| 9 | Session stored as **pickle** (code-execution-on-load if the file is tampered with); `allowBackup=true` | Medium | **[SV]**; corroborated by instaloader issue #2809 for the same format |
| 8 (Mone) | `cookies.txt` in `filesDir` (app-private, but unencrypted), `allowBackup=true`, hardcoded expiry 2100 | Medium | **[SV]** `LoginActivity.kt:83,87`; manifest; **[CT-3]** |
| 7 (ig_downloader) | `MIXED_CONTENT_ALWAYS_ALLOW`; JS bridge on a third-party page; `setWebContentsDebuggingEnabled(true)` when debuggable; **no logout** | Medium | **[SV]** `MainActivity.kt:292,302,282,889` |
| 6 (InstaDownloader) | Rebuilt cookies are non-Secure → sent over plaintext HTTP if any request uses it | Low–Medium | **[CT-4 §A2]** |
| 6 | Three-endpoint fallback per authenticated call (rate-limit amplification) | Low–Medium | **[SV]** `InstagramClient.kt:478–489` |
| 6 | Apex host omitted from the jar → silent anonymous request | Low | **[CT-4 §A]** |
| 6 | **No LICENSE file** → default all-rights-reserved; cannot be used as a base | Legal | **[SV]** |
| 5 (charleswoo1) | Empty backup rules → encrypted blob backed up but its Keystore key is not (restore on new device = undecryptable) | Low–Medium | **[SV]** `res/xml/backup_rules.xml`, `data_extraction_rules.xml` |
| 5 | Session minted under a mobile UA, validated under a desktop UA + Client Hints | Low (integrity/consistency) | **[SV]** `PlatformWebLoginScreen.kt:350` vs `BrowserIdentity.kt:15` |
| 5 | Domain cookie widened to all `*.instagram.com`, including unrelated subdomains | Low | **[CT-5 §E]** |
| 11 (Barinsta) | Cookies in plaintext Room; global cookie rewrite to `.instagram.com`; "longest cookie wins" heuristics | Low–Medium (historic) | **[SV]** `Account.kt`, `CookieUtils.kt:21–51,92` |
| 1 (instaloader) | Session cookies unscoped on reload → sent to any host the session fetches | **Medium** (library behaviour) | **[CT-2 #3,#6]** |
| 1 | Pickle session file, legacy path in `/tmp` (open issue #2809) | Medium | **[DC, linked]** |
| 2 (instagrapi) | Session bundle in plaintext JSON incl. `authorization_data` | Medium (must be app-private + encrypted by the host app) | **[CT-6]** |
| 4 (gallery-dl), 3 (yt-dlp) | No identity verification by design; cookie presence ≡ "logged in" | Low (CLI, user-driven) | **[SV]** |

### 10.2 Things the sample gets right and should be copied

* `FLAG_SECURE` on the login activity (projects 5 and 6) — stops screenshot/recents capture of typed credentials.
* `EncryptedSharedPreferences`/Keystore (projects 6 and 5 and 9-username) — the right default, *provided* the "Keystore key is not backed up" failure mode is handled as "logged out", not "crash".
* Cookie allowlisting before transfer (project 5) — measured: 3 cookies forwarded out of 11 present **[CT-5 §A]**.
* Origin allowlist by parsed host (project 5) — resists look-alike/userinfo tricks **[CT-5 §C]**.
* Log redaction for tokens/signed URLs (project 5 `sanitizeLogText`) and ephemeral, zeroed cookie files (`YtDlpSessionHandoff`).
* Best-effort server logout **plus** unconditional local wipe, with an honest status string (project 6).

### 10.3 Account-risk: what the evidence actually shows

| Observation | Basis |
| --- | --- |
| Automated third-party session use causes *challenge and lock* events on real accounts, sometimes requiring password change | Community reports around Barinsta: *"'Challenge_required' toast … official Instagram app won't load … had to change my password"* **[DC, forum/thread]** (anecdotal, multiple reporters) |
| Meta enforced its position with a cease-and-desist that removed the most popular Android client | C&D dated 2021-07-26, distributed publicly; original repo removed **[DC, linked]** |
| Maintainers now *expect* breakage: yt-dlp reworked the Instagram extractor three times in three weeks (2026-06/07), including "detect when cookies are invalidated" | commit history **[SV]** |
| Even a properly logged-in session intermittently receives "Redirected to login page" and recovers later, i.e. the signal is not a clean auth verdict | instaloader issue #2818 (2026-12-04) **[DC, linked]** |
| Post-login warm-up requests can immediately trigger `challenge_required` and discard the session | instagrapi issue #2890 **[DC, linked]** |
| Automated challenge resolution multiplies requests against the account | instagrapi issue #2874 **[DC, linked]** |

**Consequence for the recommendation:** the flow must be *slow, user-driven, and honest*. Anything that resembles bulk enumeration, background crawling, or automatic challenge solving increases the probability of the user losing their account. This belongs in the product, not just in a README: rate budgets, per-target user actions, cooldown after 429, an unmistakable stop-and-hand-over state on challenge, and a "use a secondary account" disclosure.

### 10.4 Legal / distribution risk

* Using an account's web session to make automated requests violates Instagram's Terms of Use **[DC, platform terms]**; the well-known precedent in this exact domain is the Barinsta C&D.
* Distributing a build that does this from Google Play carries additional store-policy exposure (impersonation/unauthorised access); project 12 distributes a *login-free* build on Play/F-Droid and keeps login in a separate variant **[DC, README]** — a deliberate risk-separation pattern.
* Licensing: project 6 and 10 have **no licence file**, i.e. no permission to reuse; project 5, 7, 8, 9, 11, 12 are GPL-3.0 (copyleft — a linking/derivative-analysis task, not a drop-in dependency); instaloader/instagrapi are MIT; yt-dlp is Unlicense; gallery-dl is GPL-2.0.

### 10.5 Specific failure behaviour to design for

1. **Keystore decryption failure.** After a device transfer/restore, `EncryptedSharedPreferences` and Keystore-wrapped blobs commonly fail to decrypt. The correct behaviour is: catch, delete the record, present `LoggedOut`, log a redacted reason. Never loop, never crash at startup. (Projects 5, 6, 9 have no visible handling of this path **[SV]**.)
2. **Clock skew.** Project 6 expires sessions by `saved_at` + 30 days. A device clock jump can silently log the user out (or never expire). Prefer server-evidence-driven expiry with the local timestamp used only as a soft bound.
3. **Backup leakage.** `allowBackup=true` is set by six of the seven Android projects inspected (only project 6 sets `false`; project 5 sets `true` with empty backup rules); even with encryption, an attacker with the device backup gets the ciphertext. Exclude the credential store explicitly.
4. **Cookie logging.** Any `Log.*` call that includes a cookie string, `CookieManager.getCookie` result, or request headers must be treated as a defect — one project does exactly this **[SV]**.
5. **Diagnostics.** The safe shape (derived from project 5's approach): log **cookie names only**, a hash of id-bearing values, HTTP status, final URL *path* (query stripped), classification enum, request count, and timings. Never values, never query strings, never response bodies.

---

## 11. Tests performed and observed results

### 11.1 Environment

| Item | Value |
| --- | --- |
| Sandbox | Linux x86-64, Python 3.13.18, OpenJDK 21.0.13, Kotlin compiler 2.1.0, OkHttp 4.12.0 / Okio 3.6.0 (test-only classpath) |
| Network | Outbound to GitHub/Maven/PyPI for *source and toolchain* only. **No request was sent to any Instagram host.** |
| Server under test | `tests/mock_ig_server.py` — local synthetic "Instagram-like" HTTP(S) server (self-signed cert for the TLS cases); routes return scripted 200/302/400/401/403/404/429 with synthetic bodies |
| Credentials | None. All cookie values in tests are literal placeholders (`SYNTHETIC_*`). No real session, token, or signed URL appears in any artefact |
| Android device/emulator | **Not available in this environment** (no SDK/emulator; no KVM). Android integration tests were therefore *designed but not executed* (§11.4) |
| Live Instagram account | **Not available and deliberately not requested.** No live authenticated test was performed (§11.5) |

Reproduce with:

```bash
python3 tests/mock_ig_server.py 8080                # HTTP mode, used by the JVM suites
python3 tests/ct1_instaloader_classification.py     # starts its own TLS listener on :8443
python3 tests/ct2_session_persistence.py
python3 tests/ct3_netscape_handoff.py
python3 tests/ct6_instagrapi_settings.py

java -cp tests/jvm/lib/ct4.jar:tests/jvm/lib/okhttp-4.12.0.jar:tests/jvm/lib/okio-jvm-3.6.0.jar CookieJarContractTestKt
java -cp tests/jvm/lib/ct5.jar:tests/jvm/lib/okhttp-4.12.0.jar:tests/jvm/lib/okio-jvm-3.6.0.jar CaptureContractTestKt
```

(The prebuilt JVM suites and their two library jars ship in `tests/jvm/lib/`; `tests/README.md`
documents rebuilding them and lists every artefact.)

### 11.2 CT-1 — instaloader error classification, retry and rate-limit behaviour **[CT]**

Real code: `instaloader/instaloadercontext.py` (`get_json`, `_raise_for_status`, `_raise_if_login_redirect`, `_follow_redirects`, `RateController.handle_429`) at 4.16.1. `RateController.sleep` replaced by a recorder so the 666-second waits are counted, not slept.

| Synthetic response | Observed exception | HTTP requests issued |
| --- | --- | --- |
| `200 {"status":"ok"}` | returns JSON | 1 |
| `200 {"status":"fail","message":"synthetic"}` | `ConnectionException` | 3 (retried) |
| `400 {"message":"checkpoint_required"}` | `AbortDownloadException` | **1 — fail fast** |
| `400 {"message":"challenge_required"}` | `AbortDownloadException` | **1** |
| `400 {"message":"feedback_required"}` | `AbortDownloadException` | **1** |
| `400 {"message":"other"}` | `QueryReturnedBadRequestException` | 3 |
| `404` | `QueryReturnedNotFoundException` | 3 |
| `401 login_required` | `ConnectionException` | 3 |
| `403` | `ConnectionException` | 3 |
| `429` | `ConnectionException` + `handle_429` wait ≈ 666 s requested each time | 3 |
| `302 → instagram.com/accounts/login/` | `LoginRequiredException("Redirected to login page…")` | 1 |
| `302 → instagram.com/challenge/` | `ConnectionException` (generic) | **3 — challenge redirect is not special-cased** |
| `302 → off-allowlist host` | `ConnectionException`, redirect **not followed** | 1 |

**Proves:** the classification contract, the fail-fast set (`feedback/checkpoint/challenge` on 400), the 3× retry policy for 401/403/404/429, the rate-controller path, and that cross-host redirects do not carry the session. **Does not prove:** that Instagram returns these shapes today, nor anything about a real account.

### 11.3 CT-2 / CT-3 / CT-4 / CT-5 / CT-6 — persistence and transfer contracts **[CT]**

**CT-2 (instaloader session mechanics).** `save_session()` returned keys `['csrftoken','ds_user_id','sessionid']` — name/value only. Session file: pickle magic `\x80\x04`, 117 B. After `load_session("synthetic_user", data)`: `is_logged_in=True` (username asserted), `user_id='123456789'` (from the cookie). A session loaded from a dict then prepared requests to `127.0.0.1`, `www.instagram.com` **and `unrelated.example`** with the same `Cookie` header; the local server actually received `sessionid=expired; csrftoken=x` from a junk session. A partial dict raised `KeyError: 'csrftoken'`.

**CT-3 (Netscape handoff, Mone's writer + `MozillaCookieJar`).** The generated file parsed into 4 cookies with `expires=4102444800`, `secure=True`, no HttpOnly; sent to `www.instagram.com` and `i.instagram.com`, **not** to `unrelated.example`; a value containing `;` was silently truncated (`mid='has'`).

**CT-4 (InstaDownloader's real `InstagramCookieJar`, unmodified, sha256 `c3d133a5…`).** Attached to `www.instagram.com` and `i.instagram.com` with all 4 cookies; attached **nothing** to `instagram.com` (apex), `evil-instagram.com`, `instagram.com.evil.example`, `unrelated.example`, `127.0.0.1`. Reconstructed cookie objects: `hostOnly=true, path=/, secure=false, httpOnly=false, persistent=false`. Consequence: the same cookies were offered for `http://www.instagram.com` as for `https://`. A live request through a jar-backed client to the local server delivered `sessionid=SYNTHETIC_SESSION; csrftoken=SYNTHETIC_CSRF`, confirming the transfer path works end-to-end when the host matches. Server `Set-Cookie` rotation was persisted (`sessionid=SYNTHETIC_ROTATED`), preserving other names. A cross-host redirect was **not** accompanied by credentials.

**CT-5 (charleswoo1's real `WebViewCookieCapture`, `PlatformWebLoginConfig`, `PlatformCookieJar`, unmodified).** From an 11-cookie synthetic jar, `extractCandidate` forwarded exactly `csrftoken, sessionid, ds_user_id` (3). A jar without `sessionid`, or with an empty `sessionid=`, returned `MissingRequired`; junk pairs were tolerated. Origin gate: `www/i.instagram.com`, apex, and `http://` variants → true; `instagram.com.evil.example`, `www.instagram.com@evil.example`, `evil.example/?next=https://www.instagram.com/`, `javascript:` → **false**. Intermediate classification: login, onetap, `challenge/…/`, `two_factor/`, `accounts/suspended/`, `accounts/integrity/checkpoint/` → true; `https://www.instagram.com/` → false. `PlatformCookieJar` sent the domain cookie to `www`, `i` **and `help.instagram.com`**, not to `evil.example`; expired cookies were purged. `normalizeUserAgent` removed `; wv` and `Version/4.0` and preserved device/Chrome versions.

**CT-6 (instagrapi session bundle).** `get_settings()` persisted 27 top-level keys including `uuids` (7 identifiers), `device_settings` (app version/code, `bloks_versioning_id`, dpi, resolution, android version/release, manufacturer, model), `user_agent`, `authorization_data`. `dump_settings()` wrote 2 184 B of **plaintext JSON** at mode `0o644`. No username field exists in the bundle.

### 11.4 Android integration tests — **not executed** (and exactly what is missing)

No Android SDK, emulator, or KVM was available, so **[AIT]** claims are absent from this report. None of the projects' own test suites were executed either: two of them contain unit tests (project 5 has 23 test files including `AuthenticatedPlatformSessionProviderTest`, `WebViewCookieCaptureTest`, `PlatformWebLoginCoordinatorTest`), and those are **claimed** green by CI **[DC]** — I verified their *existence and content*, not their results.

Required harness for an operator (safe to run offline against `mock_ig_server.py`):

1. **Robolectric unit tests** for the pure logic: URL classifier table, cookie allowlist, state machine transitions, retry policy, redaction. No device needed; deterministic.
2. **Instrumented tests (API 29 + API 34)** with a `WebView` loading *local* pages served by the mock server over HTTPS with a bundled test trust anchor: verify `onCreateWindow` behaviour, `onRenderProcessGone` recovery, capture idempotence under repeated `onPageFinished`/`doUpdateVisitedHistory`, rotation mid-flow, process-death restore (`ActivityScenario.recreate()`, `ProcessPhoenix`-style kill).
3. **Keystore failure injection**: delete the Keystore alias before startup, assert the app presents `LoggedOut` and does not crash.
4. **Logout propagation**: after logout, trigger a background worker and assert zero credential headers (interceptor assertion).

### 11.5 Live authenticated testing — **not performed**; operator procedure

No account was provisioned, and none was requested in chat. Claims that depend on live Instagram behaviour are marked **[UNV]** and collected in §15. The reproducible procedure for an authorised operator:

```
Preconditions
  1. A dedicated test account (never the operator's primary account) created for this purpose,
     with 2FA enabled, and a note of which device/session it belongs to.
  2. A debug build with redaction ON: cookie NAMES only; hash of id-bearing values; status codes;
     URL path without query; classification enum. No bodies, no query strings, no tokens.
  3. Server-side request accounting enabled in the app (counter per logical operation).

Sequence (record: time, state before/after, classification, request count, HTTP status)
  T1  Fresh install, logged out            → expect: S1 only; guest request succeeds; no credentials
  T2  Standard login, password only        → expect S2→S3 within one validation; identity shown
  T3  Logout, login with 2FA               → expect 2FA page classified as intermediate, then S3
  T4  Force a challenge (fresh account/IP) → expect Challenge state, zero further requests,
                                             no automated resolution attempted
  T5  "Log in with Facebook" path          → expect either a working window or an explicit
                                             "needs popup" recovery state, never a silent no-op
  T6  Continue tapped before authentication → expect disabled control with reason; no request
  T7  Continue tapped during page load     → expect blocked by state, not by timing luck
  T8  Kill network mid-validation          → expect state retained, single retry budget, no logout
  T9  Duplicate taps                       → expect exactly one validation (counter == 1)
  T10 Rotate cookies (re-login in another tab/app) → expect mismatch detected, clear message
  T11 Identity mismatch (validate under a different account's id) → expect rejection + wipe
  T12 Existing good session + failed new login → expect the old session still works
  T13 Rotate device / recreate activity mid-login → expect resume or clean restart, no blank screen
  T14 Background/foreground, then process death + relaunch → expect S5: revalidate before "logged in"
  T15 Expire/revoke the session server-side → expect EXPIRED, not a silent guest downgrade
  T16 Account switch A→B                  → expect identity rebinding; A's cached data unreachable
  T17 Logout, then background content request → expect failure as guest; no credentials sent
  T18 Redirect a credentialed request to a non-Instagram host → expect no Cookie header
  T19 One genuine authorised content request per feature:
         (a) active-story discovery, (b) highlight-collection discovery, (c) item retrieval
      → record each separately; success in (c) proves nothing about (a) or (b)
Stop conditions: any /challenge/, any 429, any "suspicious activity" mail. Stop immediately,
record, and wait out the cooldown. Do not retry to "see if it works".
```

### 11.6 Test matrix coverage summary

| Required test | Status in this study |
| --- | --- |
| Fresh logged-out installation | Designed (§11.5 T1); not executed **[AIT/LVT gap]** |
| Successful standard login | Not executed **[LVT gap]** |
| Two-factor | Source-traced in 1, 2, 9 **[SV]**; not executed |
| Challenge requiring user interaction | Source-traced (1, 2, 5, 7) + CT-1 classification **[CT]**; not executed live |
| Facebook-based sign-in | Not supported by any project **[SV]**; mechanism analysed (§7.4) |
| Continue before ready / during load | Failure modes reproduced by *logic* analysis and unit-test design (§9 rows 3,4,5) |
| Redirected or interrupted verification | CT-1 (redirect classification), CT-4 (cross-host redirect) **[CT]** |
| Network loss and recovery | CT-1 network-failure branch **[CT]**; device-level **[UNV]** |
| Duplicate taps | Project 5 CAS by reading **[SV]** + duplicate-tap suppression executed in RT-1 **[RT]**; device-level not executed |
| Cookie rotation | CT-4 rotation branch **[CT]** |
| Identity mismatch | Decision executed for three probes **[CT]** (CT-B B4/B24/B25/B28, CT-7 C4, CT-A); fail-closed behaviour executed in RT-1 **[RT]**; live not executed |
| Existing valid session + failed new login | CT-1/CT-2 semantics + code paths (§9 row 8) |
| Activity recreation | Not executed **[AIT gap]** |
| Background/foreground | Not executed **[AIT gap]** |
| Process death and restart | Restore-then-reverify semantics executed in RT-1 **[RT]**; device-level not executed **[AIT gap]**; source-traced in 11 (rebirth) |
| Expired/revoked session | CT-2 (junk session still "logged in") **[CT]**; classification executed (CT-B B9/B10/B19/B22/B26/B27) **[CT]**; live **[UNV]** |
| Account switching | Source-traced only in 11 **[SV]**; not executed |
| Logout → background request | Executed at state-machine level in RT-1 **[RT]**; not executed on device |
| Credential redirect to unrelated host | CT-4 §E **[CT]** |
| Genuine authorised content request | Only the *denial/allow* decision executed (RT-1) **[RT]**; a real authorised fetch is **[LVT gap]** |
| Stories vs highlights vs item retrieval, separated | Enumerated as T19(a)–(c); not executed |

### 11.7 CT-7 / CT-A / CT-B — identity-probe and parse contracts **[CT]**

Complements §11.2-11.3: those tested *failure classification and persistence*; these test the **identity decision** itself, against unmodified upstream code.

| Item | Detail |
| --- | --- |
| Targets | `AuthenticatedPlatformSessionProvider` + `PlatformHttpSession` (video_downloader_android `b322d93`); `InstaloaderContext.test_login` (instaloader `1edcfb49`); `InstagramClient.fetchCurrentUser` + `LoggedInUser` (InstaDownloader `5d85ba7`) |
| Real | The upstream classes (byte-identical, two of them re-downloaded at the pin and hash-compared: `sha256 09199d4f…`, `96fdb170…`), okhttp 4.12.0, Gson 2.10.1, `org.json`, kotlinx-coroutines 1.8.1, requests |
| Synthetic | every HTTP response; all cookie values (`SYNTHETIC_*`); the Android runtime (`android.util.Log`, `Base64`, `Context`, `SharedPreferences`, `Build`, `KeyGenParameterSpec` stubs - the Keystore path therefore falls back to the project's in-memory store and is **not** exercised); the transport |
| Transport | CT-B: okhttp interceptor rewrites `https://www.instagram.com/…` to `http://127.0.0.1:8081` with a guard that aborts any other host. CT-7: `HTTPAdapter.send` is wrapped so `*.instagram.com` is re-pointed to `https://127.0.0.1:9443` while the original `Host` header is preserved, and the server presents a locally generated certificate whose SAN lists `www.instagram.com`, `instagram.com`, `i.instagram.com`, `127.0.0.1` - so hostname verification still runs |
| Cases | CT-B: 29 (B1-B29). CT-7: 9 (C1-C9). CT-A: 7 (parse table) |
| Artifacts | `test-artifacts/identity/` - harness sources, stubs, upstream pin copies, `results_b.log`, `results_c.json`, `results_a_parse.log`; `tests/fixture_server.py` (scriptable server), `tests/identity_certs/` |
| Proves | which inputs the implementations accept as "authenticated as user X", and what each returns for every shape tested |
| Does **not** prove | that Instagram returns any of these shapes today; that the hardcoded `doc_id` (`27937681195819736`) is still valid; that a WebView-minted cookie set survives the transfer into a JVM client; anything about 2FA, challenges or live accounts |

**Headline results** are tabulated in §8.7. The three that change the recommendation: a **`302` without `Location` expires the session** (B27); **a challenge demotes an `ACTIVE` session** (B17) and a proof-less `200` does too (B23); and **`Result.success` is returned for `EXPIRED`** (B9/B22), so "the call succeeded" and "the user is logged in" are different questions that the reference implementation currently answers with one boolean.

### 11.8 RT-1 — the reference lifecycle, as an executable specification **[RT]**

`test-artifacts/reference/kotlin/LoginLifecycle.kt` implements the §12.3 state machine in pure Kotlin (transport, store and clock injected; no Android, no Instagram). `ReferenceStateMachineTest.kt` encodes the acceptance criteria as **46 assertions**, all passing (`ALL GREEN`).

| Assertion group | What it pins down |
| --- | --- |
| milestones | `BROWSER_OPENING -> BROWSER_OPENED -> AUTH_COMPLETED -> IDENTITY_VERIFIED -> PERSISTED -> CONTENT_AUTHORIZED` are six distinct statuses; `contentAllowed` is false for the first three |
| duplicates | a second `openBrowser()` while an attempt is live keeps one attempt and is reported as `duplicate-open-ignored` |
| origin gate | a committed page on `instagram.com.evil.example` does not count as "browser opened" |
| partial cookies | `csrftoken` without `sessionid`/`ds_user_id` stays unauthenticated (`cookies-incomplete`) |
| mismatch | a probe that names a *different* user fails closed (`IDENTITY_MISMATCH`), writes nothing, authorizes nothing |
| challenge | exactly one probe, `CHALLENGE_REQUIRED`, **no** retry timer |
| expiry | `EXPIRED` clears the store and blocks content |
| transient | three transient failures arm an exponential cooldown; `openBrowser()` during cooldown is refused with `retryAtMs` |
| process death | a restored record is `RESTORED` (not verified), cannot serve content until a probe succeeds, and re-verification uses the probe exactly once |
| staleness | events carrying an attempt id from a cancelled attempt are ignored (page and cookie callbacks) |
| logout | returns to `IDLE`, clears the store, and a background content fetch reports `no-session` |
| storage failure | a save that cannot be read back is `STORAGE` failure, never `PERSISTED` |
| account switch | after logout a second identity is bound and replaces the first in the store |
| content denial | a denied content request does not demote a verified session |

This is the cheapest artifact in the study that a team can carry into a code review: the criteria are executable, and every rule that the sample apps get wrong has a failing case waiting for it.

### 11.9 Negative control failure: one request left the sandbox (recorded, not hidden)

While extending CT-7's interception to instagrapi's session-import path, one request reached the **real** `i.instagram.com`. The cause is structural: `Client` mounts its own transport (`instagrapi/transports.py:21`, `_CurlH2Adapter`, mounted at `mixins/private.py:236-237`), which overrides `send`, so patching `requests.adapters.HTTPAdapter.send` never applied. The request carried a synthetic `sessionid` (`17841400000000001%3AFIXTURE…`) and no real credential; Instagram answered `403 {"message":"login_required"}`. No account was touched, and the run was discarded rather than reported as a test result.

Three consequences, all of which are in the deliverable:

1. **Method**: any harness that claims offline execution needs a *negative control* - a request you expect to intercept, whose arrival at the local server you assert - plus an egress block that does not depend on in-process patching. Row 19 of §9 is this lesson turned into a rule.
2. **Architecture**: a client that secretly swaps its transport cannot be audited by hooking one layer. If you must reuse such a library, wrap it at the socket/HTTP-client boundary you control, or do not reuse it.
3. **Fingerprint reality**: instagrapi's mobile path deliberately uses libcurl with h2-only ALPN and *without* browser impersonation (`transports.py:22-26`), i.e. a web-minted cookie set sent from a mobile-shaped client has a TLS fingerprint that is neither the WebView's nor Chrome's. That is one more reason the recommendation keeps the session on the host and client family that minted it, and treats web↔mobile interchangeability as experiment E2 rather than an assumption.


---

## 12. Recommended Android architecture

### 12.1 Decision

**Preferred strategy:** *guest-first content pipeline + app-owned WebView login + server-verified identity binding + attribute-preserving encrypted credential store + separate authenticated client instance + bounded, evidence-driven retry.*

**Ranked alternatives**

| Rank | Approach | When to choose it |
| --- | --- | --- |
| 1 | WebView login → identity-verified session → separate authenticated client (§12) | You must reach content the user's own account can already see |
| 2 | WebView **as** the client (in-page fetch, project 7's model) | You only need read-only extraction of single targets, and you want to avoid session transfer entirely. Pair it with a read-only bridge and never copy cookies out |
| 3 | No login; public-only (project 12's model) + "open in browser" affordance | You want Play/F-Droid distribution and zero account risk. Ship this unless the private-content requirement is hard |
| 4 | User-supplied cookie/session import (power-user, out of band) | Enterprise/internal tooling where the user is the operator; never a default consumer path |
| 5 | Official OAuth (Instagram API with Instagram Login) | The feature is *own professional account* management, not third-party content |
| — | Credential login in-app; mobile private-API emulation; session-file reuse from other tools | **Rejected** (§14) |

The architecture below is written for rank 1 and is deliberately structured so that ranks 2–3 are subsets (same state machine, same store, same diagnostics, no credentials).

### 12.2 Components

```
┌──────────────────────────────────────────────────────────────────────────────┐
│ UI (Compose/Views)                                                           │
│  LoginScreen → LoginViewModel ──► AuthCoordinator (state machine, StateFlow)  │
│  AccountChip(identity)   RecoveryPanel(state, actions)                       │
└───────────────┬──────────────────────────────────────────┬───────────────────┘
                │ events                                    │ state
┌───────────────▼───────────────────┐        ┌─────────────▼──────────────────┐
│ BrowserHost (app-owned)           │        │ SessionRegistry                │
│  WebView + CookieManager           │        │  epoch: Int                    │
│  WebViewClient (nav policy,        │        │  guest: GuestClient            │
│    main-frame classification)      │        │  account: AccountClientFactory │
│  WebChromeClient (onCreateWindow,  │        │  store: CredentialStore        │
│    console/JS alerts)              │        │  validator: IdentityValidator  │
│  onRenderProcessGone handler       │        │  policy: RetryPolicy/Cooldown  │
└───────────────┬───────────────────┘        └─────────────┬──────────────────┘
                │ CookieJarSnapshot(names, hashes)          │
┌───────────────▼───────────────────────────────────────────▼──────────────────┐
│ CredentialStore (Keystore AES-GCM)                                           │
│  record = { platform, identity:{id, username}, cookies:[{name,value,domain,  │
│             path,expiresAt,secure,httpOnly}], ua, createdAt, lastValidatedAt, │
│             state:{ACTIVE|EXPIRED|CHALLENGE|RATE_LIMITED}, epoch }            │
└──────────────────────────────────────────────────────────────────────────────┘
```

Non-negotiable component rules:

1. **One `CookieManager` for the browser host, and the store is the only bridge out.** The browser's jar is wiped after every attempt (success or failure) so a stale jar can never be mistaken for a session.
2. **The content client never reads `CookieManager`.** It reads the store. This makes the credential's lifecycle auditable and testable off-device.
3. **Two HTTP clients.** `GuestClient` (no cookie access at all, separate cache) and `AccountClient` (built from the store record, rebuilt when `epoch` changes). `AccountClient` must assert `record.state == ACTIVE` before every request group.
4. **The validator is an interface** with at least two implementations (`WebFormDataValidator`, `CurrentUserValidator`) so that a contract change is a one-file fix.
5. **The state machine is the only source of UI truth.** The UI must never branch on "is there a cookie" or "is there a username".

### 12.3 State machine

```
                 ┌──────────┐
                 │ LoggedOut│◄──────────────────────────────┐
                 └────┬─────┘                               │
        user taps Login│                                    │ logout / wipe
                 ┌────▼──────────┐  scrub failed  ┌─────────┴──────┐
                 │ Preparing     │───────────────►│ StorageError   │
                 │ (scrub cookies)│                └────────────────┘
                 └────┬──────────┘
                      │ scrub complete + load URL
                 ┌────▼──────────┐
                 │ BrowserOpen   │◄────────────┐
                 │ (page loading)│             │ user returns / retry
                 └────┬──────────┘             │
        main-frame    │                        │
        classification│                        │
   ┌──────────────┬───┴─────────────┬──────────┴────────┐
   │              │                 │                   │
┌──▼────────┐ ┌───▼──────────┐ ┌────▼─────────┐ ┌───────▼────────┐
│AwaitingUser│ │Challenge      │ │TwoFactor     │ │CredentialsPend.│
│(login page)│ │(checkpoint)   │ │(2FA page)    │ │(non-login page,│
└──┬─────────┘ └───┬───────────┘ │ user-driven  │ │ cookies present)│
   │               │             └────┬─────────┘ └───────┬────────┘
   │ candidates    │ stop all          │ user submits      │ validate
   │ present       │ automation        └───────────────────┘
   ▼               ▼
┌──────────────────────────┐   identity ok      ┌─────────────┐
│ Validating (single-flight)│──────────────────►│ Active      │
│  AtomicBoolean CAS        │                    │(id bound)   │
└───┬─────────┬────────────┘                    └──┬──────────┘
    │         │  mismatched id                      │ 401/login-redirect evidence
    │         ▼                                     ▼
    │   ┌──────────────┐                       ┌──────────┐
    │   │IdentityMismatch│──► wipe + LoggedOut  │ Expired  │──► recovery UI
    │   └──────────────┘                       └──────────┘
    │ 429/5xx/network (transient)
    ▼
┌──────────────────┐  cool down   ┌────────────────┐
│RateLimited/Trans.│─────────────►│ Cooldown(until)│──► retry allowed once ready
└──────────────────┘              └────────────────┘
```

Transition rules that must be encoded as invariants:

* `Validating` is **single-flight** (`compareAndSet`); page events are advisory, not commands.
* `Active` is only reachable from a validator response containing **identity fields**, never from a cookie observation, a URL, or a 200 status.
* `Expired` requires *specific* evidence (`401`, `login_required`, login redirect). Transient failures **never** change a credential's validity.
* Only one transition may consume a *navigation generation* number; stale callbacks (from a previous generation/epoch) are dropped (§12.7).
* `Challenge` and `TwoFactor` disable all automatic retries and requests until the user acts.
* Any state may go to `LoggedOut` on explicit user action, and must do so immediately (no waiting for in-flight work).

**This diagram is executable.** `test-artifacts/reference/kotlin/LoginLifecycle.kt` implements these states with an injected probe, store, content client and clock, and `ReferenceStateMachineTest.kt` asserts the invariants above (46 assertions, all green; §11.8). Writing it surfaced two rules that the diagram alone did not make explicit:

* **Cancel must return to `LoggedOut`, not merely mark the attempt cancelled** - otherwise the duplicate-tap guard sees a live browser phase and refuses to start the next attempt. Cancelling is a state transition, not a flag.
* **`Restored` is not `Active`.** A record loaded after process death may not serve content until a probe succeeds in *this* process; the re-verification uses exactly one probe, and a failure moves to `Challenge`/`Expired`/cooldown rather than back to `Restored`.

Two more invariants worth keeping in the same file, because they are the ones implementations get wrong: `contentAllowed` must be derived from a stage, never from "the store is non-empty" or "a cookie exists"; and a `302` may only expire a session when its `Location` points at a login/challenge surface - not on status alone (CT-B B27).

### 12.4 Flow 1 — login → authenticated identity → secure persistence

```
User   LoginVM   Coordinator   BrowserHost       Validator        Store
 │ tap   │            │             │                │             │
 ├──────►│ Login()    │             │                │             │
 │       ├───────────►│ Preparing   │                │             │
 │       │            ├────────────►│ wipeCookies()  │             │
 │       │            │             ├── flush ──────►│             │
 │       │            │◄── done ────┤                │             │
 │       │            ├────────────►│ load(loginUrl) │             │
 │◄──────┤ BrowserOpen│             │                │             │
 │ types password in the WebView (the app never sees it)            │
 │       │            │◄─ onPageFinished(main frame, url) ──────────┤
 │       │            │ classify(url): login→AwaitingUser;          │
 │       │            │   onetap/2fa/challenge→intermediate          │
 │       │            │ origin gate (parsed host)                   │
 │       │            ├── cookieSnapshot() ──► names+values         │
 │       │            │ extractCandidate(allowlist, require sessionid)
 │       │            │ CAS(isValidating) → Validating              │
 │       │            ├───────────────────────────────────────────► │ validate(cookies, ua)
 │       │            │                                             │  GET web_form_data
 │       │            │◄── {status, identity:{id,username}} ────────┤
 │       │            │ verify: id == cookie ds_user_id             │
 │       │            ├── cookies still in the browser? ────────────┤ (optional double-check)
 │       │            ├───────────────────────────────────────────► │ save(record, epoch++)
 │       │            │◄────────────────── ok ───────────────────── ┤
 │       │            ├─ wipe browser jar (always, finally)         │
 │       │            ├─ SessionRegistry.invalidate(epoch++)        │
 │◄──────┤ Active(id) │
```

Pseudocode (the parts that matter):

```kotlin
suspend fun attemptLogin(generation: Long) {
    if (!isValidating.compareAndSet(false, true)) return          // single-flight
    try {
        state.value = Validating
        val snap = browser.snapshotCookies(IG_ORIGINS)             // names+values, no logging of values
        val candidate = CookiePolicy.extract(snap, INSTAGRAM_ALLOWLIST, required = setOf("sessionid"))
            ?: return state.value = AwaitingUser                  // nothing to validate yet

        val identity = validator.validate(candidate, ua = browser.uaSnapshot)
            ?: return state.value = AwaitingUser                  // indeterminate: stay put

        when (identity.kind) {
            CHALLENGE   -> { cooldown.stopAll(); state.value = Challenge(identity.reason) }
            EXPIRED     -> { store.markExpired(); state.value = Expired("session rejected") }
            MISMATCH    -> { store.wipe();      state.value = IdentityMismatch(identity.expected, identity.actual) }
            RATE_LIMITED-> { cooldown.until(now + backoff()); state.value = RateLimited(cooldown.until) }
            VERIFIED    -> {
                val record = CredentialRecord(
                    platform = INSTAGRAM,
                    identity = Identity(identity.id!!, identity.username!!),
                    cookies  = candidate,                 // attributes preserved
                    ua       = browser.uaSnapshot,        // session-bound UA
                    state    = ACTIVE, epoch = epoch.incrementAndGet()
                )
                store.save(record)                        // Keystore AES-GCM
                state.value = Active(record.identity)
            }
        }
    } finally {
        isValidating.set(false)
        browser.wipeCookies()                             // success or failure: never leave a jar
        if (generation != currentGeneration) state.value = Cancelled   // stale result discarded
    }
}
```

### 12.5 Flow 2 — restored session → validation → authorized content request

```
App start   Store            Validator            AccountClient        GuestClient
   │          │                 │                     │                   │
   ├─ read ──►│ record?         │                     │                   │
   │          ├─ decrypt ok? ───┤                     │                   │
   │          │  no → LoggedOut │                     │                   │
   │          │  yes → RestoredUnverified             │                   │
   ├─────────►│ validate(record)│                     │                   │
   │          ├────────────────►│ GET web_form_data   │                   │
   │          │◄─ identity ─────┤ compare id+username │                   │
   │          │  match → ACTIVE │                     │                   │
   │          │  mismatch → wipe│                     │                   │
   │          │  429 → stay ACTIVE, cooldown          │                   │
   │◄─ UI "logged in as X" (only after ACTIVE) ───────┤                   │
   │                                                                    │
   │ user opens target T                                                │
   ├──────────────────────────────────────────────► request(T)          │
   │                                                ├ assert ACTIVE     │
   │                                                ├ epoch == record   │
   │                                                ├ UA == record.ua   │
   │                                                ├ target-specific   │
   │                                                │  authorization    │
   │◄──────────── content + owner identity ─────────┤                   │
   │ compare owner identity to record.identity (record locally)         │
   │ if request is public-only → GuestClient, never AccountClient ──────►│
```

Rules:

* `RestoredUnverified` renders as *"Signed in as @x — verifying…"* with **no** content requests issued through `AccountClient` until `ACTIVE` is re-established. If validation is indeterminate (network), allow *guest* content while showing "verification pending"; never claim a fresh login.
* A restored record carries the UA and cookie attributes it was created with; `AccountClient` must use exactly those (the whole point of the snapshot).
* Every authenticated request performs the **guest-check**: if the built request has zero credential headers, fail fast with `NoCredentialsAttached` — the silent-anonymous bug class (§9 row 10).

### 12.6 Flow 3 — interrupted verification → safe retry

```
   Validating ●────────── user backgrounds app / activity recreated / renderer dies
        │
        ├─ generation++            (invalidate the in-flight result)
        ├─ state = Retryable(reason, attemptsLeft = 2)
        ├─ store untouched         (nothing was written)
        └─ browser.wipeCookies()
   on resume:
        ├─ if attemptsLeft == 0 → state = NeedsManualLogin (bounded; no infinite loop)
        └─ else → re-open login page with a one-tap "Continue" that re-runs the
                  *same* flow (user re-authenticates if the page so requires)
```

Bounded-retry algorithm (applies to validation, not to content requests):

```kotlin
fun nextAttempt(now: Long, failures: FailureHistory): Decision = when {
    failures.last == CHALLENGE                 -> Decision.StopUserAction
    failures.last == RATE_LIMITED              -> Decision.Wait(max(now, cooldownUntil))
    failures.transientCount >= 2               -> Decision.StopNeedsManualLogin
    now - failures.lastAt < 2_000              -> Decision.Wait(failures.lastAt + 2_000) // anti-double-tap
    else                                       -> Decision.Retry(backoff(failures.transientCount))
}
// backoff: 2s, 8s, 30s, capped; never below 2s; never more than 3 attempts per user action
```

Crucially: **a failed new attempt must not erase a valid stored record.** Snapshot the record before the attempt; if the attempt ends in `Cancelled`, `Retryable`, or `NeedsManualLogin`, restore the snapshot and re-enter `Active` (subject to revalidation on next use).

### 12.7 Flow 4 — rate limit or challenge → stop → user action or cooldown

```
Request ──► 429 ──► RateLimited:
                     ├ state = RateLimited(until = now + backoff(base=5m, factor=2, cap=60m))
                     ├ cancel queued work for this account (WorkManager: unique work + tag)
                     ├ do NOT wipe credentials, do NOT mark EXIRED, do NOT retry in background
                     └ UI: "Instagram asked us to slow down. Try again at HH:MM."
Request ──► challenge/checkpoint (400 body marker or redirect to /challenge/) ──► Challenge:
                     ├ stop all requests immediately (cancel in-flight group)
                     ├ keep the session (it is not expired) but mark it BLOCKED_FOR_USE
                     ├ open the *real* login page in the app's WebView for the user to resolve
                     └ on return: re-validate once, then either Active or NeedsManualLogin
```

Two rules that most implementations break: (a) a 429 must never be surfaced as "wrong password"/"expired"; (b) a challenge must never be auto-resolved by the app (instagrapi does this; it produces extra `/challenge/` requests — issue #2874).

### 12.8 Flow 5 — account switch → identity rebinding

```
SwitchAccount(A → B)
 ├ busy = true; epoch++            (all in-flight A work becomes stale)
 ├ AccountClient(A).close()        (cancel calls, drop caches keyed by A)
 ├ store.retain(A)                 (multi-account: keep A as an inactive record)
 ├ browser.wipeCookies()           (so B's login cannot inherit A's jar)
 ├ run Flow 1                     (B logs in)
 ├ on Active(B): store.setActive(B); registry.rebuild(epoch)
 └ assert: no cached object keyed by A is reachable from the B client graph
```

Data-keying rule: **every** cache, file name, database row and share-intent record carries `identity.id`. A story/highlight request record created under A must be unusable after switching to B unless B re-requests it. This is where a single-account app must be honest: if you do not implement multi-account, *wipe A on switch* rather than keep a record you cannot safely scope.

### 12.9 Flow 6 — logout → invalidation across UI, clients and workers

```
Logout
 ├ epoch++                                   (stale results can no longer be applied)
 ├ UI → LoggedOut (immediately, no spinner dependency)
 ├ WorkManager.cancelAllWorkByTag("account") + await quiescence (bounded, 2s)
 ├ AccountClient.invalidate()                (close connections, clear jar + caches)
 ├ background content workers: assert epoch & ACTIVE before every request → will now fail closed
 ├ best-effort server logout (single request, 5s timeout, ignore failure)
 ├ store.wipe(identity.id)                   (Keystore record deleted, not zeroed-only)
 ├ browser.wipeCookies()                     (the app-owned jar)
 ├ external artefacts: yt-dlp/engine cookie files, temp files, download queue credentials
 └ post-conditions verified: credentialCount(guest)=0, credentialCount(account)=0,
                             one probe request as guest returns 401/limited (recorded, not retried)
```

The post-condition check is the difference between "logout" and "logout that actually logged out" (§9 row 13).

### 12.10 Downstream request configuration (the exact contract)

| Item | Requirement | Reason (evidence) |
| --- | --- | --- |
| Cookie domain/path | Preserve what the server set; attach only to an enumerated host set `{www.instagram.com, i.instagram.com}` (+ apex only if proven necessary) | CT-4 shows host-only rebuilds drop apex silently; CT-5 shows domain cookies also reach `help.instagram.com` |
| `Secure` | Honour it; never downgrade to `secure=false` | CT-4 §A2 |
| Expiry | Preserve server expiry when known; treat unknown as session-scoped and revalidate on restore | Mone's 2100-01-01 claim is a lie to the consumer (§5.8) |
| UA | Snapshot at capture, reuse everywhere for that record; one UA per session | project 5's mobile-capture/desktop-validate split (§7.5) |
| CSRF | Send `X-CSRFToken` from `csrftoken` on any mutation; refresh from `Set-Cookie` each response | instaloader rotates it after login (`:385, :400`); gallery-dl refreshes per response (`:176`) |
| Redirects | Follow only same-host (plus explicitly allowed CDN hosts for media); strip credentials on cross-host | CT-1, CT-4 §E |
| Timeouts | connect 15s / read 20s; per-request-group budget; cancel on epoch change | project 5 defaults; prevents "loading forever" |
| Request accounting | Counter per logical operation; hard cap (e.g. ≤3 HTTP requests per user action; ≤1 validation per login) | project 6's 3-endpoint fallback, instaloader's 3× retry |
| Guest separation | `GuestClient` cannot access the account jar (type-level, not convention) | project 5's `anonymousCookieJar` |
| Headers | Platform headers that are *verified* rather than guessed; today the only defensible set is the web API's (`X-IG-App-ID: 936619743392459`, `X-Requested-With`, `Referer`, `Origin`) | project 5 `:209–220`; project 6's iPad/`IGT:2` path is **[UNV]** |

### 12.11 Explicit, identity-bound feature authorization

Model authorization as data, not as a boolean `isLoggedIn`:

```kotlin
data class FeatureGrant(
    val accountId: String,       // numeric identity id
    val feature: Feature,        // STORY_VIEW | HIGHLIGHT_VIEW | PRIVATE_MEDIA
    val targetRef: String,       // specific target requested by the user
    val requestedAt: Long,
    val evidence: Evidence       // CAPABILITY_OK | AUTH_REQUIRED | UNKNOWN
)
```

Rules:
* A grant is created **only** by an explicit user action naming the target (share intent or pasted URL), never by background discovery.
* A grant is invalid if `accountId != record.identity.id` — no inheritance on account switch.
* `evidence` is set from a real response (`AuthRequired` vs content), and a negative result is cached with a short TTL so the app stops retrying a target the account cannot see.
* Story/highlight flows are three separate features with three separate evidence records (discovery of active stories, discovery of highlight collections, item retrieval). One success must not be generalised.

### 12.12 Diagnostics that are safe by construction

```kotlin
fun describe(session: CredentialRecord?, op: Operation): String = buildString {
    append("op=").append(op.name)
    append(" state=").append(session?.state ?: "none")
    append(" id=").append(session?.identity?.id?.let { sha8(it) } ?: "-")   // hashed, not raw
    append(" cookies=").append(session?.cookies?.joinToString(",") { it.name } ?: "-") // names only
    append(" cookieAttrs=").append(session?.cookies?.count { it.secure } ?: 0).append("/secure")
    append(" uaHash=").append(session?.ua?.let { sha8(it) } ?: "-")
    append(" epoch=").append(epoch)
    append(" attempts=").append(attempts)
    append(" http=").append(lastStatus ?: "-")
    append(" class=").append(classification)
    append(" host=").append(lastHost)               // host only, never path+query
    append(" reqs=").append(requestCount)
}
```

Hard rules: no cookie values, no `Cookie` headers, no request bodies, no response bodies, no signed media URLs, no usernames in crash reports (hash or omit), no `Log.*` of `CookieManager.getCookie()` results. Redaction must be unit-tested with a fuzz list (project 5 ships `LoggingRedactionTest`; that is the right pattern).

### 12.13 Recovery UI for every important state

| State | Message (user-facing) | Primary action | Secondary |
| --- | --- | --- | --- |
| `AwaitingUser` (idle too long) | "Sign-in isn't finished yet." | Continue in browser | Cancel |
| `Challenge` | "Instagram needs you to confirm it's you." | Open verification in the app | Not now |
| `TwoFactor` | "Enter the code Instagram sent you." | (handled in-page) | Back |
| `RateLimited(until)` | "Too many requests. Try again at HH:MM." | (disabled) | Continue as guest |
| `Expired` | "Your Instagram session ended. Sign in again." | Sign in | Continue as guest |
| `IdentityMismatch` | "That session belongs to a different account (@y)." | Sign in again | Use @y |
| `StorageError` | "Couldn't save the session securely on this device." | Retry | Continue as guest |
| `BrowserLost` (renderer death) | "The sign-in page stopped responding." | Reload page | Cancel |
| `NeedsManualLogin` | "Automatic verification didn't complete." | Sign in again (fresh) | Send diagnostics |
| `NoCredentialsAttached` (dev diagnostics) | never user-facing | — | — |

Every one of these is reachable in the state machine above, and none of them is a dead end.

---

## 13. Implementation roadmap and acceptance criteria

### 13.1 Roadmap (each phase independently shippable)

| Phase | Deliverable | Exit test |
| --- | --- | --- |
| **P0 — guest-first baseline** (1 sprint) | Public content via embed/public endpoints; no cookies; `GuestClient` only; share-intent + paste; request accounting; redacted diagnostics | Public reels/posts download on a logged-out install; zero credential headers observed by the mock server |
| **P1 — browser host** (1 sprint) | App-owned `BrowserHost`: settings block, nav policy, main-frame classification, `onCreateWindow`, `onRenderProcessGone`, cookie scrub-before/after, `FLAG_SECURE` | Instrumented tests §11.4 (2) pass; no silent no-ops in the popup test |
| **P2 — state machine + validator** (1–2 sprints) | `AuthCoordinator` with single-flight validation; `IdentityValidator` interface + `WebFormDataValidator`; explicit states; bounded retry; cooldown | Unit tests: ACTIVE requires identity; 429 retains; challenge stops; mismatch wipes; duplicate events → 1 validation |
| **P3 — persistence** (1 sprint) | Keystore AES-GCM record with attributes + UA snapshot; epoch; decrypt-failure → LoggedOut; backup exclusion | Keystore-alias-deletion test presents LoggedOut; restore-on-new-device test presents LoggedOut |
| **P4 — account client separation** (1 sprint) | `AccountClient` built per record; `NoCredentialsAttached` assertion; per-request accounting cap; logout propagation to workers | Logout→background request test fails closed; redirect test sends no cookies |
| **P5 — feature authorization** (1–2 sprints) | `FeatureGrant` model; per-target requests; separate story/highlight/item evidence; negative caching | Story discovery, highlight discovery, item retrieval each pass/fail independently in the matrix |
| **P6 — hardening & release gating** (ongoing) | Redaction fuzz tests; crash-report scrubbing; disclosure/consent copy; cooldown metrics; kill-switch flag for the whole feature | Live-test report (§11.5) signed off by an authorised operator |

### 13.2 Acceptance criteria that keep the six states distinct

A build may **not** be called "login works". Each row must be independently demonstrated and recorded:

| AC | Criterion | How it is measured | Fail condition |
| --- | --- | --- | --- |
| AC1 | **Browser opened** | `LoginTapped` → `BrowserHost` resumed < 1 s | Tapping produces no activity (silent) |
| AC2 | **Authentication completed** | Final main-frame classification ≠ login/2FA/challenge/onetap and a candidate credential set exists | "Success" observed while the URL is still an intermediate page |
| AC3 | **Identity verified** | Validator returned username **and** numeric id; id equals the cookie's `ds_user_id`; both recorded | 200 status alone, cookie presence, or a public request used as proof |
| AC4 | **Session persisted** | Record exists with attributes + UA snapshot; decryptable after process restart | String of cookies, attribute-less record, or plaintext storage |
| AC5 | **Session restored** | After cold start the app shows `RestoredUnverified` then `Active`/`Expired` **only after** revalidation | UI shows "logged in" straight from store non-emptiness |
| AC6 | **Authorized content retrieved** | A per-target authenticated request returns content and the acting identity is named in the log/UI | Guest request, embed page, or another account's cached data counted as success |
| AC7 | No credential leakage | Cross-host redirect sends no `Cookie`; no cookie value in logs/crash reports | Any occurrence |
| AC8 | Bounded retry | ≤3 HTTP requests per user action; ≤1 validation per login attempt; 429 → exactly one request then cooldown | Retry storms, background retries |
| AC9 | Deterministic logout | Post-logout probe: zero credentials in every store/client/worker | Any client still authenticated |
| AC10 | Honest failure taxonomy | Each of the 10 states in §12.13 reachable and distinct in logs | Challenge rendered as "network error"; expiry rendered as "wrong password" |

**Acceptance criteria are executable, not aspirational.** AC1-AC10 are encoded as the 46 assertions in `test-artifacts/reference/kotlin/ReferenceStateMachineTest.kt` (§11.8): each criterion maps to at least one assertion, and the cases the sample apps fail (duplicate taps, cookie-presence-as-login, mismatch adoption, challenge retry loops, stale callbacks, logout leaving a client authenticated) are the cases that fail first if the invariant is removed. A team adopting this document should port that file before writing UI.


---

## 14. Rejected approaches

| Rejected approach | Found in | Why rejected |
| --- | --- | --- |
| **Login state = cookie presence** (`sessionid` substring) | 6, 8, 10; yt-dlp/gallery-dl by design (acceptable for CLI) | Cannot distinguish S2 from S3; produced "Logged in" with an unverified/foreign session (§5.6) |
| **Login state = stored username** | 9 | Marks a 2FA-abandoned login as authenticated (§5.9) |
| **Capture inside a composable/recomposition body** | 10 | Repeated capture during navigation; non-deterministic; verified anti-pattern (§5.11) |
| **Plaintext cookie storage** | 10, 11, 8 (file), 2 (bundle) | One backup/log/root leak hands over the account |
| **Logging cookie strings** | 10 | Immediate credential exposure via logcat/crash reporting |
| **Destroying the browser jar immediately after capture with no retry path** | 6 | Any transient validation failure forces a full re-login; "existing valid session + failed new attempt" |
| **Clearing cookies on *every* login attempt without snapshotting the existing record** | 6, 7 (implicitly), not 5 (which scrubs but starts from a known state) | Can destroy a working session for a failed attempt |
| **Wiping credentials on any error (no classification)** | none of the top projects — but a common improvised pattern | Turns a 429 into a logout |
| **Automatic challenge resolution from the app** | 2 (framework behaviour) | Multiplies requests against the account, defeats the purpose of a user-verification gate |
| **Credential login inside the Android app** | 1, 2, 9 (Python/desktop-derived) | Password enters the app process; every login contract becomes the app's maintenance burden; no benefit over WebView |
| **Mobile private-API emulation in a consumer app** | 2 | Bloks/attestation/uTLS treadmill; full app-like authority with no consent boundary; heaviest account risk |
| **Session file reuse / pickle** | 1, 9 | Unsafe deserialisation; no attribute fidelity; not user-legible |
| **External browser / Custom Tabs login** | none implemented (correctly) | Cannot return reusable cookies to the app (§6.2) |
| **`MIXED_CONTENT_ALWAYS_ALLOW`, `allowUniversalAccessFromFileURLs`** | 7, 11 | Weakens an authenticated page for no demonstrated benefit |
| **JS bridge with credential access** | none found (checked) — reject anyway | Page JS would be able to exfiltrate HttpOnly cookies |
| **Global `CookieManager.removeAllCookies()` as "logout"** | 7 (implicitly, via cache clear only) | Clears unrelated state and still leaves other stores authenticated |
| **Hardcoded cookie expiry (2100)** | 8 | Misrepresents a revoked session as fresh; hides expiry from the consumer |
| **Trusting `https://instagram.com` apex, or `url.contains("instagram.com")`** | 6 (apex gap), 7 (substring match) | Silent anonymous requests, and look-alike host acceptance |
| **OAuth as a substitute** | — | Cannot access third-party private content or stories (§6.6) |
| **Shipping the login feature in the same distribution channel as the public feature** | 12 does the opposite | Store-policy/legal exposure; separate variants is the defensible pattern |

---

## 15. Remaining unknowns and targeted experiments

Every claim below is **[UNV]** and every experiment is designed to be safe (own account, user-driven, stop on challenge/429).

| ID | Unknown | Experiment | Decision it changes |
| --- | --- | --- | --- |
| E1 | Does `CookieManager.getCookie()` return `HttpOnly` cookies (incl. `sessionid`) on current WebView versions? | Dev build: log **names only** for `https://www.instagram.com` before/after login; compare against DevTools on desktop | If HttpOnly cookies are *not* returned, the entire capture path needs an alternative (in-page fetch model, §5.7) |
| E2 | Are web-captured cookies usable on `i.instagram.com/api/v1` with `IGT:2` / iPad UA (project 6's claim)? | One authenticated request per variant, comparing the **web** host with the **mobile** host, recording status + identity, ≤3 requests total | Determines whether the app may keep one client or must stay web-only |
| E3 | Does the current login flow require a popup/new window (Facebook sign-in path, "open in app")? | Build a WebView harness that logs `onCreateWindow` calls and navigation attempts during the Facebook-based sign-in path | Whether P1's popup handling is mandatory or defensive |
| E4 | Is UA/Client-Hint consistency load-bearing (project 5's mobile-capture/desktop-validate split)? | A/B: same session validated with (a) the capture UA, (b) the desktop UA + hints; record classification and any challenge | Whether to store and enforce the UA snapshot (§12.10) or allow a fixed desktop identity |
| E5 | Which endpoint is the least volatile identity proof today: `accounts/edit/web_form_data/`, `accounts/current_user/?edit=true`, or `fb_dtsg`+GraphQL `doc_id`? | Run all three against the same session, 3 times over a week; record cost (requests) and stability | Choice of `IdentityValidator` default and fallback order |
| E6 | How quickly does a captured session die, and does the death look like 401, redirect, empty 200, or challenge? | Long-running probe: one validation every 30 min for 24 h, record classification only | Expiry model (§12.5) and whether `Expired` needs a "soft expired" state |
| E7 | Does `/accounts/onetap/` always intervene after a web login today, and does it carry `?next=`? | Record final URL paths across 5 logins | Whether the interstitial handler is mandatory (§7.3) |
| E8 | Do story/highlight endpoints behave as three separable features (discovery vs collection vs item) under one session? | Three explicit requests, recorded separately, with the acting identity logged | `FeatureGrant` granularity (§12.11) |
| E9 | Does a 429 arrive with `Retry-After` on web endpoints? | Record headers (names + value of that single header only) on 429 | Cooldown computation (§12.7) |
| E10 | Does logout via `POST /accounts/logout/` actually invalidate the session server-side, or only the web cookie? | Logout, then attempt one validation with the stored record | Whether `logout` must always wipe locally and inform the user "this device only" |

Two structural unknowns remain regardless of testing:

1. **Instagram can change any of this without notice.** The 2026 yt-dlp history (three extractor reworks in three weeks) is the best available measure of contract churn. The architecture must therefore treat every endpoint as swappable behind an interface, and every classification as data rather than code scattered through the UI.
2. **No amount of engineering makes the capability compliant.** The WebView-session approach is, in Instagram's terms, unauthorised access by an automated client. That is a product/legal decision, not an engineering one, and it must be made with the Barinsta precedent on the table.

---

## 16. Sources and pinned implementation references

### 16.1 Repositories inspected (pinned)

| Project | URL | Commit | Files most relevant |
| --- | --- | --- | --- |
| instaloader 4.16.1 | https://github.com/instaloader/instaloader | `1edcfb49130506d222d53ea283ae94334f99252c` | `instaloader/instaloadercontext.py` (`login` :303, `two_factor_login` :389, `test_login` :274, `save_session` :246, `load_session` :254, `_raise_if_login_redirect` :460, `_raise_for_status` :494, `get_json` :531, `_web_api_tokens` :637, `doc_id_graphql_query` :682, `RateController.handle_429` :1062, `user_id` :148, `is_logged_in` :162); `instaloader/instaloader.py` (`save_session_to_file` :615, `load_session_from_file` :633, `test_login` :648); `instaloader/exceptions.py` |
| instagrapi 3.2.26 | https://github.com/subzeroid/instagrapi | `1cfc2879f9a65214ace9769b808fe3dbc7b8adbc` | `instagrapi/mixins/auth.py` (`login_by_sessionid` :702, `login` :749, `login_legacy` :860, `login_flow` :172, `get_settings` :1088, `dump_settings` :1185, `authorization` :1600); `mixins/challenge.py`; `mixins/account.py:56` |
| yt-dlp | https://github.com/yt-dlp/yt-dlp | `95d5e79d220e0dfcdedca60c2750b25dc63e7233` | `yt_dlp/extractor/instagram.py` (`_APP_IDS` :46, `_AUTH_COOKIE_NAME` :50, `_is_logged_in` :65, `_api_headers` :84, `_is_login_redirect` :94, stale-cookie clearing :447–453) |
| gallery-dl 1.32.22 | https://github.com/mikf/gallery-dl | `ba971ee32512958dc577c859c48f58261ea07997` | `gallery_dl/extractor/instagram.py` (`cookies_domain` :28, `cookies_names` :29, `request` :153, `login` :181, `_login_impl` :193, `reels_media` :951, story/`AuthRequired` paths) |
| video_downloader_android | https://github.com/charleswoo1/video_downloader_android | `b322d93e3ba499fea0693b224c7edc63b4f3c50d` | `ui/auth/PlatformWebLoginCoordinator.kt` (:32,38,60,93,153,163), `ui/auth/PlatformWebLoginScreen.kt` (:343–397), `data/download/http/AuthenticatedPlatformSessionProvider.kt` (:190–320), `WebViewCookieCapture.kt` (:38,92,118,128,173), `PlatformWebLoginConfig.kt` (:29–50), `PlatformCookieJar.kt`, `PlatformCredentialStore.kt`, `PlatformHttpSession.kt` (:99), `BrowserIdentity.kt` (:15–36), `YtDlpSessionHandoff.kt`, `res/xml/backup_rules.xml` |
| InstaDownloader | https://github.com/Damian-Bicocchi/InstaDownloader | `5d85ba7390555da877ad9d1cd2097ef807d0a37a` | `WebLoginActivity.kt` (:26–126), `auth/SessionStore.kt` (:48,73), `network/InstagramClient.kt` (:80,186,478,491,516,560), `network/InstagramCookieJar.kt` (:36–45,67), `MainActivity.kt` (:64,147,182,190) |
| ig_downloader | https://github.com/bidabrain/ig_downloader | `6e80ec3220823aea5e9023617be9bbcd46b49c46` | `MainActivity.kt` (:142,282,292,302,326–367,485–500,637,889), `platform/InstagramHandler.kt` (:9,21,48,124,134,267) |
| Mone | https://github.com/AMREESHAYS/Mone | `957782f6c416442714adc7857cba156b036266f7` | `LoginActivity.kt` (:40–46,56,75–90), `Downloader.kt` (:66,108–115), `HomeActivity.kt` (:100–112) |
| InstaLoaderApp | https://github.com/AzeemIdrisi/InstaLoaderApp | `d9d8b80779afa659f3ca59973d924e9b19505879` | `app/src/main/python/instaloader_service/session.py` (:19,31,39–45), `data/repository/SessionRepository.kt` (:30–45), `ui/login/LoginViewModel.kt` (:31,38), `data/local/EncryptedSessionStore.kt` |
| InstagramDownloader | https://github.com/mhchofficial/InstagramDownloader | `7670f3f09cfcf13c31a28a3f0f37c0c933c71d1e` | `ui/screens/WebViewIgScreen.kt` (:49–63), `data/Shared.kt` (:8–25), `utils/Base.kt` (:5,9) |
| Barinsta (archived fork) | https://github.com/Android-Builds/barinsta | `52d53c5ad18091f16a0f772a645b455816920638` (2021-07-22) | `activities/Login.kt` (:26–96), `utils/CookieUtils.kt` (:21,54,79,92), `db/entities/Account.kt`, `fragments/settings/MorePreferencesFragment.java` (:309–352), `webservices/interceptors/IgErrorsInterceptor.java` (:47–68) |
| InstaDownload | https://github.com/Orang-Studio/InstaDownload | `54eda3269ad9f4d3104dd0106c0a65860f4baed2` | `InstagramDownloader.kt` (:116 — "use the login build…"), README |
| instagram-private-api (listed, not deep-inspected) | https://github.com/dilame/instagram-private-api | `3a153c4e807049e95d72af67e316d432c2fd1577` | — |

### 16.2 Issues, advisories and external documentation cited

| Reference | Used for |
| --- | --- |
| instaloader issue **#2818** (2026-12-04) "Best practices for avoiding 'Redirected to login page'?" — https://github.com/instaloader/instaloader/issues/2818 | Login-required signal is not a stable auth verdict; sessions recover over time |
| instaloader issue **#2809** — pickle session file at a predictable path (CWE-377/CWE-502) — https://github.com/instaloader/instaloader/issues/2809 | Unsafe session persistence format |
| instagrapi issues **#2890** (post-login warm-up hits `challenge_required`, session discarded), **#2874** (automatic challenge resolution makes extra `/challenge/` requests) | Challenge handling must be user-driven; warm-up requests add risk |
| yt-dlp issue **#7328** ("Login with credentials is broken") + commits `#17075`, `#17126`, `#17278` | Credential login retired; authenticated contract churn in 2026 |
| Meta changelog, **2024-12-04**: "The Instagram Basic Display API has been deprecated" — https://developers.facebook.com/documentation/instagram-platform/changelog/ | Official API reality (§6.6) |
| Meta docs, *Instagram API with Instagram Login* — https://developers.facebook.com/documentation/instagram-platform/instagram-api-with-instagram-login | Professional-account scope; `instagram_business_*` permissions; capability list |
| Barinsta cease-and-desist (Facebook/Perkins Coie, 2021-07-26) and the resulting removal of the repository; archived fork `Android-Builds/barinsta` | Precedent for account/legal risk; why the best Android client is dead |
| Android platform docs, `WebView`/`CookieManager`, Chrome Custom Tabs | Cookie isolation between browsers and apps; `CookieManager.getCookie` semantics (labelled **[DC]** where not tested) |
| `r/fdroid`, `r/androidapps` threads about Barinsta-triggered account challenges/locks | Anecdotal account-risk evidence (explicitly labelled **[DC]**) |

### 16.3 Artefacts produced by this study (reproducible, safe)

| Path | Purpose |
| --- | --- |
| `tests/mock_ig_server.py` | Local synthetic "Instagram-like" server (HTTP + TLS modes, scripted responses, request counters) |
| `tests/ct1_instaloader_classification.py` | CT-1 — real instaloader classification/retry/rate-limit behaviour |
| `tests/ct2_session_persistence.py` | CT-2 — real instaloader session save/load semantics, attribute loss, cookie scoping |
| `tests/ct3_netscape_handoff.py` | CT-3 — Mone's writer + `MozillaCookieJar` consumer contract |
| `tests/jvm/` | CT-4 — unmodified `InstagramCookieJar.kt` (sha256 `c3d133a5…`) + test scaffold `SessionStore` |
| `tests/jvm2/` | CT-5 — unmodified `WebViewCookieCapture.kt` (`f5a61ddb…`), `PlatformWebLoginConfig.kt` (`3e3bc3e1…`), `PlatformCookieJar.kt` (`9aa91188…`) + `android.content.Intent` scaffold |
| `tests/ct6_instagrapi_settings.py` | CT-6 — instagrapi session-bundle persistence format |
| `tests/results_ct1.json` | Machine-readable CT-1 results |
| `tests/fixture_server.py` | Scriptable response server (queue a canned reply per production path; logs method/path/Host/UA/Cookie/body) used by CT-7/CT-A/CT-B |
| `tests/identity_certs/` | Locally generated certificate whose SAN covers `www.instagram.com`, `instagram.com`, `i.instagram.com`, `127.0.0.1` — lets a real client's hostname verification pass against the local server |
| `tests/ct7_instaloader_identity.py` | CT-7 — real `test_login()` identity contract (C1-C9) |
| `tests/ct8_instagrapi_transport_probe.py` | **Record only, not a test** — the transport-interception failure and the one escaped request (§11.9) |
| `test-artifacts/identity/` | CT-A/CT-B harness: Android stubs, upstream pin copies (hash-checked), `results_a_parse.log`, `results_b.log` (29 cases), `results_c.json` (9 cases), `README.md` |
| `test-artifacts/reference/kotlin/` | `LoginLifecycle.kt` + `ReferenceStateMachineTest.kt` — RT-1, the executable state machine (46 assertions) |
| `test-artifacts/postman/` | Offline Postman collection + environment exercising the *contract shapes* against the local fixture server (no live host) |
| `test-artifacts/docs/` | Addendum (what changed after the first draft), sandbox red-team matrix, live-test procedure and operator dump template |
| `evidence/` | 49 byte-identical cited source files + `MANIFEST.json` (project, commit, path, sha256, bytes) |
| `audit/sources/` | Verbatim Android/Chromium framework sources consulted for the platform claims, not project claims: `WebChromeClient.java` + `AwWebContentsDelegateAdapter.java` (the `onCreateWindow` contract), `web_contents_delegate.cc` / `chrome_client_impl.cc` (what a dropped new-window request does), `navigation_policy.cc` / `frame_load_request.cc` (main-frame vs subframe classification), `WebSettings.java` (mixed-content and file-access constants) |

All test inputs are synthetic; no credential, cookie value, account identifier, or signed URL from any real session appears in any artefact.

---

### Closing statement

The strongest evidence in this study is not that some Android app "supports login". It is that **the mature projects have stopped pretending login is a cookie, and the immature ones have not** — and that the difference shows up exactly where the brief predicted: identity proof, transient-failure classification, and whether the client that makes the next request is the same client that the session was created for. An Android team should implement the six-state model in §12.3, verify identity with a server-asserted username **and** numeric id, persist attributes and UA with the session, keep guest and account clients structurally separate, stop on challenge and 429 instead of retrying, and validate all of it against the matrix in §11.6 and the executable criteria in §11.8 — while making the product decision about account risk before writing the first line of the login screen.
