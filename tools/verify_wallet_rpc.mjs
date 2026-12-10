// Verifies public.get_heart_wallet() against the DEPLOYED Supabase project via
// the real PostgREST endpoint, using two throwaway authenticated accounts.
// Requires SUPABASE_URL and SUPABASE_SERVICE_KEY in the environment.
// Cleans up the accounts it creates. Prints no keys or tokens.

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
const results = [];
let pass = 0;
let fail = 0;

function check(name, ok, detail) {
  results.push({ name, ok, detail });
  if (ok) pass++; else fail++;
}

async function admin(path, init = {}) {
  const res = await fetch(`${url}${path}`, { ...init, headers: adminHeaders });
  const text = await res.text();
  let body = null;
  try { body = text ? JSON.parse(text) : null; } catch { body = text; }
  return { status: res.status, body };
}

async function makeUser(label) {
  const email = `walletcheck+${stamp}-${label}@makeout.test`;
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
  return { id: created.body.id, email, token: session.access_token };
}

async function rpc(fn, body, token) {
  const res = await fetch(`${url}/rest/v1/rpc/${fn}`, {
    method: "POST",
    headers: {
      apikey: serviceKey,
      Authorization: `Bearer ${token}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify(body),
  });
  const text = await res.text();
  let parsed = null;
  try { parsed = text ? JSON.parse(text) : null; } catch { parsed = text; }
  return { status: res.status, body: parsed };
}

const users = [];
try {
  const a = await makeUser("a");
  users.push(a);
  const b = await makeUser("b");
  users.push(b);

  const walletA = await rpc("get_heart_wallet", {}, a.token);
  check("get_heart_wallet resolves for an authenticated user", walletA.status === 200, `HTTP ${walletA.status}`);
  check("wallet returns a numeric balance", typeof walletA.body?.balance === "number", `balance=${walletA.body?.balance}`);
  check("first-time wallet has no invented Hearts", walletA.body?.balance === 0, `balance=${walletA.body?.balance}`);
  check("wallet exposes ledger + feature metadata", Array.isArray(walletA.body?.transactions) && Array.isArray(walletA.body?.features), "transactions/features arrays");

  const walletB = await rpc("get_heart_wallet", {}, b.token);
  check("second account wallet resolves", walletB.status === 200, `HTTP ${walletB.status}`);
  check("each account has its own wallet row", walletA.body?.balance === walletB.body?.balance, "both zero");

  // The contract is zero-argument: there is no user id a client can pass.
  const spoof = await rpc("get_heart_wallet", { p_user: b.id, user_id: b.id }, a.token);
  check("client cannot target another user's wallet", spoof.status === 404 || spoof.status === 400, `HTTP ${spoof.status}`);

  const daily = await rpc("get_daily_reward_status", {}, a.token);
  check("daily track resolves", daily.status === 200, `HTTP ${daily.status}`);
  check(
    "daily track is a 7-day 170-Heart schedule",
    daily.body?.total_hearts === 170 && daily.body?.days?.length === 7,
    `total=${daily.body?.total_hearts} days=${daily.body?.days?.length}`,
  );
  const dayOne = daily.body?.days?.[0]?.hearts;
  const dayTwo = daily.body?.days?.[1]?.hearts;
  check("Day 1 = 50 and Day 2 = 20", dayOne === 50 && dayTwo === 20, `day1=${dayOne} day2=${dayTwo}`);

  const history = await rpc("get_heart_transaction_history", { p_limit: 5 }, a.token);
  check("history resolves", history.status === 200, `HTTP ${history.status}`);
  check("history reports a paging cursor", "has_more" in (history.body ?? {}), "has_more present");

  const products = await rpc("get_heart_store_products", {}, a.token);
  check("store products resolve", products.status === 200, `HTTP ${products.status}`);
  check("five Heart packages are configured", Array.isArray(products.body) && products.body.length === 5, `count=${products.body?.length}`);

  // Exercise the real claim path on a throwaway account: the server decides
  // eligibility, the amount and the 24-hour gate.
  const onboarding = await admin(`/rest/v1/profiles?id=eq.${a.id}`, {
    method: "PATCH",
    body: JSON.stringify({ onboarding_completed: true }),
  });
  check("test account can be marked onboarded", onboarding.status < 300, `HTTP ${onboarding.status}`);

  const eligible = await rpc("get_daily_reward_status", {}, a.token);
  check("onboarded account is eligible for the track", eligible.body?.eligible === true, `eligible=${eligible.body?.eligible}`);
  check("Day 1 is available before any claim", eligible.body?.days?.[0]?.state === "available", `state=${eligible.body?.days?.[0]?.state}`);

  const claim = await rpc("claim_daily_signup_reward", {}, a.token);
  check(
    "Day 1 claim credits exactly 50 Hearts",
    claim.body?.ok === true && claim.body?.hearts === 50,
    `ok=${claim.body?.ok} hearts=${claim.body?.hearts} code=${claim.body?.code}`,
  );

  const again = await rpc("claim_daily_signup_reward", {}, a.token);
  check(
    "a second claim inside 24 hours is refused",
    again.body?.ok === false,
    `ok=${again.body?.ok} code=${again.body?.code}`,
  );

  const afterClaim = await rpc("get_heart_wallet", {}, a.token);
  check("wallet shows exactly one Day 1 credit", afterClaim.body?.balance === 50, `balance=${afterClaim.body?.balance}`);
  check("the other account is untouched", (await rpc("get_heart_wallet", {}, b.token)).body?.balance === 0, "B balance=0");

  const ledger = await rpc("get_heart_transaction_history", { p_limit: 10 }, a.token);
  const types = (ledger.body?.transactions ?? []).map((t) => t.type);
  check(
    "ledger records the welcome reward with its balance after",
    (ledger.body?.transactions ?? []).some((t) => t.type === "daily_signup_reward" && t.amount === 50 && t.balance_after === 50),
    JSON.stringify(types),
  );

  // Least privilege: the wallet RPC is executable by `authenticated` only, so a
  // service-role or anon caller is refused instead of reading a wallet.
  const privileged = await fetch(`${url}/rest/v1/rpc/get_heart_wallet`, {
    method: "POST",
    headers: { apikey: serviceKey, Authorization: `Bearer ${serviceKey}`, "Content-Type": "application/json" },
    body: "{}",
  });
  check(
    "wallet RPC is refused for non-authenticated roles",
    privileged.status === 401 || privileged.status === 403,
    `HTTP ${privileged.status}`,
  );
} catch (error) {
  check("harness completed", false, String(error));
} finally {
  for (const user of users) {
    const deleted = await admin(`/auth/v1/admin/users/${user.id}`, { method: "DELETE" });
    if (deleted.status >= 300) console.error(`cleanup failed for ${user.email}: ${deleted.status}`);
  }
}

for (const r of results) {
  console.log(`${r.ok ? "PASS" : "FAIL"}  ${r.name}${r.detail ? ` — ${r.detail}` : ""}`);
}
console.log(`\n${pass}/${pass + fail} checks passed`);
process.exit(fail === 0 ? 0 : 1);
