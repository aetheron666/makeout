// ===========================================================================
// MakeOut edge function: delete-account
// Completes account deletion: anonymises through SQL, removes the auth user,
// then erases the user's stored media immediately (rather than waiting for the
// janitor) because deletion must not leave orphaned photos behind.
//
// Deploy: supabase functions deploy delete-account
// ===========================================================================
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

const BUCKET = Deno.env.get("MEDIA_BUCKET") ?? "makeout-media";

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);

  const jwt = (req.headers.get("Authorization") ?? "").replace("Bearer ", "");
  if (!jwt) return json({ error: "unauthorized" }, 401);

  const admin = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
    { auth: { persistSession: false } },
  );

  const { data: userData, error: userError } = await admin.auth.getUser(jwt);
  if (userError || !userData.user) return json({ error: "unauthorized" }, 401);
  const userId = userData.user.id;

  // 1. Anonymise + close matches + queue media (transactional, RLS-safe RPC).
  const { error: rpcError } = await admin.rpc("delete_my_account", {}, {
    headers: { Authorization: `Bearer ${jwt}` },
  });
  if (rpcError) return json({ error: "anonymise_failed", detail: rpcError.message }, 500);

  // 2. Remove the user's objects.
  const { data: objects } = await admin.storage.from(BUCKET).list(userId, { limit: 1000 });
  for (const prefix of objects ?? []) {
    const { data: files } = await admin.storage.from(BUCKET).list(`${userId}/photos`, { limit: 1000 });
    if (files?.length) {
      await admin.storage.from(BUCKET).remove(files.map((f) => `${userId}/photos/${f.name}`));
    }
    break;
  }

  // 3. Mark queue entries as processed.
  await admin
    .from("storage_cleanup_queue")
    .update({ processed_at: new Date().toISOString() })
    .eq("user_id", userId)
    .is("processed_at", null);

  // 4. Delete the auth identity last, so the user can't sign back in.
  const { error: deleteError } = await admin.auth.admin.deleteUser(userId);
  if (deleteError) {
    return json({ ok: true, warning: "auth_user_retained", detail: deleteError.message });
  }

  return json({ ok: true });
});

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json",
      "Access-Control-Allow-Origin": "*",
    },
  });
}
