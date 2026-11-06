begin;
create extension if not exists pgtap with schema extensions;
set local search_path = public, extensions;
select no_plan();

-- Synthetic accounts; these tests impersonate API database roles, not real logins.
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
insert into mileage_records (id, car_id, mileage, recorded_on) values
    ('20000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', 1000, '2026-11-01'),
    ('20000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000002', 2000, '2026-11-01');
insert into service_records (id, car_id, title, performed_on, mileage, cost_minor) values
    ('30000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', 'Service A', '2026-11-01', 1000, 100),
    ('30000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000002', 'Service B', '2026-11-01', 2000, 200),
    ('30000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000003', 'Deleting car', '2026-11-01', 3000, 300);
insert into expenses (id, car_id, category, amount_minor, spent_on) values
    ('40000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', 'fuel', 100, '2026-11-01'),
    ('40000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000002', 'fuel', 200, '2026-11-01'),
    ('40000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000003', 'fuel', 300, '2026-11-01');
insert into documents (id, car_id, name, original_filename, storage_path, size_bytes, status)
select
    ('50000000-0000-0000-0000-00000000000' || n)::uuid,
    car.id, 'Receipt', 'receipt.pdf',
    car.user_id::text || '/' || car.id::text || '/50000000-0000-0000-0000-00000000000' || n || '.pdf',
    100, 'ready'
from generate_series(1, 2) as n
join cars as car on car.id = ('10000000-0000-0000-0000-00000000000' || n)::uuid;

select ok(
    (select bool_and(relrowsecurity) from pg_class
     where oid in ('cars'::regclass, 'mileage_records'::regclass, 'service_records'::regclass,
                   'expenses'::regclass, 'documents'::regclass)),
    'RLS is enabled on every application table'
);

set local role anon;
select set_config('request.jwt.claims', '{"role":"anon"}', true);
select throws_ok(format('select * from public.%I', name), '42501', null,
    'Guest cannot read ' || name)
from unnest(array['cars', 'mileage_records', 'service_records', 'expenses', 'documents']) as name;
select throws_ok(format('insert into public.%I default values', name), '42501', null,
    'Guest cannot insert into ' || name)
from unnest(array['cars', 'mileage_records', 'service_records', 'expenses', 'documents']) as name;
select throws_ok(format('delete from public.%I', name), '42501', null,
    'Guest cannot delete from ' || name)
from unnest(array['cars', 'mileage_records', 'service_records', 'expenses', 'documents']) as name;
select throws_ok(format('update public.%I set id = id', name), '42501', null,
    'Guest cannot update ' || name)
from unnest(array['cars', 'mileage_records', 'service_records', 'expenses', 'documents']) as name;
reset role;

set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}', true);
select is((select count(*) from cars), 2::bigint, 'A sees own active and deleting cars');
select is((select count(*) from mileage_records), 1::bigint, 'A sees only own mileage');
select is((select count(*) from service_records), 2::bigint, 'A can read own service during deletion');
select is((select count(*) from expenses), 2::bigint, 'A can read own expenses during deletion');
select is((select count(*) from documents), 1::bigint, 'A sees only own document metadata');
select is((select count(*) from cars where id = '10000000-0000-0000-0000-000000000002'),
    0::bigint, 'Knowing B car UUID does not reveal it');

select lives_ok($$update cars set license_plate = 'TEST-A' where id = '10000000-0000-0000-0000-000000000001'$$,
    'A can edit own license plate');
select is((select license_plate from cars where id = '10000000-0000-0000-0000-000000000001'), 'TEST-A',
    'Allowed car update changes the row');
select results_eq(
    $$with changed as (update cars set license_plate = 'STOLEN' where id = '10000000-0000-0000-0000-000000000002' returning id)
      select count(*) from changed$$,
    array[0::bigint], 'A cannot change B license plate'
);
select throws_ok($$update cars set user_id = '00000000-0000-0000-0000-000000000002'$$,
    '42501', null, 'A cannot transfer vehicle ownership');
select throws_ok($$update cars set current_mileage = 999999$$,
    '42501', null, 'A cannot bypass odometer RPC');
select throws_ok($$update cars set brand = 'FAKE', vin = '1HGCM82633A004355'$$,
    '42501', null, 'A cannot forge VIN-derived characteristics');
select throws_ok($$update cars set status = 'deleting'$$,
    '42501', null, 'A cannot bypass server deletion lifecycle');

select throws_ok(format('insert into public.%I default values', name), '42501', null,
    'A cannot directly create ' || name)
