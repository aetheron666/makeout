-- Read-only server-side check that the new demo profiles are searchable.
--
--   supabase db query --remote --read-only -f supabase/tests/search_smoke.sql
--
-- Impersonates an existing real test member (not a demo row) and calls the same
-- RPC the app calls. Nothing is written.

begin;
select set_config(
    'request.jwt.claims',
    '{"sub":"347dec98-a68c-4368-bc52-cc8e87659650","role":"authenticated"}',
    true
);
set local role authenticated;

create function pg_temp.names(p_query text) returns jsonb language sql as $fn$
    select coalesce(jsonb_agg(j ->> 'display_name'), '[]'::jsonb)
    from jsonb_array_elements(
        public.search_discoverable_profiles(p_query, 20) -> 'profiles'
    ) as j;
$fn$;

select jsonb_build_object(
    'exact_new_name', pg_temp.names('aisha'),
    'partial_new_name', pg_temp.names('reyan'),
    'case_insensitive', pg_temp.names('AISHA'),
    'whitespace_trimmed', pg_temp.names('  aisha  '),
    'no_such_member', pg_temp.names('zzzznotaname')
) as search_smoke;

rollback;
