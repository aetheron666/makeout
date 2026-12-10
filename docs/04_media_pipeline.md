# 04 · Media pipeline

Photos are the most sensitive data MakeOut holds, and the most expensive. The
pipeline is designed so that originals never leave the device, metadata never
reaches storage, and a single object is never larger than it needs to be.

## Stages

```
Photo picker (Photo Picker API, no storage permission)
        │  Uri
        ▼
ImageCompressor (Dispatchers.Default)
  1. read EXIF orientation only
  2. decode bounds → calculateInSampleSize for 1080 px
  3. decode downsampled bitmap (never the full original)
  4. apply orientation matrix
  5. re-encode → strips EXIF/GPS/device metadata
  6. for each variant: binary-search quality into a byte window
  7. SHA-256 of the full variant, 6×6 RGB placeholder
        │  CompressedPhoto(thumb, card, full, checksum, placeholder)
        ▼
MediaRepository.upload
  8. PUT to storage with the user JWT (path `<uid>/photos/<uuid>_<variant>.webp`)
  9. preferences → photos row through `add_photo` RPC (pending moderation)
        │
        ▼
Moderation → photo_approved_count → appears in discovery
```

## Variants

| Variant | Max dimension | Target bytes | Start quality |
| --- | --- | --- | --- |
| `thumb` | 220 px | 15–60 KB | 78 |
| `card` | 720 px | 80–300 KB | 82 |
| `full` | 1080 px | 200–1200 KB | 86 |

Quality search is bounded to six attempts per variant, so worst-case CPU is
predictable on low-end devices.

## Placeholder

A 6×6 RGB image, base64-encoded and prefixed with `v1:`. At ~108 bytes it fits
inside the profile JSON, decodes synchronously into a gradient while Coil loads
the real image, and never needs its own request. This is the BlurHash-equivalent
chosen for this project: same progressive-loading effect, no extra dependency,
and it survives copy/paste.

## Storage layout

```
makeout-media/                      (private bucket, 8 MB cap, image/* only)
└── <user-uuid>/
    └── photos/
        ├── <uuid>_thumb.webp
        ├── <uuid>_card.webp
        └── <uuid>_full.webp
```

Storage policies allow a user to `insert`/`select` only under their own prefix.
Reads for other users go through the `media-read` Edge Function, which:

1. verifies the caller's JWT,
2. resolves every object owner,
3. allows the object if the owner is the caller, an active match, or a profile
   currently visible in discovery — and never if either side blocked the other,
4. returns signed URLs with a 1-hour TTL.

The client falls back to `createSignedUrl` only when the function is unavailable,
so local development works without deploying functions.

## Deletion

`delete_photo` soft-deletes the row (immediately removing it from every read
path) and enqueues the object keys in `storage_cleanup_queue`. The `janitor`
function removes the bytes hourly and prunes ephemeral rows. Account deletion
removes the prefix synchronously.

## Provider abstraction

`MediaStorageProvider` keeps the pipeline provider-agnostic:

* `SupabaseStorageProvider` — default, uses the bucket above.
* Oracle Cloud Object Storage (Always Free) — primary production target; uses
  pre-authenticated requests, objects stay private, URLs short-lived.
* Cloudflare R2 — optional, S3-compatible.

Compression, checksums and placeholder generation do not change when the
provider does. Upload retries are idempotent because the object key is derived
from a client UUID.
