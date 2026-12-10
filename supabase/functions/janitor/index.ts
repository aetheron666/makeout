// ===========================================================================
// MakeOut edge function: janitor
// Drains storage_cleanup_queue so deleted photos actually free storage, and
// prunes ephemeral rows. Intended to run hourly by pg_cron / Supabase schedule.
//
// Deploy: supabase functions deploy janitor --no-verify-jwt
// Schedule: select cron.schedule('makeout-janitor', '0 * * * *', $$
//   select net.http_post(url := 'https://<ref>.functions.supabase.co/janitor',
//     headers := jsonb_build_object('Authorization','Bearer <service-role-key>'));
// $$);
// ===========================================================================
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

const BUCKET = Deno.env.get("MEDIA_BUCKET") ?? "makeout-media";
const BATCH_SIZE = 200;

Deno.serve(async (req: Request) => {
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
  const supplied = (req.headers.get("Authorization") ?? "").replace("Bearer ", "");
  if (supplied !== serviceKey) return new Response("forbidden", { status: 403 });

  const admin = createClient(Deno.env.get("SUPABASE_URL")!, serviceKey, {
    auth: { persistSession: false },
  });

  const { data: queue, error } = await admin
    .from("storage_cleanup_queue")
    .select("id, object_key")
    .is("processed_at", null)
    .order("created_at")
    .limit(BATCH_SIZE);

  if (error) return json({ error: error.message }, 500);
  if (!queue?.length) return json({ ok: true, processed: 0 });

  const keys = queue.map((row) => row.object_key);
  const { error: removeError } = await admin.storage.from(BUCKET).remove(keys);

  if (removeError) {
    // Leave rows unprocessed so the next run retries; log for observability.
    return json({ ok: false, error: removeError.message }, 500);
  }

  await admin
    .from("storage_cleanup_queue")
    .update({ processed_at: new Date().toISOString() })
    .in("id", queue.map((row) => row.id));

  await admin.rpc("prune_ephemeral_rows");

  return json({ ok: true, processed: queue.length });
});

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
