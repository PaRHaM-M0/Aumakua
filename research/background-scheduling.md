# Research: monitoring & scheduling on Android (WorkManager)

_Status: completed before implementation. Sources and conclusions below._

## Question

How should per-page monitoring (posts/stories/highlights), custom schedules
(exact hour + days of week) and auto-download run on-device, and what are the
honest limits?

## Findings

- **WorkManager is the recommended API** for persistent background work
  (developer.android.com/develop/background-work). It survives reboot, chains
  work, and supports unique work with replace/keep policies.
- **Periodic work has a 15-minute minimum interval** and no exact-time guarantee.
  Custom "exact hour + days of week" therefore cannot be a periodic job; it must
  be a **one-shot job scheduled for the next occurrence** and re-scheduled after
  every run (implemented: `SchedulePlanner` computes the next run,
  `Scheduler.schedule()` enqueues unique one-shot work `schedule_<id>` with
  REPLACE, and `ScheduleWorker` re-enqueues itself after each execution).
- **Doze & OEM killers** (Medium/c-sharpcorner/projectech guides): work may be
  delayed when the screen is off, battery optimization is aggressive (Xiaomi,
  Oppo, Vivo, Samsung), or the phone is off. `ScheduleWorker` enforces the
  days-of-week gate again at execution time (a late Doze run must not fire on a
  disallowed day) and always re-schedules; limits are disclosed in the monitor UI.
- **Notifications**: `POST_NOTIFICATIONS` runtime permission is required on
  Android 13+ (requested in `MainActivity`); separate channels for posts /
  stories / downloads / errors were confirmed by the user in consultation.
- **Long downloads**: expedited/foreground work with progress notification
  (implemented in `DownloadWorker`: throttled progress every ~5 s, cancel
  support, typed error reporting `FAILED/CANCELED/…`).

## Decision (implemented)

- `MonitorWorker`: unique periodic-ish check driven by re-scheduling + explicit
  "check now" (`REPLACE` unique work), baseline recorded on first add (no
  notification flood), diff deduped against the archive.
- `ScheduleWorker`: one-shot per schedule occurrence + self-reschedule;
  survives reboot because WorkManager persists the queue.
- `DownloadWorker`: foreground-style long task with progress notification and
  cancellation.
- All limits are shown in-app (monitor tab) instead of being hidden.

## Sources

- developer.android.com/develop/background-work (WorkManager guidance,
  periodic minimum interval, reboot persistence).
- Medium / c-sharpcorner / projectech articles on Doze, OEM battery killers,
  `enqueueUniquePeriodicWork`, notification channels (linked in the
  consultation phase; conclusions recorded above).
