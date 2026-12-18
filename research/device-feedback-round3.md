# Device feedback round 3 — work in progress

Date: 2026-12-11. All work remains on arena/a4c69d87-aumakua / PR6. No merge or release authorized.

## Acceptance criteria from device feedback

- Add Pinterest, X, TikTok and YouTube; investigate dedicated Threads path (user permits Threads to remain unavailable if no working path is found).
- YouTube: enumerate actual available video qualities from 360 upward, including 480/720/1080/1440/2160/4320 and other returned qualities, no artificial upper cap. A downloaded video must include audio where the source has audio, either progressive or correctly muxed. X also needs actual per-video variants.
- Profile avatar: request highest actually returned resolution, never disguise 150px upscaling or signed-URL edits as an original. User saw 150x150 on phone.
- Diagnose repeated Instagram-declined after two successful Home profile lookups; improve Monitor username-entry discoverability.
- Dark cherry red, dark charcoal instead of pure black. Refine light navigation/settings rendering, top controls and back buttons, glass edge refraction, not opacity-only blur. Replace logo in dark cherry. Preserve speed.
- Preview download action: no selection means all; any selection means selected only. Visible select-all and deselect controls.
- Logged-in Home: horizontally scrollable following-story tray, chronological by latest story timestamp; Instagram account autocomplete for partial query, and select-all text on first link-field focus.

## Changes in this working iteration

- Preview empty-selection defaults to all at the ViewModel boundary; nonempty selection filters strictly; action enabled for actual media, label matches selection; explicit upper select/deselect actions; tap toggles selection without mandatory long press.
- Public HTML parser examines all matching-account records rather than stopping at the first thumbnail. Preserves complete identity/privacy while ranking returned avatar candidates; unrelated usernames excluded. Signed URLs unmodified.
- Signed-in profile lookup uses authenticated profile request first (previously anonymous lookup could short-circuit logged-in access); requests user-by-ID info for returned HD versions, preserves usable metadata if enrichment fails. This is not proof that the user's specific account now returns original-resolution media.
- Monitor has a visible in-content add-page button in addition to the existing floating action button.
- Home text uses TextFieldValue selection on first focus. New authenticated discovery section: 500ms debounced account suggestions, bounded results, explicit error/refresh, 60-second search cooldown after 429. Following story tray is sorted newest first, opens returned story previews and can enqueue all using the existing download pipeline. It uses the server-authorized following-story endpoint; it does not remove the avatar-only restriction for arbitrary private profiles in Browser/Monitor.
- Cherry/charcoal semantic palette; lighter navigation glass tint, capsule-normal edge refraction and optical rim, explicit clipping for settings utility.
- Existing rendition preference now uses short edge for portrait content; highest has no synthetic maximum. This is NOT yet the requested multi-service per-video picker.

## Validation status

Local XML parsing and git whitespace checks passed. Added regression fixtures for multi-record HD avatar, discovery parsing/order, portrait and above-8K rendition selection. CI unit/build/device results must be recorded before asserting success. No live authenticated Instagram, search, story tray, new-service download or mux success is claimed.

## Work not yet completed (not removed from scope)

Multi-service runtime and mux integration require a licensing decision: existing Android wrapper GPLv3 vs current app MIT declaration. No copyleft dependency or license change silently introduced. Native Python/QuickJS/EJS/FFmpeg compatibility and 16KB testing remain acceptance gates. See `research/multiservice/README.fa.md` for pinned source research. Full upper-bar glass redesign, new logo and visual approval remain open. Do not describe this iteration as completing all requests or as an APK validated on the user's account.

## Apple design references inspected this round

- https://developer.apple.com/design/human-interface-guidelines/materials — Liquid Glass belongs to floating control/navigation layers; regular vs clear variants; legibility and restrained application matter. Refraction/optical edges are distinct from simply lowering opacity.
- https://developer.apple.com/documentation/technologyoverviews/adopting-liquid-glass — system materials adapt to content and accessibility. Native Apple rendering is not available on Android; the Android shader is a custom approximation, not the same compositor.

### First CI result and follow-up

Run 48987218440 on 90cf531 compiled app/tests, but failed MusicPaletteTest line 18: the initially chosen dark red did not have 4.5:1 contrast against dark surfaces. No device jobs ran. Kept the contrast assertion; adjusted the dark appearance's *foreground accent* to a more readable lit cherry red and dark on-primary ink, with deeper cherry containers/logo and charcoal background. Visual appearance is still subject to device review, not declared approved.

Follow-up adds bounded authenticated profile caching, selection-contract unit fixtures, deferred initial text selection, a new cherry A/fin adaptive logo, and `GlassPage` for profile/collections and batch. These top controls sample only scrollable content behind them, with circular back control and a separate title capsule; no self-sampling feedback loop. Other upper app bars are not yet converted.

### Verified CI snapshot

- Commit cb94dec5320953d08f622fdd5e0345005b049163, run https://github.com/PaRHaM-M0/Aumakua/actions/runs/48987484252 **SUCCESS**: unit/debug job 150674204112; API29 job150674667028; API33 job150674667044.
- Device annotation: 6 tests, 0 failures, 0 errors, 1 live test skipped. These existing device tests do not exercise logged-in autocomplete/tray, actual avatar resolution, new logo appearance in launcher, or new-service extraction/muxing.
- Debug artifact: https://github.com/PaRHaM-M0/Aumakua/actions/runs/48987484252/artifacts/16621713640 . Not a release.
- Reconstructed and actually viewed Home light/dark and Batch light screenshots from check-run annotations. Charcoal background and sampled back/title controls render. Light bottom navigation still looks too gray/beveled and the settings utility's edge is not visually satisfactory; do not call the requested Apple-like refinement finished. Root cause candidate: shadow visible through translucent glass; needs isolated rendering tests and another visual pass, not just a green build.
- No merge/release. Multi-service engine/license decision, authenticated live access tests and remaining visual acceptance are still open.
