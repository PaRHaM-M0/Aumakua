# Beta 31 — regression investigation and media acceptance

Candidate: **3.1.0-beta.31 / code 33 / com.aumakua.app.trial.b33**.
Source: `e6762122c9e54b9c309e34b45cb62dda94c3ef18`; final app/UI source change `55fc62b`, with subsequent test and read-only diagnostic refinements.
This is an experimental installable candidate, **not a claim of ≥90% Instagram post/cover reliability**.

## Beta 25 comparison

Compared `a844d57` (1.2.0-beta.25, code 27) with the candidate, including `PublicInstagramClient`, `SessionApi`, `PublicProfileHtml`, `BestImage`, and `BrowserScreen`.

| Area | Beta 25 | Candidate / finding |
|---|---|---|
| Fresh profile screen | Initial `fetch("profile")` loaded the header, not the post list | The earlier beta30 fix explicitly fetches posts on entry; kept. Therefore the beta25 source itself does not prove the whole fresh-profile pipeline worked. |
| Anonymous timeline | Embedded page connection / opaque Relay pagination, then bounded legacy hash fallback | Same fundamental paths remain. Later changes retain a page's opaque Relay identity even when its first connection is absent; no removed working feed path was found. HTTP 401 / 429 remain real failures, not successful empty lists. |
| Account profile timeline | Document `39527599490219966` | Source-reviewed current `29104886249145907`, introduced in beta30, kept. No blind rollback to the old document. |
| Account post details | Logged-out root document `27130156389949648`, numeric `media_id` | **Fixed in beta31:** signed-in shortcode web-info document `27128499623469141`, `shortcode` and AIGM flag; consume `data.xdt_api__v1__media__shortcode__web_info.items`. This was a stale operation, not proof of why every profile timeline fails. |
| Covers | Largest served candidate | Served medium grid rendition first, ordered real-image fallbacks, image decode/error/retry state; full-resolution download selection is separate. Offline decode coverage is not live acceptance. |
| One action / one page | Subsequent versions changed browsing volume | Keep the one-page-per-action policy rather than reintroducing large hidden crawls. |

Account post contract reviewed against public Instaloader `structures.py` at the previously reviewed `1edcfb49130506d222d53ea283ae94334f99252c` contract (and checked against current source). New Android fixture checks exact document/variables, decoded media candidate and owner; it is **not real-account proof**.

## Exact reported external links

Credential-free diagnostic run: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49445597631

### Pinterest `https://pin.it/4qgNPmofs`

- Resolves to `Parhamofficial/blue`, board **Blue!**, ID `845902811200357663`.
- Official resource request: **HTTP 403** on the CI network.
- Independent public embed: **48 image records**, board's reported counter **47**, no video/story/embed records in this snapshot. A counter is not used to discard newer valid pins.
- New production path uses that public embed for small boards only after exact board path/identity and count-coverage checks. Larger/incomplete listings still require pagination; no silent RSS substitution.
- Missing references can be excluded only with the existing exact-count and coverage safeguards; they are reported in export notes. Rate limits are not retried through another image rendition.
- Original image download now tries one same-hash canonical Pinterest CDN original candidate before the actually advertised image renditions. A candidate is **not** declared available or given fabricated dimensions. Image HTTP refusal falls back to the served image; video posters are never substituted for video.
- Diagnostic transferred and fully decoded one sampled original at **768×1365**, versus the served **564×1002** rendition, **86,121 bytes**. The other two sampled original candidates were unavailable. Therefore **not every image is guaranteed original resolution**. This behavior applies to RSS photos too, without pretending RSS is the entire board.

### YouTube `https://youtube.com/shorts/AVgcB5JUAAA?is=BdZtCpBlgq_yTqNQ`

- Exact video ID preserved after share-parameter normalization.
- Current pinned engine **2026.12.12** still returned a **verification refusal** in the independent diagnostic.
- No credentials, bot/challenge bypass, arbitrary mirror, fabricated formats or thumbnail-as-video fallback added.
- This request remains **unresolved** unless the actual Android live transfer gate demonstrates otherwise. Updating an already-current version would not establish a fix.

## UI scope

- External multi-item previews, including Pinterest boards/RSS, now use **three compact columns** with square, rounded media tiles.
- Selection and opening details are separate actions. The detail dialog retains caption, thumbnail download and video-quality access; the screen retains select-all/clear, ZIP and selected/all downloads.
- Single external media retain a larger detail card. Headers/errors/board mode controls span all columns.
- Archive media now always use its existing three-column grid instead of defaulting to a tall list. Existing Instagram preview/profile/favorites and Monitor media grids remain three-column.
- Download job/status controls, settings, category dialogs, search suggestions and batch text input are not media-gallery layouts and remain controls/lists rather than squeezing their controls into media tiles.

## Request-by-request carry-forward checklist

