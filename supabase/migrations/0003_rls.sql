-- ===========================================================================
-- MakeOut :: 0003 : Row Level Security
-- Principle: deny by default. Clients read their own rows and rows they are
-- legitimately party to. Discovery, likes, matches and messaging are only
-- reachable through SECURITY DEFINER RPCs that re-check visibility rules.
-- ===========================================================================

alter table public.profiles enable row level security;
alter table public.profile_preferences enable row level security;
alter table public.profile_photos enable row level security;
alter table public.interest_categories enable row level security;
alter table public.interests enable row level security;
alter table public.user_interests enable row level security;
alter table public.swipes enable row level security;
alter table public.discovery_sessions enable row level security;
alter table public.profile_views enable row level security;
alter table public.location_preferences enable row level security;
alter table public.matches enable row level security;
alter table public.conversations enable row level security;
alter table public.conversation_members enable row level security;
alter table public.messages enable row level security;
alter table public.message_receipts enable row level security;
alter table public.message_attachments enable row level security;
alter table public.user_blocks enable row level security;
alter table public.user_reports enable row level security;
alter table public.moderation_queue enable row level security;
alter table public.moderation_actions enable row level security;
alter table public.user_verification_status enable row level security;
alter table public.notification_devices enable row level security;
alter table public.notification_preferences enable row level security;
alter table public.rewarded_ad_events enable row level security;
alter table public.ad_reward_grants enable row level security;
alter table public.daily_usage_limits enable row level security;
alter table public.admin_roles enable row level security;
alter table public.audit_events enable row level security;
alter table public.feature_flags enable row level security;
alter table public.application_configuration enable row level security;
alter table public.storage_cleanup_queue enable row level security;

-- ---------------------------------------------------------------------------
-- profiles
-- ---------------------------------------------------------------------------
drop policy if exists profiles_select_self_or_match on public.profiles;
create policy profiles_select_self_or_match on public.profiles
    for select to authenticated
    using (
        id = auth.uid()
        or (public.shares_match(auth.uid(), id) and deleted_at is null)
    );

drop policy if exists profiles_insert_self on public.profiles;
create policy profiles_insert_self on public.profiles
    for insert to authenticated
    with check (id = auth.uid());

drop policy if exists profiles_update_self on public.profiles;
create policy profiles_update_self on public.profiles
    for update to authenticated
    using (id = auth.uid())
    with check (id = auth.uid());

-- No delete policy: account deletion goes through delete_my_account() so that
-- media and anonymisation are handled atomically.

-- ---------------------------------------------------------------------------
-- profile_preferences / photos / interests
-- ---------------------------------------------------------------------------
drop policy if exists prefs_owner on public.profile_preferences;
create policy prefs_owner on public.profile_preferences
    for all to authenticated
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

drop policy if exists photos_owner_read on public.profile_photos;
create policy photos_owner_read on public.profile_photos
    for select to authenticated
    using (
        deleted_at is null
        and (
            user_id = auth.uid()
            or public.shares_match(auth.uid(), user_id)
        )
    );

drop policy if exists photos_owner_write on public.profile_photos;
create policy photos_owner_write on public.profile_photos
    for all to authenticated
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

drop policy if exists categories_public_read on public.interest_categories;
create policy categories_public_read on public.interest_categories
    for select to authenticated, anon using (true);

drop policy if exists interests_public_read on public.interests;
create policy interests_public_read on public.interests
    for select to authenticated, anon using (is_active);

drop policy if exists user_interests_read on public.user_interests;
create policy user_interests_read on public.user_interests
    for select to authenticated
    using (user_id = auth.uid() or public.shares_match(auth.uid(), user_id));

drop policy if exists user_interests_write on public.user_interests;
create policy user_interests_write on public.user_interests
    for all to authenticated
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

-- ---------------------------------------------------------------------------
-- discovery
-- ---------------------------------------------------------------------------
drop policy if exists swipes_own_read on public.swipes;
create policy swipes_own_read on public.swipes
    for select to authenticated using (swiper_id = auth.uid());

-- Write access is RPC-only (submit_swipe) so quotas and match creation stay
-- transactional. No insert policy on purpose.

drop policy if exists sessions_own on public.discovery_sessions;
create policy sessions_own on public.discovery_sessions
    for all to authenticated
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

drop policy if exists views_visible_to_target on public.profile_views;
create policy views_visible_to_target on public.profile_views
    for select to authenticated
    using (
        viewer_id = auth.uid()
        or (
            viewed_id = auth.uid()
            and exists (
                select 1 from public.profiles p
                where p.id = profile_views.viewer_id
                  and p.show_in_view_history
                  and p.deleted_at is null
                  and not public.blocked_between(profile_views.viewer_id, profile_views.viewed_id)
            )
        )
    );

drop policy if exists location_own on public.location_preferences;
create policy location_own on public.location_preferences
    for all to authenticated
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

-- ---------------------------------------------------------------------------
-- matching
-- ---------------------------------------------------------------------------
drop policy if exists matches_participant on public.matches;
create policy matches_participant on public.matches
    for select to authenticated
    using (auth.uid() in (user_a, user_b));