from unnest(array['cars', 'mileage_records', 'documents']) as name;
select throws_ok(format('delete from public.%I', name), '42501', null,
    'A cannot directly delete ' || name)
from unnest(array['cars', 'mileage_records', 'documents']) as name;
select throws_ok(format('update public.%I set id = id', name), '42501', null,
    'A cannot directly update protected fields in ' || name)
from unnest(array['mileage_records', 'documents']) as name;

select lives_ok(
    $$insert into service_records (id, car_id, title, performed_on, mileage)
      values ('30000000-0000-0000-0000-000000000011', '10000000-0000-0000-0000-000000000001', 'New A', '2026-11-02', 1100)$$,
    'A can create service for own active car'
);
select lives_ok(
    $$insert into expenses (id, car_id, category, amount_minor, spent_on)
      values ('40000000-0000-0000-0000-000000000011', '10000000-0000-0000-0000-000000000001', 'parking', 5000, '2026-11-02')$$,
    'A can create an expense for own active car'
);
select lives_ok($$update service_records set title = 'Edited A' where id = '30000000-0000-0000-0000-000000000011'$$,
    'A can edit own service');
select is((select title from service_records where id = '30000000-0000-0000-0000-000000000011'), 'Edited A',
    'Own service update persists');
select lives_ok($$update expenses set amount_minor = 6000 where id = '40000000-0000-0000-0000-000000000011'$$,
    'A can edit own expense');
select is((select amount_minor from expenses where id = '40000000-0000-0000-0000-000000000011'), 6000::bigint,
    'Own expense update persists');

select throws_ok(
    $$insert into service_records (car_id, title, performed_on, mileage)
      values ('10000000-0000-0000-0000-000000000002', 'Foreign', '2026-11-02', 0)$$,
    '42501', null, 'A cannot attach service to B car'
);
select throws_ok(
    $$insert into expenses (car_id, category, amount_minor, spent_on)
      values ('10000000-0000-0000-0000-000000000002', 'fuel', 100, '2026-11-02')$$,
    '42501', null, 'A cannot attach expense to B car'
);
select throws_ok(
    $$insert into service_records (car_id, title, performed_on, mileage)
      values ('10000000-0000-0000-0000-000000000099', 'Missing', '2026-11-02', 0)$$,
    '42501', null, 'A cannot attach service to an inaccessible or missing car'
);
select throws_ok($$update service_records set car_id = '10000000-0000-0000-0000-000000000002'$$,
    '42501', null, 'Service cannot be reattached to another car');
select throws_ok($$update expenses set car_id = '10000000-0000-0000-0000-000000000002'$$,
    '42501', null, 'Expense cannot be reattached to another car');
select throws_ok($$update service_records set created_at = '2000-01-01'$$,
    '42501', null, 'Server timestamps cannot be forged');

select results_eq(
    $$with changed as (update service_records set title = 'STOLEN' where id = '30000000-0000-0000-0000-000000000002' returning id)
      select count(*) from changed$$,
    array[0::bigint], 'A cannot update B service'
);
select results_eq(
    $$with changed as (delete from service_records where id = '30000000-0000-0000-0000-000000000002' returning id)
      select count(*) from changed$$,
    array[0::bigint], 'A cannot delete B service'
);
select results_eq(
    $$with changed as (update expenses set amount_minor = 1 where id = '40000000-0000-0000-0000-000000000002' returning id)
      select count(*) from changed$$,
    array[0::bigint], 'A cannot update B expense'
);
select results_eq(
    $$with changed as (delete from expenses where id = '40000000-0000-0000-0000-000000000002' returning id)
      select count(*) from changed$$,
    array[0::bigint], 'A cannot delete B expense'
);

select throws_ok(
    $$insert into service_records (car_id, title, performed_on, mileage)
      values ('10000000-0000-0000-0000-000000000003', 'Late work', '2026-11-02', 3000)$$,
    '42501', null, 'A cannot create service while car is deleting'
);
select throws_ok(
    $$insert into expenses (car_id, category, amount_minor, spent_on)
      values ('10000000-0000-0000-0000-000000000003', 'fuel', 100, '2026-11-02')$$,
    '42501', null, 'A cannot create expenses while car is deleting'
);
select results_eq(
    $$with changed as (update service_records set title = 'Late edit' where id = '30000000-0000-0000-0000-000000000003' returning id)
      select count(*) from changed$$,
    array[0::bigint], 'Service history is read-only while car is deleting'
);
select results_eq(
    $$with changed as (delete from expenses where id = '40000000-0000-0000-0000-000000000003' returning id)
      select count(*) from changed$$,
    array[0::bigint], 'Expenses are read-only while car is deleting'
);

