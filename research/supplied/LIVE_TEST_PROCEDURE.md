# Live-test procedure (AIT + LVT) — to be run by an authorised operator, never in chat

Nothing in this document asks for a password, a cookie, a session token, a 2FA code or a recovery code. Credentials are typed **only into the app's own login screen, on the operator's own device**, for an account the operator is entitled to use. If no such account exists, the claims listed at the end remain **[UNV]** and that is an acceptable outcome of this study.

## 0. Preconditions (all must be true)

1. A **dedicated test account** the operator owns, ideally a secondary account, never the operator's main identity.
2. A **device or emulator the operator controls**, with USB debugging, and `adb` available to them.
3. Written consent from whoever owns the account and the device; the test posts nothing, follows nobody, and downloads only the operator's own content.
4. The operator has read §10 (account risk). **Server-side anti-automation reactions are a possible outcome, including a temporary lock.** The operator decides whether the risk is acceptable.
5. The test build is a debug build of the app under test with logging enabled, and a redaction check has been run (see step 2).

## 1. Environment capture (fill before any login attempt)

Record into the dump template (`operator_dump_template.json`):

* device model, Android release, build fingerprint (last 8 chars only);
* WebView provider package + version (`adb shell dumpsys webviewupdate | head -20`);
* app version name/code + git commit;
* whether hardware-backed Keystore is available (the app should log `keystore_usable=true|false`);
* network type (Wi-Fi / cellular) and whether a VPN/proxy is active.

## 2. Redaction gate (must pass before any authenticated run)

```bash
adb logcat -c
# then drive one login attempt, then:
adb logcat -d | grep -Ei 'sessionid|csrftoken|ds_user_id|authorization|cookie' | head -40
```

Expected: **zero** lines containing a cookie *value*. Names, counts, hashes and classifications are fine. If a value appears: stop, fix the logging, and re-run this gate. A failed redaction gate invalidates every later observation.

## 3. Test sequence

Each test states what must remain distinguishable afterwards. The point of the sequence is that **browser opened / authentication completed / identity verified / persisted / restored / authorised content retrieved** never collapse into one another.

| ID | Test | Steps | Pass criteria (observable) | What it does *not* prove |
| --- | --- | --- | --- | --- |
| T1 | Fresh install, logged out | Clear app data; launch; tap Login | State sequence `LoggedOut → Preparing(scrub) → BrowserOpen`; cookie store reports 0 cookies before navigation | Nothing about Instagram |
| T2 | Standard login | Enter credentials **in the app's WebView** | `BrowserOpen → AwaitingUser → Validating → Active`; the app shows the **server-returned** username and numeric id; store records identity | That the account is not flagged |
| T3 | 2FA | Repeat with an account that has 2FA | `TwoFactor` state, automation paused, code entered by the operator, then `Validating` | Nothing about non-TOTP flows |
| T4 | Challenge / checkpoint | Trigger intentionally (e.g. login from a fresh IP) | `Challenge` state, **no** automated requests after detection, clear user-facing explanation | Whether the challenge can be cleared by a human in the app |
| T5 | Facebook sign-in | Tap "Log in with Facebook" | Either a popup-capable WebView under the same policy, or an explicit `NeedsPopup` message — never a silent no-op | Whether Facebook OAuth completes |
| T6 | Continue before ready | Tap Continue while the page is still loading | Control disabled with a reason, or an explicit `NotReady` transition; no validation request | — |
| T7 | Continue mid-navigation | Tap Continue during a redirect chain | Exactly **one** validation request per attempt (count at the interceptor) | — |
| T8 | Interrupted verification | Kill the network during validation | State retains the last verified status, or a `Transient` state with `retryAt`; **no** `Expired` | — |
| T9 | Network loss / recovery | Toggle airplane mode around a content request | Transient classification; content retried after recovery; session unchanged | — |
| T10 | Duplicate taps | Tap Login 5× fast; tap Continue 5× fast | One WebView, one validation request, `duplicate-open-ignored` events | — |
| T11 | Cookie rotation | Let the session rotate (background/foreground after some hours) | Rotated `csrftoken` persisted; `ds_user_id` unchanged; identity unchanged | Rotation cadence |
| T12 | Identity mismatch | On a second device, log into a *different* account, then restore the first device's record | `IdentityMismatch`, record discarded, nothing authorised | — |
| T13 | Existing session + failed new login | With a valid session, start a login and abandon it | Old session still usable (or restored from the snapshot) | — |
| T14 | Activity recreation | Rotate the device / `am kill` the activity mid-login | State survives; no duplicate validation | — |
| T15 | Background / foreground | Send the app to background during validation | Validation result either applied or discarded as stale — never both | — |
| T16 | Process death | `adb shell am force-stop` then relaunch | `Restored` state, then one probe → `Active`; content blocked until the probe succeeds | — |
| T17 | Expired / revoked session | Revoke from the account's "login activity" page | `Expired`, store cleared, recovery UI offers re-login | Timing of revocation propagation |
| T18 | Account switch | Logout, then log in as a second account | Identity rebound; no residue of account 1 in the store, jars, caches or workers | — |
| T19 | Logout → background request | Logout, then trigger a download from a stale UI entry | Request goes out as **guest** or is refused; never with the old credentials | — |

