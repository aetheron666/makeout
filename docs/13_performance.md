# 13 · Performance

## Targets

| Metric | Target | Why |
| --- | --- | --- |
| Cold start to first frame | < 1.2 s on a 2020 mid-range device | Splash → cached session → discovery skeleton. |
| Swipe frame time | ≤ 16 ms (60 fps) | Only two cards composed; no image decode on the drag path. |
| Scroll jank | < 1% dropped frames | Thumb-sized images in lists, keys on stable ids. |
| Chat open | < 300 ms to first page | Room cache paints before network. |
| Memory ceiling | < 250 MB PSS | Bitmap downsampling, bounded image cache. |
| APK size | < 25 MB | No heavy media libs; one variable font. |

## Client techniques

* **Only two cards composed.** `SwipeProfileCard` for the top card and a
  scaled shell for the next; everything below is not in the composition.
* **Drag is transform-only.** `graphicsLayer { translationX, rotationZ }` — no
  recomposition per frame, no layout, no bitmap work.
* **Reduced motion.** `Motion.kt` reads the system animator scale and
  `ActivityManager.isLowRamDevice`; springs become short fades.
* **Images.** Coil 3 with a disk cache sized to 2% of free space, `thumb` for
  lists, `card` for the deck, `full` only on the detail screen. Crossfade is
  150 ms and disabled under reduced motion.
* **Placeholders first.** The 108-byte micro-thumbnail paints instantly, so a
  feed never shows empty boxes.
* **Room as a cache.** Profile, conversations and last message page are read
  from Room, then replaced by the network result. Chat opens from cache.
* **Paging without offsets.** Cursor pagination on `(created_at, id)`; no
  `OFFSET` scans.
* **Stable keys.** `LazyColumn`/`LazyVerticalGrid` use server ids, so scrolling
  never re-creates rows.
* **One realtime socket** shared by inbox and the open chat; closed when the app
  goes to background.
* **WorkManager** only for session refresh and deferred outbox retry, with
  `ExistingPeriodicWorkPolicy.KEEP` so it never stacks.
* **No reflection-heavy DI at runtime** beyond Hilt's generated code; no
  KAPT-based annotation processing (KSP only).
* **Baseline profile** (recommended next step) for the discovery and inbox
  startup paths.

## Backend techniques

* Feed query is index-driven: partial index on
  `(is_discoverable, onboarding_completed, photo_approved_count)` plus GiST on
  `location` for distance ordering.
* `get_discovery_feed` excludes already-swiped users with a `NOT EXISTS` against
  the `swipes` unique index, not a join over all swipes.
* `get_conversations` aggregates the last message with a lateral join limited to
  one row per conversation.
* `profile_views` writes are upserts per day, so a refresh loop cannot grow the
  table.
* Signed URLs are valid for an hour, so scrolling a profile does not re-sign.
* Realtime is used for chat only — never for feed updates.

## Measuring

* Macrobenchmark (startup + swipe) on a physical mid-range device.
* `adb shell dumpsys gfxinfo com.makeout.app framestats` for jank.
* Android Studio Memory Profiler for bitmap churn.
* Supabase `pg_stat_statements` for the top five queries; `EXPLAIN (ANALYZE,
  BUFFERS)` before adding any index.
* Never claim a speed-up without a before/after measurement on the same device
  and dataset.

## Budgets that must not regress

1. No image decode during a swipe gesture.
2. No more than two profile cards in composition.
3. Discovery page ≤ 20 rows, ≤ 40 KB JSON.
4. Chat first page ≤ 30 messages.
5. Realtime payloads contain ids and short text only — never photos.
