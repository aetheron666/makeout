-- Rolled-back smoke test for the privacy-request channel.
-- Impersonates an existing test member, exercises the member-facing RPCs, and
-- rolls everything back so production data is unchanged.
begin;
select set_config(
    'request.jwt.claims',
    '{"sub":"347dec98-a68c-4368-bc52-cc8e87659650","role":"authenticated"}',
    true
);
set local role authenticated;

create function pg_temp.probe_admin() returns text language plpgsql as $fn$
begin
    begin
        perform public.admin_list_privacy_requests(null);
        return 'ALLOWED';
    exception when insufficient_privilege then
        return 'denied';
    end;
end;
$fn$;

create function pg_temp.probe_bad_type() returns text language plpgsql as $fn$
begin
    begin
        perform public.submit_privacy_request('newsletter', 'should not be stored');
        return 'ACCEPTED';
    exception when others then
        return 'rejected:' || sqlerrm;
    end;
end;
$fn$;

create function pg_temp.probe_cross_user_read() returns text language plpgsql as $fn$
declare
    v_other int;
begin
    select count(*) into v_other
    from public.privacy_requests
    where user_id <> auth.uid();
    return case when v_other = 0 then 'none_visible' else 'LEAK:' || v_other end;
end;
$fn$;

select jsonb_build_object(
    'first_submit', public.submit_privacy_request('access', 'smoke test A - rolled back'),
    'second_submit_same_type', public.submit_privacy_request('access', 'smoke test B - rolled back'),
    'my_requests', jsonb_array_length(public.get_my_privacy_requests() -> 'requests'),
    'admin_queue', pg_temp.probe_admin(),
    'unknown_type', pg_temp.probe_bad_type(),
    'cross_user_read', pg_temp.probe_cross_user_read()
) as smoke_result;

rollback;
