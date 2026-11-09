begin;
create extension if not exists pgtap with schema extensions;
set local search_path = public, extensions;
select no_plan();

insert into auth.users (id, email) values
    ('00000000-0000-0000-0000-000000000001', 'a@example.invalid'),
    ('00000000-0000-0000-0000-000000000002', 'b@example.invalid');

insert into cars (id, user_id, vin, brand, model, year, current_mileage, vin_provider, status) values
    ('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001',
     '1HGCM82633A004352', 'HONDA', 'Accord', 2003, 1000, 'test', 'active'),
    ('10000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000002',
     '1HGCM82633A004353', 'HONDA', 'Accord', 2003, 2000, 'test', 'active'),
    ('10000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000001',
     '1HGCM82633A004354', 'HONDA', 'Accord', 2003, 3000, 'test', 'deleting');

insert into mileage_records (car_id, mileage, recorded_on) values
    ('10000000-0000-0000-0000-000000000001', 1000, '2026-11-01'),
    ('10000000-0000-0000-0000-000000000002', 2000, '2026-11-01');

set local role anon;
select throws_ok($$select add_mileage_record(null, null, null, null)$$,
    '42501', null, 'Guest cannot execute the RPC');
reset role;

set local role authenticated;
select set_config('request.jwt.claims', '{"role":"authenticated"}', true);
select throws_ok($$select add_mileage_record(null, null, null, null)$$,
    'PT401', 'UNAUTHORIZED', 'Authenticated role still needs a user identity');
select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}', true);

select is(
    add_mileage_record('20000000-0000-0000-0000-000000000001',
        '10000000-0000-0000-0000-000000000001', 1500, '2026-11-05') ->> 'current_mileage',
    '1500', 'A new reading advances the current mileage'
);
select is(
    add_mileage_record('20000000-0000-0000-0000-000000000002',
        '10000000-0000-0000-0000-000000000001', 1600, '2026-11-05') ->> 'current_mileage',
    '1600', 'A higher reading on the same date is allowed'
);
select is(
    add_mileage_record('20000000-0000-0000-0000-000000000003',
        '10000000-0000-0000-0000-000000000001', 1200, '2026-11-03') ->> 'current_mileage',
    '1600', 'Inserting historical mileage does not lower the current mileage'
);
select is((select mileage from mileage_records where id = '20000000-0000-0000-0000-000000000003'),
    1200, 'The late entry is present in history');
select is(
    add_mileage_record('20000000-0000-0000-0000-000000000001',
        '10000000-0000-0000-0000-000000000001', 1500, '2026-11-05') ->> 'current_mileage',
    '1600', 'An exact replay returns the latest mileage even after a newer same-day reading'
);
select throws_ok(
    $$select add_mileage_record('20000000-0000-0000-0000-000000000001',
        '10000000-0000-0000-0000-000000000001', 1501, '2026-11-05')$$,
    'PT409', 'IDEMPOTENCY_CONFLICT', 'Reusing an ID with new mileage is rejected'
);
select throws_ok(
    $$select add_mileage_record('20000000-0000-0000-0000-000000000004',
        '10000000-0000-0000-0000-000000000001', 1100, '2026-11-04')$$,
    'PT409', 'MILEAGE_OUT_OF_ORDER', 'An entry below an earlier reading is rejected'
);
select throws_ok(
    $$select add_mileage_record('20000000-0000-0000-0000-000000000004',
        '10000000-0000-0000-0000-000000000001', 1550, '2026-11-04')$$,
    'PT409', 'MILEAGE_OUT_OF_ORDER', 'An entry above a later reading is rejected'
);
select throws_ok(
    $$select add_mileage_record('20000000-0000-0000-0000-000000000004',
        '10000000-0000-0000-0000-000000000001', 1599, '2026-11-05')$$,
    'PT409', 'MILEAGE_OUT_OF_ORDER', 'A newly submitted same-day reading cannot decrease'
);
select throws_ok(
    $$select add_mileage_record('20000000-0000-0000-0000-000000000004',
        '10000000-0000-0000-0000-000000000001', -1, '2026-11-05')$$,
    'PT400', 'VALIDATION_ERROR', 'Negative mileage is rejected'
);
select throws_ok(
    $$select add_mileage_record('20000000-0000-0000-0000-000000000004',
        '10000000-0000-0000-0000-000000000001', 1600, 'infinity')$$,
    'PT400', 'VALIDATION_ERROR', 'Infinite dates are rejected'
);
select throws_ok(
    $$select add_mileage_record('20000000-0000-0000-0000-000000000004',
        '10000000-0000-0000-0000-000000000002', 2200, '2026-11-05')$$,
    'PT404', 'NOT_FOUND', 'A cannot append to a foreign car'
);
select throws_ok(
    $$select add_mileage_record('20000000-0000-0000-0000-000000000004',
        '10000000-0000-0000-0000-000000000003', 3200, '2026-11-05')$$,
    'PT409', 'RESOURCE_DELETING', 'A deleting car rejects readings'
);
select throws_ok(
    $$update cars set current_mileage = 42 where id = '10000000-0000-0000-0000-000000000001'$$,
    '42501', null, 'A cannot overwrite the odometer directly'
);
select is((select count(*) from mileage_records), 4::bigint, 'Retries and rejected calls leave no extra records');
select is(
    (select current_mileage from cars where id = '10000000-0000-0000-0000-000000000001'),
    (select max(mileage) from mileage_records),
    'The stored odometer equals the maximum history entry'
);

select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000002","role":"authenticated"}', true);
select throws_ok(
    $$select add_mileage_record('20000000-0000-0000-0000-000000000001',
        '10000000-0000-0000-0000-000000000001', 1500, '2026-11-05')$$,
    'PT404', 'NOT_FOUND', 'B cannot replay A’s exact request'
);
select throws_ok(
    $$select add_mileage_record('20000000-0000-0000-0000-000000000001',
        '10000000-0000-0000-0000-000000000002', 2200, '2026-11-05')$$,
    'PT409', 'IDEMPOTENCY_CONFLICT', 'A UUID owned by a different car does not overwrite it'
);
select is(
    add_mileage_record('20000000-0000-0000-0000-000000000004',
        '10000000-0000-0000-0000-000000000002', 2200, '2026-11-05') ->> 'current_mileage',
    '2200', 'B can append to their own car'
);
select is((select count(*) from mileage_records), 2::bigint, 'B sees only their two readings');

reset role;
select * from finish();
rollback;
