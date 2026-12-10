// Live verification of the v0.8.0 backend against the DEPLOYED project.
//
//   * first Super Like in a rolling week is free, later ones cost exactly 30
//   * a repeat Super Like to the same person never charges twice
//   * concurrent paid requests spend at most the available balance once
//   * insufficient Hearts creates no Super Like and no ledger debit
//   * an incoming Like unlock costs 30 exactly once
//   * location sharing is off by default and enforced server-side per audience
//   * legal consent events are appended and readable only by their owner
//
// Uses throwaway accounts and removes them afterwards. Requires SUPABASE_URL
// and SUPABASE_SERVICE_KEY. Prints no keys or tokens.

const url = process.env.SUPABASE_URL?.replace(/\/+$/, "");
const serviceKey = process.env.SUPABASE_SERVICE_KEY;
if (!url || !serviceKey) {
  console.error("missing SUPABASE_URL / SUPABASE_SERVICE_KEY");
  process.exit(2);
}

const adminHeaders = {
  apikey: serviceKey,
  Authorization: `Bearer ${serviceKey}`,
  "Content-Type": "application/json",
};

const stamp = Date.now();
let pass = 0;
let fail = 0;
const created = [];

function check(name, ok, detail) {
  if (ok) pass++;
  else fail++;
  console.log(`${ok ? "PASS" : "FAIL"}  ${name}${detail ? `  (${detail})` : ""}`);
}

async function call(path, init = {}) {
  const res = await fetch(`${url}${path}`, {
    ...init,
    headers: { ...adminHeaders, ...(init.headers ?? {}) },
  });
  const text = await res.text();
  let body = null;
  try { body = text ? JSON.parse(text) : null; } catch { body = text; }
  return { status: res.status, body, text };
}

