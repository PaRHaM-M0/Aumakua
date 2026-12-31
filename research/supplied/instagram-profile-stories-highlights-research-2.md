# Instagram profile → active stories & saved highlights: source-driven tool investigation and Android engineering recommendation

| | |
|---|---|
| **Report date** | 2026-12-13. Revision 2 (evidence-completion pass, same date). Changes from revision 1 are listed in `instagram-stories-highlights-research-corrections.md` |
| **Scope** | Tools that start from a username or profile URL, discover that account's active stories and saved highlight collections, enumerate the items, and download them |
| **Method** | 32 tool repositories and 13 agent-skill repositories read at pinned commits. 354 offline checks delivered in `test-artifacts/`: 67 tests that execute upstream code, 285 tests of a reference model written for this handoff, one third-party recorded-fixture test, one re-typed logic check. Four unauthenticated live probes |
| **Not done** | **No authenticated live test**: no story or highlight was fetched from Instagram by this investigation. **No Android execution**: nothing here ran in an Android WebView or on a device. No account, password, cookie or token was available or requested |
| **Status of deliverable** | Research and test artifacts only. No application code, build or repository was modified |

---

## 1. Executive summary

### 1.1 Evidence status

Every statement in this report about whether something works belongs to one of five classes. Only the first three are present.

| Class | Meaning | Present in this report? |
|---|---|---|
| **S** | A pinned source implements the behaviour | Yes, for every mechanism described |
| **F** | Controlled fixtures exercise that implementation, or the reference model derived from it | Yes: 354 offline checks (§10) |
| **R** | A maintainer or user reports that it worked for them | Yes, for four tools; each is a third-party statement (§4.4) |
| **A** | Executed on Android | **No** |
| **L** | Live authenticated discovery performed by this investigation | **No** |

Nothing in this report was observed working against the live service with a signed-in account. Where a tool is described as implementing the workflow, read that as S, sometimes with F and R, never as A or L.

### 1.2 What the evidence supports

**One mechanism is shared by the maintained web-session tools that have moved off legacy queries** (S, with F and R as shown in §4.4). They reuse a logged-in instagram.com web session and replay the web app's own persisted GraphQL operations ("Polaris" queries) against `POST /api/graphql` or `/graphql/query`. Four independent code bases share the same three steps:

1. username → numeric user id, from the profile page HTML or a search query, then confirmed by a profile query;
2. user id → active story reel, using a "reel page" query keyed by reel id (the user id is the reel id);
3. user id → highlight tray (ids, titles, covers), then the same family of reel query keyed by `highlight:<id>`.

These are gallery-dl on Codeberg, the *kept* and *social-media-downloader* browser extensions, and the open instaloader pull request #2801 (§5, §6, §7). The one maintained alternative, instagrapi, emulates the mobile app's private API instead (§5.5).

**Reported or observed broken, as of December 2026.**

- **instaloader 4.16.1 (released 2026-11-29) still uses legacy `query_hash` queries for stories and highlights.** Issue #2810 reports `400 feedback_required` on both `--stories` and `--highlights`; the fix (PR #2801) was open and unmerged at the inspected commit (§5.2). *Known broken, by user report.*
- **The GitHub repository of gallery-dl is not the canonical source.** At the same release number (1.32.22) the GitHub copy of `instagram.py` has no Polaris code; the Codeberg copy does (file hashes differ; §5.1).
- **`/api/v1/users/web_profile_info/` is no longer a dependable resolver.** Three independent maintainers moved off it or demoted it to a last resort, each stating a failure in source. An unauthenticated probe from this environment returned HTTP 404 with an HTML body (§6.1, §10.1).
- **Anonymous access did not work from this environment.** A guest request for a public profile page was redirected to login; a guest request to the stories REST endpoint returned **HTTP 200 with an HTML page instead of JSON** (§10.1). The gallery-dl maintainer states that the profile query needs logged-in cookies.
- **Persisted query ids rotate.** Seven projects carry seven different ids for the same stories request shape (§6.2).
- **Mobile private-API login is unstable** by the evidence of instagrapi's 2026 issue tracker (§8.6).

### 1.3 Recommendation, with its proven and unproven parts

| # | Recommendation | Rests on | Status |
|---|---|---|---|
| 1 | **Build the transport-independent core now**: input routing, identity verification, response classifier, parsers, pagination with explicit incompleteness, operation-id resolver, download queue. Each rule has a fixture and a passing test | S + F | Ready to implement without an account (§12.2) |
| 2 | **Authenticate on the official site in a WebView**; verify identity with an explicit probe before activating the session | S (one Android reference, several counter-examples) | Design is source-backed. Not executed on Android |
| 3 | **Validate in-WebView discovery first** as the transport: run the discovery requests as same-origin calls from an instagram.com page in the WebView the user signed in with | S + R for browser extensions; F for a reference bridge in Node | **Hypothesis.** Experiment E1 has not been run. Three things are unproven: the login page accepts an unmodified WebView; the page a WebView receives exposes the module loader, tokens and operations; a WebView that is not on screen keeps working |
| 4 | **Keep native web-protocol replay as the planned alternative** behind the same `Gateway` interface, selected by the E1 outcome table in §11.4 | S + F + R (gallery-dl, instaloader PR) | Source-backed for Python clients. Not executed on Android |
| 5 | **Download media with a separate cookie-less client**, through a persisted, resumable queue that refreshes one item's reel when a URL is rejected | S (instaloader downloads anonymously) + F | Ready to implement; URL lifetime unknown (E5) |
| 6 | **Do not build** on mobile private-API emulation or third-party extraction services | S + R | §13 |

Preference for item 3 over item 4 is a judgement, stated with its reason: in a browser context the session cookie need not be exported, and request tokens and current operation ids can be read from the page instead of being scraped from HTML and script bundles, which is where gallery-dl's 2026 breakages occurred (§11.1). That advantage exists only if E1 confirms it on Android. **Moving the requests into a WebView does not by itself make private module discovery available or stable** (§11.3).

### 1.4 What must be proven with an authorized test account

Twelve targeted experiments (§14); E1 has three parts and gates the transport choice. E12 applies only if embedding a Python tool is considered. The others settle current operation ids and variables, highlight-tray continuation, batch limits, media URL lifetime, rendition control, and the response shapes for private, blocked and challenged cases. None blocks the work in item 1.

---

## 2. Exact capability definition and acceptance criteria

### 2.1 Required journey

| # | Step | Acceptance criterion |
|---|---|---|
| 1 | Enter a username or profile URL | Accepts `name`, `@name`, `instagram.com/name`, `https://www.instagram.com/name/?hl=…`. Rejects reserved paths (`p`, `reel`, `tv`, `explore`, `stories`, `accounts`) with a specific message |
| 2 | Resolve the correct account identity | Returns numeric user id, canonical username, privacy flag and viewer relationship. A cached id is never trusted without confirming that the owner of the returned content matches |
| 3 | Discover whether active stories exist | Yields one of: *has N items*, *verified empty*, *not permitted*, *sign-in required*, *restricted*, *failed*. Never "empty" on any non-JSON, non-200 or malformed response |
| 4 | List active story items with previews | Every accessible item appears exactly once, with stable id, type, timestamp, preview URL and at least one downloadable rendition |
| 5 | Discover highlight collections | Every collection is listed, following continuation until the server reports no further page |
| 6 | Show titles and cover images | Title and cover present for each collection; a missing cover degrades to a placeholder, not a failure |
| 7 | Open a highlight and enumerate items | All items of the collection, in server order; a partial result is marked partial |
| 8 | Download one, selected, or all | Each item downloads to a deterministic name; an interrupted batch resumes; a rejected media URL triggers one re-resolution, not a failure |

### 2.2 What does not satisfy the requirement

| Class | Why it is incomplete |
|---|---|
| Accepts only a direct story URL | Skips steps 2 to 5 |
| Accepts only a known highlight id | Skips collection discovery (step 5); the id is not derivable from a username without the tray query |
| Operates only on "the page currently open" | Collection discovery is done by the user in the browser, not by the tool |
| Lists only the signed-in user's followed-accounts tray | A different discovery mechanism (§6.5); cannot reach an arbitrary profile, and has no highlights |
| Drops photo items | Fails step 4 |

### 2.3 Two discovery mechanisms that must not be confused

| | Profile-targeted discovery | Followed-accounts story tray |
|---|---|---|
| Input | A username | None; implicit in the session |
| Answers | "What does *this* account have?" | "Which accounts *I follow* have active stories?" |
| Covers highlights | Yes | No |
| Required for the minimum capability | Yes | No (later enhancement) |

Active stories and highlights are likewise kept separate throughout: they share an item shape and a reel-fetch query family, but differ in discovery, identifiers (`<user id>` versus `highlight:<id>`), expiry, pagination and failure modes.

---

## 3. Research methodology and evidence labels

### 3.1 Process

1. **Broad search**, then clone at HEAD: Python libraries and CLIs, Android apps, browser extensions and userscripts, browser-automation scripts, mobile private-API clients, and general downloaders. 32 tool repositories were cloned. Two more (`austinhuang0131/barinsta`, `arc298/instagram-scraper`) returned 404; the first was replaced by a surviving clone and the second dropped.
2. **Source tracing** from input to download for each serious candidate, recording file, function and line range at a pinned commit.
3. **Maintenance and breakage evidence** from last commit dates, changelogs, and issue and pull-request text retrieved through the GitHub API.
4. **Controlled tests** with synthetic fixtures. Sixty-seven execute real upstream code from seven projects; 285 test a reference model written for this handoff (§10). The harness of the first pass was lost with its sandbox; it was reconstructed, extended and delivered in `test-artifacts/`.
5. **One third-party recorded-fixture test** re-run locally (§10.4).
6. **Four unauthenticated live probes**, stopped after the fourth (§10.1).

### 3.2 Evidence labels

| Label | Meaning in this report |
|---|---|
| **Source-verified** | Read in the cited file at the pinned commit. Establishes what the code does, not that Instagram currently accepts it |
| **Controlled-test verified** | Executed locally against the real project code with synthetic or recorded input. Establishes parsing and failure behaviour, not server behaviour |
| **Live-test verified** | Observed against instagram.com during this investigation. Only unauthenticated requests qualify |
| **Documented claim only** | Stated in a README, changelog, issue, pull request or code comment; not reproduced here |
| **Unverified** | Plausible or widely reported, with no inspected source or observation behind it |
| **Known broken or obsolete** | Contradicted by a current issue report, a maintainer statement, an explicit "not working" flag in source, or an abandoned repository |

### 3.3 Handling of untrusted content

Repository text was treated as evidence, never as instruction. Three items are worth recording:

- The official `webapp-testing` skill tells the agent not to read its helper script before running it. The script was read (105 lines, a subprocess wrapper) and not executed.
- The instagram4j README contains a "sponsor" button whose link target is a `canarytokens.com` tracking URL; the HEAD commit is titled "Added Tracker in Sponsor URL". It was not followed.
- One Android app hardcodes four shared session-cookie strings in source (§4.3). They were not used and are not reproduced.

### 3.4 Constraints

