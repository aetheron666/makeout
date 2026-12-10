# 05 · Discovery, swiping and matching

## Feed

`get_discovery_feed(mode, cursor, limit)` returns a page of `DiscoveryProfile`
JSON. It is `SECURITY DEFINER` because clients cannot read other profiles
directly (see 08).

Eligibility, applied in SQL:

* not me, not deleted, not suspended, `is_discoverable`, `onboarding_completed`
* at least one approved photo
* adult (18+)
* no block in either direction
* not already swiped by me
* age within my filters, distance within my radius (when I have a location)
* intent compatibility: my `dating` excludes people who only want friendship and
  vice versa; `both` matches everyone
* gender preference (`discover_genders`)

Ordering:

* **For you** — shared interest count desc, then distance asc, then last active.
* **Nearby** — distance asc, then last active.

`distance_km` is computed server-side and rounded; latitude and longitude are
revoked at the column level, so the client cannot derive an address.

The client runs `DiscoveryRules.sanitizeFeed` as a defensive pass (age, photos,
verify-only, distance, already-seen), so a stale or malformed page can never
render an ineligible card.

## Swipe deck

`SwipeDeckState` holds drag offset, rotation and the like/pass stamps. Only the
top card is fully composed; the next card is rendered behind it at reduced
scale. Release beyond a threshold (or a fling) commits the swipe; otherwise it
springs back.

* Advancing is optimistic — the card leaves immediately.
* The network call resolves in the background; on failure the card returns to
  the top and an error message is shown.
* When fewer than two cards remain, the next page is prefetched.
* Reduced-motion collapses the spring to a short cross-fade.

## Swipe → match

`submit_swipe(p_target, p_action)` runs in one transaction:

```
insert swipe (conflict → return existing outcome, idempotent)
if action = 'like':
    if a reciprocal like exists and no match:
        insert match with canonical (user_a < user_b)
        create conversation + members
        return { matched: true, match_id, conversation_id }
    return { matched: false, likes_remaining }
else return { matched: false }
```

Match creation is protected by the unique pair constraint, so two concurrent
likes cannot produce two matches. `likes_remaining` comes from `usage_daily`;
a like beyond the limit returns `rate_limited` and the client surfaces the
rewarded-ad path instead of silently failing.

## Match celebration

On `matched: true` the discovery deck shows the in-app celebration overlay
(both photos, both names, "Start chatting" / "Keep swiping"). The same content
is reachable later from the Matches tab and through the deep link
`makeout://app/match/{matchId}/{otherUserId}`.

## Filters

Filters are a local model (`DiscoveryFilters`) persisted to `profiles` through
`update_filters`, and mirrored in DataStore so the sheet opens instantly. Age
range is validated; distance is capped by plan (free: 50 km); "verified only" is
a client-side and server-side filter.

## Guest preview

Guests see `SampleData.deck` only — four clearly labelled sample profiles with
generated artwork. Swiping advances the deck and shows a notice that joining is
required to like or match. No sample profile ever appears for a signed-in user.
