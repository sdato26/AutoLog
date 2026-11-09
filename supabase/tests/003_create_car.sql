begin;
create extension if not exists pgtap with schema extensions;
set local search_path = public, extensions;
select no_plan();

insert into auth.users (id, email) values
    ('00000000-0000-0000-0000-000000000001', 'a@example.invalid'),
    ('00000000-0000-0000-0000-000000000002', 'b@example.invalid');

create function pg_temp.create_test_car(
    p_user uuid default '00000000-0000-0000-0000-000000000001',
    p_id uuid default '10000000-0000-0000-0000-000000000001',
    p_plate text default 'TEST-A',
    p_mileage integer default 12000,
    p_date date default '2026-11-09',
    p_decoded jsonb default '{"vin":"1HGCM82633A004352","brand":"HONDA","model":"Accord","year":2003,"specifications":{},"provider":"nhtsa_vpic"}'
) returns jsonb language sql as $$
    select public.create_car_from_vin(p_user, p_id, '1HGCM82633A004352', p_plate, p_mileage, p_date, p_decoded);
$$;

set local role anon;
select throws_ok($$select create_car_from_vin(null, null, null, null, null, null, null)$$,
    '42501', null, 'Guest cannot call the trusted creation RPC');
reset role;

set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}', true);
select throws_ok($$select create_car_from_vin(null, null, null, null, null, null, null)$$,
    '42501', null, 'A cannot bypass the Edge Function and submit their own VIN data');
select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000002","role":"authenticated"}', true);
select throws_ok($$select create_car_from_vin(null, null, null, null, null, null, null)$$,
    '42501', null, 'B cannot invoke the trusted creation RPC either');
select throws_ok($$select * from private.car_creation_requests$$, '42501', null,
    'Retry metadata is private');
reset role;

set local role service_role;
select is(pg_temp.create_test_car(p_decoded => null), null::jsonb, 'Preflight does not create a vehicle');
select is(pg_temp.create_test_car() #>> '{car,brand}', 'HONDA', 'Car uses the decoded brand');
select is((select current_mileage from cars), 12000, 'Odometer starts with the supplied reading');
select is((select mileage from mileage_records), 12000, 'Initial reading is stored');
select is((select recorded_on from mileage_records), '2026-11-09'::date, 'Initial reading keeps the calendar date');
select is(pg_temp.create_test_car(p_decoded => null) #>> '{initial_mileage_record,id}',
    (select id::text from mileage_records), 'Retry returns the initial reading without a new decode');
select is((select count(*) from cars), 1::bigint, 'Retry does not add a second car');
select is((select count(*) from mileage_records), 1::bigint, 'Retry does not add a second reading');

update cars set license_plate = 'EDITED';
select is(pg_temp.create_test_car(p_decoded => null) #>> '{car,license_plate}', 'EDITED',
    'A matching original request returns the current car after a plate edit');
select throws_ok($$select pg_temp.create_test_car(p_plate => 'EDITED', p_decoded => null)$$,
    'P0001', 'IDEMPOTENCY_CONFLICT', 'An edited request is not an original retry');
select throws_ok($$select pg_temp.create_test_car(p_mileage => 12001, p_decoded => null)$$,
    'P0001', 'IDEMPOTENCY_CONFLICT', 'The same UUID cannot silently change the original mileage');
select throws_ok($$select pg_temp.create_test_car(p_date => '2026-11-10', p_decoded => null)$$,
    'P0001', 'IDEMPOTENCY_CONFLICT', 'The same UUID cannot silently change the original date');
select throws_ok($$select pg_temp.create_test_car(p_user => '00000000-0000-0000-0000-000000000002', p_decoded => null)$$,
    'P0001', 'IDEMPOTENCY_CONFLICT', 'A different owner cannot replay a known UUID');
select throws_ok($$select pg_temp.create_test_car(p_id => '10000000-0000-0000-0000-000000000002', p_decoded => null)$$,
    'P0001', 'VIN_ALREADY_EXISTS', 'Duplicate VIN for the same account is rejected before decoding');
select is(
    pg_temp.create_test_car(
        p_user => '00000000-0000-0000-0000-000000000002',
        p_id => '10000000-0000-0000-0000-000000000002'
    ) #>> '{car,user_id}',
    '00000000-0000-0000-0000-000000000002',
    'Separate accounts can add the same VIN'
);
update cars set status = 'deleting' where id = '10000000-0000-0000-0000-000000000001';
select throws_ok($$select pg_temp.create_test_car(p_decoded => null)$$,
    'P0001', 'RESOURCE_DELETING', 'A replay does not restore a deleting car');
reset role;

-- Force a failure after the car insert to test transaction rollback.
create function pg_temp.fail_initial_reading() returns trigger language plpgsql as $$
begin
    raise exception using errcode = '23514', message = 'Test reading failure';
end;
$$;
create trigger fail_initial_reading before insert on public.mileage_records
    for each row execute function pg_temp.fail_initial_reading();

set local role service_role;
select throws_ok(
    $$select create_car_from_vin(
        '00000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000003',
        '1HGCM82633A004353', null, 0, '2026-11-09',
        '{"vin":"1HGCM82633A004353","brand":"HONDA","model":"Accord","year":2003,"specifications":{},"provider":"nhtsa_vpic"}'
    )$$,
    '23514', 'Test reading failure', 'A failed initial reading fails the operation'
);
select is((select count(*) from cars where id = '10000000-0000-0000-0000-000000000003'), 0::bigint,
    'The car insert is rolled back when the reading fails');
reset role;

select * from finish();
rollback;
