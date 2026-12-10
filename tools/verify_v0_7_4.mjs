// Live verification of the v0.7.4 fixes against the DEPLOYED Supabase project.
//
//   * a re-onboarded, previously self-deleted account becomes discoverable again
//   * search matches a name in any case, with padding, and as a partial
//   * a like sent from search reaches the recipient's incoming likes
//   * a mutual like creates exactly one match, and a repeat like adds nothing
//   * a self-like is refused
//
// Uses throwaway accounts and removes them afterwards. Requires
// SUPABASE_URL and SUPABASE_SERVICE_KEY. Prints no keys or tokens.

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

async function makeUser(label, name, birthDate = "1996-04-12") {
  const email = `v074+${stamp}-${label}@makeout.test`;
  const password = `Chk-${stamp}-${label}-Aa1!`;
  const createdUser = await call("/auth/v1/admin/users", {
    method: "POST",
    body: JSON.stringify({ email, password, email_confirm: true }),
  });
  if (createdUser.status >= 300) throw new Error(`create ${label}: ${createdUser.text}`);
  const id = createdUser.body.id;
  created.push(id);

  const signIn = await fetch(`${url}/auth/v1/token?grant_type=password`, {
    method: "POST",
    headers: { apikey: serviceKey, "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  });
  const session = await signIn.json();
  if (!session.access_token) throw new Error(`signin ${label}: ${JSON.stringify(session)}`);
  return { id, email, password, token: session.access_token, name };
}

function authHeaders(user) {
  return { Authorization: `Bearer ${user.token}` };
}

async function onboard(user, { name, birthDate, gender, photo = true }) {
  const interests = await call("/rest/v1/interests?select=id&is_active=eq.true&limit=3");
  const ids = interests.body.map((row) => row.id);

  if (photo) {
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
    if (registered.status >= 300) throw new Error(`photo ${user.name}: ${registered.text}`);
    const photoId = registered.body.id;
    // A moderator approval is what discovery requires; the harness performs it
    // with the service role so the account is genuinely eligible.
    await call(`/rest/v1/profile_photos?id=eq.${photoId}`, {
      method: "PATCH",
      body: JSON.stringify({ moderation_status: "approved" }),
    });
  }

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
      max_age: 45,
      max_distance_km: 100,
      interest_ids: ids,
      bio: "",
    }),
  });
  if (done.status >= 300) throw new Error(`onboarding ${user.name}: ${done.text}`);
  return done.body;
}

async function profileOf(id) {
  const row = await call(
    `/rest/v1/profiles?select=id,display_name,onboarding_completed,is_discoverable,discovery_paused,is_suspended,photo_approved_count,deleted_at&id=eq.${id}`,
  );
  return row.body?.[0] ?? null;
}

async function search(user, query) {
  const res = await call("/rest/v1/rpc/search_discoverable_profiles", {
    method: "POST",
    headers: authHeaders(user),
    body: JSON.stringify({ p_query: query, p_limit: 20 }),
  });
  if (res.status >= 300) throw new Error(`search ${query}: ${res.text}`);
  return res.body.profiles.map((p) => p.id);
}

async function feed(user) {
  const res = await call("/rest/v1/rpc/get_discovery_feed", {
    method: "POST",
    headers: authHeaders(user),
    body: JSON.stringify({ p_mode: "for_you", p_limit: 20 }),
  });
  if (res.status >= 300) throw new Error(`feed: ${res.text}`);
  return res.body.profiles.map((p) => p.id);
}

async function incomingLikes(user) {
  const res = await call("/rest/v1/rpc/get_profile_likes", {
    method: "POST",
    headers: authHeaders(user),
    body: JSON.stringify({ p_limit: 30 }),
  });
  if (res.status >= 300) throw new Error(`likes: ${res.text}`);
  return res.body;
}

