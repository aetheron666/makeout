// Verifies the sign-out backend path against the DEPLOYED Supabase project:
//   1. /auth/v1/logout revokes the refresh token (a second refresh is refused);
//   2. a member can delete their own notification_devices row through PostgREST
//      (the same filter the app sends), and cannot touch another member's row.
// Uses two throwaway accounts and removes them afterwards.
// Requires SUPABASE_URL and SUPABASE_SERVICE_KEY in the environment.
// Prints no keys or tokens.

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

function check(name, ok, detail) {
  if (ok) pass++;
  else fail++;
  console.log(`${ok ? "PASS" : "FAIL"}  ${name}${detail ? `  (${detail})` : ""}`);
}

async function admin(path, init = {}) {
  const res = await fetch(`${url}${path}`, { ...init, headers: adminHeaders });
  const text = await res.text();
  let body = null;
  try { body = text ? JSON.parse(text) : null; } catch { body = text; }
  return { status: res.status, body };
}

async function makeUser(label) {
  const email = `signoutcheck+${stamp}-${label}@makeout.test`;
  const password = `Chk-${stamp}-${label}-Aa1!`;
  const created = await admin("/auth/v1/admin/users", {
    method: "POST",
    body: JSON.stringify({ email, password, email_confirm: true }),
  });
  if (created.status >= 300) throw new Error(`create ${label}: ${created.status} ${JSON.stringify(created.body)}`);
  const signIn = await fetch(`${url}/auth/v1/token?grant_type=password`, {
    method: "POST",
    headers: { apikey: serviceKey, "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  });
  const session = await signIn.json();
  if (!session.access_token) throw new Error(`signin ${label}: ${JSON.stringify(session)}`);
  return {
    id: created.body.id,
    email,
    token: session.access_token,
    refreshToken: session.refresh_token,
  };
}

async function rpc(fn, body, token) {
  const res = await fetch(`${url}/rest/v1/rpc/${fn}`, {
    method: "POST",
    headers: { apikey: serviceKey, Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  const text = await res.text();
  let parsed = null;
  try { parsed = text ? JSON.parse(text) : null; } catch { parsed = text; }
  return { status: res.status, body: parsed };
}

/** The exact request PushRegistrar.unregister() sends. */
async function deleteDeviceToken(token, fcmToken, userId) {
  const query = new URLSearchParams({ fcm_token: `eq.${fcmToken}`, user_id: `eq.${userId}` });
  const res = await fetch(`${url}/rest/v1/notification_devices?${query}`, {
    method: "DELETE",
    headers: {
      apikey: serviceKey,
      Authorization: `Bearer ${token}`,
      Prefer: "return=minimal",
    },
  });
  await res.text();
  return res.status;
}

async function deviceRows(fcmToken) {
  const res = await admin(`/rest/v1/notification_devices?fcm_token=eq.${encodeURIComponent(fcmToken)}&select=user_id`);
  return Array.isArray(res.body) ? res.body : [];
}

const users = [];
try {
  const a = await makeUser("a");
  users.push(a);
  const b = await makeUser("b");
  users.push(b);

  const tokenA = `signout-check-${stamp}-a-device-token`;
  const tokenB = `signout-check-${stamp}-b-device-token`;

  const registered = await rpc("register_device_token", { p_token: tokenA, p_platform: "android" }, a.token);
  check("register_device_token binds the token to the member", registered.status === 200, `HTTP ${registered.status}`);
  check("the token row belongs to the member", (await deviceRows(tokenA))[0]?.user_id === a.id);

  const deleted = await deleteDeviceToken(a.token, tokenA, a.id);
  check("the member deletes their own device row through PostgREST", deleted === 204, `HTTP ${deleted}`);
  check("the device row is gone", (await deviceRows(tokenA)).length === 0);

  const registeredB = await rpc("register_device_token", { p_token: tokenB, p_platform: "android" }, b.token);
  check("the second member registers a token", registeredB.status === 200, `HTTP ${registeredB.status}`);
  const foreign = await deleteDeviceToken(a.token, tokenB, b.id);
  check("another member's device row cannot be deleted", foreign === 204 && (await deviceRows(tokenB)).length === 1, `HTTP ${foreign}`);
  const foreignByUser = await deleteDeviceToken(a.token, tokenB, a.id);
  check(
    "a spoofed user_id filter still cannot delete it",
    foreignByUser === 204 && (await deviceRows(tokenB)).length === 1,
    `HTTP ${foreignByUser}`,
  );

  const logout = await fetch(`${url}/auth/v1/logout`, {
    method: "POST",
    headers: { apikey: serviceKey, Authorization: `Bearer ${a.token}`, "Content-Type": "application/json" },
    body: "{}",
  });
  await logout.text();
  check("logout is accepted", logout.status === 204 || logout.status === 200, `HTTP ${logout.status}`);

  const refresh = await fetch(`${url}/auth/v1/token?grant_type=refresh_token`, {
    method: "POST",
    headers: { apikey: serviceKey, "Content-Type": "application/json" },
    body: JSON.stringify({ refresh_token: a.refreshToken }),
  });
  await refresh.text();
  check("the refresh token is revoked after logout", refresh.status >= 400, `HTTP ${refresh.status}`);

  const secondLogout = await fetch(`${url}/auth/v1/logout`, {
    method: "POST",
    headers: { apikey: serviceKey, Authorization: `Bearer ${a.token}`, "Content-Type": "application/json" },
    body: "{}",
  });
  await secondLogout.text();
  check(
    "a repeated logout is harmless (the app treats 401/403 as already signed out)",
    secondLogout.status === 204 || secondLogout.status === 200 || secondLogout.status === 401 || secondLogout.status === 403,
    `HTTP ${secondLogout.status}`,
  );
} catch (e) {
  console.error(`harness error: ${e.message}`);
  fail++;
} finally {
  for (const user of users) {
    await admin(`/auth/v1/admin/users/${user.id}`, { method: "DELETE" });
  }
  console.log(`\n${pass} passed, ${fail} failed (throwaway accounts removed)`);
  process.exit(fail === 0 ? 0 : 1);
}
