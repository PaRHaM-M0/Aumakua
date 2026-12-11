# Research: layered download engine for Aumakua

_Status: completed before implementation (consultation phase). All claims below
come from the sources listed; nothing is invented._

## Question

How should a native Android app fetch Instagram post/Reel/carousel media and
metadata, with public (no-login) access as the default and an in-app official
login as fallback for private/restricted content?

## Candidates evaluated

| Method | How it works | Pros | Cons | Verdict |
| --- | --- | --- | --- | --- |
| Official Graph API | `graph.facebook.com` with app token | Official, stable | Only own professional-account media; App Review required; `media_url` omissions reported since Jul 2026 | **Rejected** as engine (kept as documented alternative for own-account archives) |
| Public embed page | `GET /{p\|reel}/<code>/embed/captioned/` with browser headers, parse `window.__additionalDataLoaded("gql_data", …)` | No login, no credentials, works for public posts/reels/carsoles | Breaks when Instagram changes markup; not for private/restricted/age-gated posts | **Primary layer** |
| Authenticated web JSON | Session cookies from official login + `i.instagram.com/api/v1/media/<id>/info/` (mobile app headers) | Covers private accounts, stories, highlights, carousel detail | Needs a logged-in session; session can expire; risk of rate limiting | **Fallback layer** |
| instagrapi / gallery-dl / yt-dlp | Desktop Python libraries | Mature | Oct-2026 comparison: yt-dlp median 3.3 s but captions often missing; instaloader 401s on 13/18; gallery-dl needs login since 2023 (0/18 without) | Not viable inside an Android app (Python runtime, fragile) |
| Hosted API (HikerAPI etc.) | Paid third-party REST | Simple | Costs, privacy (third party sees every link), ToS | Optional future provider (documented, not in v1) |
| Official DM webhooks | Meta app + Business account + App Review + **server** | Official | Requires a server and App Review; user chose Share-intent instead for v1 | Deferred (user decision) |

## Decision

Two-layer engine (implemented in `engine/`):

1. **Public embed** (`EmbedResolver`): browser headers → extract GraphQL JSON →
   `nodeToPost` (works for the fixture shapes covered by `EmbedResolverTest`).
2. **Session API** (`SessionApi`): falls back automatically on
   `LoginRequired`/`Private`/`Deleted`/`NotFound`/parse failures; required for
   stories and highlights; validates the session (`validate()`) right after login.

Video quality uses Instagram's variant URLs (`video_versions` /
`display_resources`), selected by `QualitySelector` (highest / ≤1080p / ≤720p /
≤480p with honest fallback + `quality_fallback` notice).

## Sources

- github.com/Damian-Bicocchi/InstaDownloader — native Kotlin reference: embed
  extraction, WebView login cookie capture, MediaStore targets, share intent.
- github.com/ospavel/InstaLoaderAppPlus — official login page in WebView, app
  never sees password; session cookie verification before save; Keystore-backed
  storage; ToS/account-restriction warning (disposable account advised).
- developer.android.com (Training/Sharing content, Background work) — ACTION_SEND
  sharesheet; WorkManager for background work.
- Play Store `de.mittermeier.felix.instagram_downloader` v1.2.3 — share-from-
  Instagram auto-download exists in this category.
- github.com/ReSo7200/InstaEclipse issue #236 — share → background download →
  notification pattern.
- developers.facebook.com Graph API / `instagram_manage_messages` docs — official
  limits (own media, App Review, Business account for DMs).
- Comparison tests (Oct 2026): yt-dlp 17/18, gallery-dl 0/18 without login,
  instaloader 13/18 returned 401 (recorded in consultation report).

## Honest limitations

- Embed HTML is private API surface; Instagram may change it at any time → the
  session layer and clear error messages (`err_4xx`, `err_rate_limited`,
  `err_private`, `login_expired`) are the mitigation.
- The app sends real browser/mobile headers and stores session cookies of the
  logged-in account; this can theoretically risk account restriction — disclosed
  to the user in consultation; official login page is used so passwords are never
  handled by the app.
- No server: everything runs on-device (WorkManager); Doze/OEM limitations are
  disclosed in-app (monitor section).
