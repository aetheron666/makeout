// Focused live check: two simultaneous first Super Likes must consume the free
// weekly entitlement exactly once. Requires SUPABASE_URL and SUPABASE_SERVICE_KEY.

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
const created = [];
let pass = 0;
let fail = 0;

function check(name, ok, detail) {
  if (ok) pass++; else fail++;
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
  const email = `v080race+${stamp}-${label}@makeout.test`;
  const password = `Chk-${stamp}-${label}-Aa1!`;
  const user = await call("/auth/v1/admin/users", {
    method: "POST",
    body: JSON.stringify({ email, password, email_confirm: true }),
  });
  if (user.status >= 300) throw new Error(`create ${label}: ${user.text}`);
  created.push(user.body.id);
  const signIn = await fetch(`${url}/auth/v1/token?grant_type=password`, {
    method: "POST",
    headers: { apikey: serviceKey, "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  });
  const session = await signIn.json();
  if (!session.access_token) throw new Error(`signin ${label}`);
  return { id: user.body.id, token: session.access_token };
}

function auth(user) { return { Authorization: `Bearer ${user.token}` }; }

async function onboard(user, name, gender) {
  const interests = await call("/rest/v1/interests?select=id&is_active=eq.true&limit=3");
  const uploadId = crypto.randomUUID();
  const photo = await call("/rest/v1/rpc/register_profile_photo", {
    method: "POST",
    headers: auth(user),
    body: JSON.stringify({
      p_upload_id: uploadId,
      p_object_key: `${user.id}/photos/${uploadId}`,
      p_variants: { thumb: `${user.id}/photos/${uploadId}_thumb.webp` },
      p_width: 720, p_height: 1080, p_is_primary: true,
    }),
  });
  if (photo.status >= 300) throw new Error(`photo: ${photo.text}`);
  await call(`/rest/v1/profile_photos?id=eq.${photo.body.id}`, {
    method: "PATCH",
    body: JSON.stringify({ moderation_status: "approved" }),
  });
  const done = await call("/rest/v1/rpc/complete_onboarding", {
    method: "POST",
    headers: auth(user),
    body: JSON.stringify({
      display_name: name, birth_date: "1994-02-10", gender, intent: "both",
      discover_intent: "both", discover_genders: [], min_age: 18, max_age: 60,
      max_distance_km: 100, interest_ids: interests.body.map((x) => x.id), bio: "",
    }),
  });
  if (done.status >= 300) throw new Error(`onboarding: ${done.text}`);
}

async function superLike(user, target, key) {
  return call("/rest/v1/rpc/send_super_like", {
    method: "POST",
    headers: auth(user),
    body: JSON.stringify({ p_recipient: target, p_idempotency_key: key }),
  });
}

try {
  const a = await makeUser("a");
  const b = await makeUser("b");
  const c = await makeUser("c");
  await onboard(a, "Race Ava", "woman");
  await onboard(b, "Race Ben", "man");
  await onboard(c, "Race Cy", "man");

  const [one, two] = await Promise.all([
    superLike(a, b.id, `fr-${stamp}-1`),
    superLike(a, c.id, `fr-${stamp}-2`),
  ]);
  const freeWins = [one, two].filter((r) => r.body?.ok === true && r.body?.entitlement_type === "free_weekly").length;
  const refused = [one, two].filter((r) => r.body?.ok === false && r.body?.code === "insufficient_hearts").length;
  check(
    "two simultaneous first Super Likes consume the free entitlement once",
    freeWins === 1 && refused === 1,
    `free=${freeWins} refused=${refused}`,
  );

  const events = await call(`/rest/v1/super_like_events?sender_user_id=eq.${a.id}&select=entitlement_type`);
  const freeEvents = (events.body ?? []).filter((e) => e.entitlement_type === "free_weekly").length;
  check("exactly one free event exists", freeEvents === 1, `free=${freeEvents}`);

  // A fresh sign-in is a new session but the same account: the entitlement must
  // still be consumed, because it lives in the database, not in the client.
  const signIn = await fetch(`${url}/auth/v1/token?grant_type=password`, {
    method: "POST",
    headers: { apikey: serviceKey, "Content-Type": "application/json" },
    body: JSON.stringify({
      email: `v080race+${stamp}-a@makeout.test`,
      password: `Chk-${stamp}-a-Aa1!`,
    }),
  });
  const session = await signIn.json();
  const status = await call("/rest/v1/rpc/super_like_status", {
    method: "POST",
    headers: { Authorization: `Bearer ${session.access_token}` },
    body: "{}",
  });
  check("a new session still sees the weekly free use", status.body?.available === false, JSON.stringify(status.body));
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
