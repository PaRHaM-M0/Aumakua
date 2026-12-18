# Anonymous Instagram story tools: source audit and live acceptance gates

## Acceptance baseline

The user's beta19 phone report takes precedence over the earlier green offline CI: the login form is blank, profile grid images are missing, and stories/highlights do not work. beta19 is **not an accepted fix**. A successful synthetic Chromium/media pipeline is not evidence that Instagram or an anonymous provider accepts the phone's real requests.

The request is specifically to investigate public stories/highlights **without requiring the user's Instagram login**. That is a legitimate architecture to investigate. It must not be confused with the stronger, unproven assertion that every such service accesses Instagram without any server-side account, paid upstream or cache.

## New live result: actual anonymous original video download

The source-reviewed Socket.IO provider produced a real transfer in [run49175457559](https://github.com/PaRHaM-M0/Aumakua/actions/runs/49175457559), check `151275814349`:

- No Instagram username/password, Instagram cookies, account session or copied signing keys were supplied.
- Public lookup `realrudyreyes` returned **2 video story records**, each with image and video handles.
- One original rendition transferred as **video/mp4, 3,999,128 bytes**, then passed `ffprobe` video-stream/dimension validation.
- Its poster transferred as **image/jpeg, 47,370 bytes**, also passed `ffprobe` dimension validation.
- Returned values are opaque service media handles, **not direct URLs**. The normal public download contract wraps them as a URL-encoded `url` parameter at `https://cdn.iqsaved.com/img2.php`. It serves both video and image despite the endpoint name.
- The first protocol-only probe returned records but refused to fetch unreviewed/opaque values. A subsequent transfer attempt exposed a missing local ffprobe binary; that was an environment/validator error, **not a provider failure**. Installing ffmpeg explicitly yielded the result above. Earlier tentative transfer failures are superseded by this actual evidence.
- This verifies current active stories for the supplied username in the CI environment. It does **not** prove retrieval of the historical, possibly expired story ID, Android phone acceptance, highlights, every account, or indefinite third-party availability.

`AnonymousStories.kt` now independently implements the bounded public handshake/search flow and opaque handle resolution. The logged-out `SessionApi.activeStories` path no longer first depends on Instagram profile GraphQL. Signed-in/private paths remain unchanged, and refusal of an authenticated request never falls back to a third-party provider. `SessionStore` is never provided to this new client. Its requests disable redirects, automatic connection retries and credential forwarding, cap responses at2MB, limit polling and validate IDs/media origins. No empty list is accepted without explicit successful `user.reels` schema. Image/video missing renditions are errors, not falsely downloadable rows. Grid/download referers recognize only the exact reviewed proxy path.

The profile browser now exposes a public-stories action even if the unrelated Instagram profile lookup failed, with a localized third-party disclosure. Highlights remain clearly unsupported by this new route; no endpoint is invented.

Android compile/unit CI for source commit `baf07c5` succeeded in run49175689497. API29 device tests passed; API33 had one settings-navigation timing failure in `DeviceSmokeTest`, not a media/network success. The test now waits explicitly for the destination semantics rather than using a sleep. Seven new JVM tests cover anonymous handshake/ping, no credentials, refusals/redirects, private/missing renditions, unverified emptiness and safe proxy origins. An opt-in Android `AnonymousStoriesLiveTest` has been added locally and still needs its compiled/live-device check. It downloads bounded actual video bytes and checks Android `MediaExtractor` video tracks, not a mock.

## Source-reviewed candidates

Only source was read. Downloaded repositories were not installed or executed. Source snapshots are local-only under `.local/story-research/`. A repository description or recently updated metadata is not a working-network test.

| Project / pinned revision | Actual implementation | Assessment |
|---|---|---|
| [CodeDotJS/instory](https://github.com/CodeDotJS/instory/blob/4e69b32d7bc544da42fb30a8a6886193584b8cb8/index.js) | GET `api.storiesig.com/stories/<username>`; reads `items[].image_versions2` / `video_versions` | MIT client, no end-user login. Depends entirely on an external StoriesIG backend; not an independent Instagram extractor. Source last pushed in 2018. |
| [InvertedX/instory](https://github.com/InvertedX/instory/blob/f3e8aa410bddb5cc64ee6dc2e823c041cddfe733/lib/utils/api.dart) | Same backend, `/stories/<username>`, `/highlights/<username>`, `/highlight/<id>` | Actual source for a no-login user-facing stories/highlights app, but same unverified external dependency. |
| [CodeDotJS/instories](https://github.com/CodeDotJS/instories/blob/778d481cb7ac598552e2325eed2763e36c7a60d1/cli.js) | CLI delegates to npm `instory` | Not an independent second extraction technique. |
| [noohgnas-dev/storiesig](https://github.com/noohgnas-dev/storiesig/blob/7b655f5daaf741d912c4726816f62768f7fd93f8/storiesig.py) | `storiesig.info/api/ig/userInfoByUsername/...`, then `/stories/<pk>`; highlight HTML parsing | No end-user login, but external proxy dependency and unsafe `verify=False`; do not copy its TLS weakening. |
| [gkfeed/parser](https://github.com/gkfeed/parser/blob/e6f41f97bcf68fe343121b0463e2f79278e773a3/app/parsers/stories/selenium.py), [page controller](https://github.com/gkfeed/parser/blob/e6f41f97bcf68fe343121b0463e2f79278e773a3/app/parsers/stories/page.py) | Normal Selenium browser loads `anonyig.com/en/iganony/`, fills public username, selects Stories, waits for visible `.profile-media-list__item a.download-btn[href]` | MIT, strongest source-level model found for a browser-mediated no-user-login provider. Correctly distinguishes `empty_unverified`, disabled tab, loader, service errors and media links. Backend is still AnonyIG, not open-sourced Instagram access. No live media success established here. |
| [noaribote/Instagram-Data-Viewer](https://github.com/noaribote/Instagram-Data-Viewer/blob/e68e027d60d4f254acaad3644ff9b7b83bbcfebb/services/save--storiesig.py) | Playwright opens StoriesIG; fills search, switches tabs and extracts download anchors | Another browser-mediated approach, not an independent backend. License metadata is `NOASSERTION`; audit exact license before reuse. |
| [Ivenaccip/Instanavigation](https://github.com/Ivenaccip/Instanavigation/blob/4c8a2696df9ae0c980b5663cd61c9335c60bbcbc/stories.py) | Selenium opens `instanavigation.com/user-profile/<username>/`; GUI automation saves media | No user IG login in this path, but brittle third-party UI/desktop mouse automation; no declared license in API metadata. Do not port the GUI automation as an Android extraction engine. |
| [worknaw/storiesig](https://github.com/worknaw/storiesig/blob/6b6ffbcaeec6b0cc06ab4e58f3f9c757ed4f0b65/server.js) | Express wrapper sends server-side `process.env.IG_COOKIE` to Instagram | Demonstrates precisely how a site can be login-free for the visitor while its server uses a logged-in account. Not a cookie-free/self-contained Android solution. |
| [kaex/insta-story](https://github.com/kaex/insta-story/blob/766b73af602155df8fc932a8eef52e878834103f/class.instagram.php), [README](https://github.com/kaex/insta-story/blob/766b73af602155df8fc932a8eef52e878834103f/README.md) | Reads `cookie.txt`; README explicitly requires logging in and exporting cookies | The description says anonymous, but the source/instructions require a session. Not a no-login replacement. |
| [Instaloader](https://github.com/instaloader/instaloader/blob/1edcfb49130506d222d53ea283ae94334f99252c/instaloader/instaloader.py) | `get_stories` and `get_highlights` have `_requires_login` | Strong maintained extractor, but not an answer to the no-login requirement for these surfaces. |
| [instagram-php-scraper](https://github.com/postaddictme/instagram-php-scraper/blob/e7a77e13a82a78f504d000a0131b324153f4aea4/examples/getStories.php), [highlights example](https://github.com/postaddictme/instagram-php-scraper/blob/e7a77e13a82a78f504d000a0131b324153f4aea4/examples/getHighlights.php) | Both examples explicitly call `login()` | Not a no-login stories/highlights solution. |
| [guapier/AnonyIG](https://github.com/guapier/AnonyIG/tree/5c2161f56d5eb0d4066a4fbe6077a9e72363e970) | External AnonyIG API client and dynamic signature-key extraction; documented features are user info/posts/post detail | No declared license; no demonstrated stories/highlights support in its API module. No copied keys, signature extraction or TLS impersonation was executed/integrated. Not accepted as a solution based on its name. |

Other candidate README/code checks included `naer2/instagramStoryDownloader` (configured login), `dvingerh/PyInstaStories` (username/password or existing session), and `drawrowfly/instagram-scraper` (no-login post/profile marketing does not establish anonymous story support).

## Live checks, not repository claims

Scripts are original, bounded diagnostics in this repository:

- `tools/anonymous_story_probe.py`: fixed public samples, no Instagram account, no copied service secrets, no certificate disabling, no proxy rotation, no arbitrary input, same-origin redirects only, aggregate schema/status output only.
- `tools/anonymous_story_browser_probe.py`: ordinary Chromium, no stealth patches, credentials, CAPTCHA interaction or signature reverse engineering. Uses reviewed public page selectors. HTTP 401/403/429 or a displayed challenge stops that service. A media success requires actual bytes plus ffprobe validation, not just an HTTP200 page or an anchor.

First HTTP run [49174026280](https://github.com/PaRHaM-M0/Aumakua/actions/runs/49174026280), diagnostic job `151271243055`:

- Legacy `api.storiesig.com` story request: transport failure.
- Legacy `storiesig.info/api/ig/...` profile request: HTTP403.
- `anonyig.com/` entry: stopped on redirect/challenge boundary; not evidence of media access.
- Official Instagram login/profile HTML: HTTP429 from this CI environment. This does **not** prove the user's phone has the same cause, and does not prove Instagram always requires login.

First browser run [49174406190](https://github.com/PaRHaM-M0/Aumakua/actions/runs/49174406190), job `151272459003`:

- AnonyIG and StoriesIG: no search field/media links found at inspection time.
- Instanavigation: browser timeout.
- None produced a validated media download. The initial browser probe inspected immediately after navigation; a follow-up adds bounded hydration waiting and main-document HTTP statuses before drawing a conclusion.

Follow-up [49174532588](https://github.com/PaRHaM-M0/Aumakua/actions/runs/49174532588), job `151272859771`:

- AnonyIG ordinary Chromium main document returned **HTTP451**; no search form/media proof. This is a refusal, not a reason to introduce proxies or stealth.
- StoriesIG main document returned HTTP200, but the bounded wait did not find the reviewed public search/download UI.
- Instanavigation navigation timed out.
- Instagram login/profile HTTP fetches returned HTTP200 with a password input in the HTML. This supersedes the earlier CI429 as a description of this particular later request, but still says nothing about successful rendering or authentication on the user's phone. The broad `has_challenge` string scan includes script text and is not a confirmed visible CAPTCHA.
- **That follow-up produced no validated media file.** Later Socket.IO checks did, as recorded at the top. Operational CI success for the diagnostic script alone is not extraction success.

A later source review found [skyhong2002/chumei](https://github.com/skyhong2002/chumei/blob/ab228487cb941a1ae71d867714f563ded72a27c2/scripts/story_viewers.py), MIT. Its `InstaStoriesViewer` client uses a normal anonymous `/connect/` token and Engine.IO/Socket.IO polling to request `serverType: stories` from `insta-stories-viewer.com`. This is distinct from both Instagram account GraphQL and the old StoriesIG endpoints. Its normalized output is an image/thumbnail story feed: that code alone is **not proof of original video downloads or highlight support**. Its other provider's dynamic signature-key extraction was not run or integrated.

`tools/anonymous_story_socket_probe.py` independently checks the public handshake/search flow once, with bounded polling, in-memory service-only cookies, no copied keys, no tokens/URLs in logs and actual media validation if a served rendition is returned. Run `49174886591` returned 2 video records with opaque handles. Follow-up metadata run49175156785 confirmed image/video fields. Run49175300679's transfer was inconclusive;49175388167 exposed missing ffprobe. Actual validated transfer is recorded at the top of this report.

## Implementation conclusion

The research does find real no-Instagram-login client approaches. The viable **architecture** is a clearly disclosed public-provider adapter using its ordinary public protocol (browser UI where needed, or the now-validated public Socket.IO flow), not another account-required Instagram GraphQL call labeled anonymous.

Acceptance requirements for integrating such a provider:

1. Show which external service receives the public username/link. Keep anonymous provider mode separate from account mode; do not silently transmit saved Instagram cookies, account IDs, tokens or account-only content.
2. Use the provider's ordinary public UI/session flow. Do not copy exposed keys, disable TLS validation, solve CAPTCHAs, rotate proxies or hide a refusal with retries.
3. Verify the requested profile and the active Stories/Highlights surface before consuming download links. A cover, post grid, empty loader or subscription/error page is not a story result.
4. Keep the complete collection and media identity; reject unverified empty results. Expired stories are not evidence of an extraction regression or success.
5. Allow only reviewed HTTPS media/download hosts, preserve served signed URLs, validate bytes and decoded image/video content, and keep source provenance in the result.
6. Require at least one **live**, public image story and video story transfer, highlight discovery plus a multi-item highlight, and a phone rendering/transfer test before calling this a working replacement.

No broken legacy endpoint was integrated as a new default, and no new release should be represented as fixing anonymous downloads without that live acceptance evidence.

## Additional highlight-specific source research

- [Mohammad-Momeni/InstaStore@114b4b8c2980ec0d0e48f51e90150af2ec53a57a](https://github.com/Mohammad-Momeni/InstaStore/blob/114b4b8c2980ec0d0e48f51e90150af2ec53a57a/main.py), AGPL-3.0: issues an ordinary public Stealthgram session at `/`, then sends `highlight/get_stories` (IDs) or `user/get_highlights` (owner ID) in JSON to `/api/apiData`. This is a meaningful no-end-user-login highlight mechanism, not an Instagram session. No source code was reused. Independent, bounded `tools/anonymous_highlight_probe.py` was run against the supplied highlight in49175777919; the public origin failed transport (`URLError`) before a verified highlight response or bytes. No cookies, response bodies or full media URLs were logged. This cannot be reported as working highlight support.
- [mpython77/instaharvest_v2@244ef12a26d61be6407a9f3edc149e2bd7241387](https://github.com/mpython77/instaharvest_v2/blob/244ef12a26d61be6407a9f3edc149e2bd7241387/instaharvest_v2/anon_client.py), MIT: `public.get_highlights` delegates to anonymous mobile `/highlights/{id}/highlights_tray/`. It returns highlight covers/count metadata, not demonstrated original highlight media bytes. No package executed or protection-impersonation code adopted.
- `yannklein/bicycle-map/utils/getInstaHighlights.js` delegates to a paid RapidAPI/RocketAPI endpoint and embeds an API credential. That credential was not used, copied into tracked files or sent in any request. Not a freely usable no-login backend.
- [zanegiluyy-maker/Scraper-By-Zane](https://github.com/zanegiluyy-maker/Scraper-By-Zane/blob/main/igstalkScraper.js) independently corroborates the public Socket.IO service and `/img2.php` proxy for both opaque video and image handles; no code reused.

## Real Android gate found a material provider-identity difference

Run49176559458 built beta20/code22 but **failed both Android live gates** with `viewer-id`. This was deliberately not released as a successful fix. All74 methods ran; the only failure was the real public-service identity parser. Diagnostics49177256502 and49177356210 established that the provider returns random seven-character opaque labels for records, not Instagram decimal IDs. Those labels must **not** be base64-converted into fake Instagram story IDs.

The implementation now keeps a namespaced provider identity. It uses a SHA256 of the served stable rendition filename where available (otherwise the opaque media handle) for local selection/deduplication, never for claiming an original Instagram identity. The underlying source permalink is the real username story-tray URL; an explicitly app-local `aumakua_public_story` fragment carries only the local content key. The parser validates this fragment's syntax and only preserves it for that tray path. Other tracker/fragment stripping, supplied numeric story IDs, highlight selection/owner and slide5 remain unchanged.

A pasted numeric story link cannot be matched to this provider's opaque records. The UI explains this and offers current provider-served stories as a **separate explicit action**, never silently downloads a different item or calls an unverified identity expired. Batch resolution also fails closed instead of substituting unrelated records. Highlight extraction is still not provided by this route.

Source96b4e92 is under live Android test in run49177644784. Compilation/device outcomes remain pending at the time this section was written; the earlier APKs are not final verified artifacts.

Additional attribution diagnostic49177683689 verified that public `user-info` returns the exact requested `realrudyreyes` username and explicit `is_private=false`. Its account `id` also differs from the supplied original numeric owner ID, so it too must be treated as provider-scoped, not used as an Instagram owner hint. The probe did not log the account ID, cookies, tokens or full media URLs. This verifies the provider's own attribution, not an independent Instagram account validation or the recency of records (no `taken_at` was supplied).

Attribution follow-up49177817694 additionally confirmed that the **story response itself** contains the exact username, explicit Boolean `is_private=false`, and the same stable rendition filenames despite changing seven-character labels. The runtime parser now requires those owner/privacy fields to match, not just a successful `reels` array. Source746e33f is the final candidate scheduled for a fresh complete live Android run; no success is presumed.

## Final verified candidate, not complete task acceptance

[Run49179326814](https://github.com/PaRHaM-M0/Aumakua/actions/runs/49179326814), source **0b8a83046b385e7054ba742ed776a702574ac3dc**, passed unit tests, ARM64 build/audit, complete API29/API33 suites and two repeated critical-class suites per API. `AnonymousStoriesLiveTest` executed without skipping on **both** APIs and transferred the public video through the actual Kotlin client, then validated Android MediaExtractor video tracks. This is materially stronger than the earlier Python-only/fixture evidence, but it is not a user's phone, not full frame decoding, not an original numeric-ID match and not anonymous highlight acceptance.

Run49178244655 had already passed the real live transfer on both APIs, but API33 failed the settings UI test; the final run waits for removal of the outgoing batch destination before selecting a root tab, uses unmerged quality semantics and asserts the selected tab/quality dimensions. It did not suppress the failing test or remove assertions. API29/API33 are now both green.

Beta20/code22 is available as an explicitly limited experimental public-stories build. Exact source/APK/signature/artifact identity and user instructions are in `beta20-delivery.fa.md`. **Anonymous highlights, the original numeric story target, phone login and original post-grid images remain unverified/unresolved. Do not describe the whole task as done or assert90% confidence in those surfaces.**

## Second source review and public collection transport (beta21 candidate)

Source discovery: `rzkrohan/scraper/download/instastory.js`, blob
`3dfb2921b34364d3c4a0c857c77686b89050f807`, identified public `snapinsta.im/process`
forms and highlight tray markup. No scraper source was copied or executed.
Reviewed live public `/assets/js/profile-viewer.ff2c62f80947.js` independently:
`POST /viewer-api`, form `username,session,section,highlightId,cursor,locale,format`.
The viewer session is issued by this public service, **not** an Instagram account
session. Runtime keeps it transient and never sends SessionStore or account cookies.
No JavaScript is executed; no CAPTCHA, TLS override, credential or secret API key.

Evidence (redacted schema annotations accessible through GitHub Checks API):
- 49185860766 / check151309236345: profile response246321 bytes, four highlight buttons;
  not yet media evidence.
- 49186107778 / check151310035297: listed highlights17888941602399281,
  17910812672814406,17935181467584212,18287421988077403. Opening the first via
  `/viewer-api` produced one video; HTTP video/mp4,65536 prefix bytes, MP4 `ftyp`.
  No cursor in that response. These identities are provider-reported, not independent
  original Instagram highlight authentication.
- 49186455641 / check151311174982: direct supplied story4051471733541466264,
  scoped `/process` response3915 bytes, exactly one video and gallery owner
  `realrudyreyes`;65536 MP4 prefix bytes, SHA256
  `510c062ea654b5e1e8d87f16d290b9e23a5470d9c0723253b1ccda6019a7baa2`.
  Negative control1000000000000000000 for the same username returned404, not the
  same/current first story. The response does **not** echo the original numeric ID;
  evidence is request-scoped extraction plus owner/single-item/negative-control checks,
  not an independent comparison to Instagram or the Telegram bots.
- The older supplied highlight18149629162594703 is absent from the current returned
  tray; both its section request and direct `/process` link returned502. Do not
  substitute a listed highlight or call this supplied fixture solved.
- fabula@800130d9f9f7d6f92d4842ef76a9cb624e8c5494 actual Go source identified
  api-ig.storiesig.info endpoints; highlight request403 stopped that origin without
  retry. Other routes were deliberately not attempted after refusal.
- instanon@20320bf4b5ad6e0ea1ba153a5840d2330b0054b8 uses a legacy origin that
  failed transport. Saveig failed transport. Saveclip's public scripts expose
  verification/CAPTCHA; no challenge solving adopted. Galion's advertised highlight
  function is an auth-required stub. FlowExtract/nightking source snapshots are
  README-only Apify showcases, not extraction implementations. Instadrop's worker
  extraction source is absent. Xtra01 web application delegates to an authenticated
  SessionManager/Instaloader, not a new anonymous extraction backend.

`PublicCollections.kt` is an independent bounded HTML parser (jsoup1.18.3/MIT).
It allowlists direct HTTPS CDN media, rejects redirects, sends no cookies, verifies
public viewer username and membership in the returned tray, follows all explicit
cursors with bounded duplicate/deadline guards and rejects partial/stalled results.
Collection item identities are namespaced content keys, **not** fabricated numeric
Instagram IDs. Exact story extraction sends the exact link, rejects profile-tray
responses, checks one matching gallery owner and exactly one distinct item.
Signed-in account paths are unchanged and never fall back after account refusal.

Candidate782afb4 completed Android run49186354011 with liveAnonymous=true:
unit tests, ARM64 build and full API29/API33 suites all succeeded. On both APIs,
all three AnonymousStoriesLiveTest methods executed (skipped=False), including
the exact supplied story and a real listed highlight's complete video transfer
and positive-dimension MediaExtractor video track validation. This is not full
frame decoding. Follow-up candidate adds explicit tray pagination and passes
the current browser username when opening a highlight after restored navigation;
a fresh final live run is required before delivering that updated source.
MP4 prefixes alone are not full downloads or decoded video acceptance. Phone login,
original profile grids and the old supplied direct highlight remain separate and
unresolved. UI removes the duplicate top Stories/anonymous notice and uses
Highlights / هایلایت in the original bottom category row.


Final-candidate gate49187372447 caught a real missing-thumbnail problem on API33
instead of treating the earlier video transfer as complete UI acceptance.
The stronger assertion is retained. Reviewing the service's public
`/assets/js/media-tools.js` found its explicit `previewFallback`: image proxy
`instacdn.beubagah.com` carries a base64url-encoded original CDN URL in `u`.
The app now implements that documented fallback locally, revalidates the decoded
HTTPS CDN host/port/credentials, and requests only the original CDN (never the
proxy or arbitrary decoded host). Negative tests cover local/unreviewed targets.
This is not guessing/decrypting the old Socket.IO provider's opaque handles.
A new full live Android run is required for the thumbnail correction.


### Final beta21 live acceptance for implemented surfaces

Run49188084096, attempt2, sourcee1efc78d98c2edf0c4f130fc741852668ce24744:
**SUCCESS** for unit/build, full API29 and API33 suites and two critical-class
repetitions per API. All three live anonymous methods executed, skipped=False,
on both APIs: old public story transport, exact supplied story4051471733541466264,
and listed highlight tray -> collection -> full video transfer. Android
MediaExtractor validated positive-dimension video tracks (not full frame decoding).
The retained all-items-thumbnail-address assertion also passed after the reviewed
preview fallback fix. This does not establish original phone-grid rendering.
Attempt1 was a Maven429 dependency-fetch failure; one retry after cooldown passed.
No failure was erased or reclassified as a success.

Build identity, APK artifact16706917665, evidence artifacts and unresolved original
highlight18149629162594703 / phone login-grid boundaries are recorded in
`research/beta21-delivery.fa.md`. This replaces the earlier pending candidate status,
not the explicit unresolved fixture limitations. No production merge or release.

## beta21 phone rejection: actual application routing defects

User phone acceptance supersedes the earlier helper-only live evidence. User reports
only the realrudyreyes exact story4051471733541466264 works; profile stories/highlights,
shared highlight17924033100182948 (selected3970819258341071671_1428711664), exact
nealsoltani story4051165640632907614 and login fail. Do not describe beta21 as a
working highlight UI release.

Source audit found two concrete application defects missed by helper tests:
- PreviewViewModel unconditionally intercepted every Parsed.Highlight with a login
  requirement, before the public extraction code could run.
- InstagramAccessPolicy still required an account for logged-out highlight/highlights
  profile tabs. Its old unit test actually asserted that obsolete behavior.
- Profile stories still used the older Socket.IO provider, not the new public profile
  transport. PublicCollections also discarded already-loaded profile story HTML and
  issued an unnecessary stories-section POST. The first real Compose button test
  caught collections-http-503 in run49262836523 on both APIs.

Corrected the logged-out route gates, retained signed-in account consent boundaries,
connected profile stories to the public collection transport, reused the actual story
section already returned in the profile, and independently implemented the reviewed
service's ONE explicit local_busy503/Retry-After retry (never403/429/challenges).
Shared highlight links now have a credential-free request-scoped path even without
prior profile navigation or an official Instagram owner-ID lookup; its availability
is still provider-dependent and is NOT proof the newly supplied highlight works.

New PublicCollectionsUiLiveTest clicks the actual Stories and Highlights chips with
no usable Instagram profile metadata and no logged-in session, checks that login was
not opened, requires nonempty story/highlight collections and opens a highlight tile.
The second method exercises PreviewViewModel using a collection registered by the
public tray (not proof of standalone new shared-link extraction). These assertions
were not removed after the503 failure. The final CI gate additionally requires both
UI methods to be present in XML, executed, not skipped and without failure/error.
Its notice is emitted before GitHub's per-step notice cap, which otherwise hid the
later alphabetic test classes. Offline gate checks reject missing/skipped results.

Latest supplied fixtures, not replaced by existing passing fixtures:
- Probe49262438602/check151559566779 and49263203093/check151562179583:
  nealsoltani exact story404; new highlight direct502. The exact new highlight also
  returned502 through the public viewer session's highlight section. These are not
  independently proven expiration/removal and are NOT resolved.
- Source-reviewed alternate instacognito protocol from RifaiAl31/wa-bot-by-rifai,
  scraper blob40c3869c935196c98e743fbe50579d95c985b36a: ordinary public page403 in
  CI49263010101/check151561537467, then origin stopped. The source's CAPTCHA/browser
  automation was NOT executed or adopted. pranavpatil70/instagrab delegates to a
  configured RapidAPI credential, not a zero-configuration extractor.

Login change is a narrow unverified compatibility candidate: retain the installed
WebView's real Chromium version but remove embedded-only '; wv' and 'Version/4.0'
UA markers before loading the official login page. No password interception, TLS
bypass, cookie import or account-verification relaxation. This does NOT establish
successful login on the user's phone; do not call login fixed.


Final correction run49265364256, source87eaa42e36eee2cc5e0c38fd9afb1190cb19a729,
completed SUCCESS: unit/build, full API29/API33 suites and repeated critical gates.
Both checks151571132343 and151571132368 explicitly report the two required
PublicCollectionsUiLiveTest methods executed, skipped=False, failures=0, backed
by mandatory XML presence/result checks. This verifies the fixed actual profile
buttons and registered-highlight preview path, NOT the two failing new targets or
phone login. APK artifact16740925686 and all identities are in beta22-delivery.fa.md.