- The probes ran from a datacenter network address. Instagram may treat residential or mobile networks differently; no claim here generalises the guest results beyond this environment.
- The GitHub API was used unauthenticated, so issue evidence is limited to the issues named. Its quota ran out during the completion pass; the one new item read then (the diff of instaloader PR #2801) came from the public `.diff` URL.
- Android platform behaviour cited in §11 comes from the public API reference, not from execution.
- Line numbers refer to the pinned commits in §15 and will drift on newer commits.

### 3.5 Classes of "it works" evidence

The labels in §3.2 describe how a fact was obtained. A separate question is how much a fact says about current function. Five classes are used wherever function is discussed (§1.1, §4.4, §11.16):

| Class | Statement it supports | Statement it does not support |
|---|---|---|
| **S** source | "The tool contains code that does X" | "X works today" |
| **F** fixtures | "Given a response of this shape, the code does X" | "The service returns this shape" |
| **R** report | "Someone says X worked for them on a date" | "X works for other accounts, networks or dates" |
| **A** Android | "X ran on an Android device" | Not present in this report |
| **L** live | "This investigation saw X against the live service, signed in" | Not present in this report |

---

## 4. Candidate project comparison

Columns are split over three tables. "Profile" means the tool itself turns a username or profile URL into content. Dates are last-commit dates of the inspected HEAD.

### 4.1 Identity, platform, license, maintenance

| Key | Project | Language / platform | License | Inspected commit (date) | Release inspected |
|---|---|---|---|---|---|
| GDL | [gallery-dl (Codeberg, canonical)](https://codeberg.org/mikf/gallery-dl) | Python CLI | GPL-2.0 | `d74437d` (2026-12-13) | 1.33.0-dev; tag v1.32.22 also compared |
| GDL-GH | [gallery-dl (GitHub copy)](https://github.com/mikf/gallery-dl) | Python CLI | GPL-2.0 | `ba971ee` (2026-12-04) | 1.32.22 |
| IL | [instaloader](https://github.com/instaloader/instaloader) | Python library + CLI | MIT | `1edcfb4` (2026-11-29) | 4.16.1 |
| IGR | [instagrapi](https://github.com/subzeroid/instagrapi) | Python library, mobile private API + web | MIT | `1cfc287` (2026-12-08) | 3.2.26 |
| AIO | [aiograpi](https://github.com/subzeroid/aiograpi) | Python async sibling of instagrapi | MIT | `14216f6` (2026-12-05) | 2.1.25 |
| KEPT | [kept](https://github.com/shakibbinkabir/kept) | Browser extension (MV3, Firefox + Chromium) | MIT | `dc2486c` (2026-11-01) | 5.0.0 |
| SMD | [social-media-downloader](https://github.com/th3sull1van/social-media-downloader) | Browser extension (MV3) | MIT | `c67131e` (2026-12-03) | 1.3.0 |
| IGH | [ig-helper](https://github.com/SN-Koarashi/ig-helper) | Userscript | GPL-3.0 | `e8f3819` (2026-11-22) | 5.4.6 |
| HOA | [HOAIAN2/Instagram-Downloader](https://github.com/HOAIAN2/Instagram-Downloader) | Browser extension | MIT | `6b3e1aa` (2026-12-06) | HEAD |
| WF | [Windowsfreak/ig-downloader](https://github.com/Windowsfreak/ig-downloader) | Browser extension | none found | `b9a5b3e` (2026-11-07) | HEAD |
| MM | [MaxwellMetzner/Instagram-Saver](https://github.com/MaxwellMetzner/Instagram-Saver) | Browser extension | none found | `c948fd1` (2026-11-06) | HEAD |
| SVT | [StoryVault](https://github.com/RozhakDev/StoryVault) | Browser extension | GPL-3.0 | `851808f` (2026-12-12) | HEAD |
| TK | [TheKonka extension](https://github.com/TheKonka/instagram-download-browser-extension) | Browser extension | MIT | `8032a19` (2026-10-25) | 2.5.0 |
| YT | [yt-dlp](https://github.com/yt-dlp/yt-dlp) | Python CLI, general downloader | Unlicense | `95d5e79` (2026-12-13) | 2026.12.12 |
| COB | [cobalt](https://github.com/imputnet/cobalt) | Node server, general downloader | AGPL-3.0 | `a636575` (2026-04-06) | api 11.7.1 |
| BAR | [BarInsta (surviving clone)](https://github.com/KokaKiwi/BarInsta) | Android app, Kotlin/Java | GPL-3.0 | `32fe0ed` (2021-07-25) | 19.2.4 |
| I4J | [instagram4j v3](https://github.com/instagram4j/instagram4j) | Java library (web + mobile modules) | Apache-2.0 | `db3bea3` (2026-12-13) | "3.0" per README |
| ININ | [InInsta](https://github.com/AndroidWithRossyn/Instagram-Downloader) | Android app, Java | Apache-2.0 | `9485293` (2025-01-25) | HEAD |
| CW | [video_downloader_android](https://github.com/charleswoo1/video_downloader_android) | Android app, Kotlin | GPL-3.0 | `b322d93` (2026-09-23) | HEAD |
| MHC | [mhchofficial/InstagramDownloader](https://github.com/mhchofficial/InstagramDownloader) | Android app, Kotlin/Compose | none found | `7670f3f` (2024-10-12) | HEAD |
| DAM | [Damian-Bicocchi/InstaDownloader](https://github.com/Damian-Bicocchi/InstaDownloader) | Android app, Kotlin | none found | `5d85ba7` (2026-11-01) | HEAD |
| ORS | [Orang-Studio/InstaDownload](https://github.com/Orang-Studio/InstaDownload) | Android app, Kotlin | GPL-3.0 | `54eda32` (2026-12-11) | HEAD |
| NPA | [instagram-private-api (Node)](https://github.com/dilame/instagram-private-api) | TypeScript library, mobile private API | MIT | `3a153c4` (2024-03-08) | 1.46.1 |
| PING | [instagram_private_api](https://github.com/ping/instagram_private_api) | Python library | MIT | `0fda036` (2019-11-14) | HEAD |
| SSC | [StoryScraper](https://github.com/patermars/StoryScraper) | Python + Playwright | MIT | `5b1705b` (2024-08-31) | HEAD |
| JIR | [jirimdf/InstaDownloader](https://github.com/jirimdf/InstaDownloader) | Python + Selenium | MIT | `5c1472c` (2026-10-01) | HEAD |
| NHC | [instagram-highlight-capture](https://github.com/noonehp/instagram-highlight-capture) | Python + Playwright | none found | `4c33fbd` (2026-09-14) | HEAD |

"None found" means no license file in the repository; such code is all-rights-reserved by default and can be studied but not reused.

### 4.2 Capability against the required journey

"Yes" in this table means the source implements the step (class S of §3.5). It is not a statement that the step works today; §4.4 lists what else is known.

| Key | Profile discovery | Active stories | Highlight collections | Highlight items | Authentication | Extraction done by a third party? |
|---|---|---|---|---|---|---|
| GDL | Yes: page HTML → id → profile query | Yes | Yes (tray query) | Yes (paginated reel connection) | Browser cookies (`sessionid`); password login removed | No |
| GDL-GH | Yes: topsearch, then page HTML | Yes (REST) | Yes (REST tray) | Yes (REST, chunks of 5) | Browser cookies | No |
| IL | Yes: page HTML, guest session | Yes in code | Yes in code | Yes in code | Web login, session file, or browser-cookie import | No |
| IGR | Yes: private `usernameinfo`, web fallbacks | Yes (private or web GraphQL) | Yes (private only) | Yes (private only) | Mobile private-API login, or `sessionid` | No |
| AIO | Same as IGR | Same | Same | Same | Same | No |
| KEPT | Yes: search query → profile query | Yes | Yes (titles + covers) | Yes | The browser's own session | No |
| SMD | Yes: inline scripts, GraphQL, REST last | Yes | Yes | Yes (batches of 3) | The browser's own session | No |
| IGH | Yes, for the page the user has open: page HTML, then search | Yes | **No**: needs a highlight id | Yes, by id | The browser's own session | No |
| HOA | Search query for the open page's user | Yes, for the open story | **No** | By id from the open URL | Browser session | No |
| WF | `web_profile_info` | Yes | **No** tray query found | By id | Browser session | No |
| MM | `web_profile_info`, for the open page | Yes, for the open page | **No** | For the open page | Browser session | No |
| SVT | Page HTML id | Yes, for the open story | **No** | By id from the open URL | Browser session | No |
| TK | None; captures the page's own responses | Captured | **No** | Captured | Browser session | No (the web app does it) |
| YT | Yes for `stories/<user>` URLs | **Videos only**: photos dropped | **No** | By id only | Cookies | No |
| COB | **No**: needs `stories/<user>/<id>` | One item by URL | **No** | **No** | A cookie configured on the server | **Yes**: the instance operator's session |
| BAR | Yes | Yes | Yes | Yes | WebView login, cookie string | No |
| I4J | Yes | Yes | Flattened: collections lost | First 10 reels, no continuation | `sessionid` (web) or token (mobile) | No |
| ININ | **No**: followed tray only | Followed tray | **No** (claimed in README) | **No** | WebView login; falls back to hardcoded shared cookies | No, but uses other people's sessions |
| CW | n/a: posts and reels by link | No | No | No | WebView login + cookie import | No |
| MHC | **No**: links only | By link | No | No | WebView login | No |
| DAM | **No**: links only | By story link | No | By id from a link | In-app username/password login; cookies in encrypted preferences | No |
| ORS | **No**: posts only | No | No | No | None | No |
| NPA | Not traced | Yes (endpoint present) | Yes (endpoint present) | Yes (endpoint present) | Mobile private-API login | No |
| PING | Not traced | Yes (endpoint present) | Yes (endpoint present) | Yes (endpoint present) | Mobile private-API login | No |
| SSC | Types username into a website | Via website | No | No | None | **Yes**: igram.world |
| JIR | Types username into a website | Via website | No | No | None | **Yes**: fastdl.app |
| NHC | Opens a highlight URL | No | No | Via extension | Persistent browser profile | **Yes**: a closed third-party extension |

### 4.3 Known failures, limitations, verification level

| Key | Known failures and reliability concerns | Verification level |
|---|---|---|
| GDL | Query-id discovery from JS bundles has failed in 2026 (gh#9905: operation missing from bundles → `KeyError`, surfacing as "user not found"); needs logged-in cookies for the profile query (maintainer, gh#9926); highlight tray read as one page (§7.2) | Source-verified; controlled-test verified (17 tests); maintainer and user reports of working state are documented claims |
| GDL-GH | Stale relative to Codeberg at the same version number | Source-verified; **known obsolete as a reference** |
| IL | Stories and highlights use legacy `query_hash` requests; #2810 reports `400 feedback_required` on 4.16.1; PR #2801 open. Username resolution uses a guest session even when logged in (§8.7) | Source-verified; controlled-test verified (15 tests); **stories/highlights reported broken in the release** |
| IGR | Login layer unstable in 2026 (§8.6); highlights have no web path; automatic challenge handling re-sends the request | Source-verified; controlled-test verified (9 tests) |
| KEPT | Tray read as one page; depends on an open instagram.com tab; "tested end to end against live Instagram" is the maintainer's changelog statement | Source-verified; its id-discovery script controlled-test verified (7 tests); live claims documented only |
| SMD | Tray read as one page; content pipeline de-duplicates by media id across albums (26 items → 24) | Source-verified; controlled-test verified (8 tests); its own recorded-fixture test re-run here and passed |
| IGH | No collection discovery | Source-verified |
| HOA | Swallows errors: 401/403/429 and exceptions return an empty value | Source-verified |
| WF, MM | No license; current-page tools | Source-verified; MM's URL parser controlled-test verified (4 tests) |
| YT | `InstagramUserIE._WORKING = False`; photo story items silently dropped; an account with no story is reported as "log in" | Source-verified; controlled-test verified (4 tests) |
| COB | Null dereference when the stories request fails; direct URL only | Source-verified |
| BAR | Abandoned 2021; original repository gone; cookie parsing bugs; cookie saved before identity check | Source-verified; two expressions re-typed and run in Java (an approximation, not the Kotlin sources); **obsolete** |
| I4J | Highlights flattened into one list; `first: 10` with no continuation; mobile path assumes items are embedded in the tray; README tracking link | Source-verified; live status unverified |
| ININ | README advertises highlights; source contains no highlight code. Hardcoded shared cookies. Full-body HTTP logging | Source-verified; **claim unsupported; rejected** |
| CW | No story or highlight feature. Strongest Android reference for login, validation and storage | Source-verified |
| NPA, PING | Stale (2024, 2019) | Source-verified endpoints; **obsolete** |
| SSC, JIR, NHC | Depend on a third-party website or closed extension | Source-verified; **rejected** |

**Original implementations versus derivatives.** aiograpi shares instagrapi's endpoints and ids. BarInsta, InstaGrabber and their forks are one lineage. KEPT, SMD, IGH, HOA, WF, MM and SVT are independent code bases that independently observed the same Polaris operations, which is the strongest corroboration available without a live session.

### 4.4 Evidence of current function, by class

Classes are defined in §3.5. "No" under A and L is the same for every row: nothing was run on Android, and nothing was fetched live with a signed-in account.

| Tool | S: source implements the journey | F: fixtures run here | R: third-party reports | A | L |
|---|---|---|---|---|---|
| gallery-dl (Codeberg) `d74437d` | Whole journey | 17 tests | Maintainer: needs logged-in cookies (gh#9926). A user on gh#9926 (2026-12-03): the development version "works correctly" for a profile URL. A story share-link fix was committed on 2026-12-13 | No | No |
| instaloader 4.16.1 | Whole journey, legacy queries | 15 tests | A user reports `feedback_required` on stories and highlights (#2810) | No | No |
| instaloader PR #2801 (unmerged) | Diff read (§5.2) | Only the released `NodeIterator` it relies on (4 tests) | Author's notes: followee stories fetched; 7 highlights of one account; 215 highlights over 3 pages for another. Two commenters report stories downloading | No | No |
| kept 5.0.0 | Whole journey | 7 tests on its id-discovery script | Maintainer changelog: "Tested end to end … stories, highlights" | No | No |
| social-media-downloader 1.3.0 | Whole journey | 8 tests, plus its own replay of a capture dated 2026-09-05 | Source comment: ids "Updated with 2026-11 capture" | No | No |
| instagrapi 3.2.26 | Whole journey through the private API | 9 tests | Tracker shows repeated login failures in 2026 (§8.6) | No | No |
| Proposed Android gateway (§11) | A design and a reference bridge | 15 bridge tests in Node; 270 model tests | None | **No**: probe supplied, not run | No |

---

## 5. Deep dives into the strongest implementations

### 5.1 gallery-dl on Codeberg: the most complete replay client

**Divergence between hosts (source-verified).** `gallery_dl/extractor/instagram.py` at GitHub tag v1.32.22 is 1,333 lines with no occurrence of `Polaris`. The same path at Codeberg tag v1.32.22 is 1,420 lines with 18 occurrences. SHA-256 prefixes: `e4be18c25bdd23a5` (GitHub) versus `087465316f8cf752` (Codeberg). The GitHub README states that active development moved to Codeberg. All references below are to Codeberg `d74437d`.

**Call chain, profile URL → files**

| Stage | Implementation | Lines |
|---|---|---|
| URL routing | `USER_PATTERN` excludes `p`, `tv`, `reel`, `explore`, `stories`; `InstagramUserExtractor` dispatches to stories, highlights, posts and others | 17, 614–634 |
| Auth gate | `login()` checks for a `sessionid` cookie; username/password login logs "no longer supported. Use browser cookies instead." | 216–231 |
| Username → id | `_user_by_web_impl` loads the profile page and extracts `"profile_id":"…"` | 1024–1035 |
| Id → profile | `_user_by_id_impl` runs `PolarisProfilePageContentQuery` with `{id, enable_integrity_filters}` and reads `data.user` | 1003–1017 |
| Privacy warning | `user()` warns when `is_private` and `friendship_status.following` is false | 1037–1053 |
| Stories | `InstagramStoriesExtractor.posts()` → `api.reels_media((user_id,))` | 773–799 |
| Highlight tray | `highlights_tray()` runs `PolarisProfileStoryHighlightsTrayContentQuery` with `{user_id}` and returns `highlights.edges[].node` | 940–945 |
| Highlight items | `InstagramHighlightsExtractor.posts()` chunks tray ids by 5 and calls `reels_media()` | 816–838 |
| Reel fetch | `reels_media()` runs `PolarisStoriesV3ReelPageGalleryQuery` with `{initial_reel_id, reel_ids, first: 3, last: 2}` through `_pagination_graphql` on root `xdt_api__v1__feed__reels_media__connection` | 947–957 |
| Continuation | Yields `edges[].node`; follows `page_info.has_next_page` / `end_cursor` into `variables.after` | 1374–1420 |
| Followed tray | `reels_tray()` runs `PolarisStoriesV3TrayContainerQuery`, reads `xdt_api__v1__feed__reels_tray.tray`; each entry is queued as `/stories/id:<id>/` | 739–750, 959–974 |
| Item parsing | `_parse_post`: a reel whose id has a prefix, or `reel_type == "highlight_reel"`, is a highlight; otherwise a story with `expires = seen + 86400` | 233–270 |
| Media selection | Image: `image_versions2.candidates[0]`. Video: `video_versions[-1]`, or a DASH manifest handed to a secondary downloader | 318–347 |

**Request construction (source-verified, unstable detail).**

- Tokens: `lsd` and `fb_dtsg` are read from the `__eqmc` script element of a fetched page, with regex fallbacks (1140–1161).
- Query ids: every `static.cdninstagram.com/rsrc.php/*.js` linked from the page is downloaded and searched for `__d("<Operation>_instagramRelayOperation",…exports="<id>")`; provider variable names come from the `<Operation>.graphql` or `$Parameters` module; results are cached for a day (1163–1196). The built-in `QUERIES` table is the fallback (19–28, 1268).
- Headers include `X-IG-App-ID: 936619743392459`, `X-CSRFToken`, `X-FB-LSD`, `X-FB-Friendly-Name`, `X-ASBD-ID`, `X-Root-Field-Name`; the body carries `fb_dtsg`, `lsd`, `doc_id`, `variables`, `fb_api_req_friendly_name` (1212–1271).
- Single calls go to `/api/graphql` (1313–1323); paginated calls to `/graphql/query` (1376).
- Pacing: `request_interval = (6.0, 12.0)` seconds (42).

**Failure handling (source-verified and controlled-test verified).**

- A redirect to `/accounts/login/`, `/challenge/` or the home page aborts with a named reason (188–205).
- `_load_graphql` strips a `for (;;);` prefix; non-JSON raises `AbortExtraction("Failed to load API data …")`; a GraphQL `errors` payload raises with the server message (1273–1293). Tests confirm an HTML body aborts rather than yielding nothing.
- `_extract_opname_info` ends in `return opname_map[opname]`; an operation absent from the bundles raises `KeyError` (1196). The test reproduces this; gh#9905 reports it in the field, and `_user_by_id_impl` converts any non-control exception to `NotFoundError("user")` (1015–1017), so a query-id discovery failure reads as "user not found".

**Limits found (source-verified; the first four also controlled-test verified).**

- The highlight tray is read without following `page_info` (940–945).
- `_pagination_graphql` has no repeated-cursor guard: when the server keeps returning the same cursor with `has_next_page`, the same request is re-sent without limit (test N9, stopped by the test after seven requests).
- Reels that appear on more than one page are yielded more than once; nothing is merged (N10).
- A requested story item narrows the result to that single item, and an absent item raises "not found" for the whole request (780–787; N12).
- Share tokens are decoded leniently: trailing garbage yields the reel id `highlight`, a non-numeric suffix is accepted, and a token that decodes to non-UTF-8 bytes raises an uncaught error while the extractor is constructed (N14).
- Cover images are taken from `cover_media.full_image_version` or `cropped_image_version` only when the covers option is on (259–270).

### 5.2 instaloader 4.16.1: sound structure, stale story queries

| Stage | Implementation | Lines |
|---|---|---|
| Username → profile | `Profile.from_username` → `_from_page` → `context.get_page_data("<name>/")`, reading `xig_user_by_username` from embedded JSON; `pk` is the user id | `structures.py` 1010–1054 |
| Page fetch | `get_page_data` always uses `get_anonymous_session()` | `instaloadercontext.py` 852–869 |
| Rename detection | `check_profile_id` compares the resolved id with a locally stored id, resolves by id on mismatch, and renames local data | `instaloader.py` 1381–1443 |
| Stories | `get_stories(userids)`: legacy `query_hash 303a4ae9…` with `reel_ids`, 50 per request; reads `data.reels_media` | `instaloader.py` 805–831 |
| Followed tray | `get_stories()` with no ids: legacy `query_hash d15efd8c…`, reads `feed_reels_tray.edge_reels_tray_to_reel` | 815–820 |
| Highlight tray | `get_highlights`: legacy `query_hash 7c16654f…`, reads `edge_highlight_reels.edges`; single request | 936–955 |
| Highlight items | `Highlight._fetch_items`: legacy `query_hash 45246d3f…` with `highlight_reel_ids` | `structures.py` 2068–2073 |
| Higher-quality media | `get_iphone_json("api/v1/feed/reels_media/?reel_ids=…")` on `i.instagram.com`, with a bearer token derived from `ds_user_id` and `sessionid` | `structures.py` 1990–1995, 2075–2080; `instaloadercontext.py` 748–831 |
| Media selection | Image: iPhone `candidates[0]` with the `se=` parameter stripped, else last `display_resources`. Video: candidates from both sources, ranked by `Content-Length` from a HEAD request | `structures.py` 1787–1798, 1857–1890 |
| Download | `get_raw` fetches media with an anonymous session; 403 is mapped to "suspected invalid URL signature" | `instaloadercontext.py` 514–529, 883–900 |

**Current state.** Issue #2810 (2026-11-30, open) shows both `--stories` and `--highlights` on v4.16.1 aborting with `400 Bad Request … "message":"feedback_required","spam":true`. PR #2801 (2026-11-06, open) replaces the four legacy queries with the web app's and records in its description:

- the standalone reel query "fails for more than 35 reel IDs", so batches of 30;
- highlights are fetched through a connection "which also pages through profiles with more than 100 highlights. The legacy code returned at most the first page", with one profile reported at 215 highlights over 3 pages;
- the web tray "only has the cropped (150×150) version of a highlight's cover".

These are **documented claims only**; the first two are the only evidence found anywhere for those limits and are carried into §14 as experiments.

**The PR's diff (read 2026-12-13 from the public `.diff`; 169 lines; unmerged source).** It adds detail that the description does not:

| Item | In the diff |
|---|---|
| Highlight tray | Operation `ProfileStoryHighlightsTrayContentQuery_connection`, id `38168009559465141`, variables `{user_id}`, read at `data.highlights` through the released `NodeIterator`. The same id is the second entry in social-media-downloader's fallback list for the tray |
| Tray continuation | Supplied by `NodeIterator` in `doc_id` mode: `after`, `before: null`, `first: 12`, `last: null` (`nodeiterator.py` 117–130; test N3) |
| Tray node | `id` (`highlight:<digits>`), `user`, `cover_media.cropped_image_version.url` |
| Reel fetch | `PolarisStoriesV3ReelPageStandaloneQuery`, id `29341065465524437` (the id kept also carries), variables `{media_id: null, reel_ids_arr, …provider flag}` |
| Story item | `pk`, `user.pk`, `media_type`, `taken_at`, `expiring_at`, `image_versions2.candidates`, `video_versions`, `caption` |
| Has-story hint | `bool(profile_node.get('latest_reel_media'))`, with the comment "or 0 without a story" |

**How the released `NodeIterator` stops (controlled-test verified, N4–N6).** It ends silently when the next page has no edges even if a continuation is offered, ends silently when the server repeats the previous page, and does not de-duplicate nodes across pages (`nodeiterator.py` 165–176). A tray listed through it can therefore be cut short without any signal.

**Error handling worth copying (controlled-test verified).** `feedback_required`, `checkpoint_required` and `challenge_required` raise `AbortDownloadException`, which is not retried: one request, then stop (`instaloadercontext.py` 494–512). Other 400s raise immediately. 429 is retried up to the attempt limit with a per-query-type rate controller (437–447, 565–603).

### 5.3 kept: runtime query-id discovery inside the page

| Stage | Implementation | Lines |
|---|---|---|
| Username → id | `resolveUser`: search query, exact case-insensitive username match, then profile query by `pk`; computes `can_view` from `is_private` and `friendship_status.following` | `src/igapi.js` 190–213 |
| Reel fetch | `getReel(reelId)`: `PolarisStoriesV3ReelPageStandaloneQuery` with `{reel_ids_arr: [id], is_highlight}`; reads `xdt_api__v1__feed__reels_media.reels_media[0]` | 382–395 |
| Highlight tray | `getHighlightsTray(userId)`: `{user_id}` → `highlights.edges[].node` → `{id, title, cover: cover_media.cropped_image_version.url}` | 532–539 |
| Viewer identity | `getViewerUsername`: `GET /api/v1/accounts/edit/web_form_data/` → `form_data.username` | 513–524 |
| Query execution | `run()`: `POST /api/graphql` from a content script on instagram.com with `fb_dtsg` from page HTML | `src/bridge.js` 84–99, 220–279 |
| **Current ids from the page** | `pageids.js` runs in the page's JavaScript world and returns `require("<Operation>.graphql").params.id` and its `providedVariables` | `src/pageids.js` 10–31 |
| Id selection | `gql()` tries the page's id first, falls back to the built-in id only on a non-auth, non-rate-limit failure | `src/bridge.js` 283–301 |
| Pacing | One request per ~0.8–1.2 s; on 429 wait 30, 60, 120 s, then fail visibly | `src/igapi.js` 74–99, 129–135 |

Two source comments record the maintainer's observations (documented claims): the old REST search, profile, feed and story endpoints "now answer 404, 429, 500 or an HTML page", and "`POST /api/graphql` rejects requests from the extension's own origin, so the query runs inside an open instagram.com tab" (`igapi.js` 17–22, 166–170).

**How id discovery behaves (controlled-test verified on the real `pageids.js`, N20–N25).** A loaded module yields `{id, provided}`; a module the page has not loaded yields no entry and no error; a provider getter that throws is dropped while the id is kept; names that are not plain identifiers never reach the loader. kept does not navigate anywhere to make modules load: it sends the query through whichever instagram.com tab is already open (`background.js` 60–64), keeps the last ids seen in extension storage (`bridge.js` 142–150, 187), and otherwise uses its built-in id.

**Limits found.** `getReel` maps a missing reel to an empty list (389–391), so a well-formed response without the reel is "no active story". The tray is read as one page.

### 5.4 social-media-downloader: explicit result states and recorded fixtures

| Stage | Implementation | Lines (`src/plugins/instagram/main-world/injected.js`) |
|---|---|---|
| Tokens | `require('DTSGInitialData')`, `require('LSD')`, `require('CurrentUserInitialData')`, then DOM and regex fallbacks | 90–152 |
| Id resolution | `resolveDocId`: `require("<Operation>_instagramRelayOperation")`, else default, then a list of older ids | 24–50, 156–164 |
| Query | Alternates `/graphql/query` and `/api/graphql`. HTTP 200 with `text/html` → `AUTHENTICATION_REQUIRED`; 429 → `RATE_LIMITED`; 401/403 → `AUTHENTICATION_REQUIRED`; all three fatal | 166–263 |
| Stories | `fetchStories`: standalone reel query, then REST `reels_media` fallback; returns `{items, status}` with `success`, `empty`, `network_failure` or `cancelled` | 612–695 |
| Highlights | `fetchHighlights`: tray query, then `PolarisStoriesV3HighlightsPageQuery` in batches of 3; status `success`, `partial`, `network_failure`, `empty` or `cancelled` | 697–842 |

The repository carries a sanitised recorded capture dated 2026-09-05 and a replay test. The test was run here under Node 22 and passed (§10.4). The fixture shows the tray response with a `page_info` object and the reel response as a connection whose cursors are reel ids.

**Behaviour of the real `injected.js` under synthetic responses (controlled-test verified, N31–N38).** The operation id comes from the page's module registry when that module is loaded and from the built-in table otherwise. A rejected id is tried three times, then the next known id is tried. A valid empty reel is reported as `empty`; HTML at 200 is reported as a failure, never as `empty`. After a 429 on the GraphQL call the id iteration stops, **but the REST fallback still sends one more request** (N36): a stop-on-limit rule has to cover fallbacks too.

### 5.5 instagrapi: the mobile private-API route

| Stage | Implementation | Lines |
|---|---|---|
| Username normalisation | `str(username).strip().lstrip("@").strip().lower()` | `mixins/user.py` 61–63 |
| Username → user | With a session: `users/<name>/usernameinfo/`, else web search + profile query | 337–401 |
| Stories | With a session: `feed/user/<id>/story/` → `reel.items`. Web: standalone reel query, batches of 25, with strict shape validation | `mixins/story.py` 115–169, 192–220, 230–283 |
| Highlight tray | `highlights/<id>/highlights_tray/` → `tray[]`; private only | `mixins/highlight.py` 40–70 |
| Highlight items | `POST feed/reels_media/` with `user_ids: ["highlight:<pk>"]` → `reels[<id>]`; a missing key raises `HighlightNotFound` | 89–116 |
| Followed tray | `POST feed/reels_tray/` | `mixins/auth.py` 393–423 |
| Media selection | Largest `width × height` for both image candidates and video versions | `extractors.py` 626–639 |
| Error taxonomy | `login_required`, `challenge_required`, `feedback_required`, `rate_limit_error`, "Please wait a few minutes", 401, 429, and a bare-`Not Found` 404 treated as a masked challenge | `mixins/private.py` 555–671 |

Tests confirm that a tray entry yields zero items until `highlight_info` is called, that the largest rendition is chosen regardless of list order, and that `{"reel": null}` is returned as an empty list (§10.3).

### 5.6 Android references

**BarInsta (2021, obsolete)** is the only open Android app found that implemented the whole journey. Its Retrofit interface names the four endpoints it used on `i.instagram.com` with web cookies: `feed/user/{id}/story/`, `highlights/{uid}/highlights_tray/`, `feed/reels_media/?user_ids=…`, `feed/reels_tray/` (`StoriesService.kt` 16–32; `RetrofitFactory.kt` 47–51). Its login and session handling are the main source of the counter-examples in §8.7.

**video_downloader_android (2026)** has no story or highlight feature but implements the authentication pattern this report recommends: declarative login configuration, allowlisted cookie capture, a serialised validation step, a four-state session model, Keystore-backed AES-GCM storage, cookie scrubbing, `FLAG_SECURE` on the login screen, and a redaction test (§8.2).

---

## 6. Active-story discovery mechanisms

### 6.1 Account resolution

| Technique | Used by | Request | Notes | Label |
|---|---|---|---|---|
| Profile page HTML → embedded id | GDL 1024–1035; IL `_from_page`; IGH; SMD 272–300; SVT | `GET /<username>/` as a navigation | Regexes differ per project (`"profile_id":"…"`, `xig_user_by_username.pk`). Logged out from this environment: 302 to login | Source-verified; guest path live-tested as refused here |
| Search query, exact-match filter | KEPT 190–199; HOA 25–80; IGH; IGR 308–321 | Persisted search operation | Must filter by exact case-insensitive username. HOA additionally requires exactly one exact match | Source-verified |
| Profile query by id | GDL 1003–1017; IL `structures.py` 1057–1089; KEPT 201; IGR 287–306 | `PolarisProfilePageContentQuery` | Confirms username, privacy, `friendship_status`. Requires logged-in cookies per the gallery-dl maintainer | Source-verified; documented claim |
| `web_profile_info` REST | WF, MM, COB 462–470; IGR and SMD as last resort | `GET /api/v1/users/web_profile_info/?username=` | IL comment: refused "with HTTP 400 for some professional profiles, and with HTTP 401 or 429 for some sessions". SMD comment: "answers HTTP 404 even for authenticated sessions (observed 2026-11-29)". Guest probe here: 404 HTML | Guest: live-test verified. Authenticated: documented claims. **Degraded** |
| Private `usernameinfo` | IGR 337–360; I4J | `GET users/<name>/usernameinfo/` on `i.instagram.com` | Mobile private API only | Source-verified |

**Renamed, missing, suspended, inaccessible.**

- *Renamed.* IL keeps the numeric id and re-resolves by id when the name fails or the id differs (`instaloader.py` 1404–1432). IGH guards a cached id by comparing the owner of the returned reel with the expected username, re-resolving once and failing with `user_mismatch` if it still differs (`src/utils/api.js` 119–149).
- *Missing.* IL raises `ProfileNotExistsException` when the page has no `pk`. After a failed profile query it runs a search and distinguishes "does not exist" from "seems to exist, but could not be loaded" (`structures.py` 1154–1160).
- *Blocked.* IL's `from_id` message is "No profile found, the user may have blocked you" (1086–1087).
- *Suspended or restricted.* No inspected tool distinguishes these from "not found". IL issue #2770 is titled "ProfileNotExistsException for a restricted profile despite a valid login session". **Unverified** response shape; experiment E10.

**Durable pattern:** resolve by a cheap method, confirm with the profile query, store the numeric id as the primary key, and validate ownership of every reel returned for that id.

### 6.2 Obtaining the story reel

| Family | Request | Variables | Response path | Used by | Label |
|---|---|---|---|---|---|
| **A. Standalone reel query** | `POST /api/graphql` or `/graphql/query`, `PolarisStoriesV3ReelPageStandaloneQuery` | `reel_ids_arr: [<id>…]`, optionally `is_highlight`, plus provider flags | `data.xdt_api__v1__feed__reels_media.reels_media[].items[]` | IGR, KEPT, SMD, IGH, SVT, COB, I4J, IL PR #2801 | Source-verified in 7 code bases |
| **B. Gallery / connection query** | `POST /graphql/query`, `PolarisStoriesV3ReelPageGalleryQuery` | `initial_reel_id`, `reel_ids`, `first`, `last` | `data.xdt_api__v1__feed__reels_media__connection.edges[].node.items[]` + `page_info` | GDL, HOA | Source-verified |
| **C. Web REST** | `GET /api/v1/feed/reels_media/?reel_ids=<id>` on `www` | query string | `reels_media[]` and/or `reels{<id>}` | GDL-GH 945–951; YT 740–743; MM; SMD fallback | Source-verified; kept's maintainer reports the old REST story endpoints failing; guest probe here returned HTML |
| **D. Mobile REST** | `GET feed/user/<id>/story/` or `POST feed/reels_media/` with `user_ids` on `i.instagram.com` | form or query | `reel.items[]` or `reels{<id>}.items[]` | IGR, BAR, NPA, I4J mobile, IL for high-quality variants | Source-verified; needs mobile-style headers and bearer token (IL 771–786) |
| **E. Legacy `query_hash`** | `GET /graphql/query?query_hash=…` | `reel_ids` | `data.reels_media[]` | IL 4.16.1 | **Known broken** (IL #2810) |

**Query ids observed for family A on the inspection date** (all source-verified, all unstable): IGR `29184890191114309`; KEPT `29341065465524437`; SMD `28739385832429456` with fallback `28449850404637481`; IGH `29170422829314651`; SVT `39989351314045574`; COB `25317500907894419`; I4J `9551577494970907`. The first five are labelled with the operation name in source; COB and I4J are assigned to this family by their variable (`reel_ids_arr`) and response root. Seven projects, seven ids, one request shape. Do not assume any of them is currently valid.

**Parameter-name trap.** The reel-id parameter is `reel_ids_arr` in family A, `reel_ids` in B and C, and `user_ids` in D.

### 6.3 Determining that active stories exist

| Approach | Evidence | Assessment |
|---|---|---|
| Fetch the reel and look at `items` | GDL 775–778; KEPT 388–394; SMD 631–636 | The only approach that is authoritative. Costs one request |
| Dedicated legacy query for `has_public_story` | IL `structures.py` 1359–1372 | Legacy `query_hash`; covered by the same breakage as stories |
| `latest_reel_media` on the profile object | IL PR #2801 diff: `bool(node.get('latest_reel_media'))`, "or 0 without a story" | Source in an unmerged PR; useful only as a hint to skip a request; experiment E9 |
| Followed-tray entry | GDL 747–750 | Only for followed accounts |

### 6.4 Empty versus refused versus malformed

This is where implementations differ most, and where user-visible errors originate.

| Implementation | Well-formed empty | Auth refusal | Malformed or unexpected | Verdict |
|---|---|---|---|---|
| SMD `fetchStories` | `status: 'empty'` only when the array is present | HTML at 200 → fatal `AUTHENTICATION_REQUIRED` | Falls to REST, then `network_failure` | Best separation of empty from failure (N34, N35). Its REST fallback also runs after a 429 (N36) |
| IGR `users_stories_gql` | `[]` | Typed exceptions | `ClientGraphqlError("Malformed web stories response")` (153–161) | Good; test-verified |
| IGR `user_stories_v1` | `[]` | Typed exceptions | `{"reel": null}` → `[]` (247) | Null reel is silent; test-verified |
| GDL | `()` | Redirect → abort | Abort with message | Good; test-verified |
| IL 4.16.1 | Empty iterator | Abort or `LoginRequired` | HTML at 200 → generic `ConnectionException` after retries | HTML shell not recognised as auth; test-verified |
| KEPT `getReel` | `[]` | Thrown | Missing reel → `[]` (389) | Missing reel is silent |
| YT `InstagramStoryIE` | Reported as "You need to log in" (744–745) | Same message | Same message | **Inverse error**: empty shown as auth failure; test-verified |
| HOA | `null` | 401/403/429 → `''` (61) | Exception → `null` | Refusal indistinguishable from empty |
| COB `getStory` | `fetch.empty` | Exception swallowed, then a null dereference (492–498) | Same | Defect |

**Guest observation (live-test verified, §10.1):** the REST stories endpoint answered an unauthenticated request with **HTTP 200 and `text/html`**. A client that treats "200" as success and a JSON parse failure as "nothing there" will display "no stories" to a signed-out user. Content type and shape must be checked before any emptiness conclusion.

### 6.5 Followed-accounts tray (distinct mechanism)

| Implementation | Request | Response path | Then |
|---|---|---|---|
| GDL 959–974 | `PolarisStoriesV3TrayContainerQuery`, variables `data.reason: "web_home"` | `xdt_api__v1__feed__reels_tray.tray[]` | One reel fetch per tray entry |
| IL 815–831 | Legacy `query_hash` (broken); PR #2801 switches to the query above | `feed_reels_tray.edge_reels_tray_to_reel.edges` | Reel fetch in batches |
| IGR `auth.py` 393–423; BAR; ININ | `feed/reels_tray/` on `i.instagram.com` | `tray[]` | `feed/reels_media/` per user |

The tray is session-relative and has no username input. It is an enhancement, not a substitute for profile discovery.

### 6.6 Visibility conditions that affect access

| Condition | Evidence in source | Handling |
|---|---|---|
| Private account, not followed | GDL 1045–1051; KEPT `can_view` 209; IL `instaloader.py` 1518–1525 | Decide from the profile query before requesting content; show "private" |
| Viewer's own profile | KEPT comment: `friendship_status` is null on your own profile | Treat null relationship on own id as viewable |
| Audience-restricted items | GDL records `audience` and `subscription_media_visibility`, treating `audience == "fan_club"` as subscriber content (403–408) | Items the viewer may not see are simply absent; record the audience field when present |
| Blocked by the target | IL `from_id` message | Shape **unverified**; experiment E10 |
| Story expired between listing and download | GDL derives `expires`; IL exposes `expiring_at_timestamp` | Model expiry; treat a later media rejection as "expired", not as a generic failure |

### 6.7 Shared-link forms as routing requirements

Two link forms were examined as inputs. **This is link parsing only.** Neither link was requested from Instagram, and a link grants no access: whatever it names is loaded, if at all, through the same authorized discovery path as any other input.

**Form A, encoded highlight share link**

`https://www.instagram.com/s/aGlnaGxpZ2h0OjE4MDQ1NzExNzEzNjY2NTQy?story_media_id=3740382616776383598_234496522&cnvx=…`

The path token is base64 for `highlight:18045711713666542`. `story_media_id` is `<media pk>_<owner id>`.

**Form B, carousel post link**

`https://www.instagram.com/p/DY13c0zgAM2/?img_index=5&fqnt=…`

`img_index` is the 1-based slide the sharer was looking at.

| Question | Upstream evidence (source, and test id where run here) | Rule for the product (reference model, `refmodel/links.py`) |
|---|---|---|
| A: is the form recognised? | gallery-dl routes it to its stories extractor with `highlight_id = "highlight:18045711713666542"` in both copies (CB 756–771; N11, N15). yt-dlp matches no Instagram extractor (N18). Instagram-Saver returns `unsupported` (N29) | Route kind `highlight`, id `18045711713666542` |
| A: how is the token decoded? | gallery-dl uses a lenient decoder with no validation (`util.py` 65–66; N14: garbage accepted, non-numeric suffix accepted, undecodable bytes raise) | Strict: base64 alphabet and length checked, padding optional, text must be ASCII, decoded value must be `highlight:<5–25 digits>`. Otherwise `invalid` |
| A: other decoded types | gallery-dl's pattern only matches tokens that start with the encoding of `highlight` | `unsupported`, naming the type only (for example `user`) |
| A: the requested item | gallery-dl captures the digits before `_` as the media id (N11). Instagram-Saver: "share links carry the visible story frame as `<mediaPk>_<ownerId>`" and keeps the pk (`urls.js` 42–47; N30). instagrapi `media_pk` splits the same way (`media.py` 396–417; N1) | `focus_media_pk = 3740382616776383598`, `focus_owner_id = 234496522`, kept in separate fields. A malformed value is ignored with a warning; the highlight is still routed |
| A: item absent or inaccessible | gallery-dl keeps only the requested item and raises "not found" when it is absent (N12) | The collection is enumerated in full. If the item is present it is shown first; if absent, the first item is shown with the notice "the shared item is no longer in this highlight". If the collection itself cannot be loaded, the failure state of §11.11 applies. The link never narrows what is listed |
| A: owner suffix | No inspected tool uses it | Compared with the owner of the loaded reel as a consistency hint only: `match`, `mismatch` or `unknown`. A mismatch drops the selection hint; it never changes which collection loads |
| B: is it a post? | gallery-dl and yt-dlp recognise the shortcode `DY13c0zgAM2` (N13, N16, N19). Instagram-Saver returns kind `post` (N27) | Route kind `post`, shortcode `DY13c0zgAM2` |
| B: `img_index` | Three projects treat it as 1-based: Instagram-Saver (`urls.js` 68–75; N27), ig-helper (`src/functions/post.js` 1179–1188), HOAIAN2 (`src/js/post/post-inline-button.js` 92–97). gallery-dl and yt-dlp do not represent it (N13, N19) | `initial_index0 = 4`. It selects which slide is shown first |
| B: every other slide | gallery-dl and yt-dlp enumerate all `carousel_media` children | All children are parsed and retained; the index is a selection, never a filter |
| B: invalid or out-of-range index | Instagram-Saver: non-positive or non-numeric → no hint (N28); index beyond the item count → first slide (`plans/selection.js` 74–82) | `0`, negatives, non-numbers, decimals and values above 100 are ignored with a warning. An index beyond the slide count falls back to the first slide with method `out_of_range` |
| Tracking parameters | Instagram-Saver's canonical URL drops the whole query | Parameters are kept by allowlist per route kind (`img_index` for posts, `story_media_id` for stories and highlights). Everything else (`cnvx`, `fqnt`, `igsh`, `utm_*`, `hl`) is dropped. Only the dropped **names** are recorded, never the values |

Canonical forms produced by the reference router (controlled-test verified, `fixtures/links/cases.json`):

| Input | Canonical URL |
|---|---|
| Form A | `https://www.instagram.com/stories/highlights/18045711713666542/?story_media_id=3740382616776383598` |
| Form B | `https://www.instagram.com/p/DY13c0zgAM2/?img_index=5` |

Shortcode `DY13c0zgAM2` converts to media pk `3906272125215834934` in three independent codecs: instagrapi (N2), Instagram-Saver (N27) and the reference model. That is arithmetic on the link, not a statement that the post exists.

Carousel posts are outside the stories and highlights journey. Form B is covered because shared links of both kinds arrive through the same entry point, and the router has to send each to the right place without corrupting its selection.

---

## 7. Highlight discovery and enumeration mechanisms

Collection discovery and item retrieval are **two different interfaces** in every implementation inspected.

### 7.1 Listing collections

| Family | Request | Variables | Response path | Fields used | Used by |
|---|---|---|---|---|---|
| **Tray query** | `PolarisProfileStoryHighlightsTrayContentQuery` | `user_id` | `data.highlights.edges[].node`, with `data.highlights.page_info` | `id` (`highlight:<digits>`), `title`, `cover_media.cropped_image_version.url`, sometimes `cover_media.full_image_version` | GDL 940–945; KEPT 532–539; SMD 711–740; I4J |
| Web REST | `GET /api/v1/highlights/<user_id>/highlights_tray/` | none | `tray[]` | `id` only; the title is read later from the reel | GDL-GH 935–937 |
| Mobile REST | same path on `i.instagram.com` | capability parameters | `tray[]` | plus `created_at`, `is_pinned_highlight`, `media_count`, `latest_reel_media` | IGR; BAR; NPA |
| Legacy `query_hash` | `7c16654f…` (IL), `d4d88dc1…` (GDL-GH GraphQL mode) | `user_id`, `include_highlight_reels` | `data.user.edge_highlight_reels.edges[].node` | `id`, `title`, `cover_media.thumbnail_src` | IL 4.16.1. **Known broken** |

The id `26970053832668570` for the tray query appears identically in GDL, KEPT, SMD and SMD's fixture dated 2026-09-05, which makes it the longest-lived id observed. It is still an unstable detail.

**Counts.** The mobile tray carries `media_count`. The web tray node in the recorded fixture carried only `id` and `title` after sanitisation, so whether the web tray exposes a count is **unverified**; instaloader obtains its count by loading the items (`structures.py` 2082–2087).

### 7.2 Is the collection list paginated?

**The response carries pagination metadata, one unmerged implementation pages it, and the three maintained web-session tools ignore it. The continuation request itself has not been observed by this investigation.**

| Evidence | Class |
|---|---|
| The recorded tray response has a `page_info` object with `has_next_page`, `has_previous_page`, `start_cursor`, `end_cursor` (social-media-downloader fixture dated 2026-09-05; replay re-run here) | Third-party recorded |
| instaloader PR #2801 lists the tray through `NodeIterator` with a `_connection` operation; the continuation request carries `after`, `before: null`, `first: 12`, `last: null` (diff; `nodeiterator.py` 117–130; test N3 on the released iterator) | Source in an unmerged PR; iterator controlled-test verified |
| The PR author reports 215 highlights over 3 pages for one profile | Documented claim |
| gallery-dl (940–945), kept (532–539) and social-media-downloader (723–740) read `edges` once and never inspect `page_info` | Source-verified |

Consequences for the design:

- Read `page_info` from the first day. A first page that announces more is **PARTIAL**, never presented as the whole list.
- Keep the continuation request behind a switch that stays off until experiment E3 has confirmed the operation name, the variable names and the page size. With the switch off the result is `PARTIAL / CONTINUATION_NOT_VERIFIED`, with the cursor kept in a checkpoint.
- A response with no `page_info` at all is shown, with completeness `UNCONFIRMED` rather than `COMPLETE`.

All three rules are in the reference model and its fixtures (`fixtures/tray/cases.json`; §7.5).

### 7.3 Enumerating items in a collection

| Family | Request | Batch behaviour | Used by |
|---|---|---|---|
| Standalone reel query with `highlight:<id>` | `reel_ids_arr: ["highlight:<id>"]`, `is_highlight: true` in KEPT | KEPT: one at a time. IL PR: up to 30 per request, 36 reported to fail | KEPT 382–395; IL PR #2801 |
| Highlights page query | `PolarisStoriesV3HighlightsPageQuery` with `initial_reel_id`, `reel_ids`, `first`, `last: 2` | SMD: 3 per request ("the three-reel window observed"). IGH and HOA: one | SMD 742–766; IGH 29–42; HOA 113–142 |
| Gallery query + continuation | `first: 3`, follow `end_cursor` | GDL: 5 ids per call, pages within the call | GDL 835–838, 947–957 |
| Pagination query | `PolarisStoriesV3HighlightsPagePaginationQuery` with `after`, `before`, `first`, `last` | Separate operation for further pages | WF `bg.js` 817–828; SMD fallback list |
| REST | `feed/reels_media/` with repeated ids | GDL-GH: 5. IGR: one | GDL-GH 918–933; IGR 103–116 |

**What is and is not established.** The reel connection is cursor-paginated across reels; the test against GDL confirms continuation is followed and the fixture shows reel-id cursors. Whether items **inside** one large highlight are ever truncated is **unverified**: no inspected tool paginates within a reel, and the only data point is yt-dlp's own test expecting at least 50 entries from one highlight (`_TESTS`, 706–712). Experiment E4.

**Identifier handling.** Normalise to the numeric part for storage and add the `highlight:` prefix at request time. KEPT strips it (535), IGR splits on `:` (`extractors.py` 749), GDL uses `rpartition(":")` (238).

### 7.4 Duplicates and membership

A story item can legitimately belong to more than one highlight. SMD's own test states this: 26 items across three albums become 24 after its content pipeline de-duplicates by media id, with the comment "two captured media IDs occur in more than one album" (`tests/integration/instagram-highlights.test.js` 21–27). For a downloader that presents collections, global de-duplication by media id silently removes distinct collection entries.

Rule: the identity of a listed entry is `(collection id, media id)`; the identity of a stored file is the media id. Model the relation as many-to-many.

### 7.5 Discovery and pagination contracts, with fixtures

Each row is a runnable case in `test-artifacts/`. Fixtures are synthetic; their shapes follow the field paths in §6 and §7. "Upstream" names the test that shows what an existing tool does with the same situation.

**Profile resolution** (`fixtures/profile/cases.json`, 20 cases)

| Situation | Required outcome | Upstream behaviour |
|---|---|---|
| Username → numeric identity | `LOADED`; id from the page, confirmed by the profile query; cache written | n/a |
| Renamed account (cached id now has another name; old name resolves to nothing) | `LOADED` with reason `RENAMED`; the new name is shown and confirmation requested; stale cache entry dropped | instaloader resolves by stored id (`check_profile_id`) |
| Username reassigned to another account | The stale mapping is dropped; the name is resolved live; the new account is loaded | ig-helper re-resolves on owner mismatch |
| Nonexistent | `NOT_FOUND` only from a 404 profile page or a search with no exact match | n/a |
| Identity mismatch (id resolves to another username; profile answers with another id; two exact search matches) | `IDENTITY_MISMATCH`; no account data returned | n/a |
| Missing identity fields | `SERVICE_CHANGED` | gallery-dl turns any exception into "user not found" (N7) |
| Login redirect, HTML at 200, rejected operation, rate limit | The named failure; never `NOT_FOUND` | C16: instaloader reports "logged out" for a guest-page redirect |

**Active stories** (`fixtures/stories/cases.json`, 22 cases)

| Situation | Required outcome | Upstream behaviour |
|---|---|---|
| Valid nonempty reel | `LOADED / COMPLETE`; largest rendition by area for download, smallest sufficient for preview | C1, C2 |
| Valid authenticated empty reel (no reel, or a reel with zero items) | `VERIFIED_EMPTY` | N34 `empty`; C4 and C14 cannot tell it from a refusal |
| Owner mismatch | `IDENTITY_MISMATCH` | ig-helper guard |
| Expired item | Listed with state `EXPIRED`; not downloadable | n/a |
| Removed item (no usable renditions) | Listed with state `UNAVAILABLE` and a reason | C23: gallery-dl skips it with a warning |
| Unexpected response root; `items` not a list | `SERVICE_CHANGED` | C5 raises a typed error |
| Malformed item without any id | `LOADED / PARTIAL / MALFORMED_ITEMS`; never `VERIFIED_EMPTY` | n/a |
| Private, not followed | `PRIVATE_NOT_FOLLOWED` with no request sent | n/a |

**Highlight collections** (`fixtures/tray/cases.json`, 23 cases plus a resume scenario)

| Situation | Required outcome | Upstream behaviour |
|---|---|---|
| Ids, titles, covers, count when present | `LOADED / COMPLETE`; `item_count` is null when the server gives none | C3 |
| Empty listing | `VERIFIED_EMPTY` | N38 `empty` |
| Missing cover metadata | Collection kept with `cover_url` null | n/a |
| `page_info` present, continuation enabled | Second request carries `after`; pages merged in order | N3 |
| `page_info` announces more, continuation not verified | `PARTIAL / CONTINUATION_NOT_VERIFIED`, one request, cursor in the checkpoint | The three maintained web-session tools present the first page as complete |
| No `page_info` | `UNCONFIRMED / NO_PAGINATION_METADATA` | n/a |
| Repeated cursor | `PARTIAL / REPEATED_CURSOR` after one repeat | N9: gallery-dl re-sends without limit. N5: instaloader stops silently |
| A page with no new items but a valid continuation | Followed once; two in a row give `PARTIAL / NO_PROGRESS` | N4: instaloader stops silently at the first. N10: gallery-dl follows |
| Later page fails | First pages kept; `PARTIAL` with the failure reason; resume from the checkpoint does not repeat page one | n/a |

**Highlight items** (`fixtures/items/cases.json`, 18 cases plus a retry scenario)

| Situation | Required outcome | Upstream behaviour |
|---|---|---|
| Collection → items, multi-item | Per-collection `COMPLETE` with items in order | C7, C22 |
| Same media in two collections | Present under both; membership is per collection | social-media-downloader's pipeline drops one (26 → 24) |
| Duplicate items across pages | Merged by media id, first-seen order kept | N10: gallery-dl yields the reel twice |
| Cursor continuation | Second request carries `after` | C21 |
| Repeated cursor; no-progress pages | `PARTIAL` with the reason | N9 |
| Partial failure in a later batch | Earlier collections stay `COMPLETE`; the failed ones are `FAILED`; overall `PARTIAL`; a retry requests only what is incomplete | n/a |
| Requested collection not returned | `MISSING / REEL_NOT_RETURNED`, never empty | C6 raises "not found" |
| Rate limit in the first batch | Remaining batches `NOT_ATTEMPTED`; one request in total | N36: one tool sends a further request |

**Shared failures** (`fixtures/shared_failures/cases.json`: 12 responses × 4 operations, plus username resolution)

HTML at 200, login redirect, GraphQL errors, challenge by message and by redirect, restriction, rate limit, truncated JSON, non-object JSON, server error, transport failure, endpoint gone. For every operation the outcome is `FAILED` with the named reason after exactly one request. It is never `VERIFIED_EMPTY` and never `NOT_FOUND`.

---

## 8. Authentication and session management

### 8.1 Methods used by the inspected projects

| Method | Used by | How the session is established | What is captured | Identity check |
|---|---|---|---|---|
| **Official-site login in an Android WebView** | BAR, ININ, MHC, CW | User logs in on instagram.com inside the app | Cookies read natively with `CookieManager.getCookie(url)` | BAR: user-info request after saving. CW: `web_form_data` probe before activating. ININ: none |
| **Reuse of the browser's own session** | KEPT, SMD, IGH, HOA, WF, MM, SVT, TK | Nothing; requests run with `credentials: "include"` | Nothing leaves the browser | KEPT: `web_form_data` → username. SMD: `CurrentUserInitialData.USER_ID` |
| **Session file / cookie import** | IL (`--load-cookies`, session file), GDL (`--cookies`), YT, IGR `login_by_sessionid` | Cookies exported from a desktop browser | Full cookie jar, or only `sessionid` | IL: `test_login()` resolves `ds_user_id` to a username and compares. GDL: checks that `sessionid` exists |
| **Username + password on the web endpoint** | IL `login()` | POST to the web login endpoint with a client-wrapped password; separate two-factor POST | Cookie jar, pickled | `authenticated` flag |
| **Browser automation** | The CripterHack agent skill; NHC's persistent profile | User logs in in an automated Chromium | `sessionid` to a config file | None |
| **Mobile private-API login** | IGR, AIO, NPA, I4J mobile | Emulated Android app login with generated device identifiers | Bearer authorization data, device settings, identifiers, cookies | User-info request |

### 8.2 Official login in Android WebView, end to end

**Establishing the session (source-verified, CW).**

- Start from a scrubbed cookie store: `removeAllCookies`, then `flush()` inside its completion callback, before loading the login URL (`CookieScrubber.kt` 21–26; coordinator 38–44).
- Load `https://www.instagram.com/accounts/login/` (`PlatformWebLoginConfig.kt` 29–49).
- Restrict navigation to http(s); resolve `intent://` links only to a safe fallback URL (`WebViewCookieCapture.kt` 128–157).
- Set `FLAG_SECURE` while the login screen is visible (`PlatformWebLoginScreen.kt` 106–115).

**Detecting a candidate session.**

- Hook both `onPageFinished` and `doUpdateVisitedHistory` (`PlatformWebLoginScreen.kt` 385–394). The reason given here, that single-page navigation does not always fire the former, is this report's reading of that code, not something tested.
- Only consider cookies when the current host is `instagram.com` or a subdomain, compared by parsed host (`WebViewCookieCapture.kt` 92–113).
- Classify known intermediate URLs (`/accounts/login/`, `/accounts/onetap/`, `/challenge/`, `/two_factor`, `/accounts/suspended`, …) as "awaiting user" or "challenge" (config 36–47; coordinator 64–73).
- Parse cookies into name/value pairs and require `sessionid` (`WebViewCookieCapture.kt` 38–86).
- Guard validation with a compare-and-set flag so it cannot run twice or during navigation; clear the flag on every failure path so a later attempt can run (coordinator 61, 93, 100, 118–144).

**Do HttpOnly cookies matter? Yes, and it shapes the design.** Page JavaScript cannot read them: SMD, running in the page, reads only `csrftoken` and `ds_user_id` from `document.cookie` and relies on the browser to attach the rest (`injected.js` 83–92). Native code can: BAR, ININ and CW all obtain `sessionid` through `CookieManager.getCookie`. An in-page bridge therefore cannot leak or export the session cookie, while native export is possible and must be a deliberate, minimised step. The exact flags on `sessionid` were not observable without logging in; the one guest cookie seen in the probe (`ig_did`) was `Secure; HttpOnly`. Experiment E11.

**Identity verification (source-verified, CW `AuthenticatedPlatformSessionProvider.kt` 190–326).** Probe `GET /api/v1/accounts/edit/web_form_data/` with the web app id header and classify:

| Observation | Resulting state |
|---|---|
| Body or message contains `checkpoint_required` or `challenge_required` | CONFIGURED: "complete verification in the page" |
| 401, a 302, a final URL containing `/accounts/login`, `login_required`, `user_has_logged_out` | EXPIRED |
| 200 JSON with `form_data.username` **and** a numeric user id | ACTIVE |
| 200 JSON without identity proof | CONFIGURED: do not claim active |
| 200 non-JSON, 429, 5xx, network failure | Previous state retained, with a reason |

KEPT uses the same endpoint for the same purpose (`igapi.js` 513–524). The numeric id must then be compared with the `ds_user_id` cookie and stored as the session's owner.

**Consistency requirements.**

- *CSRF.* Web requests send the `csrftoken` cookie value as `X-CSRFToken`, and must adopt a rotated value from responses (GDL 211–212; IL 259, 385; I4J `Utils.java` 57–72).
- *Page tokens.* GraphQL requires `fb_dtsg` and `lsd` from a page rendered for that session (GDL 1140–1161; IL 637–657; KEPT bridge 84–99). IL treats the absence of `fb_dtsg` on the start page as "not logged in" (279–281).
- *User agent.* GDL pins a Chrome user agent and warns that a non-Chrome one may lower video quality (40–41, 349–355). BAR switches user agent depending on whether a cookie exists (`AddCookiesInterceptor.java` 26–29). CW removes the `; wv` marker and `Version/x.y` from the WebView user agent so that Instagram "does not detect an embedded browser" (`WebViewCookieCapture.kt` 168–178).
- *Mobile headers.* The `i.instagram.com` endpoints want an app user agent, device identifiers and a bearer token (IL 53–75, 748–831).

The more of this a client reproduces by hand outside the browser, the more ways it can drift from the session that logged in.

**On the user-agent rewrite.** This report does not recommend altering the WebView's user agent to hide that it is a WebView. Whether Instagram's login page accepts an unmodified WebView is experiment E1's first check. If it does not, the supported alternative is a user-driven session import, not disguise.

**Persistence.** The WebView cookie store is a process-wide singleton that persists to storage (Android API reference: `CookieManager.getInstance()` "Gets the singleton CookieManager instance"; `flush()` "Ensures all cookies currently accessible through the getCookie API are written to persistent storage"). That is sufficient when requests run inside a WebView; it was not exercised here. If cookies are exported for a native client, CW's pattern applies: an allowlist of cookie names, AES-256-GCM with an Android Keystore key, no plaintext fallback (`PlatformCredentialStore.kt` 78–135).

**Surfacing challenges, two-factor, expiry and limits.** Two-factor and challenge pages are ordinary pages in the WebView: the user completes them and the coordinator simply waits (the BarInsta source comment makes the same point: "Since we make users login using browser, we should not be getting this error in api requests", `IgErrorsInterceptor.java` 99). After login, a challenge can still appear on an API call; the response must then route the user back to the WebView rather than be retried.

**Android integration cost.** One Activity or composable for login; a coordinator and state machine; a credential store if cookies are exported; lifecycle handling for WebView creation and destruction; tests for the cookie parser and classifier. No third-party SDK. The main recurring cost is watching the login URL patterns.

### 8.3 Browser-session reuse (extensions)

The extension model is the cleanest security boundary found: the extension never holds the session cookie. Its limits are informative for Android. kept documents that `/api/graphql` rejected requests from the extension's own origin, so queries run from a content script in an instagram.com tab (`igapi.js` 166–170). The Android analogue is running `fetch` from an instagram.com document in the WebView rather than from native code.

### 8.4 Session-file import and export

- IL pickles the cookie dictionary and restores it together with `X-CSRFToken` (`instaloadercontext.py` 246–272). `is_logged_in` is `bool(self.username)` (161–164), and `load_session` sets the username from its argument (264), so the flag alone proves nothing. The CLI compensates by calling `test_login()` and re-authenticating when the resolved username differs from the requested one (`__main__.py` 121–128, 176).
- IL issue #2809 (open) is titled as a local code-execution risk from loading a pickle session file from a predictable shared temp path. Title only; the point for design is to never deserialise sessions with a code-executing format.
- IGR `login_by_sessionid` derives the user id from the digits at the start of the `sessionid` value, then confirms with a user-info request (`auth.py` 702–739).
- GDL treats the presence of a `sessionid` cookie as sufficient to proceed (216–218) and learns otherwise from the first redirect.

On Android, manual cookie import is a legitimate fallback for users whose device cannot complete the embedded login (CW offers it). It carries the highest handling risk, since users paste secrets, and must go through the same validation path.

### 8.5 Username/password with two-factor (web endpoint)

IL posts to `/api/v1/web/accounts/login/ajax/`, handles `two_factor_required` with a second POST, and converts `checkpoint_url` into an instruction to open a browser (`instaloadercontext.py` 303–413). Evidence against relying on it: IL's own CLI warns "There have been reports of 2FA currently not working. Consider importing session cookies from your browser" (`__main__.py` 180–184); PR #2672's description says the web login "no longer returns a `sessionid` cookie" (documented claim); GDL removed password login outright. **Do not build this.** It also puts the user's password in the app's hands.

### 8.6 Mobile private-API authentication

IGR's settings object shows the state such a client must fabricate and persist: seven generated identifiers (phone, device, advertising, Android device id and others), device model and OS settings, app version and a matching `bloks_versioning_id`, user agent, locale, timezone, authorization data and cookies (`auth.py` 1088–1147).

2026 tracker titles (retrieved through the GitHub API) show what maintaining that costs:

| Issue | Title (abridged) |
|---|---|
| #2971, open | Login fails with "Your version of Instagram is out of date" on 3.2.19 |
| #2979, open | Fresh login sessions get `login_required` minutes after the first action |
| #2920 | A pre-login endpoint "now returns 404, login fails … before the password is sent" |
| #2890 | Login succeeds but the post-login tray request "hits challenge_required, session is discarded — endless…" |
| #2874 | `challenge_required` triggers automatic challenge resolution: "extra /challenge/ requests, stdin prompt headless" |
| #2852 | Fresh login fails with HTTP 429 |
| #2751 | "Login is broken despite .login() returning True" |

The library's README recommends a hosted commercial provider "than maintaining accounts, proxies, and challenge handling yourself". For a consumer Android app this method has the highest authentication complexity, requires handling the password, and presents a synthetic device to the service. **Rejected** (§13).

### 8.7 Common failure modes, with source evidence and the fix

| Failure mode | Where it is visible | Root cause | Design rule |
|---|---|---|---|
| **Login succeeds in the browser; API requests then fail** | IGR #2890 and #2751; IL PR #2771 (cookie-only requests to the mobile host returned `{"reels": {}, "status": "ok"}` until a bearer token was sent, so success depended on request order) | The API client is a different context from the one that logged in: different host family, headers, tokens | Run discovery in the login context. If a second client exists, prove it with the identity probe before using it |
| **Verification starts while the browser is navigating** | BAR `Login.kt` 28–38 decides in `onPageFinished` using a `ready` flag set by an earlier page | `onPageFinished` fires on intermediate redirects and not on single-page navigation | Candidate detection on both callbacks, host check, intermediate-URL classification, a compare-and-set guard |
| **A temporary failure permanently blocks later verification** | BAR `MorePreferencesFragment.java` 315–329: the cookie is saved, then the user-info call fails, the callback logs and returns; no account row, no retry | Persist-then-verify with no failure state | Verify before activating; on a transient failure keep the prior state and clear the in-progress flag (CW coordinator 118–144; session provider 303–325) |
| **Authentication saved, but content requests use a guest client** | IL `get_page_data` always uses the anonymous session (863) and `_raise_if_login_redirect` then reports "You've been logged out" when a session is loaded (473–476); test-verified. IGR keeps separate public and private sessions and needs `inject_sessionid_to_public()` (`user.py` 75–81) | Two clients, implicit selection | One explicit `Transport` per request with a declared auth mode; error text names the mode used |
| **Stories work while highlights fail** | IL PR #2672: highlight query hashes returned "400 Incorrect Query" while other paths worked. IGR: stories have a web path, highlights do not | Different operations rotate and break independently | Independent operations, independent health state, independent UI state per section |
| **An API refusal is shown as "no stories"** | HOA 61, 107–110; KEPT 389; IGR 247; BAR `StoriesRepository.kt` 52. Guest probe: 200 + HTML | Emptiness inferred from absence | Emptiness only from a validated, authenticated response; everything else is a named error |
| **A challenge or limit causes repeated automated requests** | IGR `private.py` 752–764: on a challenge, attempt resolution, then re-send (#2874). SMD stops iterating ids on a 429, but its REST fallback then sends one more request (test N36). gallery-dl re-sends the same cursor without limit when the server repeats it (N9) | Retry logic that does not distinguish restriction signals | `feedback_required`, challenge, checkpoint, login-required, 429: stop the whole operation, no automatic retry, surface to the user (IL 494–506; SMD 225–236) |
| **A cached response hides a broken path** | BAR `RetrofitFactory.kt` 20–28 installs a 10 MB HTTP cache on the API client. GDL caches query ids for a day (1193–1194). IGH persists username → id | Stale success masks a live failure | No HTTP cache on API transport; every cache entry carries viewer id, fetch time and source; health checks bypass caches |
| **Cookie present ≠ logged in** | ININ `LoginActivity.java` 94–102 saves and sets "logged in" when three cookies exist; GDL 216–218 | Presence is not validity | Presence only produces a *candidate* |
| **Order-dependent cookie parsing** | BAR `CookieUtils.kt` 69–75 uses the pattern `name=(.+?);`, which returns nothing for the last cookie in the header; `Login.kt` 31 requires the substring `"; ds_user_id="`, which fails when that cookie is first. The two expressions were re-typed and run in Java (§10.4) | String matching on a cookie header | Split on `;`, trim, split at the first `=`, look up by name |
| **Wrong account's session used** | No inspected Android app checks | No binding between cached content and the session owner | Store the verified viewer id; compare with the cookie's user id before each batch; purge viewer-scoped caches on change |
| **Shared or embedded sessions** | ININ `HomeFragment.java` 243–262 falls back to one of four hardcoded cookie strings when the user is not logged in | Using other people's sessions | Never. Out of scope for a legitimate product |
| **Secrets in logs** | ININ `RestClient.java` 34–35 enables body-level HTTP logging. CW masks sensitive query parameters and has a redaction test | Default logging | Redaction by construction (§11.13) |

### 8.8 Security, privacy, maintenance and account-risk trade-offs

| Method | Password exposure | Secret at rest | Maintenance burden | Account-risk considerations |
|---|---|---|---|---|
| WebView login, in-WebView requests | None | WebView cookie store only | Login URL patterns; page-runtime lookups | Requests originate from the real browser context at human-initiated volume. Risk is not zero: automated access can still be restricted |
| WebView login, native replay | None | Exported cookies (encrypted) | Tokens, query ids, headers, cookie sync | A second client fingerprint uses the same session |
| Cookie import | None in app; the user handles a secret | Imported cookies | Same as native replay | Same, plus user handling errors |
| Web password login | App sees the password | Cookies | High; reported broken | Scripted logins draw checkpoints: IL tracker reports (#2728, #2569) and instagram4j's `checkpoints.md` both describe it |
| Mobile private-API | App sees the password | Tokens + fabricated device identity | Very high | Presents a synthetic device; tracker shows frequent challenges and forced logouts |

No source supports a claim that any method is free of risk or certain to cause a ban. What the evidence does show is that restriction responses are real and current (`feedback_required` in IL #2810; 429 in IGR #2852), and that the more careful tools pace requests and stop on restriction signals, though not in every code path (tests N9 and N36).

**Authorization boundary.** A private account's stories and highlights are available only to a session that follows it. The design must report "private; follow required" and stop. Nothing in this report describes, or should be read as supporting, circumvention of that boundary, of challenges, or of rate limits. Automated collection may also conflict with Instagram's terms of use and with app-store policies; that is a legal and product decision for the team to take with counsel before release.

---

## 9. Claude skills and agent-resource findings

**Bottom line:** no skill was found that discovers or downloads stories or highlights from a profile. One community skill downloads posts and explicitly excludes stories and highlights. The useful resources are adjacent: browser automation, Android device debugging, APK reverse engineering, and disciplined debugging and verification.

All repositories below were cloned and their skill files read. **None was installed or executed.**

### 9.1 Instagram-specific skills

| Resource | Type | Verified content | Relevance | Concerns |
|---|---|---|---|---|
| [CripterHack/ig-downloader-skill](https://github.com/CripterHack/ig-downloader-skill) @ `2462abe` | Community, GPL-2.0 per its `SKILL.md` | `SKILL.md` + `instagram_downloader.py`. Uses instagrapi `login_by_sessionid`, an Apify dataset fallback, and a Playwright setup wizard that writes `sessionid` to a config file. Its README answers "Can I download stories / highlights?" with "No. This tool downloads profile posts and reels only." Its `SKILL.md` records that password login returned 404 from 2026-07-07 | **No extraction capability for this feature.** Confirms the direction: cookie-based sessions, password login broken | Stores `sessionid` in a plain config file; one mode sends work to a third-party service |
| [mohitagw15856/pm-claude-skills](https://github.com/mohitagw15856/pm-claude-skills) `instagram-post-downloader` @ `e987bc0` | Community | A single `SKILL.md`, no scripts: fetches post images from the CDN by post URL after the user allowlists `*.cdninstagram.com` | None for stories or highlights | Instruction-only |
| [moboutrig/instagram-claude-skill](https://github.com/moboutrig/instagram-claude-skill) @ `9e6797f` | Community | Uses Meta's official Graph API for Business accounts: publishing, insights, messages | **Not applicable**: manages the user's own business account; cannot read another profile's stories or highlights | Needs a Graph API token |
| "Instagram Automation" in [ComposioHQ/awesome-claude-skills](https://github.com/ComposioHQ/awesome-claude-skills) @ `be2a406` | Community catalogue | The README links to `./instagram-automation/`, which **does not exist** in the repository at that commit | None | Dead catalogue entry |
| Other catalogue entries in [VoltAgent/awesome-agent-skills](https://github.com/VoltAgent/awesome-agent-skills) @ `80e3aae` | Community catalogue | The Instagram entries are publishing and marketing skills | None | Not inspected beyond the listing |

### 9.2 Adjacent skills that would help the investigation or the build

| Resource | Type / license | What was inspected | Contribution | Prerequisites and security |
|---|---|---|---|---|
| [anthropics/skills](https://github.com/anthropics/skills) `webapp-testing` @ `c82f95b` | **Official**, Apache-2.0 | `SKILL.md`, `scripts/with_server.py` (105 lines; starts servers with `subprocess.Popen(shell=True)`) | A Playwright recipe for local web apps; could drive a local mock of the GraphQL contract. Not built for authenticated third-party sites | Python + Playwright. Shell execution of supplied commands. Its instruction to run the script before reading it should not be followed for unknown scripts |
| [anthropics/skills](https://github.com/anthropics/skills) `skill-creator`, `mcp-builder` | **Official**, Apache-2.0 | Directory presence only; contents not read | Could package the team's own validation harness as a skill later | Not assessed |
| [obra/superpowers](https://github.com/obra/superpowers) `systematic-debugging`, `verification-before-completion` @ `522986d` | Community, MIT | `SKILL.md` files. Instruction-only apart from one shell helper for locating test pollution | Process discipline matching this problem: root cause before fixes, evidence before any success claim. Directly counters the "it built, so it works" errors in §4.3 | None; text guidance |
| [lackeyjb/playwright-skill](https://github.com/lackeyjb/playwright-skill) @ `dd47a6a` | Community, MIT | `SKILL.md`, `run.js` (96 lines; executes supplied JavaScript in Node with Playwright preloaded) | General browser automation; documents connecting to an existing Chrome over CDP and warns that doing so "has the user's access" | Node 20+; its `SKILL.md` says first setup downloads Playwright and Chromium. Executes arbitrary code; attaching to a logged-in browser exposes that session to the agent |
| [SimoneAvogadro/android-reverse-engineering-skill](https://github.com/SimoneAvogadro/android-reverse-engineering-skill) @ `83b7175` | Community, Apache-2.0 | `SKILL.md`, script list (`decompile.sh`, `find-api-calls.sh`, `install-dep.sh` using brew/apt and possibly sudo) | Finds Retrofit and OkHttp endpoints in a decompiled APK; useful for auditing a closed "story saver" app for third-party backends | Java, jadx. Installs software; decompiling apps has licence implications |
| [amit-nayar/android-adb-skill](https://github.com/amit-nayar/android-adb-skill) @ `70f9576` | Community, MIT | `skills/android-debug/SKILL.md` and nine sibling skills wrapping a local `android-adb` CLI | Screenshots, UI inspection and logcat collection on a test device during E1 and regression runs. No WebView-specific guidance found | adb and a device; full device control |
| [rcosteira79/android-skills](https://github.com/rcosteira79/android-skills) @ `fa39ae2` | Community, MIT | Skill list: Retrofit, data layer, coroutines, flows, DataStore, testing, debugging | Implementation guidance for the Kotlin layers in §11 | Text guidance |

Three further resources were confirmed to exist only: Chrome DevTools MCP (`ChromeDevTools/chrome-devtools-mcp`), Playwright MCP (`microsoft/playwright-mcp`) and `mobile-next/mobile-mcp`. They are MCP servers rather than skills; none was inspected. The first would be the natural tool for capturing request contracts during the experiments in §14, with the same caveat that an agent attached to a logged-in browser has that account's access.

### 9.3 Distinction to keep

Every resource in §9.2 is **research or engineering assistance**. None contains Instagram extraction logic, query ids or session handling. Using any of them against a logged-in session hands that session to an automated agent; the experiments in §14 should run with a dedicated test account.

---

## 10. Validation results and reproducible test matrix

**Summary.** 354 offline checks were run and are delivered in `test-artifacts/`. None contacts the live service. None ran on Android. The only live observations are the four unauthenticated probes of §10.1.

| Layer | What ran | Count | Establishes | Does not establish |
|---|---|---|---|---|
| Live, unauthenticated | Four guest requests | 4 | How this network's guest requests were answered on 2026-12-13 | Anything about signed-in behaviour |
| Upstream code, synthetic input | Real functions of seven projects at pinned commits, transport stubbed | 67 | What those tools do with a response of a given shape | That the service returns that shape |
| Third-party recorded fixture | One project's own replay test | 1 | The shape that project recorded on 2026-09-05 | Today's shape; fidelity of its sanitisation |
| Re-typed upstream logic | Two expressions quoted from a Kotlin app, run in Java | 1 | Behaviour of those expressions | Behaviour of the app as a whole |
| Reference model | Code written for this handoff | 285 | That the recommended rules are consistent and implementable | That the rules match the live service |
| Android | n/a | 0 | n/a | n/a |
| Live, authenticated | n/a | 0 | n/a | n/a |

### 10.1 Live tests (unauthenticated only)

Environment: Linux sandbox, datacenter network address, curl and Python `requests` 2.34.2, 2026-12-13. Authentication: none. Data: live. Probing stopped after four requests.

| ID | What was tested | Observed | Establishes | Does not establish |
|---|---|---|---|---|
| L1 | `GET https://www.instagram.com/instagram/` with browser navigation headers, no cookies | **302** to `/accounts/login/?next=…` | From this network, a guest cannot load a public profile page | Behaviour from residential or mobile networks |
| L2 | instaloader 4.16.1 `Profile.from_username(ctx, "instagram")`, not logged in | `LoginRequiredException: Redirected to login page. Use --login or --load-cookies.` | The tool's guest resolution path fails here and reports it accurately | Logged-in behaviour |
| L3 | `GET /api/v1/users/web_profile_info/?username=instagram` with the web app id header, no cookies | **404**, `text/html`, "Page Not Found" | The endpoint does not serve guests from this network; consistent with two maintainers' comments | Authenticated behaviour (documented claims disagree) |
| L4 | `GET /api/v1/feed/reels_media/?reel_ids=<a numeric id>`, no cookies. The id was taken from memory as that of a well-known public account and was not verified; the result does not depend on it | **200**, `text/html`, a ~620 KB application page | An unauthenticated request for stories can return *success status with a non-JSON body* | The authenticated response |

### 10.2 The delivered test artifacts

The harness of the first pass was kept in a temporary directory and was **lost when the research sandbox was reset**. It was never delivered. In this pass it was reconstructed from the session record, re-run against the same pinned commits, extended, and written to `test-artifacts/` (also packed as `test-artifacts.zip`).

| Content | Location |
|---|---|
| What each test exercises, stubs and validates | `README.md`, `results/TEST_CATALOG.md`, `results/test_catalog.json` |
| Upstream repositories and commits | `upstream-pins.tsv`; cloned by `scripts/fetch_upstreams.sh` (no upstream code is shipped) |
| Dependency versions | `requirements.lock.txt`; `results/summary.json` records Python, Node, Java and package versions |
| Test source | `upstream_tests/`, `contract_tests/`, `bridge/` |
| Synthetic fixtures | `fixtures/` (JSON, language-neutral: input and expected outcome) |
| Reference model | `refmodel/` (Python standard library only) and `bridge/gateway_bridge.js` |
| Machine-readable results | `results/junit-*.xml`, `results/summary.json` |
| Supplied, not executed | `android-e1-probe/` |

Commands: `pip install -r requirements.lock.txt`, `scripts/fetch_upstreams.sh`, `scripts/run_all.sh`. The run was repeated from a clean virtual environment and a fresh clone of every pin; all 354 checks passed. Environment: Python 3.11.2, pytest 9.2.0, requests 2.34.2, pydantic 2.14.4, Node 22.23.5, OpenJDK 17.0.21.

Test ids: `C…`, `J1` and `R1` are reconstructions of first-pass tests; `N…` and `B…` are new. The first pass's 28 tests correspond to 29 here because one was split.

### 10.3 Tests that execute upstream code (67)

In every row the function under test is the project's own implementation at the pinned commit. Only the transport is stubbed. "Validates" says what kind of behaviour the assertion concerns; none validates a request contract.

| Ids | Project and function | Stubbed | Validates | Establishes |
|---|---|---|---|---|
| C1–C3 | instagrapi `extract_story_v1`, `extract_highlight_v1` | none | Parsing | Largest rendition chosen by area; a tray entry carries no items |
| C4–C7 | instagrapi `user_stories_v1`, `user_stories_web`, `highlight_info_v1` | `private_request`, `graphql_request` | Orchestration | Null reel returned as empty; malformed shapes raise; missing reel raises; item order kept |
| N1–N2 | instagrapi `media_pk`, `media_pk_from_code` | none | Parsing | `<pk>_<owner>` → pk; shortcode → pk |
| C8–C12 | instaloader `InstaloaderContext.get_json` | HTTP session | Classification | `feedback_required` aborts after one request; other 400s stop; 429 is retried; login redirect recognised; HTML at 200 becomes a generic connection error |
| C13–C15 | instaloader `get_highlights`, `get_stories`, `StoryItem.url` | `graphql_query` | Orchestration, parsing | One unpaginated legacy request; null is an error; empty and refused are not separated; fallback rendition rule |
| C16 | instaloader `Profile.from_username` | `get_anonymous_session` | Orchestration | A logged-in context resolves names with a guest session and reports "logged out" |
| N3–N6 | instaloader `NodeIterator`, `doc_id` mode | `doc_id_graphql_query` | Orchestration | Continuation variables; silent stop on an empty or repeated page; no de-duplication |
| C17, N11, N13, N14 | gallery-dl (Codeberg) URL patterns, `InstagramStoriesExtractor.__init__` | none | Routing | Story, highlight, tray, encoded share form and post routing; share tokens are not validated |
| C18a–b | gallery-dl `_load_graphql` | none | Classification | Guard prefix stripped; HTML and error payloads abort |
| C19, C20a–b, N8 | gallery-dl `_extract_opname_info`, `_prepare_graphql` | `cache`, `request` | Orchestration | Id and provider names found in a bundle; a missing operation raises `KeyError`; built-in id is the fallback; provider flags are filled in |
| N7 | gallery-dl `_user_by_id_impl` | `_call_graphql` | Classification | An operation-discovery failure surfaces as "user not found" |
| C21, N9, N10 | gallery-dl `reels_media` → `_pagination_graphql` | `_prepare_graphql`, `request` | Orchestration | Cursor followed; a repeated cursor is re-sent without limit; duplicates not merged |
| N12 | gallery-dl `InstagramStoriesExtractor.posts` | `reels_media` | Orchestration | A requested item narrows the result to one item; an absent item raises |
| C22–C23 | gallery-dl `_parse_post` | none | Parsing | Title and cover kept; an item without renditions is skipped |
| N15–N17 | gallery-dl (GitHub copy) patterns, `InstagramRestAPI` | `_call` | Routing, orchestration | Same routing; REST endpoints; JSON without `reels_media` reported as "auth required" |
| C24–C25, N18–N19 | yt-dlp `InstagramStoryIE._real_extract`, `_VALID_URL` | `_download_webpage`, `_download_json` | Orchestration, routing | Photos dropped; empty reel reported as a login problem; the `/s/` form matches no extractor; `img_index` not represented |
| N20–N26 | kept `src/pageids.js`, `src/queryvars.js` | Page module loader, message channel | Orchestration | Runtime id lookup works only for a loaded module; absence is silent; merge rules for provider variables |
| N27–N30 | Instagram-Saver `parseInstagramUrl` | none | Routing | `img_index` is 1-based; `story_media_id` is `<pk>_<owner>`; the `/s/` form is unsupported there |
| N31–N38 | social-media-downloader `injected.js` through the project's own vm harness | `fetch`, `document`, `require` | Orchestration, classification | Id from the module registry when loaded, else built-in; rejected ids fall through a list; empty and failure are distinguished; one more request is sent after a 429 |

One test, C19, runs two regular expressions copied verbatim from gallery-dl rather than calling the function; C20a covers the function itself.

### 10.4 Third-party recorded fixture and re-typed logic

| Id | What | Environment | Data | Result | Establishes | Does not establish |
|---|---|---|---|---|---|---|
| R1 | `runInstagramHighlightsTests()` from social-media-downloader @ `c67131e`, unchanged | Node 22.23.5 (the project uses bun) | The project's own sanitised capture, `capturedAt: 2026-09-05` | Passed | Per that capture: tray at `data.highlights` with `edges` and `page_info`; items at `data.xdt_api__v1__feed__reels_media__connection` with `edges[].node.{id,title,items}` and reel-id cursors; item keys `id`, `media_type`, `taken_at`, `image_versions2`, `video_versions` | Fidelity of the sanitisation; today's shape |
| J1 | Two expressions quoted from BarInsta @ `32fe0ed`, re-typed in Java | OpenJDK 17 | Synthetic cookie header in three orders | The last cookie in the header is never found; the login guard is false when `ds_user_id` is first | Behaviour of those expressions | **An approximation**: the Kotlin sources were not executed |

### 10.5 Tests of the reference model (285)

The reference model (`refmodel/`, `bridge/gateway_bridge.js`) is code written for this handoff. It is an executable specification of §11, not the product and not upstream code. Its fixtures are JSON files that a Kotlin implementation can consume unchanged.

| Test file | Fixture | Tests | Validates | Covers |
|---|---|---|---|---|
| `test_links.py` | `links/cases.json` (48 inputs), `links/selection.json` | 64 | Routing | §6.7 in full: both shared-link forms, strict token decoding, selection hints, tracking-parameter removal, hosts and reserved paths |
| `test_classifier.py` | `classifier/cases.json` (29) | 31 | Classification | §11.11 |
| `test_profile.py` | `profile/cases.json` (20) | 21 | Orchestration | §7.5 profile resolution |
| `test_stories.py` | `stories/cases.json` (22) | 23 | Orchestration | §7.5 active stories |
| `test_highlight_tray.py` | `tray/cases.json` (23 + resume) | 25 | Orchestration | §7.5 collections |
| `test_highlight_items.py` | `items/cases.json` (18 + retry) | 20 | Orchestration | §7.5 items |
| `test_shared_failures.py` | `shared_failures/cases.json` | 60 | Classification | Twelve failure responses on every operation |
| `test_opdisc.py` | `opdisc/*.json` | 9 | Orchestration | §11.3 operation resolver |
| `test_downloads.py` | built in the test | 14 | State machine | §11.9 download recovery |
| `test_fixture_hygiene.py` | the directory itself | 3 | n/a | No real media host, no credential pattern, fixtures marked synthetic |
| `bridge/gateway_bridge.test.mjs` | built in the test | 15 | Orchestration | §11.3 runtime lookup and the bridge surface, in Node with a stubbed page |

Writing the tests exposed one defect in the model itself: `/share/p/<code>/` was first routed as a post. The fixture caught it and the router was corrected. That is the purpose of an executable specification.

### 10.6 Supplied but not executed

| Artifact | Why not executed | What running it would establish |
|---|---|---|
| `android-e1-probe/GatewayProbeActivity.kt` | No Android toolchain, device or test account was available. **Not compiled** | Experiment E1 (§14): login in an unmodified WebView; presence of the module loader, tokens and operation ids; one identity probe and one reel query from the bridge; the same with the WebView detached |
| The live rows of the test matrix in §10.7 | Need an authorized test account | Live behaviour |

### 10.7 Validation plan for an engineer with an authorized test account

**Setup**

1. Create a dedicated test account. Create or obtain consent for target accounts covering the matrix below. Never use a personal or production account.
2. Log in on a physical Android device in the app's WebView build, or in desktop Chrome for contract capture.
3. Capture each operation once with browser developer tools and save: operation name, variable names, response key paths, status, content type. **Do not save cookies, tokens, or signed media URLs.** Replace ids and URLs before committing fixtures.
4. Pace manually. Stop at the first 429, `feedback_required`, challenge or checkpoint and record it; do not retry to "see if it clears".

**Test matrix**

| # | Scenario | Arrange | Expected observable | Must not happen |
|---|---|---|---|---|
| M1 | Public account with active stories | Target posts one photo and one video story | Both items listed with previews; both download; types correct | Photo missing; video saved as thumbnail |
| M2 | Public account with highlights | Three highlights, different covers | Three collections with correct titles and covers; items enumerate | A collection missing; cover mismatch |
| M3 | Account with both | M1 + M2 | Stories and highlights load independently | One section's failure blanks the other |
| M4 | Account with neither | New public account | "No active stories" and "No highlights", each from a well-formed response | An error state; a spinner that never ends |
| M5 | Private account, followed by the tester | Follow accepted | Same as M3 | "Private" shown |
| M6 | Private account, not followed | No follow | "This account is private" before any content request | "No stories"; repeated requests |
| M7 | Story removed after listing | Delete the story after the list loads, then download | Item marked unavailable; rest of the batch continues | Batch aborts; silent success with a zero-byte file |
| M8 | Story expires after listing | List at 23 h 55 min, download later | Marked expired; no retry loop | Endless retry |
| M9 | Expired session | Log out elsewhere, or clear `sessionid` in the WebView | "Sign in again"; no content requests after detection | "No stories"; cached content shown as current |
| M10 | Challenge during use | If one appears naturally; do not provoke one | Operation stops; user routed to the WebView | Automatic re-sending |
| M11 | Rate limit | If one appears naturally | Operation stops; cool-down shown; queue paused | Background retries |
| M12 | Many highlight collections | A consenting account with more than 100 | All listed across continuation | Truncation at the first page |
| M13 | Large collection | A highlight with 100 items | All 100 listed, or an explicit partial marker | Silent truncation |
| M14 | Same story in two highlights | Add one story to two highlights | Appears in both collections; one stored file | Missing from one collection |
| M15 | Missing fields | Fixture with an item lacking `image_versions2`, and a tray node lacking `cover_media` | Item flagged unavailable; cover placeholder | Crash; whole collection dropped |
| M16 | Partial failure | Fixture: second of three reel batches fails | Result marked partial with loaded items shown and a retry affordance | Shown as complete; shown as empty |
| M17 | Renamed account | Rename a target after it was cached | Resolved by stored id; username updated | Another account's content shown |
| M18 | Username reassigned | Cache maps the name to an old id; the name now belongs to another id | Owner check fails; re-resolve; cache corrected | Old account's content shown under the new name |
| M19 | Account switch | Log in as a second test account | Viewer-scoped caches purged; relationship-dependent results recomputed | First account's private results visible |
| M20 | Rejected media URL | Hold a listed URL past its lifetime, then download | One re-resolution, then success or "expired" | Permanent failure without re-resolution |
| M21 | Process death mid-batch | Kill the app during "download all" | Batch resumes; no duplicates; partial files discarded or resumed | Restart from zero; corrupt files |
| M22 | HTML at 200 | Fixture: status 200, `text/html` | Classified as "sign-in required" | "No stories" |

M15, M16, M18 and M22 need no account. Equivalent cases are already in `test-artifacts/fixtures/` (§10.5) and belong in the Kotlin unit-test suite from the first day.

---

## 11. Recommended Android architecture

### 11.1 Decision and its evidence status

**Build a web-session client in two layers. The core layer is decided and can be built now. The transport layer has a preferred candidate that is not yet proven on Android, and a planned alternative.**

```
+---------------- UI (Compose) -----------------+
| ProfileScreen  StoriesSection  HighlightsGrid |
| HighlightScreen  Downloads  SessionBanner     |
+---------------------+-------------------------+
                      | StateFlow<SectionState>
+---------------------v-------------------------+        CORE (decided; specified by fixtures)
| InputRouter   ProfileRepository               |
| StoryRepository   HighlightRepository         |
| ResponseClassifier   Parsers                  |
| OperationResolver   DownloadQueue             |
+-----+------------------------------+----------+
      | Gateway (interface)          | MediaResolver
+-----v--------------------------+   |      +----------------------------+
| TRANSPORT (to be validated)    |   +----->| DownloadQueue (WorkManager)|
|  A. WebViewGateway  (E1)       |          |  CdnClient: OkHttp, NO     |
|  B. NativeReplayGateway        |          |  cookie jar, no IG headers |
+-----+--------------------------+          +----------------------------+
      |
+-----v--------------------------+   +----------------------------+
| LoginWebView + SessionManager  |   | Room: accounts, collections|
|  candidate -> verify -> ACTIVE |   | membership, tasks, checkpts|
+--------------------------------+   +----------------------------+
```

| Part | Decision | Evidence class | What is not proven |
|---|---|---|---|
| Core: routing, identity checks, classifier, parsers, pagination rules, operation resolver, queue | **Decided.** Implement against the `Gateway` interface and the fixtures | S + F. The rules come from upstream behaviour and its defects; each has a passing test | That each fixture shape matches today's service (E2–E4, E10) |
| Login on the official site in a WebView, identity probe before activation | **Decided as design** | S: one Android reference and several counter-examples (§8) | Never executed here. Whether the login page accepts an unmodified WebView (E1a) |
| Transport A: discovery inside the signed-in WebView | **Preferred candidate; validate first** | S + R for browser extensions. F for a reference bridge in Node | Everything specific to Android (E1a–E1c). See §11.3 and §11.4 |
| Transport B: native web-protocol replay with a verified session | **Planned alternative** behind the same interface | S + F + R for Python clients | Never executed on Android. Cookie export and synchronisation costs (§11.4) |
| Cookie-less CDN client and persisted download queue | **Decided** | S + F | Media URL lifetime (E5) |

**Why A is preferred, and why that preference is conditional.** In a browser context the session cookie need not leave the cookie store, and request tokens and current operation ids can be read from the page. Out-of-browser clients must scrape both from HTML and script bundles; that scraping is where gallery-dl broke repeatedly in 2026 (gh#9829, #9834, #9839, #9905) and where one failure surfaced as "user not found" (test N7). Those are observations about desktop browsers and a Python client. **No evidence was gathered inside an Android WebView.** If E1 shows that the page served to a WebView has no module loader, or that requests from the page context are refused, A loses its advantage and B becomes the transport (decision table in §11.4).

**What is not selected.** Mobile private-API emulation and third-party extraction services (§13). Embedding an existing Python tool is evaluated in §11.15; it is a possible implementation of B, not a rejected idea.

### 11.2 Session ownership and the guest/authenticated boundary

| Client | Owns | May call | Must never |
|---|---|---|---|
| `LoginWebView` | The interactive login | instagram.com pages | Expose a JavaScript bridge |
| `WebViewGateway` | Authenticated discovery | Same-origin GraphQL and the identity probe | Navigate off instagram.com; return cookies or tokens to Kotlin; accept script from Kotlin other than the fixed bridge |
| `CdnClient` | Media bytes | CDN hosts taken from parsed responses | Carry Instagram cookies, CSRF, or app-id headers |
| (none) | Guest discovery | Nothing | Exist implicitly |

**There is no guest discovery client.** The evidence (§6, §10.1) is that the required operations need a logged-in session. When no ACTIVE session exists, the repository returns `SignInRequired` without making a request. This removes by construction the "saved session but guest client" defect.

CDN downloads without cookies are source-verified practice: instaloader downloads media with an anonymous session (883–900); gallery-dl sends only a generic user agent for video files (GDL-GH 87).

### 11.3 Runtime operation and token discovery

A discovery request needs three things that the client does not control: the numeric **id** of a persisted operation, the set of **provider variables** that operation currently expects, and the page's **request tokens**. This section specifies where each can come from, what was actually observed, and what the client does when a source is missing.

#### 11.3.1 Sources and what is known about each

| Source | Structure inspected | Observed in | Must the operation already be loaded? | Cost | When the operation is absent |
|---|---|---|---|---|---|
| Page module registry, id module | `require("<Operation>_instagramRelayOperation")` returns the id as a string | social-media-downloader `injected.js` 35–50 (extension, page world; tests N31, N32) | **Yes.** The loader only knows modules the page has defined | None | Returns nothing; the tool uses its built-in id |
| Page module registry, query module | `require("<Operation>.graphql").params` → `id`, and `providedVariables` as `{name: {get()}}` | kept `pageids.js` 10–31 (extension, page world; tests N20–N25) | **Yes.** Source comment: "this page hasn't loaded that query" | None | The name is missing from the reply; no error |
| Script bundles | Every `static.cdninstagram.com/rsrc.php/*.js` linked from a fetched page is downloaded and searched for `__d("<Operation>_instagramRelayOperation",[],(function(…)…exports="<id>"` and for the dependency list of `__d("<Operation>.graphql" \| "$Parameters",[…])` | gallery-dl 1163–1196 (Python client; tests C19, C20a) | No, but the bundle must be **linked from the fetched page** | One static download per linked bundle | `KeyError` (C20b); in the field it surfaced as "user not found" (gh#9905; N7) |
| Last id that worked | Extension storage | kept `bridge.js` 142–150, 187 | No | None | n/a |
| Built-in table | Constants in source | Every tool | No | None | A stale id is rejected by the server |

#### 11.3.2 What the sources say about surfaces and loading

- **kept does not navigate.** It runs queries through whichever instagram.com tab is open (`background.js` 60–64) and reads ids from that page. Its source advises refreshing ids by hand by "open a profile on instagram.com".
- **gallery-dl fetches the target profile page** (or the home page) and scans the bundles that page links (1212–1223).
- **The set of linked bundles depends on the session.** The gallery-dl maintainer: profile-query information "is only present when passing authenticated cookies" (gh#9905).
- **Bundles move.** gh#9905 reports that the profile operation was no longer in any bundle the profile page links directly, so the scan found nothing.

Conclusions that follow, and their limits:

1. An operation is in the module registry only after the surface that uses it has loaded its code. Which surface loads the story and highlight operations was **not determined** by any source read here.
2. Bundle scanning can miss lazily loaded code. It is a fallback, not a guarantee.
3. **None of this was observed in an Android WebView.** The Android API reference says `evaluateJavascript` "evaluates JavaScript in the context of the currently displayed page" and must be called on the UI thread, so page-level access is plausible. Whether the page Instagram serves to a WebView's mobile user agent uses the same loader, module names and operations as the desktop pages the extensions ran on is unknown (E1b, E2).
4. The client must not open the story viewer in order to make modules load. The viewer plays the story and sends its own "seen" requests; that is a side effect on the target account's view list, not a discovery step.

Design consequence: the gateway's host page is the **target profile page**. It is needed anyway to read the profile id (§6.1). Whatever the registry holds on that page is used; nothing is navigated for the sake of discovery.

#### 11.3.3 Tokens

| Token | Sources seen | Handling in the design |
|---|---|---|
| `fb_dtsg` | Registry module `DTSGInitialData` (social-media-downloader 94–103); regex on page HTML (kept `bridge.js` 84–99; instaloader 637–657); the `__eqmc` script element (gallery-dl 1140–1161) | Read in the page by the bridge at request time. Never returned to native code |
| `lsd` | Registry module `LSD`; same HTML sources | Same |
| CSRF | The `csrftoken` cookie, readable by page script (social-media-downloader 83–92) | Read in the page; sent as a header |
| Stale token | kept: "A rejected (expired) token gets the HTML app shell back: refetch it once" (`bridge.js` 262–273) | HTML at 200 is classified `HTML_SHELL`: reload the host page once, retry once, then run the identity probe. Probe fails → sign-in required. Probe passes → `SERVICE_CHANGED` for that operation |

#### 11.3.4 Provider variables

- kept merges them by rule: the caller's value wins, flags the page no longer declares are dropped, flags the page added take the page's value, non-flag variables are untouched (`queryvars.js` 15–25; test N26, shared fixture `opdisc/merge_variables_cases.json`).
- gallery-dl sets every discovered provider flag to `true`, except one crawler flag set to `false` (1224–1228; test N8).
- A missing required flag is rejected by the server with `missing_required_variable_value` (gh#9905), which the classifier reports as `QUERY_REJECTED`.

The design uses kept's merge rule when the page supplies the set, and the built-in defaults otherwise.

#### 11.3.5 Resolution algorithm

Implemented and tested in `refmodel/opdisc.py`; the runtime tier in `bridge/gateway_bridge.js`.

```
resolve(name):                                   // ordered candidate ids for one operation
  1. session-good[name]                          // already succeeded in this app session
  2. bridge.lookupOperation(name)                // page module registry; null if that module is not loaded
  3. store[name]                                 // last id that succeeded in an earlier session (persisted)
  4. bundle-cache[name]                          // only if a scan already ran this session
  5. builtin[name]                               // shipped with the app
  -> drop malformed entries (id must be 6-25 digits) and ids already rejected this session

execute(name, variables):
  loop over resolve(name):
      response <- gateway.send(id, mergeVariables(variables, candidate.provided))
      kind     <- classify(response)
      OK                          -> session-good[name] = candidate; store[name] = candidate; return data
      QUERY_REJECTED | ENDPOINT_GONE
                                  -> invalidate(name, id); try the next candidate
      anything else               -> return kind            // session, challenge, restriction, rate limit,
                                                            // network: never answered by trying another id
  candidates exhausted:
      if no bundle scan ran this session and scanning is available:
          bundle-cache <- scanBundles(bridge.listBundles())  // at most once per session
          retry with bundle-cache[name] if present and not rejected
      return OPERATION_UNAVAILABLE                           // shown as "needs an app update" for THIS operation
```

`bridge.lookupOperation(name)` reads both module shapes of §11.3.1, validates the name before it reaches the loader, and returns `null` when the module is not loaded or its metadata has changed shape (tests B1–B6).

#### 11.3.6 Caching and invalidation

| Entry | Key | Written | Invalidated |
|---|---|---|---|
| Session-good | operation name | After a request with that id returned data | When that id is rejected; at process end |
| Stored last-good `{id, provided}` | operation name | Same moment; persisted | When that id is rejected |
| Rejected ids | operation name → set | On `QUERY_REJECTED` or `ENDPOINT_GONE` | At process end (a rejected id is not re-sent in the same session) |
| Runtime lookup | not cached by the app | Asked on each host-page load; kept refreshes at most once a minute (`bridge.js` 170–175) | Each page load |
| Bundle scan result | per session | At most one scan per session, only after the cheaper sources were rejected | At process end. gallery-dl keeps its scan for a day (1193–1194) |
| Built-in table | app version | App release, or a signed remote configuration | App update |

A session signal (`SIGN_IN_REQUIRED`, `HTML_SHELL`, `CHALLENGE_REQUIRED`, `RESTRICTED`, `RATE_LIMITED`) never invalidates an id: test `test_session_and_restriction_signals_stop_immediately_and_do_not_burn_ids`.

#### 11.3.7 How a discovery failure is kept apart from "not found" and "empty"

| Situation | Outcome | Never |
|---|---|---|
| No source has an id the server accepts | `OPERATION_UNAVAILABLE` → `SERVICE_CHANGED` for that operation; the other section keeps working | `NOT_FOUND`, `VERIFIED_EMPTY` |
| Id accepted, response well-formed, list empty | `VERIFIED_EMPTY` | n/a |
| Username resolves to nothing by a definite answer | `NOT_FOUND` | Produced by a discovery failure |

The counter-example is gallery-dl, where a missing operation raised an exception that the profile lookup converted to "user not found" (N7).

#### 11.3.8 Fixtures and tests

| Case | Upstream code | Reference model |
|---|---|---|
| Successful discovery from the module registry | N20 (kept), N31 (social-media-downloader) | B1, B2; `test_success_runtime_id_is_preferred_and_persisted_with_its_provider_variables` |
| Successful discovery from a bundle | C19, C20a (gallery-dl) | `test_bundle_scan_is_used_only_after_cheaper_sources_and_only_once` with `opdisc/bundle_with_operation.json` |
| Module not loaded | N21 (kept), N32 (social-media-downloader) | B3, B5; `test_missing_runtime_module_falls_back_to_stored_then_builtin` |
| Operation missing from bundles | C20b, N7 (gallery-dl) | `test_missing_operation_everywhere_is_operation_unavailable_never_empty_or_not_found` with `opdisc/bundle_without_operation.json` |
| Changed metadata (id not numeric, params missing, provider getter throws) | N22, N23 (kept) | B4; `test_malformed_runtime_or_stored_entries_are_ignored` |
| Id rejected by the server | N33 (social-media-downloader) | `test_changed_operation_rejected_ids_are_invalidated_and_the_next_source_is_tried` |
| Provider-variable merge | N26 (kept), N8 (gallery-dl) | `test_merge_variables_matches_the_shared_cases_also_run_against_kept` |

All of these run in Python or Node with a stubbed page. **None ran in an Android WebView.**

### 11.4 WebView gateway versus native replay

Three arrangements are compared. The first two are both "transport A", and the difference between them matters for background work.

- **A1, same WebView instance.** The gateway WebView that loaded an instagram.com page is still alive in the process: its page, tokens and module registry are in memory.
- **A2, new WebView instance sharing the cookie store.** After process death, or after the gateway was destroyed, a new WebView is created. It has the same cookies, because `CookieManager` is a process-wide singleton backed by persistent storage, and nothing else: no page, no tokens, no registry. It must load an instagram.com page before it can do anything.
- **B, native replay.** An OkHttp client sends the same web requests with cookies exported from the WebView after a verified login.

Platform statements in this table come from the Android API reference (`WebView.evaluateJavascript`, `CookieManager`), not from execution. Rows marked E1 are what the experiment decides.

| Concern | A1: same WebView instance | A2: new WebView, shared cookie store | B: native replay |
|---|---|---|---|
| Foreground use | Requests run from the loaded page. One page load per target profile | Same, after one page load to rebuild page state | One HTML fetch per session for tokens, then direct requests |
| Background refresh and downloads | Works only while the process and the instance survive. Whether a WebView that is not attached to a window keeps running page script is **unverified (E1c)** | Creating a WebView from a background worker, without an Activity, is **unverified (E1c)**. If allowed, it must be bounded: create, load, use, destroy | Works from a WorkManager worker with no UI |
| Main-thread constraints | Every WebView call, including `evaluateJavascript`, must be on the UI thread; results arrive on the UI thread. Requests are asynchronous, so the cost is dispatch, not blocking | Same, plus WebView construction and a page load on the UI thread | None |
| Session restoration | Nothing to restore | Cookies are already in the store. Re-run the identity probe before use | Read the encrypted cookie export; re-run the identity probe |
| Cookie rotation | Applied by the browser's network stack to the shared store | Same | The client must apply `Set-Cookie` itself and, if the WebView is still used for login, write changes back with `CookieManager.setCookie`, or the two stores drift. gallery-dl tracks a rotated CSRF token and a claim header by hand (207–212) |
| Runtime token and operation discovery | Tokens from the page; ids from the registry **if** the modules are loaded on that page (§11.3). Unverified on Android (E1b, E2) | Same, after the page load | Tokens by HTML scraping; ids from stored, built-in and bundle-scan sources only. No registry |
| Cancellation | `AbortController` in the page (bridge test B12), plus a request-generation counter in native code | Same; destroying the WebView cancels everything | Cancel the OkHttp call |
| Process death | In-flight requests are lost. Page state is lost | This **is** the recovery path: new instance, page load, probe, resume from the persisted checkpoint | In-flight calls are lost; resume from the checkpoint with no UI |
| Rate limits | One serialised queue. A page load is itself a request and counts toward pacing | Each cold start costs an extra page load | One serialised queue; no page loads after the first |
| Testability | The bridge is tested in Node with a stubbed page (15 tests). The WebView itself needs instrumented tests | Same | Plain JVM tests with a mock web server |
| Maintenance | Login URL patterns; bridge; module names | Same | Token scraping, bundle scanning, header set, cookie synchronisation |
| Session secret at rest | None exported | None exported | Exported cookies, encrypted |
| Evidence | S + R for extensions on desktop; F in Node; **no Android execution** | Platform documentation only | S + F + R for Python clients; **no Android execution** |

**Transport decision from the E1 outcome**

| E1a: login completes in an unmodified WebView | E1b: bridge reads tokens and gets JSON for the identity probe and one reel query | E1c: the same with the WebView detached, and from a worker | Decision |
|---|---|---|---|
| Yes | Yes | Yes | A for foreground and background. Background uses a bounded transient gateway |
| Yes | Yes | No | A for foreground. Background tasks that need a refresh pause with `WAITING_FOR_APP`. Add B later only if background refresh is a product requirement |
| Yes | No | n/a | B, with cookies exported after the WebView login. If only the module registry is missing but requests work, stay on A with stored, built-in and bundle sources |
| No | n/a | n/a | No embedded login. Offer a user-driven session import (§8.4) with B, or stop. Do not disguise the WebView |

**Background workers when the gateway is unavailable.** A hidden WebView is not kept alive indefinitely, and the design does not depend on one.

1. Media URLs resolved during foreground enumeration are stored with their observation time (§11.9). A worker downloads from the CDN with those URLs and needs no gateway while they stay valid.
2. When a URL is rejected and no gateway exists, the task moves to `PAUSED / WAITING_FOR_GATEWAY`. It is not failed, and finished files are kept (test `test_gateway_unavailable_pauses_the_task_without_failing_it`).
3. If E1c passed, the worker may create a transient gateway inside a foreground service with a visible notification: create, load the profile page, refresh the one reel, destroy. It has a time limit and never outlives the job.
4. Otherwise the job shows a notification, "Open the app to finish: N items need a fresh link". When the app returns to the foreground the gateway starts and the job resumes from its checkpoint. That resumption is automatic because nothing was refused; a pause caused by a restriction signal resumes only on an explicit user action.

**User-visible gateway states**

| State | Shown as | Entered when | Leaves when |
|---|---|---|---|
| `GATEWAY_STARTING` | "Connecting to Instagram…" | A WebView is being created or a page is loading | Page loaded and identity probe passed |
| `GATEWAY_READY` | Nothing | Probe passed | Process death, logout, renderer crash |
| `WAITING_FOR_APP` | Notification: "Open the app to finish" | A background task needs the gateway and none can be started | App in foreground |
| `SESSION_CHECK_REQUIRED` | "Checking your sign-in…" | HTML at 200 where JSON was expected | Token refresh and probe succeed, or `SIGN_IN_REQUIRED` |
| `SIGN_IN_REQUIRED` | "Sign in again" | Probe says the session is gone | The user signs in |
| `CHALLENGE_REQUIRED` | "Instagram needs you to confirm it's you" | Challenge signal | The user completes it in the WebView |
| `PAUSED_BY_LIMIT` | "Instagram is limiting requests. Resume when ready." | 429 or `feedback_required` | The user taps Resume |
| `GATEWAY_CRASHED` | "Reconnecting…" once, then "Couldn't connect" | Renderer process gone | Recreated instance passes the probe |

### 11.5 Identity verification and explicit authorization

1. First run shows what the app does: it uses the user's own Instagram session on this device, only for accounts the user asks for, and only for content that account can already view.
2. After login the app shows "Signed in as @name" from the identity probe and asks for confirmation before any discovery.
3. `SessionManager` stores `viewerId`, `viewerUsername`, `verifiedAt` and `state`. It does not store cookies in the primary design.
4. Before each discovery batch: read the store's user-id cookie natively and compare with `viewerId`. On mismatch, set state to CONFIGURED, purge viewer-scoped caches, and re-verify.

### 11.6 Models

```kotlin
@JvmInline value class UserId(val value: String)      // numeric string; primary key
@JvmInline value class ReelId(val value: String)      // "<userId>" or "highlight:<digits>"
@JvmInline value class MediaId(val value: String)     // item pk

data class Account(
    val id: UserId, val username: String, val fullName: String?,
    val isPrivate: Boolean, val viewerRelation: Relation,      // SELF, FOLLOWING, NOT_FOLLOWING, UNKNOWN
    val avatarUrl: String?, val resolvedAt: Instant, val resolvedBy: ResolveSource)

data class StoryReel(
    val owner: UserId, val items: List<MediaItem>,
    val completeness: Completeness,                            // COMPLETE, PARTIAL
    val fetchedAt: Instant, val viewer: UserId)

data class HighlightCollection(
    val id: ReelId, val owner: UserId, val title: String,
    val coverUrl: String?, val itemCount: Int?,                // null until known
    val position: Int)                                         // server order

data class HighlightContents(
    val collection: ReelId, val items: List<MediaItem>,
    val completeness: Completeness, val fetchedAt: Instant, val viewer: UserId)

data class MediaItem(
    val id: MediaId, val owner: UserId, val kind: MediaKind,   // PHOTO, VIDEO
    val takenAt: Instant, val expiresAt: Instant?,             // null for highlight items
    val previews: List<Rendition>, val images: List<Rendition>,
    val videos: List<Rendition>, val hasDashManifest: Boolean,
    val audience: String?, val position: Int)

data class Rendition(val url: String, val width: Int, val height: Int, val observedAt: Instant)

// Stored separately: membership(reelId, mediaId, position), many-to-many (§7.4)
```

Parsing rules, each traceable to source:

| Field | Rule | Evidence |
|---|---|---|
| Kind | `media_type` 1 = photo, 2 = video | I4J `Constants.java` 26–28; IGR `extractors.py` 633 |
| Image renditions | All of `image_versions2.candidates[]`; choose by largest `width × height`, never by position | IGR sorts by area (C1); GDL, I4J and COB take index 0, assuming order |
| Video renditions | All of `video_versions[]`; choose by largest area | IGR and COB reduce by area; GDL takes the last element at `d74437d` but the maximum by `(width, height, type)` in the GitHub copy: the inconsistency is the argument for an explicit rule |
| Preview | Smallest image candidate at or above the cell size | Derived |
| Timestamp | `taken_at`, Unix seconds | GDL 373–375; IGR 693–694 |
| Expiry | `expiring_at` when present | GDL 401–402 |
| Photo delivered as video | A story photo may arrive with video versions; treat as a product decision and keep both forms | GDL `static-videos` option and 327–334; IL #2798 title |
| Missing media | An item without usable candidates becomes `UNAVAILABLE`, kept in the list | GDL 320–325 skips with a warning (C23); for a UI, show it |
| Order | Preserve response order as `position`; sort for display by `takenAt` then `id` | IL reverses legacy story items (`structures.py` 2000) but not highlight items: do not assume |

### 11.7 Pagination and continuation

The rules are implemented in `refmodel/discovery.py` and specified case by case in §7.5.

| Operation | Continuation | Rule | Status of the contract |
|---|---|---|---|
| Highlight tray | `page_info.has_next_page` / `end_cursor`; continuation request carries `after` | Follow until false. Stop on a repeated cursor, on a missing cursor, after two pages in a row with nothing new, or at a page limit; each stop is `PARTIAL` with its reason and a checkpoint | `page_info` seen in a third-party capture; variables seen in an unmerged PR. **Continuation switch stays off until E3**; while off, a first page that announces more is `PARTIAL / CONTINUATION_NOT_VERIFIED` |
| Reel fetch for several collections | Batches; `page_info` on the connection form | Start with batches of 3. Merge a reel's items across pages by media id. A requested reel that never arrives is `MISSING`, not empty | Batch sizes in use upstream range from 1 to 30; tune after E4 |
| Items inside one reel | None observed | Compare with a known count when the server gives one; `PARTIAL` on a shortfall | Unverified (E4) |
| Followed-accounts tray | Not established | Later phase | n/a |

A checkpoint holds the collections found so far, the next cursor and the cursors already used. It is bound to the viewer id and discarded when the viewer changes, so a resumed listing never mixes sessions.

### 11.8 Thumbnails

- Load previews through an image loader on **`CdnClient`**: no cookies, no Instagram headers.
- Cache key: the media id plus a size bucket, **not** the URL. If the signature parameters differ between fetches of the same item (unverified; E5), a URL key would defeat the cache.
- A rejected preview shows a placeholder and marks the reel stale. It does not trigger a re-fetch per cell.

### 11.9 Download recovery

Implemented as a state machine in `refmodel/downloads.py` with 14 tests. On Android the same states live in a Room table driven by WorkManager.

**What is stored**

| Record | Fields | Notes |
|---|---|---|
| Task | owner, reel id, media id, kind, state, reason, attempts, bytes done, fingerprints of URLs that were rejected | **No URL.** Identity only (test: the persisted job file contains no media host) |
| Rendition cache | media id → URL, dimensions, time observed | App-private, excluded from backup, deleted when the task finishes or after a short lifetime. This is what lets a worker download after process death without a gateway. Lifetime is set from E5; until then, treat every entry as possibly stale |
| Discovery checkpoint | scope (`stories`, `tray`, `highlight:<id>`), status, reason, cursor | Separate from tasks, so "discovery incomplete" and "download failed" are different facts |

Revision 1 said media URLs are kept in memory only. That made every unfinished download depend on the gateway after process death. The rendition cache above replaces that rule; URLs still never appear in logs, diagnostics or exports.

**Behaviour, case by case**

| Situation | Behaviour | Test in `test_downloads.py` |
|---|---|---|
| Expiring CDN URL | The CDN answers 403, 404 or 410. The URL's fingerprint is recorded as stale; **one** refresh of **that item's reel** is requested; the new URL is tried once | `test_expired_url_triggers_one_refresh_of_one_reel_then_succeeds` |
| Download fails after discovery succeeded | The task becomes `FAILED` with a reason (`NETWORK`, `MEDIA_REJECTED`, `STALE_URL_UNCHANGED`). Discovery status is untouched | `test_fresh_url_rejected_as_well_is_a_download_failure_not_a_loop` |
| Refreshing one item without rescanning the profile | The resolver re-fetches one reel: the owner's story reel, or one `highlight:<id>`. It never re-lists the tray or other collections | Same test: `refreshes == [REEL]` |
| Persisted checkpoints | Every state change is written atomically (temporary file, then rename; a transaction on Android) | `test_completed_downloads_survive_a_later_failure_and_a_restart` |
| Resuming collection enumeration | Tray: restart from the stored cursor, without repeating page one. Items: request only collections that are not `COMPLETE` | `test_resume_from_checkpoint_does_not_repeat_the_first_page`; `test_retry_only_requests_collections_that_are_not_complete` |
| Retrying without repeating the same stale request | A URL whose fingerprint is in the stale list is never requested again. If a refresh returns the same URL, the task fails with `STALE_URL_UNCHANGED` and sends nothing. A later retry starts with a forced refresh | `test_refresh_returning_the_same_url_is_not_requested_again` |
| Completed downloads after a later page fails | Finished tasks stay `DONE`; re-enumeration adds new items and never resets existing ones | `test_re_enumeration_adds_new_items_without_resetting_finished_ones` |
| "Discovery incomplete" versus "download failed" | Job summary is `DISCOVERY_INCOMPLETE` when every known file arrived but a listing is partial; `DOWNLOADS_FAILED` when everything was listed and some files did not arrive | `test_discovery_incomplete_is_reported_separately_from_download_failed` |
| Item gone after refresh | `EXPIRED` for a story item, `REMOVED` for a highlight item. Not retried | `test_item_gone_after_refresh_is_expired_for_stories_and_removed_for_highlights` |
| Interrupted transfer | Resume from the byte offset when the server supports ranges; otherwise restart that file. Bounded attempts | `test_dropped_transfer_resumes_from_the_byte_offset_when_ranges_are_supported`, `test_dropped_transfer_restarts_from_zero_without_range_support` |
| Gateway unavailable | `PAUSED / WAITING_FOR_GATEWAY`; resumes when a gateway exists | `test_gateway_unavailable_pauses_the_task_without_failing_it` |
| Rate limit or restriction during a refresh | The whole job pauses with the reason. A second run sends nothing. Only an explicit retry resumes | `test_restriction_signal_pauses_the_whole_job_and_nothing_retries_by_itself` |
| Cancellation | Queued, paused and failed tasks become `CANCELLED`; finished files are kept; a cancelled job does no work | `test_cancel_keeps_finished_files_and_explicit_retry_resumes_the_rest` |
| Explicit user retry | Re-queues failed, paused and cancelled tasks; clears the pause; keeps the stale-URL list | Same test and the stale-URL test |

**Retry policy**

| Signal | Automatic retry | Policy |
|---|---|---|
| Transport error, timeout, 5xx from the CDN | Yes, bounded | Backoff with jitter, at most three attempts per run |
| CDN 403 / 404 / 410 | Once, after a single-reel refresh | Never the same URL twice |
| 429, `feedback_required`, challenge, sign-in required, HTML at 200 (from the gateway) | **No** | Pause the job; show the state; resume on user action |
| Operation rejected (`SERVICE_CHANGED`) | Once, with the next id source (§11.3.5) | Then mark the operation unavailable |

File layout: `<username>/stories/<takenAt>_<mediaId>.<ext>` and `<username>/highlights/<title>_<collectionId>/<takenAt>_<mediaId>.<ext>`. The collection id is in the folder name because titles are not unique. A media id that belongs to two collections is stored once and linked from both.

### 11.10 Bulk download and full-profile archive

"Download all" and "archive this profile" stay in scope. They are the same job as a single download with a larger task list; what changes is how they are paced, authorized and resumed.

| Aspect | Rule |
|---|---|
| Scope | A job names its scope: one item, selected items, one collection, all highlights, or the whole profile (stories plus every collection). The plan is: resolve profile → stories → tray (all pages the continuation rules allow) → each collection's items → tasks |
| Authorization | The job runs only for a profile the signed-in viewer can view (`viewable` from the profile query). A private profile that is not followed ends at `PRIVATE_NOT_FOLLOWED` before any content request. The job is bound to the viewer id; a different viewer invalidates it |
| Pacing | Discovery requests go through one serialised queue with a minimum interval. Upstream practice ranges from about one request a second (kept) to 6–12 seconds (gallery-dl). Start at the slow end and change it only with evidence. CDN transfers are paced separately, with a small concurrency limit |
| Request budget | The UI shows the number of discovery requests a job needs before it starts: two for the profile (page and profile query), one for stories, one per tray page, one per batch of collections |
| Checkpointing | Each stage records its status. A stage that stops early leaves a checkpoint and the job continues with what it has |
| Resumability | After process death, cancellation or a pause, the job continues from its checkpoints; finished files are never fetched again |
| Limits | On 429, restriction or challenge the job pauses as a whole. It does not move on to the next collection |
| Honest completion | The final state is `COMPLETE` only if every stage was complete. Otherwise `DISCOVERY_INCOMPLETE` or `DOWNLOADS_FAILED`, with the list of stages or files concerned |

Nothing here removes a feature to avoid a risk. Whether to offer profile-wide archiving at all is a product and policy decision (§8.8); if it is offered, these are the rules that make it resumable and stop it promptly when the service objects.

### 11.11 Error classification and user-visible states

The classifier is a pure function of status, content type, final URL path and body (`refmodel/classify.py`; 29 fixture cases). It has no "empty" kind. Checks run in this order: transport error, final path, 429, 5xx, then the body; a message in a JSON body takes precedence over a bare 401 or 403.

| Classifier kind | Trigger | Failure kind shown | Recovery |
|---|---|---|---|
| `NETWORK` | Transport error; 5xx | `NETWORK` | Backoff, at most three attempts; then Retry button |
| `CHALLENGE_REQUIRED` | Final path `/challenge…` or `/accounts/suspended…`; message `challenge_required` or `checkpoint_required` | `CHALLENGE_REQUIRED` | Stop the queue; open Instagram in the WebView |
| `SIGN_IN_REQUIRED` | Final path `/accounts/login…`; 401 or 403; `login_required`; `user_has_logged_out` | `SIGN_IN_REQUIRED` | Stop; session to EXPIRED; open login |
| `RATE_LIMITED` | 429; "wait a few minutes" | `RATE_LIMITED` | Pause; resume on user action |
| `RESTRICTED` | `feedback_required` | `RESTRICTED` | Stop; no retry |
| `HTML_SHELL` | 200 with an HTML body where JSON was expected | `SESSION_CHECK_REQUIRED` | Refresh page tokens once, retry once, then identity probe (§11.3.3) |
| `QUERY_REJECTED` | 400 with another message; GraphQL `errors` without data; error-summary payload; null data | `SERVICE_CHANGED` | Next id source once (§11.3.5); then mark the operation unavailable |
| `ENDPOINT_GONE` | 404 on an API path | `SERVICE_CHANGED` | Same |
| `MALFORMED` | Truncated or non-object JSON; empty body | `NETWORK` | One retry |
| `OK` | JSON with data | n/a | Shape checks follow; `partial_errors` set when `errors` came with data |

Outcomes produced by the discovery layer on top of that:

| Outcome | Meaning | Shown as |
|---|---|---|
| `LOADED / COMPLETE` | Everything the server reported was parsed | Content |
| `LOADED / PARTIAL` + reason | Some content, with a named gap (`CONTINUATION_NOT_VERIFIED`, `REPEATED_CURSOR`, `NO_PROGRESS`, `MALFORMED_ITEMS`, `SERVER_ERRORS`, or a failure kind) | Content + "some could not be loaded" + Retry |
| `LOADED / UNCONFIRMED` | A list without pagination metadata | Content, no completeness claim |
| `VERIFIED_EMPTY` | A well-formed, authorized, empty answer | "No active stories" / "No highlights" |
| `FAILED` + kind | No content | The state for that kind |
| `PRIVATE_NOT_FOLLOWED` | From the profile query; no content request sent | "This account is private" |
| `NOT_FOUND` | A 404 profile page, or a search with no exact match | "No account with that username, or it isn't available to you" |
| `UNAVAILABLE` | An id that resolved earlier now returns no user | "This account can't be loaded right now" |
| `IDENTITY_MISMATCH` | Owner or id differs from what was asked | "Couldn't confirm this is the right account" |
| `RENAMED` | The cached account has a new username | "@old is now @new. Continue?" |

Stories and highlights hold independent state. A failure in one never blanks the other.

### 11.12 Caching and invalidation

| Data | Key | Lifetime | Invalidated by |
|---|---|---|---|
| Username → user id | lower-cased username | Days, and confirmed by the profile query on every use | Username mismatch on confirmation; not-found by name |
| Account | user id + viewer | Minutes | Manual refresh; viewer change |
| Story reel | user id + viewer | A few minutes | Refresh; CDN rejection; any item past its expiry |
| Highlight tray | user id + viewer | Tens of minutes | Refresh |
| Highlight contents | reel id + viewer | Tens of minutes | Refresh; CDN rejection |
| Rendition cache (media URLs) | media id | Short; set from E5 | Task finished; CDN rejection; lifetime elapsed |
| Operation ids | operation name | §11.3.6 | A rejected request |
| HTTP cache on the API | **none** | n/a | n/a |

Every cached result carries the viewer id, the fetch time and its source, and the UI shows the age when serving from cache. A health check never reads a cache.

### 11.13 Lifecycle, cancellation, storage and diagnostics

**Lifecycle and cancellation.**

- The gateway WebView is created on the main thread, kept in a process-scoped holder while the app is in use, and destroyed on logout, under memory pressure and when a transient background use ends. It is not kept alive indefinitely (§11.4).
- Each request has an id. Cancelling the coroutine calls `cancel(requestId)` in the bridge, which aborts the in-page request (bridge test B12).
- A generation counter discards late responses after a new profile is opened (the pattern in social-media-downloader 66–74).
- A renderer crash fails in-flight requests with `NETWORK` and recreates the WebView once.
- The login WebView is a separate instance with no bridge. It is destroyed when login completes.

**Bridge hardening** (each rule has a test in `bridge/gateway_bridge.test.mjs`).

- A fixed, bundled script only; nothing is built from server data.
- The bridge refuses to send unless the page origin is exactly `https://www.instagram.com` (B10).
- Its surface is `describe`, `lookupOperation`, `listBundles`, `run`, `page`, `cancel`. No method returns cookies, tokens or page HTML (B7, B15).
- Operation names, ids and paths are validated before use (B6, B11).
- In production, receive results through an origin-restricted message channel (`WebViewCompat.addWebMessageListener`) rather than a JavaScript interface visible to every frame. The probe in `android-e1-probe/` uses the simpler interface and is for debug builds only.

**Sensitive data.**

| Data | Storage |
|---|---|
| Session cookies | WebView cookie store only (transport A). Encrypted export only if transport B is built |
| Viewer id and username | App-private database |
| Passwords, two-factor codes | Never seen by the app |
| Media URLs | Rendition cache: app-private, short-lived, excluded from backup; never in logs |
| Tracking parameters of shared links | Dropped at routing; names may be logged, values never |
| Backups | Exclude the database, the rendition cache and the WebView directory from cloud backup and device transfer |

**Redacted diagnostics.** A diagnostic record contains: operation name, id source (`runtime`, `stored`, `bundle`, `builtin`), HTTP status, content type, final URL **path**, presence or absence of each expected key, the classifier kind, and timing. It never contains cookies, tokens, variables with user ids, response bodies or media URLs. `contract_tests/test_fixture_hygiene.py` shows the kind of pattern scan to run over logs in CI.

### 11.14 Sequences

The executable form of each sequence is in `refmodel/`; the function is named under each heading.

**1. Profile URL → account identity → active stories → downloadable media** (`links.parse_input`, `discovery.resolve_profile`, `discovery.load_stories`, `downloads.Job`)

```
route <- parse_input(text)                       invalid | unsupported -> show why; stop
require session.state == ACTIVE                  else SIGN_IN_REQUIRED          (no request made)
require cookieUserId == session.viewerId         else re-verify the session

id <- cache[username]
  cached:  acct <- ProfileById(id)
           acct.username == username             -> use it
           otherwise drop cache[username]; resolve the name live:
               name -> another id                -> continue with that id        (username reassigned)
               name -> nothing                   -> RENAMED: "@username is now @acct.username"; ask
  not cached: id <- "profile_id" in page("/username/")  ?:  exact, unique search match
               404 page | no exact match         -> NOT_FOUND
               two exact matches                 -> IDENTITY_MISMATCH
acct <- ProfileById(id)                          classify; failures keep their kind, never NOT_FOUND
  acct.id != id | acct.username != username      -> IDENTITY_MISMATCH
  missing id / username / is_private             -> SERVICE_CHANGED
  not viewable (private, not followed, not self) -> PRIVATE_NOT_FOLLOWED          (stop; no content request)

resp <- execute(StoryReels, {reel ids: [id]})    // id source per 11.3.5
  classify != OK                                 -> FAILED(kind)
  root missing or wrong type                     -> SERVICE_CHANGED
  no reel returned                               -> VERIFIED_EMPTY
  only other reel ids, or reel.user.pk != id     -> IDENTITY_MISMATCH
  items == []                                    -> VERIFIED_EMPTY
items <- parse each item                         unidentifiable -> counted; result PARTIAL
                                                 past expiry   -> listed as EXPIRED
                                                 no renditions -> listed as UNAVAILABLE
return LOADED(items, COMPLETE | PARTIAL)

download(item): task(owner, reel id = id, media id) -> queue -> 11.9
```

**2. Profile URL → highlight collections → collection items → downloadable media** (`discovery.load_highlight_tray`, `discovery.load_highlight_items`)

```
(acct as in sequence 1, including the private check)

collections = checkpoint.collections or []; cursor = checkpoint.cursor
loop:
  resp <- execute(cursor ? HighlightTrayPage : HighlightTray, {user id, after: cursor})
    failure                         -> PARTIAL(kind) if any collections, else FAILED(kind); keep checkpoint
  for node in resp.highlights.edges:
      id must be "highlight:<digits>"            else count as malformed (result PARTIAL)
      add {id, title, cover or null, count or null, position} unless already listed
  page_info absent                               -> UNCONFIRMED; stop
  !has_next_page                                 -> COMPLETE; stop
  end_cursor missing                             -> PARTIAL(MISSING_CURSOR)
  end_cursor seen before                         -> PARTIAL(REPEATED_CURSOR)
  continuation not verified (E3)                 -> PARTIAL(CONTINUATION_NOT_VERIFIED); keep cursor
  two pages in a row with nothing new            -> PARTIAL(NO_PROGRESS)
  cursor <- end_cursor
no collections, COMPLETE or UNCONFIRMED, nothing malformed -> VERIFIED_EMPTY

open(collections..., previous results):
  skip collections already COMPLETE or EMPTY
  for batch of 3:                                // batch size: E4
      page loop on HighlightReels {initial reel id, reel ids, first, after}
          merge each returned reel's items by media id; ignore reels that were not requested
          same cursor rules as the tray
      per collection: COMPLETE | EMPTY | PARTIAL(reason) | MISSING | FAILED(kind)
      sign-in, challenge, restriction, rate limit -> stop all remaining batches (NOT_ATTEMPTED)
  write membership(collection id, media id, position)
  enqueue one task per (collection, item); files are de-duplicated by media id
```

**3. Login → identity verification → persisted session → authorized content request**

```
user taps "Sign in"
  state = PREPARING
  cookieManager.removeAllCookies { flush(); state = LOADING; loginWebView.load(LOGIN_URL) }

on pageFinished(url) or historyUpdated(url):
  if validating.get(): return
  if host(url) is not instagram.com or a subdomain: return
  if url matches /challenge/ or /two_factor: state = AWAITING_CHALLENGE
  cookies <- parseCookieHeader(cookieManager.getCookie(BASE))      // split ';' then first '='
  if "sessionid" !in cookies: state = AWAITING_USER; return
  if !validating.compareAndSet(false, true): return
  state = VALIDATING

  probe <- gateway.page("/api/v1/accounts/edit/web_form_data/")    // same cookie store
  classify:
    CHALLENGE_REQUIRED                -> state = AWAITING_CHALLENGE; validating = false
    SIGN_IN_REQUIRED                  -> state = EXPIRED;            validating = false
    OK with username + numeric id     -> require id == cookies["ds_user_id"]
                                         session = Session(viewerId, viewerUsername, verifiedAt = now)
                                         state = ACTIVE; destroy loginWebView
    OK without identity               -> state = CONFIGURED;         validating = false
    HTML_SHELL, RATE_LIMITED, NETWORK, MALFORMED
                                      -> keep the previous state with a reason; validating = false

UI: "Signed in as @viewerUsername"  [Continue] [Use a different account]

before every discovery batch:
  if cookieUserId() != session.viewerId: state = CONFIGURED; purge viewer-scoped caches; re-verify
  if now - session.verifiedAt > REVALIDATE_AFTER: re-probe
```

**4. Failure → classification → recovery or user action** (`classify.classify`, `opdisc.OperationResolver.execute`, `downloads.Job`)

```
kind <- classify(status, contentType, finalPath, body)            // table in 11.11; first match wins

NETWORK | MALFORMED   -> bounded backoff retry; then show Retry
HTML_SHELL            -> reload host page (new tokens); retry once;
                         still HTML -> identity probe: fails -> SIGN_IN_REQUIRED; passes -> SERVICE_CHANGED
SIGN_IN_REQUIRED      -> session = EXPIRED; cancel the discovery queue; pause jobs; show Sign in
CHALLENGE_REQUIRED    -> session = CONFIGURED; cancel the queue; pause jobs; open Instagram in the WebView
RESTRICTED            -> cancel the queue; pause jobs; no retry; show the notice
RATE_LIMITED          -> pause the queue and jobs; resume only on user action
QUERY_REJECTED | ENDPOINT_GONE
                      -> invalidate that id; next id source; exhausted -> OPERATION_UNAVAILABLE:
                         mark this operation unhealthy; show "needs an app update"; other operations continue
IDENTITY_MISMATCH     -> drop the cached mapping; re-resolve once; else fail visibly
CDN 403/404/410       -> 11.9: one single-reel refresh; never the same URL twice
gateway unavailable   -> tasks PAUSED / WAITING_FOR_GATEWAY; resume when a gateway exists
```

### 11.15 Dependency and licensing evaluation

Revision 1 dismissed embedding existing tools partly "because they are Python" and treated GPL code as off-limits by default. Neither is a sound reason on its own. The evaluation below replaces it.

**Four different things, with different consequences**

| Activity | Example | Licence consequence |
|---|---|---|
| Learning protocol facts | Reading that a tray request takes `user_id` and answers at `data.highlights` | Facts are not licensed. This is what the reference model does |
| Reimplementing behaviour | Writing a Kotlin classifier that treats HTML at 200 as a session problem | New code under the host app's licence. Keep it independent: write from the facts and the fixtures, not by translating a file line by line |
| Copying implementation code | Porting a function body or a regular expression table from an upstream file | The upstream licence applies to that code: notices for MIT and Apache-2.0; copyleft terms for GPL |
| Embedding a dependency | Shipping gallery-dl or instaloader inside the app and calling it | The dependency's licence applies to distribution of the combined app |

Whether GPL terms are acceptable depends on the host application's licence and how it is distributed, neither of which is known here. A GPL-compatible open-source app can embed gallery-dl. A proprietary app cannot ship it in-process without accepting those terms. gallery-dl declares `GPL-2.0-only` (`setup.py` 104); how that combines with Apache-2.0 Android libraries in one distributed app is a question for counsel, not something this report decides.

**Embedding a Python tool on Android**

Packaging facts are from the Chaquopy documentation (MIT-licensed plugin; read 2026-12-13); nothing was built or measured.

| Criterion | gallery-dl (Codeberg) | instaloader | yt-dlp | instagrapi |
|---|---|---|---|---|
| Covers the journey | S + F + R: profile, stories, tray, items | S: yes in code; R: stories and highlights reported broken in 4.16.1; fix unmerged | Partial: no highlight listing; photo stories dropped (C24); profile extractor flagged not working | S: yes, through the mobile private API |
| Python dependencies | `requests` only (`setup.py` 106–108) | `requests` only | None required | `curl_cffi`, `pydantic`, `Pillow`, `pycryptodomex`, `PySocks`, `requests` (`pyproject.toml` 52–60) |
| Native dependencies | None beyond the interpreter | None beyond the interpreter | None beyond the interpreter | Several compiled packages; each needs an Android build. The project lists an Android-specific `pydantic` pin, which suggests it is used there; availability of every wheel was not checked |
| Packaging size | Interpreter: "each ABI will add several MB", and app-bundle splitting "won't help much" (Chaquopy docs). Plus the package | Same | Same | Same, plus native wheels |
| Startup and runtime cost | Not measured. Interpreter start plus import on first use | Not measured | Not measured | Not measured |
| Android compatibility | Chaquopy requires `minSdk` 24 or higher. The tool's TLS and header emulation of a desktop browser (`common.py` 530–580) was not tried on Android | Same `minSdk` | Same | Same; emulates an Android app, not a browser |
| API boundary | Python: `job.DataJob` collects extractor messages as data; or iterate the extractor. Errors arrive as Python exceptions and log lines that the app must map to §11.11 itself | `Instaloader` objects | `YoutubeDL.extract_info` | `Client` methods; typed exceptions |
| Session input | Browser cookies: the app must export them from the WebView | Session file or cookies | Cookies | Session id or password login |
| Maintenance | Active; a share-link fix landed within a day of the report (gh#9945). Fixes reach users only through an app update unless Python code is updated out of band, which store policies may restrict (not checked) | Active; the fix for this journey had been open for five weeks at inspection | Active | Active; login layer unstable (§8.6) |
| Security | Third-party code handles the exported session; its logging must be configured not to print cookies | Same; session file is a pickle (§8.4) | Same | Handles the password |
| Licence | GPL-2.0-only | MIT | Unlicense | MIT |

**Reading of the table**

- **gallery-dl is a real option** for transport B in a host app whose licence allows it. It already implements token scraping, bundle scanning and pagination. Costs: an interpreter in the APK, exported cookies, error mapping, and the gaps found in §5.1 (no repeated-cursor guard, tray read as one page, lenient share-token decoding, discovery failure reported as "user not found").
- **instaloader** is the most permissively licensed complete design, but its release is reported broken for this journey until PR #2801 or an equivalent lands.
- **yt-dlp** does not cover the journey.
- **instagrapi** covers it through an authentication model this report does not recommend (§8.6), with the heaviest native footprint.

**Position.** The recommended path is to reimplement the protocol in Kotlin against the fixtures, because the product needs things none of these tools provide: per-section states, identity checks, explicit incompleteness, a resumable queue tied to Android lifecycle. Embedding is **not rejected**: it is the fastest route to a working transport B for a GPL-compatible app, and experiment E12 measures its cost if the team wants to compare.

### 11.16 Ranking and decision table

"Evidence" uses the classes of §3.5. No approach has A or L evidence.

| Rank | Approach | Evidence | Android suitability | Auth complexity | Maintenance burden | Privacy and account-risk | License | Role |
|---|---|---|---|---|---|---|---|---|
| 1 | Web session; Polaris queries run **inside the signed-in WebView**; native cookie-less downloader | S + R (browser extensions, desktop). F: reference bridge and model. **A: none** | Unproven until E1. Main-thread only; background use limited (§11.4) | Low: official page; app never sees the password | Medium: login URL patterns, bridge, module names | Session never exported. Restriction still possible | Own code; facts from MIT and GPL sources | **Preferred candidate; validate with E1** |
| 2 | Web session; Polaris queries from **native OkHttp** with exported cookies | S + F + R (gallery-dl, instaloader PR; Python). **A: none** | Good for background work; not executed on Android | Medium: export, synchronisation, CSRF, tokens | High: token and id scraping; breakages on record | Cookies at rest; a second client uses the session | Own code, or an embedded tool under its licence (§11.15) | **Planned alternative** behind the same interface |
| 3 | Web REST (`/api/v1/feed/reels_media/`, `highlights_tray`) with web cookies | S in older code; R: reported failing; L (guest only): HTML at 200 | Good | Medium | Unknown | As rank 2 | Own code | Fallback only if E8 shows it answers |
| 4 | Capture the web app's own responses while the user browses | S (one extension) | Poor: needs page-world hooks; the user does the discovery | None | High | Lowest request footprint | MIT reference | Not for the minimum journey |
| 5 | Mobile private-API emulation | S; R: many failure reports | Portable in principle | **Very high** | **Very high** | App handles the password; synthetic device identity | MIT / Apache references | **Not selected** |
| 6 | Third-party extraction service or closed extension | S in three projects | Easy | None | Outside the team's control | Usernames go to a third party; public content only | n/a | **Not selected** |

---

## 12. Implementation handoff, roadmap and acceptance tests

### 12.1 Handoff matrix

Each row reads: recommendation → evidence → strength → limitation → smallest remaining experiment → acceptance criterion → fallback or explicit failure state. "Account" says whether the work needs an authorized test account.

| # | Recommendation | Pinned source or test | Evidence strength | Limitations | Smallest remaining experiment | Acceptance criterion | Fallback or failure state | Account needed |
|---|---|---|---|---|---|---|---|---|
| H1 | Route every input through one strict router; keep selection hints separate from enumeration | §6.7; N11–N19, N27–N30; `test_links.py` (64) | S + F, strong | Other share forms may exist; `/share/…` needs a redirect lookup | None for parsing | Kotlin router passes `fixtures/links/*.json` | `invalid` or `unsupported` with a reason; never a guess | No |
| H2 | Resolve username → id, confirm with the profile query, and check ownership of everything returned | §6.1, §7.5; C16; `test_profile.py` (21) | S + F | Field names for the profile object are from sources, not observed live | E2 (capture the profile query once); E10 (private, blocked, own profile) | Fixture cases pass; M17, M18 pass live | `IDENTITY_MISMATCH`, `RENAMED`, `NOT_FOUND`, `UNAVAILABLE` | Build: no. Verify: yes |
| H3 | Classify every response before reading it; no "empty" from a failure | §6.4; L4; C12, N35; `test_classifier.py` (31), `test_shared_failures.py` (60) | S + F + guest L | Authenticated challenge and limit shapes come from sources and issue text | E11 (record a challenged call if one occurs naturally) | No code path yields `VERIFIED_EMPTY` from a non-OK response | The kind table of §11.11 | No |
| H4 | Load stories with the reel query keyed by user id; list expired and unusable items with a state | §6.2; C1, C2, N34; `test_stories.py` (23) | S + F + R | Operation id and variables rotate; item shape not observed live by this investigation | E2 for the reel operation | M1, M4 pass live | `SERVICE_CHANGED` for stories only | Build: no. Verify: yes |
| H5 | List highlight collections; read `page_info`; keep continuation off until verified | §7.2; N3–N6; `test_highlight_tray.py` (25) | S + F; continuation from an unmerged PR | Page size and continuation operation unconfirmed | E3 | M2, M12 pass; with the switch off, a multi-page tray shows as partial | `PARTIAL / CONTINUATION_NOT_VERIFIED` with a checkpoint | Build: no. Verify: yes |
| H6 | Enumerate items per collection; merge by media id within a collection; membership per collection | §7.3, §7.4; C21, N9, N10; `test_highlight_items.py` (20) | S + F | Batch limits and in-reel truncation unknown | E4 | M2, M13, M14 pass | Per-collection `PARTIAL`, `MISSING`, `FAILED` | Build: no. Verify: yes |
| H7 | Resolve operation ids through ordered sources; invalidate on rejection; never on session signals | §11.3; N20–N26, N31–N33, C20a–b; `test_opdisc.py` (9), B1–B6 | S + F for browsers and a Python client; **nothing on Android** | Which operations a WebView page has loaded is unknown | E1b, E2 | Runtime id equals the id the page sends, per operation and surface | Stored, built-in, bundle scan; then `OPERATION_UNAVAILABLE` | Build: no. Verify: yes |
| H8 | Log in on the official site in a WebView; validate with an identity probe; state machine | §8.2; J1 and source counter-examples | S; **not executed** | Whether the unmodified WebView is accepted | E1a | Login completes; probe returns a username; M9, M19 pass | User-driven session import, or stop. No user-agent disguise | Yes |
| H9 | Use the WebView as the discovery transport | §11.4; bridge tests B1–B15 | S + R for extensions; F in Node; **no Android evidence** | All of E1 | E1 (probe supplied in `android-e1-probe/`) | E1 table row 1 or 2 | Transport B (native replay) behind the same interface | Yes |
| H10 | Keep native replay as the alternative | §5.1, §5.2; gallery-dl and instaloader tests | S + F + R for Python; not on Android | Token and id scraping; cookie export | E8; a JVM spike against a mock server | Same fixtures pass through a mock-server gateway | Embedding gallery-dl (§11.15) for a GPL-compatible app | Spike: no |
| H11 | Download with a cookie-less client; identity-keyed tasks; one single-reel refresh on rejection; never the same URL twice | §11.9; instaloader 883–900; `test_downloads.py` (14) | S + F | URL lifetime unknown | E5 | M7, M20, M21 pass | `EXPIRED`, `REMOVED`, `MEDIA_REJECTED`, `STALE_URL_UNCHANGED`, `WAITING_FOR_GATEWAY` | Build: no. Verify: yes |
| H12 | Stop on 429, restriction, challenge and sign-in signals, including in fallbacks | C8, N36; `test_restriction_signal_pauses_the_whole_job_and_nothing_retries_by_itself`; items "rate limit" case | S + F | n/a | None | No request follows a stop signal in any fixture run | `PAUSED_BY_LIMIT`; resume on user action | No |
| H13 | Offer bulk and full-profile archiving as a checkpointed, paced job | §11.10; download tests | F | Pacing values are a starting point, not measured | E4 for batch size | M21 passes for a multi-collection job | `DISCOVERY_INCOMPLETE` or `DOWNLOADS_FAILED` with the list of gaps | Build: no |
| H14 | Reimplement in Kotlin from facts and fixtures; decide embedding only with the host licence known | §11.15 | S (licence texts, dependency lists, vendor documentation) | Size and startup not measured | E12, only if embedding is considered | Decision record names the host licence and the measured cost | Reference model as the specification | No |

### 12.2 Work that can proceed now, without an account

| Work | Input | Done when |
|---|---|---|
| Kotlin `InputRouter` | `refmodel/links.py`, `fixtures/links/` | All routing fixtures pass |
| Kotlin `ResponseClassifier` | `refmodel/classify.py`, `fixtures/classifier/`, `fixtures/shared_failures/` | All cases pass; property test: no non-OK input yields empty |
| Parsers and models | `refmodel/parse.py`, story, tray and item fixtures | All cases pass |
| Repositories against a fake `Gateway` | `refmodel/discovery.py`, profile, story, tray and item fixtures | All cases pass, including resume and retry scenarios |
| `OperationResolver` | `refmodel/opdisc.py`, `fixtures/opdisc/` | All cases pass |
| Download queue (Room + WorkManager) | `refmodel/downloads.py` | The 14 scenarios pass as JVM or instrumented tests |
| Login screen, session state machine, cookie parser | §8.2; J1 as a regression case | State-machine tests for every row of the table in §8.2; parser handles first and last cookie |
| UI states | §11.4, §11.11 | Each state is reachable from a fixture |
| Bridge | `bridge/gateway_bridge.js` and its tests | Tests pass in CI; the script is bundled as an asset |

Only two things wait for an account: the transport decision (E1) and the live values (operation ids, variables, limits). The core is written against the `Gateway` interface, so neither blocks it.

### 12.3 Phases

**Phase 0, targeted experiments (runs in parallel with 12.2).** Run E1 first, then E2–E11 (§14), with a dedicated test account. Output: the transport decision per the table in §11.4, and sanitised contract fixtures that replace or confirm the synthetic ones.

| Exit criterion | Measure |
|---|---|
| E1 recorded on the minimum supported Android version and the current one | Logcat lines from the probe for both passes |
| A transport is chosen by the §11.4 table | Decision record |
| Contract fixtures exist for the four operations | Loaded, empty, private, expired-session; committed without secrets |
| Tray continuation understood | Operation, variables and page size recorded; or "not reproducible" with the largest profile tested |
| Stop rule respected | No experiment continued after a 429, restriction or challenge |

**Phase 1, minimum useful implementation.** Includes, without exception, profile-based discovery, active stories and highlights.

| Deliverable | Acceptance test |
|---|---|
| Login + identity verification | M9, M19; cookie-parser and state-machine unit tests |
| Input routing, including both shared-link forms | `fixtures/links/`; M17, M18 |
| Active stories | M1, M3, M4, M5, M6 |
| Highlight collections with titles and covers | M2, M3, M4, M15 |
| Highlight items | M2, M14 |
| Download one / selected / all | M1, M2, M7, M20 |
| Failure classifier | M22 and `fixtures/shared_failures/` |
| Independent section state | M3 with one operation forced to `SERVICE_CHANGED` |
| Partial results | M16 |
| Redacted diagnostics | Log-scanning test passes |
| Tray continuation | Implemented from the start, switched by the E3 result; two-page fixture |

**Definition of done:** M1 to M9, M14 to M20 and M22 pass on two device types; the Kotlin core passes every fixture in `test-artifacts/fixtures/`; no secret appears in logs during a full manual run.

**Phase 2, robustness.**

| Deliverable | Acceptance test |
|---|---|
| Resumable batches and full-profile archive | M21 on a multi-collection job |
| Large profiles and collections | M12, M13 |
| Runtime operation-id discovery with fallback and per-operation health | `fixtures/opdisc/`; live: an id read at runtime is accepted |
| "Check connection" screen (kept's "Check Instagram" idea) | One paced probe per operation; per-operation result; no caches used |
| Expiry handling | M7, M8 |
| Background behaviour per the E1c result | Worker pauses with `WAITING_FOR_APP`, or completes through a transient gateway |

**Phase 3, enhancements.**

| Deliverable | Notes |
|---|---|
| Followed-accounts story tray | Separate entry point; the same reel fetch |
| Higher-quality video from the DASH manifest | Remux without re-encoding on device; fall back to the progressive file (kept's stated approach) |
| Transport B for background refresh | Only if product needs it; adds a credential store and cookie synchronisation |
| Multiple accounts | Requires a separate cookie store per account (WebView multi-profile support was not evaluated here); otherwise one account at a time with a full purge on switch |
| Incremental "only new" downloads | Per-account record of downloaded media ids |

---

## 13. Rejected and not-selected approaches, with reasons

"Rejected" means the evidence argues against the approach for this product. "Not selected" means it is viable under conditions that are not known here.

| Approach | Verdict | Reason | Evidence |
|---|---|---|---|
| Anonymous access | Rejected | Not available for this feature from the environment tested; maintainers say the same | L1 to L4 (guest); gallery-dl maintainer on gh#9926; `_requires_login` on every instaloader story and highlight method |
| Legacy `query_hash` GraphQL | Rejected | Reported to return `feedback_required` or "Incorrect Query" | IL #2810, PR #2801, PR #2672 |
| `?__a=1&__d=dis` JSON pages | Rejected | Survives only in an abandoned app | ININ `HomeFragment.java` 166 |
| `web_profile_info` as primary resolver | Rejected | Degraded, per three independent maintainers and a guest probe | §6.1 |
| Username/password in the app, web endpoint | Rejected | Reported broken; the app would handle the password | §8.5 |
| Mobile private-API emulation | Not selected | Fabricated device identity; login breakage on record through 2026; automatic challenge handling re-sends requests | §8.6 |
| Embedding gallery-dl | **Not selected by default; viable** for a GPL-compatible host app as an implementation of transport B | Interpreter in the APK, exported cookies, error mapping; cost unmeasured | §11.15 |
| Embedding instaloader | Not selected | Its release is reported broken for this journey; the fix is unmerged | §5.2 |
| Embedding yt-dlp | Rejected for this journey | Drops photo stories; cannot list highlights | C24, N18; §4.3 |
| instagram4j as a dependency | Not selected | Loses collection structure; no continuation; no evidence of current function; README tracking link | §4.3 |
| Third-party "story saver" sites or closed extensions | Rejected | Extraction leaves the team's control; public content only; the user's interests go to a third party | SSC `backend.py` 53–55; JIR `main.py` 15, 86; NHC `capture.py` 5–13, 71 |
| Shared or embedded sessions | Rejected | Using other people's accounts | ININ `HomeFragment.java` 243–262 |
| Server-side extraction with an operator cookie | Rejected | Concentrates all users' requests on one account; cannot show content private to the user | COB `getStory` 472–477 |
| Driving the story viewer UI and capturing frames or media | Rejected | Fragile and slow; the web viewer sends its own "seen" requests while it plays (StoryVault exists to block them) | Only NHC does this, and it delegates the capture to a closed extension |
| Opening the story viewer to make operation modules load | Rejected | Same side effect, for the sake of an id | §11.3.2 |
| HTTP response cache on the API client | Rejected | Hides failures | BAR `RetrofitFactory.kt` 20–28 |
| Global de-duplication by media id in the listing | Rejected | Drops legitimate collection entries | SMD test 21–27 |
| A requested item narrowing the result to that item | Rejected | Loses the rest of the collection; an absent item fails the whole request | N12 |
| Changing the WebView user agent to hide the WebView | Rejected | A workaround for server-side detection | CW `WebViewCookieCapture.kt` 168–178, cited as a counter-example |
| Rotating identities or networks, or automatic retry after a limit | Rejected | Evasion of server-imposed limits | Out of scope by policy |
| Keeping a hidden WebView alive indefinitely for background work | Rejected | Unverified, costly, and unnecessary given the pause-and-resume design | §11.4 |

---

## 14. Remaining unknowns and targeted experiments

Each experiment needs the dedicated test account, a physical device or desktop browser, manual pacing, and the stop rule: end at the first rate limit, restriction or challenge. None was run. None is a reason to delay the work in §12.2.

| ID | Unknown | Experiment | Decides | Pass / record |
|---|---|---|---|---|
| **E1a** | Does the official login complete in an unmodified Android WebView? | Probe app (`android-e1-probe/`): load the login page with the default user agent; a person signs in | Whether embedded login is usable (H8) | Session cookie names present after login; no redirect loop |
| **E1b** | From a page in that WebView, can the bridge read tokens and get JSON for the identity probe and one reel query? Which operation ids does the page expose? | Probe "attached" pass: `describe()`, identity probe, one reel query for the tester's own id | Transport A versus B (H9); whether the runtime id tier exists on Android (H7) | Status, content type, booleans and ids only |
| **E1c** | Does the same work with the WebView detached from the window, and when created from a worker? | Probe "detached" pass; then the same from a foreground-service worker | Background behaviour (§11.4) | Same record as E1b |
| E2 | Current ids, variable names and provider flags for: profile, reel, highlight tray, highlight page, search; on which surface each module is loaded | Capture each operation once in a desktop browser; compare with `describe()` on the profile page in the WebView | Built-in table; which sources the resolver can rely on | Per operation: the id the page sends, the id the registry gives, the surface |
| E3 | Tray continuation: operation, variables, page size | Load the tray for a consenting account with more than 100 highlights; observe the second request. Starting hypothesis from the unmerged PR: `after`, `first` on a `_connection` operation | Turning on the continuation switch (H5) | Operation name, variables, page size, final `page_info` |
| E4 | Reel batching limits; whether items inside one reel are ever truncated | Fetch 1, 3, 5 and 10 highlight ids in one request; fetch one highlight known to hold 100 items | Batch size; partial detection | Largest batch that returns every requested reel; item count versus the known count |
| E5 | CDN URL lifetime and rejection shape | Note a URL's listing time; request it at intervals without cookies until rejected | Rendition-cache lifetime; classifier for media | Time to first rejection; status code. **Do not keep the URLs** |
| E6 | What controls served rendition size | Compare candidates for one item with the viewport cookie present, absent, and larger; compare page contexts | Whether the gateway sets a viewport | Candidate dimensions per condition. Evidence that it matters: gallery-dl's `wd` option; HOA sets `wd` and `dpr` (`utils.js` 46–53) |
| E7 | Guest behaviour from a residential or mobile network | Repeat L1 to L4 once each | Confirms or refines "no guest client" | Status and content type |
| E8 | Do the web REST endpoints still answer an authenticated web session? | One request each to the stories and highlight-tray REST paths from the gateway | Whether rank 3 exists as a fallback | Status, content type, top-level keys |
| E9 | Is `latest_reel_media` on the profile object a reliable "has story" hint? | Compare the field with reel results for accounts with and without stories | Skipping a request | Agreement over at least 10 accounts |
| E10 | Response shapes for: private not followed, blocked by target, suspended or restricted, own profile, nonexistent username while signed in | One profile-page load and one profile query per case | `PRIVATE_NOT_FOLLOWED` versus `UNAVAILABLE` versus `NOT_FOUND` | A sanitised fixture per case |
| E11 | Cookie attributes after login; which cookie names page script can read; whether the session cookie rotates during use; a challenge inside a request | Compare cookie **names** in `document.cookie` with the native cookie header; record a challenge response if one occurs naturally | Bridge threat model; cookie synchronisation need for transport B | Names only; status and shape of a challenged call |
| E12 | Cost of embedding a Python tool (only if §11.15 is pursued) | Build a release APK with Chaquopy and gallery-dl for one ABI; measure size and first-call time | The embedding decision (H14) | APK size delta; cold and warm call times |

**Claims carried as unverified until then**

| Claim | Source | Experiment |
|---|---|---|
| More than 35 reel ids per standalone query fails | IL PR #2801 description | E4 |
| The tray pages at about 100 collections | IL PR #2801 description | E3 |
| Tray continuation uses `after` and `first` on a `_connection` operation | IL PR #2801 diff plus the released `NodeIterator` (N3) | E3 |
| The web tray carries only a 150×150 cropped cover | IL PR #2801; contradicted in part by gallery-dl reading `full_image_version` | E2 |
| The profile query needs logged-in cookies | gallery-dl maintainer | E7, E10 |
| `web_profile_info` returns 404 for authenticated sessions | SMD source comment | E8 |
| `/api/graphql` rejects requests from a non-instagram origin | kept source comment | E1b |
| The page served to an Android WebView exposes the same module loader and operation names as desktop pages | **No source** | E1b, E2 |
| A WebView that is not attached to a window keeps executing page script and requests | **No source read here** | E1c |
| Media URLs carry an expiry and signature | Widely reported; only instaloader's 403 handling in source | E5 |
| A non-Chrome user agent lowers video quality | gallery-dl warning | E6 |
| `img_index` is 1-based | Three projects' source (§6.7) | Observable in any browser; not checked live here |

---

## 15. Sources with pinned code references

### 15.1 How to read a reference

A reference such as "GDL 940–945" means lines 940 to 945 of the file named in context, at the commit below. Build a permanent link as `{base}/{path}#L940-L945`.

| Key | Base permalink | Principal files |
|---|---|---|
| GDL | `https://codeberg.org/mikf/gallery-dl/src/commit/d74437d3f900ea879fb6271046f6e342ef7b6c01` | `gallery_dl/extractor/instagram.py`, `gallery_dl/util.py`, `gallery_dl/extractor/common.py`, `gallery_dl/job.py`, `setup.py` |
| GDL-GH | `https://github.com/mikf/gallery-dl/blob/ba971ee32512958dc577c859c48f58261ea07997` | `gallery_dl/extractor/instagram.py`, `README.rst` |
| IL | `https://github.com/instaloader/instaloader/blob/1edcfb49130506d222d53ea283ae94334f99252c` | `instaloader/instaloader.py`, `instaloader/structures.py`, `instaloader/instaloadercontext.py`, `instaloader/nodeiterator.py`, `instaloader/__main__.py`, `instaloader/exceptions.py`, `setup.py` |
| IGR | `https://github.com/subzeroid/instagrapi/blob/1cfc2879f9a65214ace9769b808fe3dbc7b8adbc` | `instagrapi/mixins/story.py`, `highlight.py`, `user.py`, `auth.py`, `private.py`, `media.py`; `instagrapi/extractors.py`, `types.py`; `pyproject.toml` |
| AIO | `https://github.com/subzeroid/aiograpi/blob/14216f6e73deca4f8217d273781d2c8c3e5ecc1e` | `aiograpi/mixins/story.py`, `highlight.py` |
| YT | `https://github.com/yt-dlp/yt-dlp/blob/95d5e79d220e0dfcdedca60c2750b25dc63e7233` | `yt_dlp/extractor/instagram.py` |
| KEPT | `https://github.com/shakibbinkabir/kept/blob/dc2486c052c173c9ddc25510e0bc932e3a43a4e0` | `src/igapi.js`, `src/bridge.js`, `src/pageids.js`, `src/queryvars.js`, `background.js`, `manifest.json`, `CHANGELOG.md` |
| SMD | `https://github.com/th3sull1van/social-media-downloader/blob/c67131ef5bf3c49262fcf14cd2039f379046db6a` | `src/plugins/instagram/main-world/injected.js`, `tools/replay-instagram-highlights.js`, `tests/integration/instagram-highlights.test.js`, `tests/fixtures/extracted/instagram/instagram-highlights-v3.json` |
| IGH | `https://github.com/SN-Koarashi/ig-helper/blob/e8f381965c33a98c8ac16cdd3383465d3deb82d5` | `src/utils/api.js`, `src/functions/post.js` |
| HOA | `https://github.com/HOAIAN2/Instagram-Downloader/blob/6b3e1aa17e8b783e51a6d427d66b9f24e237b27d` | `src/js/stories/story.js`, `src/js/utils.js`, `src/js/post/post-inline-button.js` |
| WF | `https://github.com/Windowsfreak/ig-downloader/blob/b9a5b3e6ddd1dccf579722e33d6d3e937157400b` | `extension/js/bg.js` |
| MM | `https://github.com/MaxwellMetzner/Instagram-Saver/blob/c948fd16a00068ec8ee74316aa517165e2d3803d` | `src/background/instagram/stories.js`, `src/background/instagram/urls.js`, `src/background/plans/selection.js` |
| SVT | `https://github.com/RozhakDev/StoryVault/blob/851808f6e2745d171096082d6944aa25a07a70c6` | `src/shared/config/instagram.ts` |
| TK | `https://github.com/TheKonka/instagram-download-browser-extension/blob/8032a19deabde7c9eafd3c04eb5d0488cebc6467` | `src/xhr.ts` |
| COB | `https://github.com/imputnet/cobalt/blob/a636575b09de1fc55d9b8cd98cac88f5f2f16b42` | `api/src/processing/services/instagram.js`, `api/src/processing/service-config.js` |
| BAR | `https://github.com/KokaKiwi/BarInsta/blob/32fe0edb553f56e700a6a3dac4162965b1b0daf2` | under `app/src/main/java/awais/instagrabber/`: `activities/Login.kt`, `utils/CookieUtils.kt`, `repositories/StoriesService.kt`, `webservices/StoriesRepository.kt`, `webservices/RetrofitFactory.kt`, `webservices/interceptors/AddCookiesInterceptor.java`, `webservices/interceptors/IgErrorsInterceptor.java`, `fragments/settings/MorePreferencesFragment.java` |
| CW | `https://github.com/charleswoo1/video_downloader_android/blob/b322d93e3ba499fea0693b224c7edc63b4f3c50d` | under `app/src/main/java/com/charleswoo1/videodownloader/`: `data/download/http/WebViewCookieCapture.kt`, `PlatformWebLoginConfig.kt`, `AuthenticatedPlatformSessionProvider.kt`, `PlatformCredentialStore.kt`, `CookieScrubber.kt`; `ui/auth/PlatformWebLoginCoordinator.kt`, `PlatformWebLoginScreen.kt` |
| I4J | `https://github.com/instagram4j/instagram4j/blob/db3bea306dc9504d1c964e1ada3f27969229e1d9` | `web/src/main/java/com/instagram4j/web/endpoints/profile/Profile.java`, `Story.java`; `web/src/main/java/com/instagram4j/web/Constants.java`, `Utils.java`; `mobile/src/main/java/com/instagram4j/mobile/endpoints/profile/Profile.java`; `README.md` |
| ININ | `https://github.com/AndroidWithRossyn/Instagram-Downloader/blob/94852939b69b446a6eb41810b1c3f6f9605eee77` | under `app/src/main/java/com/banrossyn/ininsta/story/downloader/`: `LoginActivity.java`, `fragments/HomeFragment.java`, `api/CommonAPI.java`, `api/RestClient.java` |
| MHC | `https://github.com/mhchofficial/InstagramDownloader/blob/7670f3f09cfcf13c31a28a3f0f37c0c933c71d1e` | `app/src/main/java/com/akatsuki/igdownloader/data/remote/InterfaceApi.kt` |
| DAM | `https://github.com/Damian-Bicocchi/InstaDownloader/blob/5d85ba7390555da877ad9d1cd2097ef807d0a37a` | `app/src/main/java/com/example/instadl/network/InstagramClient.kt` |
| ORS | `https://github.com/Orang-Studio/InstaDownload/blob/54eda3269ad9f4d3104dd0106c0a65860f4baed2` | Kotlin sources (no story or highlight request found) |
| NPA | `https://github.com/dilame/instagram-private-api/blob/3a153c4e807049e95d72af67e316d432c2fd1577` | `src/feeds/user-story.feed.ts`, `reels-media.feed.ts`, `reels-tray.feed.ts`; `src/repositories/highlights.repository.ts` |
| PING | `https://github.com/ping/instagram_private_api/blob/0fda0369ac02bc03d56f5f3f99bc9de2cc25ffaa` | `instagram_private_api/endpoints/feed.py`, `highlights.py` |
| SSC | `https://github.com/patermars/StoryScraper/blob/5b1705b2add94ca8695e1bea94decfc614404bb3` | `backend.py` |
| JIR | `https://github.com/jirimdf/InstaDownloader/blob/5c1472c0aeae97b1a4017f6635851f9daef03539` | `main.py` |
| NHC | `https://github.com/noonehp/instagram-highlight-capture/blob/4c33fbda26603e7af94d8d598fc90329b358c6a6` | `capture.py` |

Also cloned, obsolete, not traced further: `Android-Builds/barinsta` @ `52d53c5` (2021), `umerov1999/instagrabber` @ `be48af6` (2020), `drawrowfly/instagram-scraper` @ `63f1ce6` (2022), `postaddictme/instagram-php-scraper` @ `e7a77e1` (2025), `NkeX/Instagram-Story-Saver` @ `efedcb1` (proprietary licence, not usable as a reference).

### 15.2 Key references spelled out

| Claim | Link |
|---|---|
| gallery-dl highlight tray and reel queries | `https://codeberg.org/mikf/gallery-dl/src/commit/d74437d3f900ea879fb6271046f6e342ef7b6c01/gallery_dl/extractor/instagram.py#L940-L957` |
| gallery-dl query-id discovery from bundles | `…/gallery_dl/extractor/instagram.py#L1163-L1196` (same base) |
| gallery-dl connection pagination | `…/gallery_dl/extractor/instagram.py#L1374-L1420` (same base) |
| gallery-dl GitHub copy, REST implementation | `https://github.com/mikf/gallery-dl/blob/ba971ee32512958dc577c859c48f58261ea07997/gallery_dl/extractor/instagram.py#L918-L955` |
| instaloader legacy story query | `https://github.com/instaloader/instaloader/blob/1edcfb49130506d222d53ea283ae94334f99252c/instaloader/instaloader.py#L805-L831` |
| instaloader legacy highlight queries | `…/instaloader/instaloader.py#L936-L955` and `…/instaloader/structures.py#L2068-L2073` (same base) |
| instaloader guest page resolution | `…/instaloader/instaloadercontext.py#L852-L869` and `#L460-L476` (same base) |
| instaloader restriction handling | `…/instaloader/instaloadercontext.py#L494-L512` (same base) |
| instagrapi web stories query | `https://github.com/subzeroid/instagrapi/blob/1cfc2879f9a65214ace9769b808fe3dbc7b8adbc/instagrapi/mixins/story.py#L115-L169` |
| instagrapi highlights (private) | `…/instagrapi/mixins/highlight.py#L40-L116` (same base) |
| instagrapi persisted session state | `…/instagrapi/mixins/auth.py#L1088-L1147` (same base) |
| yt-dlp story extractor and broken user extractor | `https://github.com/yt-dlp/yt-dlp/blob/95d5e79d220e0dfcdedca60c2750b25dc63e7233/yt_dlp/extractor/instagram.py#L702-L767` and `#L632-L634` |
| kept page-runtime query ids | `https://github.com/shakibbinkabir/kept/blob/dc2486c052c173c9ddc25510e0bc932e3a43a4e0/src/pageids.js#L10-L31` |
| kept reel and tray functions | `…/src/igapi.js#L382-L395` and `#L532-L539` (same base) |
| social-media-downloader status model | `https://github.com/th3sull1van/social-media-downloader/blob/c67131ef5bf3c49262fcf14cd2039f379046db6a/src/plugins/instagram/main-world/injected.js#L612-L842` |
| social-media-downloader HTML-at-200 handling | `…/src/plugins/instagram/main-world/injected.js#L208-L236` (same base) |
| ig-helper owner-mismatch guard | `https://github.com/SN-Koarashi/ig-helper/blob/e8f381965c33a98c8ac16cdd3383465d3deb82d5/src/utils/api.js#L96-L170` |
| BarInsta login guard and cookie parser | `https://github.com/KokaKiwi/BarInsta/blob/32fe0edb553f56e700a6a3dac4162965b1b0daf2/app/src/main/java/awais/instagrabber/activities/Login.kt#L23-L39` and `…/utils/CookieUtils.kt#L54-L75` |
| video_downloader_android session validation | `https://github.com/charleswoo1/video_downloader_android/blob/b322d93e3ba499fea0693b224c7edc63b4f3c50d/app/src/main/java/com/charleswoo1/videodownloader/data/download/http/AuthenticatedPlatformSessionProvider.kt#L190-L326` |
| video_downloader_android login coordinator | `…/app/src/main/java/com/charleswoo1/videodownloader/ui/auth/PlatformWebLoginCoordinator.kt#L60-L148` (same base) |

### 15.3 Issues and pull requests cited

| Reference | Used for | How it was read |
|---|---|---|
| [instaloader #2810](https://github.com/instaloader/instaloader/issues/2810) | 4.16.1 stories and highlights return `feedback_required` | Full body |
| [instaloader PR #2801](https://github.com/instaloader/instaloader/pull/2801) | Polaris migration; batch and pagination claims; two user confirmations; operation names, ids and variables | Body, comments, and the diff (`…/pull/2801.diff`, 169 lines, read 2026-12-13). The PR's head commit was not recorded |
| [instaloader PR #2771](https://github.com/instaloader/instaloader/pull/2771) | Request-order dependence of the mobile host; bearer token | Body |
| [instaloader PR #2672](https://github.com/instaloader/instaloader/pull/2672) | Legacy highlight hashes return "Incorrect Query"; web login claim | Body |
| instaloader [#2770](https://github.com/instaloader/instaloader/issues/2770), [#2798](https://github.com/instaloader/instaloader/issues/2798), [#2809](https://github.com/instaloader/instaloader/issues/2809), [#2816](https://github.com/instaloader/instaloader/issues/2816), [#2818](https://github.com/instaloader/instaloader/issues/2818) | Restricted profiles; photo-as-video stories; session-file risk; cookie and login-redirect reports | Titles only |
| [gallery-dl gh#9905](https://github.com/mikf/gallery-dl/issues/9905) | Query-id discovery failure | Body and maintainer comment |
| [gallery-dl gh#9926](https://github.com/mikf/gallery-dl/issues/9926) | Maintainer: logged-in cookies required | Body and comments |
| [gallery-dl gh#9945](https://github.com/mikf/gallery-dl/issues/9945) | Share links for stories; fixed on Codeberg within a day | Body and comments |
| [gallery-dl gh#9374](https://github.com/mikf/gallery-dl/issues/9374) | Move to Codeberg | Referenced from the README |
| gallery-dl [gh#9829](https://github.com/mikf/gallery-dl/issues/9829), [gh#9834](https://github.com/mikf/gallery-dl/issues/9834), [gh#9839](https://github.com/mikf/gallery-dl/issues/9839) | Rejected queries fixed by "automatically collect `relay` parameters" | Titles, and the changelog entry that links them |
| instagrapi [#2751](https://github.com/subzeroid/instagrapi/issues/2751), [#2852](https://github.com/subzeroid/instagrapi/issues/2852), [#2874](https://github.com/subzeroid/instagrapi/issues/2874), [#2890](https://github.com/subzeroid/instagrapi/issues/2890), [#2920](https://github.com/subzeroid/instagrapi/issues/2920), [#2971](https://github.com/subzeroid/instagrapi/issues/2971), [#2979](https://github.com/subzeroid/instagrapi/issues/2979) | Login instability in 2026 | Titles only |

### 15.4 Agent-skill repositories inspected

| Repository | Commit | Files read |
|---|---|---|
| `anthropics/skills` | `c82f95b` | `skills/webapp-testing/SKILL.md`, `scripts/with_server.py`, `README.md` |
| `obra/superpowers` | `522986d` | `skills/systematic-debugging/SKILL.md`, `skills/verification-before-completion/SKILL.md` |
| `lackeyjb/playwright-skill` | `dd47a6a` | `skills/playwright-skill/SKILL.md`, `run.js` |
| `SimoneAvogadro/android-reverse-engineering-skill` | `83b7175` | `SKILL.md`, script list, `install-dep.sh` |
| `amit-nayar/android-adb-skill` | `70f9576` | `skills/android-debug/SKILL.md`, skill list |
| `rcosteira79/android-skills` | `fa39ae2` | Skill list, `android-debugging/SKILL.md` header |
| `CripterHack/ig-downloader-skill` | `2462abe` | `SKILL.md`, `README.md`, `instagram_downloader.py` (header and session functions) |
| `mohitagw15856/pm-claude-skills` | `e987bc0` | `skills/instagram-post-downloader/SKILL.md` |
| `moboutrig/instagram-claude-skill` | `9e6797f` | `SKILL.md`, `references/` |
| `ComposioHQ/awesome-claude-skills` | `be2a406` | `README.md`; directory check |
| `travisvn/awesome-claude-skills` | `1da55aa` | `README.md` (no Instagram entry found) |
| `VoltAgent/awesome-agent-skills` | `80e3aae` | `README.md` |
| `incogbyte/android-reverse-engineering-claude-skill` | `68ba6ce` | Existence and README description only |

### 15.5 Test artifacts

The tests behind §10 are delivered in `test-artifacts/` (and `test-artifacts.zip`). Its `README.md` gives the commands; `upstream-pins.tsv` lists the nine upstream commits the tests clone; `results/` holds the JUnit XML, `summary.json`, and a per-test catalogue naming the function exercised, what is stubbed, and whether upstream code or the reference model runs.

The harness of the first pass was not preserved. What is delivered is a reconstruction plus the tests added in the completion pass (§10.2).

### 15.6 Platform and vendor documentation

Read on 2026-12-13. These are documentation statements; none was verified by execution.

| Statement used | Source |
|---|---|
| `evaluateJavascript` "Asynchronously evaluates JavaScript in the context of the currently displayed page"; "must be called on the UI thread and the callback will be made on the UI thread" | `https://developer.android.com/reference/android/webkit/WebView` |
| `CookieManager.getInstance()` "Gets the singleton CookieManager instance"; `flush()` "Ensures all cookies currently accessible through the getCookie API are written to persistent storage" | `https://developer.android.com/reference/android/webkit/CookieManager` |
| `WebViewCompat.addDocumentStartJavaScript`: a script "executed in any frame whose origin matches allowedOriginRules when the document begins to load"; `addWebMessageListener` | `https://developer.android.com/reference/androidx/webkit/WebViewCompat` |
| Chaquopy: `minSdk` "must be at least 24"; "The Python interpreter is a native component"; "Each ABI will add several MB to the size of the app, plus the size of any native requirements"; app-bundle features "won't help much" | `https://chaquo.com/chaquopy/doc/current/android.html`, `https://chaquo.com/chaquopy/doc/current/faq.html` |
| Chaquopy licence: MIT | `https://github.com/chaquo/chaquopy` (`LICENSE.txt`) |
