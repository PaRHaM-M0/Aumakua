# ZIP and visual update

- Profile downloads follow the mobile feed's `next_max_id` while `more_available` is true. No application post-count cap; network access, account permissions, available storage and Instagram's responses still apply. A repeated/missing continuation cursor produces an error, not silently truncated success.
- Monitor polling still requests recent posts, independently of profile ZIP downloads.
- ZIP files use one-based post numbers: `1.jpg` + `1.txt`; carousel `2_1.jpg`, `2_2.mp4` + `2.txt`. Empty captions produce empty UTF-8 text files. CSV/JSON reference the actual numbered filenames.
- Download work reads persisted task payload rather than passing media JSON through WorkManager's 10 KB input limit.
- Adaptive launcher uses edge-to-edge white background and a vector rendition of the selected wine-red mark, without embedding the generated image's outer white margin or nested rounded tile. Android launchers control the final icon mask.
- Stable white/wine palette, bundled Barlow and Vazirmatn, floating capsule navigation. This is not yet a completed Liquid Glass implementation.

Validation: regression tests added for a 25-post ZIP, empty captions, slide numbering, and tracking removal. Android build and tests must be checked in GitHub CI; no authenticated Instagram/device run has been performed for this update.