### T19 detail — separate the three content classes

They fail differently, so record them separately:

| Class | Request shape (from the report's §12.10) | Pass criteria |
| --- | --- | --- |
| (a) Active story | reel/media endpoint for a user id | Owner id in the response must equal the verified id (or the request must be an explicitly cross-account read the account is entitled to) |
| (b) Highlight collection | `reel_ids=highlight:<id>` | Same, plus the collection id echoed in the response |
| (c) Single item | media info for a media id | Same, plus a stable media id |

If any of these returns content while the app's state is not `Active`, that is a **failure of the state machine**, not a success of the download.

## 4. Stop conditions (mandatory)

Stop the run and record the state if any of the following occurs:

* a challenge, checkpoint, or "we suspended your account" page appears → hand over to the operator, no automated retry, no clearing of cookies;
* HTTP 429, or any "Please wait a few minutes" text → stop; respect the cooldown; do not rotate identity to work around it;
* a CAPTCHA appears → stop; solving it is the operator's decision, never something the app automates;
* the redaction gate fails;
* any request leaves for a host outside the allowlist (the interceptor must abort it and record a diagnostic);
* the app shows a username or id different from the one the operator logged in with.

## 5. What to record (and what never to record)

Record: state transitions with timestamps, classification enums, HTTP **status codes**, endpoint **paths** (no query strings), request **counts**, cookie **names** and presence booleans, `identity_source` (`form_data` / `cookie` / `response.pk`), WebView version, device/android/app versions, timings.

Never record: cookie values, `sessionid`, `csrftoken`, `ds_user_id` values, `authorization` headers, response bodies of authenticated endpoints, signed media URLs, screenshots of the login page (and `FLAG_SECURE` may prevent them anyway), any password or 2FA code.

## 6. Claims that stay **[UNV]** until this procedure is executed and reported

1. That a current WebView still yields the `sessionid` cookie to `CookieManager.getCookie` (HttpOnly capture).
2. That a WebView-minted session is accepted by a non-WebView HTTP client with the same UA (web↔app transfer).
3. That any of the identity probes in §8.7 answer with the shapes recorded there *today*.
4. That Facebook sign-in requires a popup under a hard `shouldOverrideUrlLoading` policy.
5. That UA/fingerprint mismatch (mobile UA minting + desktop UA validating) is the cause of any observed failure.
6. That stories/highlights/item retrieval are reachable with a web session minted in a WebView.
7. Expiry cadence, revocation propagation delay, and challenge frequency for a given account.

Each of these has a matching entry in the report's §15 experiments E1–E10 with a falsifiable prediction; this procedure is how a team with an authorised account would settle them.