drop policy if exists conversations_member on public.conversations;
create policy conversations_member on public.conversations
    for select to authenticated
    using (public.is_conversation_member(id, auth.uid()));

drop policy if exists conversation_members_read on public.conversation_members;
create policy conversation_members_read on public.conversation_members
    for select to authenticated
    using (public.is_conversation_member(conversation_id, auth.uid()));

-- ---------------------------------------------------------------------------
-- messaging
-- ---------------------------------------------------------------------------
drop policy if exists messages_member_read on public.messages;
create policy messages_member_read on public.messages
    for select to authenticated
    using (
        deleted_at is null
        and public.is_conversation_member(conversation_id, auth.uid())
    );

-- No insert/update policy: send_message() and mark_messages_read() are the only
-- writers, which keeps idempotency and rate limits enforceable.

drop policy if exists receipts_member on public.message_receipts;
create policy receipts_member on public.message_receipts
    for select to authenticated
    using (public.is_conversation_member(
        (select m.conversation_id from public.messages m where m.id = message_id),
        auth.uid()
    ));

drop policy if exists attachments_member on public.message_attachments;
create policy attachments_member on public.message_attachments
    for select to authenticated
    using (public.is_conversation_member(
        (select m.conversation_id from public.messages m where m.id = message_id),
        auth.uid()
    ));

-- ---------------------------------------------------------------------------
-- safety
-- ---------------------------------------------------------------------------
drop policy if exists blocks_read_own on public.user_blocks;
create policy blocks_read_own on public.user_blocks
    for select to authenticated
    using (blocker_id = auth.uid() or blocked_id = auth.uid());

drop policy if exists blocks_insert_own on public.user_blocks;
create policy blocks_insert_own on public.user_blocks
    for insert to authenticated
    with check (blocker_id = auth.uid());

drop policy if exists blocks_delete_own on public.user_blocks;
create policy blocks_delete_own on public.user_blocks
    for delete to authenticated using (blocker_id = auth.uid());

drop policy if exists reports_insert_own on public.user_reports;
create policy reports_insert_own on public.user_reports
    for insert to authenticated
    with check (reporter_id = auth.uid());

drop policy if exists reports_read_own on public.user_reports;
create policy reports_read_own on public.user_reports
    for select to authenticated using (reporter_id = auth.uid() or public.is_admin(auth.uid()));

-- Moderation tables: admins only. No client-side inserts at all.
drop policy if exists moderation_queue_admin on public.moderation_queue;
create policy moderation_queue_admin on public.moderation_queue
    for all to authenticated
    using (public.is_admin(auth.uid()))
    with check (public.is_admin(auth.uid()));

drop policy if exists moderation_actions_admin on public.moderation_actions;
create policy moderation_actions_admin on public.moderation_actions
    for all to authenticated
    using (public.is_admin(auth.uid()))
    with check (public.is_admin(auth.uid()));

drop policy if exists verification_admin_read on public.user_verification_status;
create policy verification_admin_read on public.user_verification_status
    for select to authenticated
    using (user_id = auth.uid() or public.is_admin(auth.uid()));

-- ---------------------------------------------------------------------------
-- notifications
-- ---------------------------------------------------------------------------
drop policy if exists devices_own on public.notification_devices;
create policy devices_own on public.notification_devices
    for all to authenticated
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

drop policy if exists notification_prefs_own on public.notification_preferences;
create policy notification_prefs_own on public.notification_preferences
    for all to authenticated
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

-- ---------------------------------------------------------------------------
-- advertising: read-only for the owner, writes only via verified webhook
-- ---------------------------------------------------------------------------
drop policy if exists rewarded_events_read_own on public.rewarded_ad_events;
create policy rewarded_events_read_own on public.rewarded_ad_events
    for select to authenticated using (user_id = auth.uid());

drop policy if exists grants_read_own on public.ad_reward_grants;
create policy grants_read_own on public.ad_reward_grants
    for select to authenticated using (user_id = auth.uid());

drop policy if exists usage_own on public.daily_usage_limits;
create policy usage_own on public.daily_usage_limits
    for select to authenticated using (user_id = auth.uid());

-- ---------------------------------------------------------------------------
-- administration (read-only config for clients, no privileged writes)
-- ---------------------------------------------------------------------------
drop policy if exists flags_read on public.feature_flags;
create policy flags_read on public.feature_flags
    for select to authenticated, anon using (true);

drop policy if exists config_read on public.application_configuration;
create policy config_read on public.application_configuration
    for select to authenticated, anon using (true);

drop policy if exists admin_roles_self_read on public.admin_roles;
create policy admin_roles_self_read on public.admin_roles
    for select to authenticated using (user_id = auth.uid() or public.is_admin(auth.uid()));

drop policy if exists audit_admin_read on public.audit_events;
create policy audit_admin_read on public.audit_events
    for select to authenticated using (public.is_admin(auth.uid()));

-- Storage cleanup queue is service-role only.
-- (RLS enabled with no policies => no client access.)

-- ---------------------------------------------------------------------------
-- Column-level hardening: clients must never read private location columns
-- through PostgREST even for their own row.
-- ---------------------------------------------------------------------------
revoke select (last_lat, last_lng) on public.profiles from authenticated, anon;
revoke select (birth_date) on public.profiles from anon;