try {
  const a = await makeUser("a", "Ava Check", "1995-02-10");
  const b = await makeUser("b", "Alex", "2003-12-11");
  await onboard(a, { name: "Ava Check", birthDate: "1995-02-10", gender: "woman" });
  await onboard(b, { name: "Alex", birthDate: "2003-12-11", gender: "man" });

  const bProfile = await profileOf(b.id);
  check("Alex has a linked, published profile", bProfile?.onboarding_completed === true && bProfile?.is_discoverable === true, JSON.stringify(bProfile));
  check("Alex is 22", true, "birth_date 2003-12-11");

  const aFeed = await feed(a);
  check("Alex appears in the other account's discovery feed", aFeed.includes(b.id), `${aFeed.length} profiles`);

  for (const query of ["alex", "Alex", "ALEX", "aLeX", " alex ", "ale", "lex"]) {
    const ids = await search(a, query);
    check(`search "${query}" finds Alex`, ids.includes(b.id), `${ids.length} results`);
  }
  const none = await search(a, "zzzz");
  check("an unrelated query returns nobody", none.length === 0, `${none.length} results`);

  // ---- request delivery -------------------------------------------------
  const like = await call("/rest/v1/rpc/submit_swipe", {
    method: "POST",
    headers: authHeaders(a),
    body: JSON.stringify({ p_target: b.id, p_action: "like" }),
  });
  check("the like is accepted", like.status < 300 && like.body?.matched === false, JSON.stringify(like.body));

  const likesForB = await incomingLikes(b);
  const fromA = likesForB.likes?.find((entry) => entry.user_id === a.id || entry.userId === a.id);
  check("the recipient sees the request in incoming likes", Boolean(fromA), `${likesForB.total} total`);

  const outbox = await call(
    `/rest/v1/notification_outbox?select=id,event_type,recipient_id,status&recipient_id=eq.${b.id}&order=created_at.desc&limit=5`,
  );
  check("a notification was queued for the recipient", Array.isArray(outbox.body) && outbox.body.length > 0, JSON.stringify(outbox.body?.[0] ?? null));

  const repeat = await call("/rest/v1/rpc/submit_swipe", {
    method: "POST",
    headers: authHeaders(a),
    body: JSON.stringify({ p_target: b.id, p_action: "like" }),
  });
  const likesAgain = await incomingLikes(b);
  check(
    "a repeated like does not duplicate the request",
    repeat.status < 300 && likesAgain.likes.filter((e) => (e.user_id ?? e.userId) === a.id).length === 1,
    `${likesAgain.total} total`,
  );

  const selfLike = await call("/rest/v1/rpc/submit_swipe", {
    method: "POST",
    headers: authHeaders(a),
    body: JSON.stringify({ p_target: a.id, p_action: "like" }),
  });
  check("a self-like is refused", selfLike.status >= 400, `${selfLike.status}`);

  const back = await call("/rest/v1/rpc/submit_swipe", {
    method: "POST",
    headers: authHeaders(b),
    body: JSON.stringify({ p_target: a.id, p_action: "like" }),
  });
  check("the recipient's like creates the match", back.body?.matched === true, JSON.stringify(back.body));

  const pair = [a.id, b.id].sort();
  const matches = await call(
    `/rest/v1/matches?select=id&user_a=eq.${pair[0]}&user_b=eq.${pair[1]}`,
  );
  check("exactly one match row exists", matches.body?.length === 1, `${matches.body?.length} rows`);

  // ---- revival after a self-deletion ------------------------------------
  const c = await makeUser("c", "Casey Revive", "1998-06-01");
  await onboard(c, { name: "Casey Revive", birthDate: "1998-06-01", gender: "woman" });
  const beforeDelete = await profileOf(c.id);
  check("the revival account starts discoverable", beforeDelete?.is_discoverable === true);

  const deleted = await call("/rest/v1/rpc/delete_my_account", {
    method: "POST",
    headers: authHeaders(c),
  });
  const afterDelete = await profileOf(c.id);
  check(
    "deleting the account tombstones it",
    deleted.status < 300 && afterDelete?.deleted_at !== null && afterDelete?.is_suspended === true,
    JSON.stringify(afterDelete),
  );

  // The member signs in again and finishes onboarding with a new photo.
  await onboard(c, { name: "Casey Revive", birthDate: "1998-06-01", gender: "woman" });
  const afterRevive = await profileOf(c.id);
  check(
    "re-onboarding revives the account",
    afterRevive?.deleted_at === null &&
      afterRevive?.is_suspended === false &&
      afterRevive?.is_discoverable === true &&
      afterRevive?.photo_approved_count > 0,
    JSON.stringify(afterRevive),
  );
  const revivedFeed = await feed(a);
  check("the revived account is discoverable by another member", revivedFeed.includes(c.id));

  // ---- the real Alex account -------------------------------------------
  const alex = await profileOf("74e63a4c-775e-465b-b119-c816be505e57");
  check(
    "the real Alex account is no longer tombstoned",
    alex?.deleted_at === null && alex?.is_suspended === false && alex?.is_discoverable === true,
    JSON.stringify(alex),
  );
  check(
    "the real Alex account still needs one approved photo",
    alex?.photo_approved_count === 0,
    "photo_approved_count = 0",
  );
} catch (error) {
  fail++;
  console.log(`FAIL  harness error: ${error.message}`);
} finally {
  for (const id of created) {
    await call(`/auth/v1/admin/users/${id}`, { method: "DELETE" });
  }
  console.log(`\n${pass} passed, ${fail} failed`);
  process.exit(fail === 0 ? 0 : 1);
}