async function makeUser(label, name) {
  const email = `v080+${stamp}-${label}@makeout.test`;
  const password = `Chk-${stamp}-${label}-Aa1!`;
  const createdUser = await call("/auth/v1/admin/users", {
    method: "POST",
    body: JSON.stringify({ email, password, email_confirm: true }),
  });
  if (createdUser.status >= 300) throw new Error(`create ${label}: ${createdUser.text}`);
  created.push(createdUser.body.id);
  const signIn = await fetch(`${url}/auth/v1/token?grant_type=password`, {
    method: "POST",
    headers: { apikey: serviceKey, "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  });
  const session = await signIn.json();
  if (!session.access_token) throw new Error(`signin ${label}: ${JSON.stringify(session)}`);
  return { id: createdUser.body.id, email, token: session.access_token, name };
}

function authHeaders(user) {
  return { Authorization: `Bearer ${user.token}` };
}

async function onboard(user, { name, birthDate, gender }) {
  const interests = await call("/rest/v1/interests?select=id&is_active=eq.true&limit=3");
  const ids = interests.body.map((row) => row.id);
  const uploadId = crypto.randomUUID();
  const registered = await call("/rest/v1/rpc/register_profile_photo", {
    method: "POST",
    headers: authHeaders(user),
    body: JSON.stringify({
      p_upload_id: uploadId,
      p_object_key: `${user.id}/photos/${uploadId}`,
      p_variants: { thumb: `${user.id}/photos/${uploadId}_thumb.webp` },
      p_width: 720,
      p_height: 1080,
      p_is_primary: true,
    }),
  });
  if (registered.status >= 300) throw new Error(`photo ${name}: ${registered.text}`);
  await call(`/rest/v1/profile_photos?id=eq.${registered.body.id}`, {
    method: "PATCH",
    body: JSON.stringify({ moderation_status: "approved" }),
  });
  const done = await call("/rest/v1/rpc/complete_onboarding", {
    method: "POST",
    headers: authHeaders(user),
    body: JSON.stringify({
      display_name: name,
      birth_date: birthDate,
      gender,
      intent: "both",
      discover_intent: "both",
      discover_genders: [],
      min_age: 18,
      max_age: 60,
      max_distance_km: 100,
      interest_ids: ids,
      bio: "",
    }),
  });
  if (done.status >= 300) throw new Error(`onboarding ${name}: ${done.text}`);
}

async function rpc(fn, body, user) {
  return call(`/rest/v1/rpc/${fn}`, {
    method: "POST",
    headers: authHeaders(user),
    body: JSON.stringify(body),
  });
}

async function setWallet(userId, balance) {
  const patched = await call(`/rest/v1/heart_wallets?user_id=eq.${userId}`, {
    method: "PATCH",
    body: JSON.stringify({ balance }),
  });
  if (patched.status >= 300) throw new Error(`wallet patch: ${patched.text}`);
  if (Array.isArray(patched.body) && patched.body.length === 0) {
    const inserted = await call("/rest/v1/heart_wallets", {
      method: "POST",
      body: JSON.stringify({ user_id: userId, balance }),
    });
    if (inserted.status >= 300) throw new Error(`wallet insert: ${inserted.text}`);
  }
}

async function balance(user) {
  const wallet = await rpc("get_heart_wallet", {}, user);
  if (wallet.status >= 300) throw new Error(`wallet: ${wallet.text}`);
  return wallet.body.balance;
}

async function setLocation(userId, lat, lng) {
  const res = await call(`/rest/v1/profiles?id=eq.${userId}`, {
    method: "PATCH",
    body: JSON.stringify({ last_lat: lat, last_lng: lng }),
  });
  if (res.status >= 300) throw new Error(`location patch: ${res.text}`);
}

try {
  const a = await makeUser("a", "Ava Check");
  const b = await makeUser("b", "Ben Check");
  const c = await makeUser("c", "Cy Check");
  const d = await makeUser("d", "Dee Check");
  const e = await makeUser("e", "Eli Check");
  const f = await makeUser("f", "Fay Check");
  const g = await makeUser("g", "Gus Check");

  await onboard(a, { name: "Ava Check", birthDate: "1995-02-10", gender: "woman" });
  await onboard(b, { name: "Ben Check", birthDate: "1994-03-11", gender: "man" });
  await onboard(c, { name: "Cy Check", birthDate: "1993-04-12", gender: "man" });
  await onboard(d, { name: "Dee Check", birthDate: "1992-05-13", gender: "man" });
  await onboard(e, { name: "Eli Check", birthDate: "1991-06-14", gender: "man" });
  await onboard(f, { name: "Fay Check", birthDate: "1990-07-15", gender: "man" });
  await onboard(g, { name: "Gus Check", birthDate: "1989-08-16", gender: "man" });

  // ---- catalogue -------------------------------------------------------
  const walletA = await rpc("get_heart_wallet", {}, a);
  const superFeature = walletA.body?.features?.find((x) => x.feature_key === "super_like");
  const unlockFeature = walletA.body?.features?.find((x) => x.feature_key === "unlock_like");
  check("Super Like is enabled at 30 Hearts", superFeature?.enabled === true && superFeature?.heart_cost === 30, JSON.stringify(superFeature));
  check("incoming Like unlock is 30 Hearts", unlockFeature?.enabled === true && unlockFeature?.heart_cost === 30, JSON.stringify(unlockFeature));

  await setWallet(a.id, 100);

  // ---- first free Super Like ------------------------------------------
  const free = await rpc("send_super_like", { p_recipient: b.id, p_idempotency_key: `k-free-${stamp}-0001` }, a);
  check("first Super Like succeeds", free.status < 300 && free.body?.ok === true, JSON.stringify(free.body));
  check("first Super Like is free", free.body?.entitlement_type === "free_weekly" && free.body?.hearts_spent === 0, JSON.stringify({ type: free.body?.entitlement_type, spent: free.body?.hearts_spent }));
  check("free Super Like leaves 100 Hearts", (await balance(a)) === 100, `balance=${await balance(a)}`);

  // ---- paid Super Like -------------------------------------------------
  const paid = await rpc("send_super_like", { p_recipient: c.id, p_idempotency_key: `k-paid-${stamp}-0002` }, a);
  check("second Super Like succeeds", paid.status < 300 && paid.body?.ok === true, JSON.stringify(paid.body));
  check("second Super Like costs exactly 30", paid.body?.entitlement_type === "paid_hearts" && paid.body?.hearts_spent === 30, JSON.stringify({ type: paid.body?.entitlement_type, spent: paid.body?.hearts_spent }));
  check("wallet is 70 after the first paid Super Like", (await balance(a)) === 70, `balance=${await balance(a)}`);

  const ledger = await rpc("get_heart_transaction_history", { p_limit: 20 }, a);
  check(
    "ledger records the paid Super Like as -30",
    (ledger.body?.transactions ?? []).some((t) => t.type === "super_like_paid" && t.amount === -30),
    JSON.stringify((ledger.body?.transactions ?? []).map((t) => `${t.type}:${t.amount}`)),
  );

  // ---- same-target repeat ---------------------------------------------
  const repeatSuper = await rpc("send_super_like", { p_recipient: b.id, p_idempotency_key: `k-repeat-${stamp}-0003` }, a);
  check("a repeat Super Like to the same person is a no-op", repeatSuper.body?.duplicate === true && repeatSuper.body?.hearts_spent === 0, JSON.stringify(repeatSuper.body));
  check("the repeat did not charge Hearts", (await balance(a)) === 70, `balance=${await balance(a)}`);

  const third = await rpc("send_super_like", { p_recipient: d.id, p_idempotency_key: `k-paid-${stamp}-0004` }, a);
  check("a third Super Like also costs exactly 30", third.body?.ok === true && third.body?.hearts_spent === 30, JSON.stringify(third.body));
  check("wallet is 40 after two paid Super Likes", (await balance(a)) === 40, `balance=${await balance(a)}`);

  // ---- insufficient balance -------------------------------------------
  await setWallet(a.id, 0);
  const poor = await rpc("send_super_like", { p_recipient: g.id, p_idempotency_key: `k-poor-${stamp}-0005` }, a);
  check("a Super Like with 0 Hearts is refused", poor.body?.ok === false && poor.body?.code === "insufficient_hearts", JSON.stringify(poor.body));
  const gEvents = await call(`/rest/v1/super_like_events?sender_user_id=eq.${a.id}&recipient_user_id=eq.${g.id}&select=id`);
  check("the refused Super Like wrote no event", Array.isArray(gEvents.body) && gEvents.body.length === 0, `events=${gEvents.body?.length}`);
  check("the refused Super Like left the wallet at 0", (await balance(a)) === 0, `balance=${await balance(a)}`);

  // ---- concurrent paid requests ---------------------------------------
  await setWallet(a.id, 30);
  const [race1, race2] = await Promise.all([
    rpc("send_super_like", { p_recipient: e.id, p_idempotency_key: `k-race-${stamp}-e` }, a),
    rpc("send_super_like", { p_recipient: f.id, p_idempotency_key: `k-race-${stamp}-f` }, a),
  ]);
  const successes = [race1, race2].filter((r) => r.body?.ok === true).length;
  const failures = [race1, race2].filter((r) => r.body?.ok === false && r.body?.code === "insufficient_hearts").length;
  check("two concurrent paid Super Likes cannot both spend 30 from a 30-Heart wallet", successes === 1 && failures === 1, `ok=${successes} refused=${failures}`);
  check("the concurrent pair spent exactly 30 in total", (await balance(a)) === 0, `balance=${await balance(a)}`);
  const raceEvents = await call(`/rest/v1/super_like_events?sender_user_id=eq.${a.id}&select=id,hearts_spent,entitlement_type`);
  const paidEvents = (raceEvents.body ?? []).filter((row) => row.entitlement_type === "paid_hearts");
  check("exactly three paid Super Like events exist", paidEvents.length === 3, `paid=${paidEvents.length}`);

  // ---- incoming Like unlock -------------------------------------------
  const like = await rpc("submit_swipe", { p_target: a.id, p_action: "like" }, c);
  check("the incoming Like is accepted", like.status < 300, JSON.stringify(like.body));
  await setWallet(a.id, 30);
  const unlock = await rpc("unlock_incoming_like", { p_liker: c.id, p_idempotency_key: `u-${stamp}-1` }, a);
  check("unlock succeeds", unlock.body?.ok === true, JSON.stringify(unlock.body));
  check("unlock charges exactly 30", unlock.body?.cost === 30 && (await balance(a)) === 0, `cost=${unlock.body?.cost} balance=${await balance(a)}`);
  const unlockAgain = await rpc("unlock_incoming_like", { p_liker: c.id, p_idempotency_key: `u-${stamp}-2` }, a);
  check("reopening the unlocked Like is free", unlockAgain.body?.ok === true && (await balance(a)) === 0, JSON.stringify(unlockAgain.body));
  const unlockRows = await call(`/rest/v1/heart_unlocks?user_id=eq.${a.id}&target_user_id=eq.${c.id}&select=id`);
  check("only one unlock row exists for that Like", unlockRows.body?.length === 1, `rows=${unlockRows.body?.length}`);

  // ---- location sharing defaults and audiences -----------------------
  await setLocation(a.id, 28.6139, 77.2090);
  await setLocation(b.id, 28.6200, 77.2150);

  const defaultSharing = await rpc("get_location_sharing", {}, a);
  check("location sharing is off by default", defaultSharing.body?.enabled === false, JSON.stringify(defaultSharing.body));

  const mapBefore = await rpc("get_nearby_map", { p_target: a.id }, b);
  check("another member gets no marker while sharing is off", mapBefore.body?.available === false, JSON.stringify(mapBefore.body));

  const everyone = await rpc("set_location_sharing", { p_enabled: true, p_audience: "everyone" }, a);
  check("the member can enable everyone sharing", everyone.body?.enabled === true && everyone.body?.audience === "everyone", JSON.stringify(everyone.body));
  const mapEveryone = await rpc("get_nearby_map", { p_target: a.id }, b);
  check("an eligible member can see the approximate marker", mapEveryone.body?.available === true && mapEveryone.body?.approximate === true, JSON.stringify(mapEveryone.body));
  check(
    "the marker is not the exact stored coordinate",
    mapEveryone.body?.peer_lat !== 28.6139 || mapEveryone.body?.peer_lng !== 77.2090,
    `peer=${mapEveryone.body?.peer_lat},${mapEveryone.body?.peer_lng}`,
  );

  await rpc("set_location_sharing", { p_enabled: true, p_audience: "matches" }, a);
  const mapMatches = await rpc("get_nearby_map", { p_target: a.id }, b);
  check("a non-match cannot see a matches-only marker", mapMatches.body?.available === false, JSON.stringify(mapMatches.body));

  await rpc("set_location_sharing", { p_enabled: true, p_audience: "selected" }, a);
  const mapSelected = await rpc("get_nearby_map", { p_target: a.id }, b);
  check("an unselected member cannot see a selected-only marker", mapSelected.body?.available === false, JSON.stringify(mapSelected.body));

  const added = await rpc("add_location_sharing_viewer", { p_viewer: b.id }, a);
  check("the allowlist update succeeds", added.body?.ok === true, JSON.stringify(added.body));
  const mapAllowed = await rpc("get_nearby_map", { p_target: a.id }, b);
  check("a selected member can see the marker", mapAllowed.body?.available === true, JSON.stringify(mapAllowed.body));

  // RLS: another account cannot read the owner's setting row directly.
  const direct = await call(`/rest/v1/location_sharing?user_id=eq.${a.id}&select=*`, {
    headers: authHeaders(b),
  });
  check("RLS hides another member's location setting", Array.isArray(direct.body) && direct.body.length === 0, JSON.stringify(direct.body));

  const blocked = await rpc("set_location_sharing", { p_enabled: false, p_audience: "selected" }, a);
  check("turning sharing off succeeds", blocked.body?.enabled === false, JSON.stringify(blocked.body));
  const mapOff = await rpc("get_nearby_map", { p_target: a.id }, b);
  check("the marker disappears immediately after consent is withdrawn", mapOff.body?.available === false, JSON.stringify(mapOff.body));
  const allowAfter = await call(`/rest/v1/location_sharing_allowlist?owner_id=eq.${a.id}&select=viewer_id`);
  check("disabling sharing clears the selected list", Array.isArray(allowAfter.body) && allowAfter.body.length === 0, `rows=${allowAfter.body?.length}`);

  // ---- legal consent ---------------------------------------------------
  const consent = await rpc("record_legal_consent", {
    p_document_key: "terms",
    p_document_version: "2026-12-09",
    p_purpose: "core",
    p_action: "accepted",
  }, a);
  check("a consent event is recorded", consent.body?.ok === true, JSON.stringify(consent.body));
  const consents = await rpc("get_legal_consents", {}, a);
  check(
    "the member can read their own consent history",
    (consents.body?.consents ?? []).some((x) => x.document_key === "terms" && x.action === "accepted"),
    JSON.stringify(consents.body?.consents?.length),
  );
  const consentsB = await rpc("get_legal_consents", {}, b);
  check("another member cannot see that consent", (consentsB.body?.consents ?? []).length === 0, JSON.stringify(consentsB.body?.consents?.length));
} catch (error) {
  check("harness completed", false, String(error));
} finally {
  for (const id of created) {
    const deleted = await call(`/auth/v1/admin/users/${id}`, { method: "DELETE" });
    if (deleted.status >= 300) console.error(`cleanup failed for ${id}: ${deleted.status}`);
  }
}

console.log(`\n${pass}/${pass + fail} checks passed`);
process.exit(fail === 0 ? 0 : 1);