select results_eq(
    $$with changed as (delete from service_records where id = '30000000-0000-0000-0000-000000000011' returning id)
      select count(*) from changed$$,
    array[1::bigint], 'A can delete own service'
);
select results_eq(
    $$with changed as (delete from expenses where id = '40000000-0000-0000-0000-000000000011' returning id)
      select count(*) from changed$$,
    array[1::bigint], 'A can delete own expense'
);
reset role;

set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000002","role":"authenticated"}', true);
select is((select count(*) from cars), 1::bigint, 'B sees only own car');
select is((select count(*) from mileage_records), 1::bigint, 'B sees only own mileage');
select is((select count(*) from service_records), 1::bigint, 'B sees only own service');
select is((select count(*) from expenses), 1::bigint, 'B sees only own expenses');
select is((select count(*) from documents), 1::bigint, 'B sees only own document metadata');
select is((select title from service_records), 'Service B', 'A did not alter B service');
select is((select amount_minor from expenses), 200::bigint, 'A did not alter B expense');
select lives_ok($$update cars set license_plate = 'TEST-B' where id = '10000000-0000-0000-0000-000000000002'$$,
    'B can edit own license plate');
select lives_ok(
    $$insert into service_records (id, car_id, title, performed_on, mileage)
      values ('30000000-0000-0000-0000-000000000012', '10000000-0000-0000-0000-000000000002', 'New B', '2026-11-02', 2100)$$,
    'B can create own service'
);
select lives_ok(
    $$insert into expenses (id, car_id, category, amount_minor, spent_on)
      values ('40000000-0000-0000-0000-000000000012', '10000000-0000-0000-0000-000000000002', 'parking', 5000, '2026-11-02')$$,
    'B can create own expense'
);
select results_eq(
    $$with changed as (update service_records set title = 'Edited B' where id = '30000000-0000-0000-0000-000000000012' returning id)
      select count(*) from changed$$,
    array[1::bigint], 'B can update own service'
);
select results_eq(
    $$with changed as (update expenses set amount_minor = 6000 where id = '40000000-0000-0000-0000-000000000012' returning id)
      select count(*) from changed$$,
    array[1::bigint], 'B can update own expense'
);
select throws_ok(
    $$insert into service_records (car_id, title, performed_on, mileage)
      values ('10000000-0000-0000-0000-000000000001', 'Foreign', '2026-11-02', 0)$$,
    '42501', null, 'B cannot create service for A'
);
select throws_ok(
    $$insert into expenses (car_id, category, amount_minor, spent_on)
      values ('10000000-0000-0000-0000-000000000001', 'fuel', 100, '2026-11-02')$$,
    '42501', null, 'B cannot create expense for A'
);
select results_eq(
    $$with changed as (update service_records set title = 'STOLEN' where id = '30000000-0000-0000-0000-000000000001' returning id)
      select count(*) from changed$$,
    array[0::bigint], 'B cannot update A service'
);
select results_eq(
    $$with changed as (delete from service_records where id = '30000000-0000-0000-0000-000000000001' returning id)
      select count(*) from changed$$,
    array[0::bigint], 'B cannot delete A service'
);
select results_eq(
    $$with changed as (update expenses set amount_minor = 1 where id = '40000000-0000-0000-0000-000000000001' returning id)
      select count(*) from changed$$,
    array[0::bigint], 'B cannot update A expense'
);
select results_eq(
    $$with changed as (delete from expenses where id = '40000000-0000-0000-0000-000000000001' returning id)
      select count(*) from changed$$,
    array[0::bigint], 'B cannot delete A expense'
);
select results_eq(
    $$with changed as (delete from service_records where id = '30000000-0000-0000-0000-000000000012' returning id)
      select count(*) from changed$$,
    array[1::bigint], 'B can delete own service'
);
select results_eq(
    $$with changed as (delete from expenses where id = '40000000-0000-0000-0000-000000000012' returning id)
      select count(*) from changed$$,
    array[1::bigint], 'B can delete own expense'
);
reset role;

-- A malformed authenticated request without a user ID must not gain access.
set local role authenticated;
select set_config('request.jwt.claims', '{"role":"authenticated"}', true);
select is((select count(*) from cars), 0::bigint, 'Authenticated role without a subject sees no cars');
select is((select count(*) from service_records), 0::bigint, 'Missing subject cannot read child rows');
reset role;

select * from finish();
rollback;
