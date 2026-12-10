# 07 · Ads and reward verification

Two placements, one rule: **the client never grants a reward.** Rewards are
granted only by `grant_ad_reward`, which is executable by `service_role` alone.

## Native ads in discovery

A clearly labelled `Sponsored` card appears in the discovery deck every *N*
profiles, where *N* comes from the server (`native_ad_frequency` in
`get_usage_quota`, default 6, clamped 1–20) — so frequency changes without an
app release.

* Ads never interrupt onboarding, chat, safety tools or the match celebration.
* If no ad fills, the slot is skipped rather than showing a blank card.
* The native ad uses `NativeAdView` with MediaView, headline, body and CTA
  registered for valid impression/click tracking.
* Default unit IDs are Google's official test units. Production IDs live in
  `local.properties` (`makeout.nativeAdUnitId`), never in source.

## Rewarded ads (unlock likes/views)

```
Likes screen → "Unlock with a short video"
  │
  ├─ create_ad_claim(placement) → { claim_token, expires_at }
  │     server records user, placement, state=pending
  │
  ├─ AdMob RewardedAd.show(activity, custom_data = "makeout:<claim_token>")
  │
  ├─ user finishes the video → AdMob calls the SSV callback directly
  │     GET /functions/v1/verify-admob-ssv?ad_network=...&transaction_id=...
  │         &custom_data=makeout:<token>&reward_amount=...&signature=...&key_id=...
  │
  │     verify-admob-ssv:
  │       1. fetches Google's published ECDSA keys (cached 6 h)
  │       2. verifies the signature over the query string before &signature=
  │       3. resolves the claim and rejects unknown/expired placements
  │       4. calls grant_ad_reward() as service_role
  │          → state=verified, transaction_id recorded (unique)
  │          → likes/views bonus credited in usage_daily
  │
  └─ client polls get_ad_claim(claim_token) every 1.5 s (6 attempts)
        → verified: refresh quota and unlock the grid
        → pending:  "Still confirming…" with manual retry
        → expired:  explain, offer another video
```

Why polling instead of trusting the client callback: the AdMob SDK's
`onUserEarnedReward` is client-controlled and trivially spoofed. The SSV
callback is signed by Google and hits our server directly. The app's only job is
to learn when the server has confirmed it.

## Replay and abuse protection

* `rewarded_ad_events.transaction_id` has a unique constraint — a replayed SSV
  callback grants once.
* Claims expire (10 minutes); expired claims cannot be redeemed.
* Daily reward caps are enforced in `grant_ad_reward` alongside the ad limit.
* Signature verification is mandatory: no signature, no reward.
* The SSV endpoint accepts only GET and requires `key_id` + `signature`.

## Ad-free guarantees

Ads are never shown in chat, during onboarding, on the safety/report sheet, or
as a full-screen interstitial blocking discovery. Messaging and safety are never
gated by an ad.
