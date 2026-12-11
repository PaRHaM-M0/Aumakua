# Research: UI/UX patterns & login safety

_Status: completed before implementation._

## Download-flow UX (what users expect)

Studied web downloaders and related apps (photopro-ai, snapgram.io, fastdl,
sssinstagram, igexport, ig.tools, downreels, plus Play Store listings):

- paste → parse in ~2–5 s → preview **every carousel item** → select items
  individually or "download all" → files land in the gallery/Downloads.
- Metadata (caption, likes, date) is shown before download; one-tap copy of
  the caption is common.
- Gallery-style **long-press multi-select** is an established pattern.
- ZIP export + per-item selection inside one post is rare → chosen as the
  differentiator for Aumakua (user-confirmed in consultation).

Implemented in `PreviewScreen`: link box (paste + auto-clipboard + share
intent), item grid with long-press selection, select-all/clear, expandable
Details (caption + copy, links, stats, tags, location), ZIP/files segmented
mode (context-based default: 1 item = file, >1 = ZIP), ZIP 12-post cap with
confirm.

## Login safety

Sources: github.com/ospavel/InstaLoaderAppPlus, github.com/Damian-Bicocchi/
InstaDownloader:

- The **official Instagram login page** runs inside a WebView; the app never
  sees or stores the password — only the cookies the official page sets.
- After login the cookies (`sessionid`, `csrftoken`, `ds_user_id`) are captured
  and **validated against the API before being saved**; storage is
  EncryptedSharedPreferences (AES-256/GCM, Keystore) with a plain fallback and
  `allowBackup=false`.
- Logout wipes cookies, encrypted preferences and the WebView cookie store.
- Account-restriction risk of automated access is real → disclosed to the user;
  architecture supports multiple sessions (single account in v1).

Implemented in `ui/login/LoginScreen.kt` + `data/session/SessionStore.kt`;
expiry surfaces as `login_expired` notification → re-login from settings.

## Material You / theming

- Material 3 dynamic color on Android 12+, brand fallback palette otherwise;
  system/light/dark modes (user choice: follow system by default) —
  `ui/theme/Theme.kt`.
- Vazirmatn (Arabic/Persian + Latin, OFL) + Roboto (Apache-2.0) bundled in
  `res/font` for stable Persian rendering; fonts must be embedded (no network).
