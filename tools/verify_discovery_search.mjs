// Live verification of the discovery and search contracts against the DEPLOYED
// Supabase project:
//   * get_discovery_feed  -> a second eligible member appears
//   * get_nearby_profiles -> 20 km clamp, member inside the radius appears
//   * search_discoverable_profiles -> partial, case-insensitive name match
//   * blocking removes a member from both discovery and search
//   * anonymous callers are refused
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

async function call(path, init = {}) {
  const res = await fetch(`${url}${path}`, {
    ...init,
    // A per-call Authorization header (the member's token) must win over the
    // admin service key, otherwise auth.uid() is null and every RPC 403s.
    headers: { ...adminHeaders, ...(init.headers ?? {}) },
  });
  const text = await res.text();
  let body = null;
  try { body = text ? JSON.parse(text) : null; } catch { body = text; }
  return { status: res.status, body, text };
}

async function makeUser(label, name) {
  const email = `disccheck+${stamp}-${label}@makeout.test`;
  const password = `Chk-${stamp}-${label}-Aa1!`;
  const created = await call("/auth/v1/admin/users", {
    method: "POST",
    body: JSON.stringify({ email, password, email_confirm: true }),
  });
  if (created.status >= 300) throw new Error(`create ${label}: ${created.status} ${created.text}`);
  const signIn = await fetch(`${url}/auth/v1/token?grant_type=password`, {
    method: "POST",
    headers: { apikey: serviceKey, "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  });
  const session = await signIn.json();
  if (!session.access_token) throw new Error(`signin ${label}: ${JSON.stringify(session)}`);

  // Like a member who finished onboarding with one approved photograph.
  const profile = {
    display_name: name,
    birth_date: "1996-04-12",
    gender: label === "a" ? "man" : "woman",
    city: "Mumbai",
    profession: "Designer",
    intent: "both",
    onboarding_completed: true,
    is_discoverable: true,
    discovery_paused: false,
    is_suspended: false,
    deleted_at: null,
    photo_approved_count: 1,
    last_active_at: new Date().toISOString(),
    last_lat: 19.076,
    last_lng: 72.8777,
  };
  const updated = await call(`/rest/v1/profiles?id=eq.${created.body.id}`, {
    method: "PATCH",
    body: JSON.stringify(profile),
  });
  if (updated.status >= 300) throw new Error(`profile ${label}: ${updated.status} ${updated.text}`);

  // The signup bootstrap already creates the preferences row.
  const prefs = await call(`/rest/v1/profile_preferences?user_id=eq.${created.body.id}`, {
    method: "PATCH",
    body: JSON.stringify({
      discover_genders: [],
      min_age: 18,
      max_age: 60,
      max_distance_km: 50,
      intent: "both",
      rediscover_passed: false,
    }),
  });
  if (prefs.status >= 300) throw new Error(`prefs ${label}: ${prefs.status} ${prefs.text}`);

  return { id: created.body.id, email, token: session.access_token };
}

async function rpc(fn, body, token) {
  return call(`/rest/v1/rpc/${fn}`, {
    method: "POST",
    headers: { ...adminHeaders, Authorization: `Bearer ${token}` },
    body: JSON.stringify(body),
  });
}

const ids = (res) => (res.body?.profiles ?? []).map((p) => p.id ?? p.user_id);

const users = [];
try {
  const a = await makeUser("a", `DiscCheck Alpha ${stamp}`);
  users.push(a);
  const b = await makeUser("b", `DiscCheck Bravo ${stamp}`);
  users.push(b);

  const feed = await rpc("get_discovery_feed", { p_mode: "for_you", p_limit: 10 }, a.token);
  check("get_discovery_feed succeeds", feed.status === 200, `HTTP ${feed.status} ${feed.status >= 300 ? feed.text.slice(0, 400) : ""}`);
  check("the eligible second member is in the feed", ids(feed).includes(b.id), `${ids(feed).length} profile(s)`);
  check("the caller is not in their own feed", !ids(feed).includes(a.id));

  const nearby = await rpc("get_nearby_profiles", { p_radius_meters: 20000, p_limit: 10 }, a.token);
  check("get_nearby_profiles succeeds", nearby.status === 200, `HTTP ${nearby.status}`);
  check("the nearby member inside 20 km is returned", ids(nearby).includes(b.id));
  check("the effective radius never exceeds 20 km", nearby.body?.radius_meters <= 20000, `${nearby.body?.radius_meters}`);

  const term = `bravo`;
  const search = await rpc("search_discoverable_profiles", { p_query: term, p_limit: 20 }, a.token);
  check("search_discoverable_profiles succeeds", search.status === 200, `HTTP ${search.status}`);
  check("partial lowercase search finds the member", ids(search).includes(b.id), `${ids(search).length} result(s)`);
  check("search does not echo private fields", !JSON.stringify(search.body ?? {}).toLowerCase().includes("@makeout.test"));

  const block = await rpc("block_user", { p_target: b.id }, a.token);
  check("block_user succeeds", block.status === 200, `HTTP ${block.status}`);
  const feedBlocked = await rpc("get_discovery_feed", { p_mode: "for_you", p_limit: 10 }, a.token);
  const searchBlocked = await rpc("search_discoverable_profiles", { p_query: term, p_limit: 20 }, a.token);
  check("a blocked member leaves discovery", !ids(feedBlocked).includes(b.id));
  check("a blocked member leaves search", !ids(searchBlocked).includes(b.id));
  const unblock = await rpc("unblock_user", { p_target: b.id }, a.token);
  check("unblock_user succeeds", unblock.status === 200, `HTTP ${unblock.status}`);

  const anonFeed = await fetch(`${url}/rest/v1/rpc/get_discovery_feed`, {
    method: "POST",
    headers: { apikey: serviceKey, "Content-Type": "application/json" },
    body: JSON.stringify({ p_mode: "for_you", p_limit: 10 }),
  });
  await anonFeed.text();
  check("anonymous discovery is refused", anonFeed.status === 401 || anonFeed.status === 403, `HTTP ${anonFeed.status}`);

  const anonSearch = await fetch(`${url}/rest/v1/rpc/search_discoverable_profiles`, {
    method: "POST",
    headers: { apikey: serviceKey, "Content-Type": "application/json" },
    body: JSON.stringify({ p_query: term, p_limit: 20 }),
  });
  await anonSearch.text();
  check("anonymous search is refused", anonSearch.status === 401 || anonSearch.status === 403, `HTTP ${anonSearch.status}`);

  const short = await rpc("search_discoverable_profiles", { p_query: "b", p_limit: 20 }, a.token);
  check("a one-character query returns no results", short.status === 200 && ids(short).length === 0);

  // --- cursor walk: no duplicates, no skipped pages, cursor clears ----------
  async function walk(fn, body, token) {
    const seen = [];
    let cursor = null;
    let pages = 0;
    do {
      const page = await rpc(fn, cursor ? { ...body, p_cursor: cursor } : body, token);
      if (page.status !== 200) return { seen, pages, error: `HTTP ${page.status} ${page.text.slice(0, 200)}` };
      seen.push(...ids(page));
      cursor = page.body?.next_cursor ?? null;
      pages++;
    } while (cursor && pages < 10);
    return { seen, pages };
  }

  const feedWalk = await walk("get_discovery_feed", { p_mode: "for_you", p_limit: 3 }, a.token);
  check(
    "discovery paging returns unique profiles across batches",
    !feedWalk.error && new Set(feedWalk.seen).size === feedWalk.seen.length && feedWalk.pages >= 2,
    feedWalk.error ?? `${feedWalk.pages} page(s), ${feedWalk.seen.length} profile(s)`,
  );

  const searchWalk = await walk("search_discoverable_profiles", { p_query: "an", p_limit: 2 }, a.token);
  check(
    "search paging returns unique results across batches",
    !searchWalk.error && new Set(searchWalk.seen).size === searchWalk.seen.length,
    searchWalk.error ?? `${searchWalk.pages} page(s), ${searchWalk.seen.length} result(s)`,
  );

  const store = await rpc("get_heart_store_products", {}, a.token);
  const productIds = (Array.isArray(store.body) ? store.body : []).map((p) => p.product_id);
  const expected = ["makeout_hearts_300", "makeout_hearts_650", "makeout_hearts_999", "makeout_hearts_2000", "makeout_hearts_5000"];
  check(
    "the Heart catalogue exposes the five agreed product ids",
    store.status === 200 && expected.every((id) => productIds.includes(id)),
    `HTTP ${store.status} ${productIds.join(", ")}`,
  );
} catch (e) {
  console.error(`harness error: ${e.message}`);
  fail++;
} finally {
  for (const user of users) {
    await call(`/auth/v1/admin/users/${user.id}`, { method: "DELETE" });
  }
  console.log(`\n${pass} passed, ${fail} failed (throwaway accounts removed)`);
  process.exit(fail === 0 ? 0 : 1);
}
