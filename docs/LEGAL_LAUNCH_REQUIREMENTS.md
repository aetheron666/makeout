# Legal launch requirements — MakeOut / Athros

Status date: **9 December 2026** · Policy version **1.1** · App `0.7.0` (versionCode 10) · Schema `20261214`

This document exists because the Privacy Policy and Terms name **Athros** as the
operator and deliberately do **not** invent a postal address, registration
number, support email, grievance-officer name or jurisdiction clause. Anything a
law requires Athros to publish but Athros has not yet supplied is listed here as
an owner/legal launch requirement. It is not rendered as a placeholder in the
documents, and it is not guessed in code.

Two rules govern this file:

1. **No invented identifiers.** An empty field is honest; a fabricated
   registration number or address is a legal defect.
2. **Everything promised in the documents must exist in the product.** The
   documents route every request through the app, so the in-app channel is the
   thing that has to work.

---

## 1. What this build actually ships

| Item | Value | Where it lives |
| --- | --- | --- |
| Operator legal name | **Athros** | `legal/legal.config.json`, both documents |
| Policy / Terms version | **1.1**, effective **9 December 2026** | `legal/legal.config.json`, `LegalDoc` |
| Contact route | Authenticated in-app privacy-request channel | Profile → Settings → Privacy & consent → Contact the operator |
| Request categories | access, correction, deletion, consent withdrawal, complaint | `PrivacyRequestType`, `submit_privacy_request` |
| Stated response time | 30 days, or sooner where the law requires | Privacy Policy §1, Terms §20, in-app card |
| Published email / phone / address | **None** — intentionally | — |

The single authenticated channel is a deliberate choice: it lets the operator
verify that the requester is the account holder, and it produces a reference
number and an audit row for every request. It is also the reason no support
email is printed.

---

## 2. What is verified working

Verified against the production Supabase project on 9 December 2026 with a
transaction that was rolled back afterwards (no member data changed):

| Check | Result |
| --- | --- |
| `submit_privacy_request('access', …)` | `ok: true`, reference `MO-PRIV-…`, status `submitted` |
| Repeat of the same category within 24 h | `duplicate: true`, same reference returned (no queue spam) |
| `get_my_privacy_requests()` | returns the member's own request with type, status and timestamps |
| Member calling `admin_list_privacy_requests` | denied (`insufficient_privilege`) |
| Unknown request category | rejected (`invalid_request_type`) |
| Reading another member's requests | none visible (RLS `privacy_requests_read_own`) |
| Grants | `anon` cannot execute any privacy RPC; `authenticated` can execute the member RPCs only |
| Admin writes | `admin_update_privacy_request` requires `is_admin()`; member row can never set its own status |

Reproduce with:

```bash
supabase db query --remote --yes -f supabase/tests/privacy_requests_smoke.sql
```

The file begins with `begin;` and ends with `rollback;`, so it is safe to run
against production.

---

## 3. Owner / legal requirements before public release

Each row is something only Athros (or its counsel) can supply. Until it is
supplied, the corresponding document wording stays general rather than
inventing a value.

