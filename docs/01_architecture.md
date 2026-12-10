# 01 · System architecture

MakeOut is a native Android client (Kotlin + Jetpack Compose) talking to a
Supabase project. There is no custom application server: Postgres functions are
the API surface, Row Level Security is the authorisation layer, and a small set
of Edge Functions covers the operations that need the service role (signed media
URLs, AdMob verification, push, account deletion, storage janitor).

```
┌──────────────────────────── Android app ────────────────────────────┐
│  Compose UI (feature/*)                                             │
│        │  StateFlow<UiState>, events                                │
│  ViewModels (Hilt, viewModelScope)                                  │
│        │  suspend + Flow                                            │
│  Repositories (domain/repository contracts)                         │
│        │                                                            │
│  ┌─────┴──────────┬───────────────┬──────────────┬───────────────┐ │
│  │ SupabaseApi    │ MediaPipeline │ RealtimeClient│ AdsManager    │ │
│  │ (Ktor)         │ (compress +   │ (WebSocket)   │ (AdMob)       │ │
│  │ Auth/PostgREST │  upload)      │               │               │ │
│  │ /RPC/Storage   │               │               │               │ │
│  └─────┬──────────┴───────┬───────┴───────┬───────┴───────┬───────┘ │
│        │ Room cache      │ DataStore     │ WorkManager   │ FCM     │
└────────┼─────────────────┼───────────────┼───────────────┼─────────┘
         │ HTTPS/WSS       │               │               │
┌────────▼─────────────────▼───────────────▼───────────────▼─────────┐
│ Supabase                                                           │
│  Auth (Google OAuth + email OTP, custom SMTP)                      │
│  Postgres  ── RLS ── RPC (SECURITY DEFINER) ── triggers            │
│  Realtime  ── broadcast on conversation topics                     │
│  Storage   ── private bucket, signed URLs                          │
│  Edge Functions: media-read · verify-admob-ssv · send-push         │
│                  delete-account · janitor                          │
└────────────────────────────────────────────────────────────────────┘
```

> Email OTP requires a custom SMTP provider in the hosted Supabase project.
> The current project still uses the built-in provider (2 emails/hour
> project-wide) and magic-link templates; see `docs/16_release_v0_3_1.md`.

## Android layering

| Package | Responsibility |
| --- | --- |
| `core/designsystem` | Colour, type, shape, motion tokens and shared components. |
| `core/common` | Pure helpers: validation, formatting, zodiac, result/error types. |
| `core/network` | `SupabaseApi` (Auth, PostgREST, RPC, Storage, Functions), `RealtimeClient`, `NetworkMonitor`. |
| `core/datastore` | Encrypted `SessionStore` (Keystore-backed), `PreferencesStore`. |
| `core/database` | Room entities, DAOs, `MakeOutDatabase`. |
| `domain/model` | Immutable models, enums, filter and quota types. |
| `domain/repository` | Repository contracts — the only thing ViewModels know. |
| `domain/usecase` | Pure rules (discovery eligibility, canonical match pairs). |
| `data/repository` | Implementations: auth, profile, discovery, likes, matches, messaging, media, safety, ads. |
| `media` | EXIF-safe compression, variant generation, placeholder encoding, provider abstraction. |
| `ads` | AdMob rewarded + native, claim/redeem polling. |
| `feature/*` | One package per screen: `Screen`, `ViewModel`, screen-local components. |
| `navigation` | `MakeOutApp` scaffold, routes, deep links. |

Dependency direction is one-way: `feature → domain ← data`. Nothing in `domain`
imports Android or Ktor. This is the same boundary a multi-module split would
enforce, kept in one Gradle module so the build stays verifiable — the package
layout can be lifted into modules without moving code.

## Design system

* Palette: `#050505` canvas, `#0D0D10` surface, `#17171B` elevated,
  `#FF2994` primary, `#18D6ED` secondary/verified, `#FF741F` highlight.
* Type: Plus Jakarta Sans as a single variable font, declared with named weights.
* Glass: one `GlassSurface` component with a strict opacity/blur budget, used
  for the floating nav bar and sheets only.
* Motion: `Motion.kt` exposes durations that collapse to ~0 when the system
  reduce-motion flag is on or the device reports low RAM.

## Backend surface

| Concern | Where |
| --- | --- |
| Schema, enums, constraints, helpers | `supabase/migrations/0001_schema.sql` |
| Indexes | `0002_indexes.sql` |
| RLS policies, column revokes | `0003_rls.sql` |
| RPC API | `0004_functions.sql` |
| Realtime publication, triggers | `0005_realtime.sql`, `0006_*` |
| Auth bootstrap (auth.users → profiles) | `0007_user_bootstrap.sql` |
| Private media bucket, storage policies, push hook | `0008_storage.sql` |
| Seed data | `supabase/seed.sql` |

Migrations are append-only. Never edit an applied migration; add the next number.

## Failure model

Every repository returns `AppResult<T>` (`Success` / `Failure(AppError)`).
`AppError` distinguishes network, auth, rate-limit, validation, not-found,
conflict, moderation and unknown. The UI renders a specific message and, where a
retry is meaningful, an explicit retry action. If the backend is not configured
the app says so instead of showing invented data.
