begin;
create extension if not exists pgtap with schema extensions;
set local search_path = public, extensions;
select no_plan();

insert into auth.users (id, email) values
    ('00000000-0000-0000-0000-000000000001', 'a@example.invalid'),
    ('00000000-0000-0000-0000-000000000002', 'b@example.invalid');

insert into public.cars (id, user_id, vin, brand, model, year, current_mileage, vin_provider) values
    ('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001',
     '1HGCM82633A004352', 'HONDA', 'Accord', 2003, 1000, 'test');

select throws_ok(
    $$insert into cars (user_id, vin, brand, model, year, vin_provider)
      values ('00000000-0000-0000-0000-000000000001', '1HGCM82633A004352', 'HONDA', 'Accord', 2003, 'test')$$,
    '23505', null, 'An owner cannot add the same VIN twice'
);
select lives_ok(
    $$insert into cars (user_id, vin, brand, model, year, vin_provider)
      values ('00000000-0000-0000-0000-000000000002', '1HGCM82633A004352', 'HONDA', 'Accord', 2003, 'test')$$,
    'The same VIN is not globally reserved across owners'
);
select throws_ok(
    $$update cars set vin = '1HGCM82633A00435I'$$,
    '23514', null, 'VIN rejects the forbidden letter I'
);
select throws_ok($$update cars set vin = 'short'$$, '23514', null, 'VIN requires 17 characters');
select throws_ok($$update cars set vin = lower(vin)$$, '23514', null, 'Stored VIN is uppercase');
select throws_ok($$update cars set brand = '   '$$, '23514', null, 'Brand cannot be blank');
select throws_ok($$update cars set model = ''$$, '23514', null, 'Model cannot be blank');
select throws_ok($$update cars set year = 1979$$, '23514', null, 'Modern VIN model year has a lower bound');
select throws_ok($$update cars set year = 2101$$, '23514', null, 'Model year has an explicit upper bound');
select throws_ok($$update cars set current_mileage = -1$$, '23514', null, 'Odometer cannot be negative');
select throws_ok($$update cars set specifications = '[]'::jsonb$$, '23514', null, 'Specifications must be an object');
select throws_ok($$update cars set status = 'unknown'$$, '23514', null, 'Car lifecycle state is constrained');
select throws_ok(
    $$delete from auth.users where id = '00000000-0000-0000-0000-000000000001'$$,
    '23503', null, 'Deleting an account cannot silently cascade past file cleanup'
);

select throws_ok(
    $$insert into mileage_records (car_id, mileage, recorded_on)
      values ('10000000-0000-0000-0000-000000000001', -1, '2026-11-01')$$,
    '23514', null, 'Historical odometer cannot be negative'
);
select throws_ok(
    $$insert into mileage_records (car_id, mileage, recorded_on)
      values ('10000000-0000-0000-0000-000000000099', 100, '2026-11-01')$$,
    '23503', null, 'A reading cannot reference a nonexistent car'
);

select lives_ok(
    $$insert into service_records (car_id, title, performed_on, mileage, cost_minor)
      values ('10000000-0000-0000-0000-000000000001', 'Unknown price', '2026-11-01', 1500, null),
             ('10000000-0000-0000-0000-000000000001', 'Free work', '2026-11-01', 1500, 0)$$,
    'Unknown price and free service are both supported'
);
select is((select count(*) from expenses), 0::bigint, 'Saving service does not duplicate its cost in expenses');
select is((select current_mileage from cars where id = '10000000-0000-0000-0000-000000000001'),
    1000, 'Historical service mileage does not silently change the odometer');
select throws_ok($$update service_records set cost_minor = -1$$, '23514', null, 'Service cost cannot be negative');
select throws_ok($$update service_records set title = ' '$$, '23514', null, 'Service needs a meaningful title');
select throws_ok($$update service_records set currency = 'USD'$$, '23514', null, 'MVP service currency is RUB');
select throws_ok($$update service_records set description = repeat('x', 2001)$$,
    '23514', null, 'Descriptions have a bounded length');

insert into expenses (car_id, category, amount_minor, spent_on)
values ('10000000-0000-0000-0000-000000000001', 'fuel', 12345, '2026-11-01');
select is((select amount_minor from expenses), 12345::bigint, 'Money is stored exactly in kopecks');
select throws_ok($$update expenses set amount_minor = 0$$, '23514', null, 'Independent expense must be positive');
select throws_ok($$update expenses set amount_minor = -1$$, '23514', null, 'Independent expense cannot be negative');
select throws_ok($$update expenses set category = 'service'$$, '23514', null, 'Expense category comes from the agreed set');
select throws_ok($$update expenses set currency = 'USD'$$, '23514', null, 'MVP expense currency is RUB');
select throws_ok($$update expenses set mileage = -1$$, '23514', null, 'Optional expense mileage cannot be negative');

insert into documents (id, car_id, name, original_filename, storage_path, size_bytes) values (
    '50000000-0000-0000-0000-000000000001',
    '10000000-0000-0000-0000-000000000001', 'Receipt', 'receipt.pdf',
    '00000000-0000-0000-0000-000000000001/10000000-0000-0000-0000-000000000001/50000000-0000-0000-0000-000000000001.pdf',
    100
);
select throws_ok($$update documents set size_bytes = 10485761$$, '23514', null, 'PDF size is limited to 10 MiB');
select throws_ok($$update documents set size_bytes = 0$$, '23514', null, 'Empty files are rejected');
select throws_ok($$update documents set mime_type = 'image/png'$$, '23514', null, 'Only PDF metadata is accepted');
select throws_ok($$update documents set storage_path = '../receipt.pdf'$$,
    '23514', null, 'Document path must contain the car and document identifiers');
select throws_ok($$update documents set status = 'public'$$, '23514', null, 'Document lifecycle state is constrained');

insert into mileage_records (car_id, mileage, recorded_on)
values ('10000000-0000-0000-0000-000000000001', 1000, '2026-11-01');
-- This validates SQL cascades only. Physical Storage cleanup belongs to a later stage.
delete from cars where id = '10000000-0000-0000-0000-000000000001';
select is((select count(*) from mileage_records), 0::bigint, 'Car deletion cascades to readings');
select is((select count(*) from service_records), 0::bigint, 'Car deletion cascades to service history');
select is((select count(*) from expenses), 0::bigint, 'Car deletion cascades to expenses');
select is((select count(*) from documents), 0::bigint, 'Car deletion cascades to document metadata');

select * from finish();
rollback;