| ID | Requirement | Why it matters | Where it surfaces | Status |
| --- | --- | --- | --- | --- |
| L1 | Legal entity form and registration number (CIN / LLPIN / firm registration, or "sole proprietor" if true) | Consumer and data-protection law expect an identifiable controller; app stores ask for it on the developer page | Privacy Policy §14, Terms §20, Play Console developer profile | **Not supplied** |
| L2 | Registered / service address for legal notices | Required for valid legal notice and for many consumer fora | Privacy Policy §14, Terms §20 | **Not supplied** |
| L3 | Grievance officer: name, designation, contact, address | India's IT Rules, 2021 (if MakeOut is an intermediary) require a published grievance officer and a complaint mechanism | Privacy Policy §1 and §14, Terms §20 | **Not supplied** — requests currently route to the operator generally |
| L4 | Written decision on the response deadline | The app promises 30 days. If the IT Rules, 2021 apply, acknowledgement is due in 24 h and disposal in 15 days; DPDP timelines are set by rules | All three places that state "30 days" | **Open** — either keep 30 days with a legal sign-off, or tighten the copy |
| L5 | Whether Athros is a Significant Data Fiduciary, and if so the India-based DPO and independent auditor | DPDP §10 obligations (DPIA, audit, DPO) attach only to notified SDFs | Privacy Policy §1, an in-app "Your rights" page | **Open** |
| L6 | Cross-border transfer position and storage region | DPDP permits transfer subject to notified restrictions; the policy must describe reality | Privacy Policy data-location section | **Open** — Supabase project region is the current answer |
| L7 | Retention schedule per category (profile, photos, messages, audit, requests, payment records) | "We keep it as long as needed" is not a schedule | Privacy Policy retention section, deletion implementation | **Open** |
| L8 | Breach-notification runbook and the authority/individuals to notify | DPDP and GDPR-style regimes impose deadlines | Internal; policy mentions notification | **Open** |
| L9 | Age policy enforcement | The product is 18+. Verifiable parental consent for under-18s is a DPDP obligation; the app must actually block under-18 signups | Onboarding date-of-birth step, Terms eligibility clause | **Open** — confirm the 18+ gate cannot be bypassed |
| L10 | Public HTTPS URLs for the Privacy Policy and Terms | Google Play and the Google OAuth consent screen require publicly reachable URLs, not in-app text | `legal/dist/*.html` are ready to host; the URL is not yet published | **Open** — hosting decision needed |
| L11 | Payments, refunds and tax wording for Hearts | Paid virtual currency needs clear price, refund and tax terms; store billing rules apply | Terms payments section, Heart wallet | **Open** |
| L12 | Advertising consent | If `ADS_ENABLED` is turned on, personalised ads need a lawful basis and an in-app control | Privacy Policy advertising section | **Open** — ads are off in this build |
| L13 | Copyright / takedown contact and process | Intermediary safe harbour depends on an actual notice-and-takedown route | Terms content section; can reuse the in-app complaint category | **Open** |
| L14 | Provenance and licence for every seeded sample profile photo | Publishing a real person's photo as a "sample profile" without a licence is a personality/privacy problem | `supabase/seed/sample_profiles_manifest.json` | **Synthetic set shipped** (generated, no third-party image). Photographic replacement optional — see §5 |
| L15 | Data-processing terms with Supabase, Google, Nexconn (and any email/SMS provider) | Controller-processor obligations | Internal; referenced by the policy's processors list | **Open** |
| L16 | Jurisdiction / governing-law clause reviewed by counsel | The documents currently defer to "the laws that apply to Athros" | Privacy Policy meta line, Terms §1, §18 | **Open by design** |
| L17 | A real upload keystore and `keystore.properties` | Release is currently signed with the debug keystore, which cannot be used for Play | `app/build.gradle.kts` signing config | **Not supplied** — see §4.2 |

### Adding a value once supplied

1. Put it in `legal/legal.config.json` (never inline in the HTML).
2. Reference it as `{{key}}` in `legal/*.html`.
3. Run `python tools/build_legal.py`. The build **fails** if a referenced key is
   empty or if any `{{…}}` token survives, so a placeholder can never ship.
4. Rebuild the app so `res/raw/legal_*.html` is regenerated, and bump
   `policy_version` plus the dates.

---

## 4. Owner dashboard checklist

### 4.1 Google Sign-In (blocking for the Google button to work)

The client code is complete and uses Credential Manager +
`supabase.auth.signInWithIdToken`. It reports a clear "not configured" state
while the Web client ID is absent, rather than pretending to sign in.

- [ ] Create the **Web** OAuth client in Google Cloud; copy the client **ID**.
- [ ] Put the client ID in `local.properties` as `makeout.googleWebClientId`.
- [ ] Put the client **secret** only in Supabase → Authentication → Providers →
      Google. Never in the app.
- [ ] Add an **Android** OAuth client for every signing certificate below.
- [ ] Publish the OAuth consent screen (Testing mode only allows listed users).
- [ ] Test on a device: the button must return an ID token and create a session.

See `docs/PRODUCTION_CREDENTIALS_AND_SETUP.md` §1 for the full walkthrough.

