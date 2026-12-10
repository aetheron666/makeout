-- ===========================================================================
-- MakeOut :: 0008 : private media bucket + storage policies
-- Objects live at "<user-id>/photos/<random>_<variant>.webp". Reads happen via
-- short-lived signed URLs; the bucket is never public.
-- ===========================================================================

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
    'makeout-media',
    'makeout-media',
    false,
    8 * 1024 * 1024,
    array['image/webp', 'image/jpeg', 'image/png']
)
on conflict (id) do update set
    public = false,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

-- Upload: only into your own folder, and only webp/jpeg.
drop policy if exists makeout_media_insert on storage.objects;
create policy makeout_media_insert on storage.objects
    for insert to authenticated
    with check (
        bucket_id = 'makeout-media'
        and (storage.foldername(name))[1] = auth.uid()::text
        and lower(storage.extension(name)) in ('webp', 'jpg', 'jpeg')
    );

-- Read: your own objects. Other users' media is served through the
-- media-read edge function using short-lived signed URLs.
drop policy if exists makeout_media_select on storage.objects;
create policy makeout_media_select on storage.objects
    for select to authenticated
    using (
        bucket_id = 'makeout-media'
        and (storage.foldername(name))[1] = auth.uid()::text
    );

-- Delete: the client never deletes objects directly; delete_photo() soft-deletes
-- the row and the janitor removes bytes. Service role bypasses RLS.

-- ---------------------------------------------------------------------------
-- Notification fan-out hook: enqueue a push after a message is committed.
-- The function is intentionally fire-and-forget and never blocks the insert.
-- Configure the URL/secret once in application_configuration.
-- ---------------------------------------------------------------------------
create or replace function public.notify_new_message()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
    v_recipient uuid;
    v_url text := public.app_config_text('push_function_url', '');
    v_key text := public.app_config_text('push_service_key', '');
    v_name text;
begin
    select user_id into v_recipient
    from public.conversation_members
    where conversation_id = new.conversation_id and user_id <> new.sender_id
    limit 1;

    if v_recipient is null or v_url = '' then return new; end if;

    select display_name into v_name from public.profiles where id = new.sender_id;

    perform net.http_post(
        url := v_url,
        headers := jsonb_build_object(
            'Content-Type', 'application/json',
            'Authorization', 'Bearer ' || v_key
        ),
        body := jsonb_build_object(
            'type', 'message',
            'recipient', v_recipient,
            'conversation_id', new.conversation_id,
            'sender_name', v_name,
            'body', left(new.body, 120),
            'notification_id', new.id
        )
    );

    return new;
exception when others then
    -- Never fail a message insert because a push hook failed.
    return new;
end;
$$;

-- Requires the pg_net extension (available on Supabase).
create extension if not exists pg_net;

drop trigger if exists messages_notify on public.messages;
create trigger messages_notify after insert on public.messages
for each row execute function public.notify_new_message();
