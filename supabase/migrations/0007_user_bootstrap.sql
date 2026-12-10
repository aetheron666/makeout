-- ===========================================================================
-- MakeOut :: 0007 : auth -> profile bootstrap
-- Supabase users exist in auth.users; profiles are a separate, RLS-protected
-- table. This trigger guarantees the 1:1 row exists before the client can
-- insert photos or onboarding data.
-- ===========================================================================

create or replace function public.handle_new_auth_user()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    insert into public.profiles (id)
    values (new.id)
    on conflict (id) do nothing;
    return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
    after insert on auth.users
    for each row execute function public.handle_new_auth_user();

-- Backfill any accounts that predate this migration.
insert into public.profiles (id)
select u.id from auth.users u
on conflict (id) do nothing;

-- ---------------------------------------------------------------------------
-- Photo lifecycle RPCs (ownership-checked; bytes are erased by the janitor)
-- ---------------------------------------------------------------------------
create or replace function public.delete_photo(p_photo_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_photo public.profile_photos;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select * into v_photo from public.profile_photos
    where id = p_photo_id and user_id = v_user and deleted_at is null
    for update;

    if not found then raise exception 'not_found' using errcode = 'P0002'; end if;

    update public.profile_photos
    set deleted_at = now(), moderation_status = 'removed', is_primary = false
    where id = p_photo_id;

    insert into public.storage_cleanup_queue (user_id, object_key, storage_provider, reason)
    select v_user, value, v_photo.storage_provider, 'photo_deleted'
    from jsonb_each_text(v_photo.variants);

    insert into public.storage_cleanup_queue (user_id, object_key, storage_provider, reason)
    values (v_user, v_photo.object_key, v_photo.storage_provider, 'photo_deleted');

    -- Promote another photo if the primary was removed.
    if v_photo.is_primary then
        update public.profile_photos set is_primary = true
        where id = (
            select id from public.profile_photos
            where user_id = v_user and deleted_at is null
            order by position
            limit 1
        );
    end if;

    return jsonb_build_object('ok', true);
end;
$$;

create or replace function public.update_photo_caption(p_photo_id uuid, p_caption text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if char_length(coalesce(p_caption, '')) > 80 then
        raise exception 'caption_too_long' using errcode = '22023';
    end if;

    update public.profile_photos
    set caption = nullif(btrim(coalesce(p_caption, '')), '')
    where id = p_photo_id and user_id = v_user and deleted_at is null;

    if not found then raise exception 'not_found' using errcode = 'P0002'; end if;
    return jsonb_build_object('ok', true);
end;
$$;

create or replace function public.set_primary_photo(p_photo_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_owner uuid;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select user_id into v_owner from public.profile_photos
    where id = p_photo_id and deleted_at is null;

    if v_owner is null or v_owner <> v_user then
        raise exception 'not_found' using errcode = 'P0002';
    end if;

    update public.profile_photos set is_primary = false
    where user_id = v_user and deleted_at is null;
    update public.profile_photos set is_primary = true where id = p_photo_id;

    return jsonb_build_object('ok', true);
end;
$$;

grant execute on function public.delete_photo(uuid) to authenticated;
grant execute on function public.update_photo_caption(uuid, text) to authenticated;
grant execute on function public.set_primary_photo(uuid) to authenticated;

-- ---------------------------------------------------------------------------
-- Moderator photo approval (called from the moderation console only).
-- ---------------------------------------------------------------------------
create or replace function public.moderate_photo(p_photo_id uuid, p_status text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_status public.photo_moderation_status := p_status::public.photo_moderation_status;
begin
    if v_user is null or not public.is_admin(v_user) then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    update public.profile_photos set moderation_status = v_status where id = p_photo_id;

    insert into public.moderation_actions (moderator_id, subject_type, subject_id, action, notes)
    values (v_user, 'photo', p_photo_id, 'none', 'photo_' || p_status);

    return jsonb_build_object('ok', true);
end;
$$;

grant execute on function public.moderate_photo(uuid, text) to authenticated;