### 4.2 Signing fingerprints

Run `./gradlew signingReport` and register the SHA-1 **and** SHA-256 of each
certificate with the Android OAuth clients:

| Build | Certificate | SHA-1 | SHA-256 |
| --- | --- | --- | --- |
| debug | `~/.android/debug.keystore` | `FD:95:87:81:98:7E:74:0E:92:46:45:13:3F:11:5F:7B:17:42:7F:85` | `8A:1D:EB:4B:73:CD:9C:D6:70:45:E2:92:CA:6D:CB:BA:48:04:D2:46:9F:79:69:08:88:24:5D:10:7E:7D:F8:46` |
| release (upload key) | `keystore.properties` | **not configured** — release currently signs with the debug key | **not configured** |
| Play App Signing | Play Console → App integrity | _copy from Play_ | _copy from Play_ |

**Owner action:** no `keystore.properties` exists in this build, so
`:app:assembleRelease` is signed with the debug keystore (the `signingReport`
"release" row above shows `Config: debug`). Create a real upload keystore and a
`keystore.properties` before publishing, then re-run `signingReport` and
register the new fingerprints.

Play-installed builds are re-signed by Google, so the upload-key fingerprint
alone is not enough.

### 4.3 Supabase

- [ ] Enable the Google provider and paste the Web client ID/secret.
- [ ] Set Authentication → URL Configuration to the real site URL.
- [ ] Confirm the `privacy_requests` migration is applied
      (`20261214_v0_8_1_privacy_requests.sql`).
- [ ] Decide who holds admin access, because `admin_list_privacy_requests` and
      `admin_update_privacy_request` are the only way requests get answered.
- [ ] Note: the tracked migration history table stops at `20261202`; later
      migrations were applied with `supabase db query -f`. Until that is
      reconciled, use the same method and do not run `supabase db push`.

### 4.4 Google Play

- [ ] Data safety form must match the Privacy Policy (location is approximate,
      optional and off by default; photos and messages are collected; no data is
      sold).
- [ ] Privacy Policy URL = the hosted `legal/dist/privacy-policy.html`.
- [ ] Content rating and the 18+ audience declaration.
- [ ] Demo/sample profiles must stay visibly labelled as samples.

---

## 5. Sample profiles

The build ships **50 demo profiles** (`is_demo = true`, ids
`d0000000-0000-4000-8000-0000000000NN`) with two photos each. As of 9 December
2026 the photos are **generated synthetic illustrations**, not photographs: a
gradient card with an abstract silhouette and the label
`SYNTHETIC - NOT A REAL MEMBER`. No third party's image or likeness is used, so
there is nothing to license for the shipped set.

Details, hashes and the replacement procedure are in
`supabase/seed/SAMPLE_PROFILES.md` and
`supabase/seed/sample_profiles_manifest.json`.

Still-open owner decision (L14): if the samples should instead be **photographs
of real people**, each one needs written permission for *this* use (a dating-app
sample profile), not just a generic stock licence. Until that permission is
signed off, keep the synthetic set. Either way:

- seeded profiles show **"Sample profile - not a real member"** in discovery,
  search results and on the profile page;
- the seed writes no likes, matches, messages or views, and a sample never swipes
  back, so no match or conversation can arise from one;
- `supabase/seed/cleanup_demo_profiles.sql` deletes only the reserved demo UUID
  range and aborts if any row in that range is not flagged demo, so it can never
  remove a real account.

If licensing is later secured, replace images by storage key (no code change) and
record the licence in the manifest before marking L14 complete.

---

## 6. Verification log

| Date | Check | Result |
| --- | --- | --- |
| 2026-12-09 | Legal generator | `python tools/build_legal.py` → exit 0; 0 unresolved tokens; 0 "to be completed"; operator `Athros` |
| 2026-12-09 | Privacy migration applied | `privacy_requests` exists, RLS on, 1 policy, RPCs granted to `authenticated` only |
| 2026-12-09 | Privacy RPC smoke test | submit / dedupe / readback / admin denial / invalid category / cross-user isolation all pass |
