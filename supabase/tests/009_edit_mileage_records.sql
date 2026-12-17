begin;
create extension if not exists pgtap with schema extensions;
set local search_path = public, extensions;
select no_plan();

insert into auth.users (id, email) values
    ('00000000-0000-0000-0000-000000000001', 'a@example.invalid'),
    ('00000000-0000-0000-0000-000000000002', 'b@example.invalid');

create function pg_temp.create_test_car(p_owner uuid, p_car uuid, p_decoded jsonb)
returns jsonb language sql as $$
    select public.create_car_from_vin(p_owner, p_car, '1HGCM82633A004352', null, 1000, '2026-11-01', p_decoded);
$$;

set local role service_role;
select pg_temp.create_test_car(u.id, u.car_id,
    '{"vin":"1HGCM82633A004352","brand":"Honda","model":"Accord","year":2003,"provider":"test","specifications":{}}')
from (values
    ('00000000-0000-0000-0000-000000000001'::uuid, '10000000-0000-0000-0000-000000000001'::uuid),
    ('00000000-0000-0000-0000-000000000002'::uuid, '10000000-0000-0000-0000-000000000002'::uuid)
) as u(id, car_id);
reset role;

set local role anon;
select throws_ok($$update mileage_records set mileage = 42$$, '42501', null, 'Guest cannot update a reading');
select throws_ok($$delete from mileage_records$$, '42501', null, 'Guest cannot delete readings');
reset role;

set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}', true);
select add_mileage_record('20000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', 1500, '2026-11-05');
select add_mileage_record('20000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000001', 1600, '2026-11-05');
select add_mileage_record('20000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000001', 1800, '2026-11-06');

select throws_ok($$update mileage_records set id = gen_random_uuid()$$, '42501', null, 'A cannot change record IDs');
select throws_ok($$update mileage_records set car_id = '10000000-0000-0000-0000-000000000002'$$,
    '42501', null, 'A cannot move a reading to another car');
select throws_ok($$update mileage_records set created_at = now()$$, '42501', null, 'A cannot change creation metadata');
select throws_ok($$update cars set current_mileage = 500$$, '42501', null, 'Current mileage stays protected');

select lives_ok(
    $$update mileage_records set mileage = 1700, recorded_on = '2026-11-07'
        where id = '20000000-0000-0000-0000-000000000003'$$,
    'A can edit both fields on an owned reading'
);
select is((select recorded_on from mileage_records where id = '20000000-0000-0000-0000-000000000003'),
    '2026-11-07'::date, 'The corrected day is stored');
select is((select current_mileage from cars), 1700, 'Editing the maximum refreshes the car odometer');
select throws_ok(
    $$update mileage_records set recorded_on = '2026-11-03'
        where id = '20000000-0000-0000-0000-000000000003'$$,
    'PT409', 'MILEAGE_OUT_OF_ORDER', 'Moving a high reading before lower readings is rejected'
);
select throws_ok(
    $$update mileage_records set mileage = 1300
        where id = '20000000-0000-0000-0000-000000000003'$$,
    'PT409', 'MILEAGE_OUT_OF_ORDER', 'Lowering a newer reading below past readings is rejected'
);
select throws_ok(
    $$update mileage_records set recorded_on = 'infinity'
        where id = '20000000-0000-0000-0000-000000000003'$$,
    'PT400', 'VALIDATION_ERROR', 'Infinite dates are rejected'
);
select lives_ok($$update mileage_records set mileage = 1400 where id = '20000000-0000-0000-0000-000000000001'$$,
    'Correct a smaller reading even when a larger one exists on the same date');
select lives_ok($$update mileage_records set mileage = 900 where recorded_on = '2026-11-01'$$,
    'A may correct the initial reading');

select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000002","role":"authenticated"}', true);
select lives_ok($$update mileage_records set mileage = 0 where id = '20000000-0000-0000-0000-000000000003'$$,
    'B cannot change a foreign reading');
select lives_ok($$delete from mileage_records where id = '20000000-0000-0000-0000-000000000003'$$,
    'B cannot delete a foreign reading');
select lives_ok($$update mileage_records set mileage = 1100$$, 'B can correct their own initial reading');
select is((select current_mileage from cars), 1100, 'The second owner sees their corrected odometer');

select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}', true);
select is((select mileage from mileage_records where id = '20000000-0000-0000-0000-000000000003'), 1700,
    'B did not move or remove the highest reading');
select lives_ok(
    $$delete from mileage_records where id = '20000000-0000-0000-0000-000000000003'$$,
    'A can remove their corrected maximum reading'
);
select is((select current_mileage from cars), 1600, 'Deleting the maximum lowers the odometer to the remaining maximum');
select throws_ok(
    $$select add_mileage_record('20000000-0000-0000-0000-000000000003',
        '10000000-0000-0000-0000-000000000001', 1700, '2026-11-07')$$,
    'PT409', 'IDEMPOTENCY_CONFLICT', 'A delayed add retry cannot restore a deleted reading'
);
select lives_ok($$delete from mileage_records where recorded_on = '2026-11-01'$$,
    'The initial reading can be removed when other readings remain');
select throws_ok($$delete from mileage_records$$, 'PT409', 'MILEAGE_LAST_RECORD',
    'Removing all readings is rejected atomically');
select is((select count(*) from mileage_records), 2::bigint, 'A bulk delete rollback restores all readings');
select lives_ok($$delete from mileage_records where mileage = 1400$$, 'A can delete a non-maximum reading');
select throws_ok($$delete from mileage_records$$, 'PT409', 'MILEAGE_LAST_RECORD', 'The last single reading cannot be removed');
select throws_ok($$select * from private.deleted_mileage_records$$, '42501', null, 'Deleted IDs stay private');
reset role;

set local role service_role;
select is(pg_temp.create_test_car('00000000-0000-0000-0000-000000000001',
    '10000000-0000-0000-0000-000000000001', null) #>> '{initial_mileage_record,mileage}', '1000',
    'A create-car replay still returns the original snapshot after correction and removal');
select is(pg_temp.create_test_car('00000000-0000-0000-0000-000000000001',
    '10000000-0000-0000-0000-000000000001', null) #>> '{car,current_mileage}', '1600',
    'A create-car replay returns the current car and does not reinsert the initial reading');
update cars set status = 'deleting' where id = '10000000-0000-0000-0000-000000000001';
reset role;

set local role authenticated;
select lives_ok($$update mileage_records set mileage = 0$$, 'Editing skips a deleting car');
select lives_ok($$delete from mileage_records$$, 'Deleting a reading skips a deleting car');
select is((select mileage from mileage_records), 1600, 'The deleting car kept its last reading');
reset role;

set local role service_role;
select lives_ok($$delete from cars where id = '10000000-0000-0000-0000-000000000001'$$,
    'Deleting a car cascades even when it had one last reading');
select is((select count(*) from mileage_records where car_id = '10000000-0000-0000-0000-000000000001'), 0::bigint,
    'Car deletion removes the remaining reading');
reset role;
select is((select count(*) from private.deleted_mileage_records where car_id = '10000000-0000-0000-0000-000000000001'), 0::bigint,
    'Car deletion also removes the record ID reservations');

select * from finish();
rollback;