| Request | Status in this candidate |
|---|---|
| Instagram post list + every sampled cover | Live gate retained; **do not claim fixed from fixtures**. Final result below. |
| Beta25 regression investigation | Completed source comparison; stale account post-detail operation fixed; universal timeline cause not established. |
| Exact Pinterest full board / improved quality | New independent count-checked public embed path and real original-request/fallback pipeline; final Android result below. RSS remains explicitly partial. |
| Exact YouTube Short with audio | Verification refusal reproduced; **unresolved**, not marked healthy. |
| Compact three-column media galleries | External grid + archive enforced; focused layout/selection/detail regression added. |
| Story owner errors, `@mctes`, Monitor `officiallymcconaughey`, saved collections | Prior routing/owner checks preserved; no real-account evidence in this turn, **not newly accepted**. |
| Profile/preview intermittency | Header/content separation and refusal handling preserved; upstream/account reliability not guaranteed. |
| One Home search, fuzzy/display-name search, Vin Diesel, keyboard exact lookup, follower sort physically right/descending | Existing work preserved; not independently revalidated on the user's account in this turn. |
| Favorites categories, All/default uncategorized, fast rounded picker/counts/sorts | Existing work preserved and covered by baseline regressions; no new network dependency introduced. |
| Backup merge/replace, all personalization, timestamp under App storage | Existing work preserved; sessions/cookies intentionally excluded. |
| Home story-tray long-press hide/open/download, hidden settings/backups, refresh timing | Existing implementation preserved; baseline UI/lifecycle tests remain. |
| Credential-free incremental analytics, honest partial labels | Existing implementation preserved; no synthetic account data added. |
| Damion only Home wordmark, maroon light accents, internal bio mentions, inline avatar download | Existing behavior preserved. |
| Extremely slow downloads | No new media read/total deadline; original-image attempts use existing resumable transfer policy. External extraction still has its separate metadata deadline. |
| Version/name/installable beta | Advanced to beta31/code33, versioned arm64 APK; isolated package requires backup/export-import rather than uninstalling old data. |

## Validation

- Local Python tooling: **29 tests passed**; Python compilation, shell syntax and `git diff --check` passed.
- A new original-quality fixture initially had a 34-character hash instead of a real 32-character hash. Unit CI correctly rejected it (277 tests / one failure); the fixture was corrected, not the URL validation relaxed.
- Final strict Android/build run: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49449476600
- Final baseline PR run: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49449484266
- Earlier complete source-equivalent app baseline `49447382075`: passed unit/build and both API29/API33 device suites, including repeated critical offline regressions.
- Earlier strict run `49447373635`, source `bc28b43`: both devices ran **117 cases / 4 failures / 0 errors / 13 skips**. Exact new Blue! board listing + real sample transfer + Android decode passed on both APIs, as did grid interaction, fresh-profile fixture covers, and the signed-in shortcode fixture. Instagram live gate failed (API29 rate limit; API33 public feed HTTP401); both YouTube cases failed verification. The fourth failure was the old image-board test's historical hardcoded count, **expected 7 / actual 8**, not a failed transfer. That test now retains a no-truncation lower bound/current count check and downloads/decodes **every** current item instead of refusing to run when a board grows.
- Per-case evidence for that run: https://github.com/PaRHaM-M0/Aumakua/actions/runs/49449264500 ; exact old-count assertion: `49449370451`.

### Final results (no pending jobs)

| Gate | Result |
|---|---|
| Final source | `e6762122c9e54b9c309e34b45cb62dda94c3ef18` |
| Unit/build | **PASS, 277 unit tests**, versioned arm64 installable APK |
| Baseline PR `49449484266` | **PASS**, API29 and API33 full device suites and repeated critical regressions |
| Strict live `49449476600` | **FAIL on both APIs** — 117 cases each, 5 failures, 0 errors, 13 skips |
| New compact grid / independent selection / detail action | **PASS both devices**, not skipped |
| Fresh profile fixture / three decoded covers | **PASS both devices**, not skipped; fixture only |
| Signed-in shortcode operation fixture | **PASS both devices**, not skipped; no real account proof |
| Exact Blue! board, latest run | **PASS API33** listing + real sample image transfer/decode; **FAIL API29** service refusal. Earlier run passed both. **Improved but intermittent, NOT fully accepted.** |
| Exact YouTube Short | **FAIL both**, `youtube-verification` |
| Real Instagram profile posts/covers | **FAIL both**, `RateLimited`; no ≥90% confidence claim |
| Older Pinterest mixed/public/RSS samples | Mixed/public/RSS sample transfers passed both |
| Older image board / all current images | **FAIL both**, `RateLimited`; historical count assertion corrected, but this does not prove all eight transfers |
| Full/short old Pinterest board equality | PASS API29; FAIL API33 rate limit |

Final per-case XML inspection (read-only, not another provider attempt):
https://github.com/PaRHaM-M0/Aumakua/actions/runs/49450479523

**Downloadable candidate:**
https://github.com/PaRHaM-M0/Aumakua/actions/runs/49449484266/artifacts/16837192827

Artifact `Aumakua-3.1.0-beta.31-arm64-v8a-apk`, ZIP size **76,926,210 bytes**, contains `Aumakua-3.1.0-beta.31-arm64-v8a.apk`. This ZIP size is not an APK-size or checksum claim. Device evidence for strict run: API29 job `152220282735`, API33 `152220282739`; baseline device jobs `152220280548` / `152220280583`.

The new public-board path and original-image candidate pipeline have demonstrated useful successful transfers, but **the final intermittent Pinterest refusal, Instagram live failures and YouTube verification mean this is not a healthy-all-services release**. No failed live gate was skipped or reclassified as success. Native 16KB readiness also remains an existing unaccepted limitation.

Keep the old beta installed. Use personalization export/import to transfer supported settings/favorites/categories to the isolated b33 trial; account sessions/cookies are intentionally not imported. Do not uninstall the older app to install this candidate.

