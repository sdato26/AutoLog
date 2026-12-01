begin;
create extension if not exists pgtap with schema extensions;
set local search_path = public, extensions;
select no_plan();

insert into auth.users (id) values
    ('00000000-0000-0000-0000-000000000001'),
    ('00000000-0000-0000-0000-000000000002');
insert into cars (id, user_id, vin, brand, model, year, current_mileage, vin_provider) values
    ('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001',
     '1HGCM82633A004352', 'Honda', 'Accord', 2003, 1000, 'test'),
    ('10000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000002',
     '1HGCM82633A004352', 'Honda', 'Accord', 2003, 2000, 'test');

-- A UUID is only unique within its source table. Exercise a page boundary
-- where events from all three sources have the same date and UUID.
create temporary view history_fixture_cars as select id, current_mileage from cars
where id in ('10000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000002');

insert into mileage_records (id, car_id, recorded_on, mileage)
select id, id, '2026-11-15', current_mileage from history_fixture_cars;
insert into service_records (id, car_id, performed_on, title, description, mileage, cost_minor)
select id, id, '2026-11-15', 'Oil change', 'Oil and filter', current_mileage, null from history_fixture_cars;
insert into expenses (id, car_id, spent_on, category, description, amount_minor)
select id, id, '2026-11-15', 'parking', 'Garage', 15000 from history_fixture_cars;

set local role anon;
select throws_ok($$select * from car_history$$, '42501', null, 'Guest cannot read history');
reset role;

set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}', true);
select results_eq(
    $$select event_type, mileage, title, description, category, amount_minor, currency
      from car_history order by event_date desc, event_type, id desc$$,
    $$values ('expense', null::integer, null::text, 'Garage', 'parking', 15000::bigint, 'RUB'),
             ('mileage', 1000, null, null, null, null, null),
             ('service', 1000, 'Oil change', 'Oil and filter', null, null, 'RUB')$$,
    'Owner sees one row per source, with nullable cost and optional expense mileage');
select is((select count(*) from car_history where car_id = '10000000-0000-0000-0000-000000000002'),
    0::bigint, 'A cannot read B history by car UUID');
select ok(not has_table_privilege('authenticated', 'car_history', privilege), 'History does not grant ' || privilege)
    from unnest(array['INSERT','UPDATE','DELETE']) as privilege;

update service_records set cost_minor = 0, performed_on = '2026-11-16';
select results_eq(
    $$select event_type, event_date, amount_minor from car_history order by event_date desc, event_type, id desc limit 2$$,
    $$values ('service', date '2026-11-16', 0::bigint), ('expense', date '2026-11-15', 15000::bigint)$$,
    'Editing service date moves it on the next read and preserves zero cost');
insert into expenses (car_id, spent_on, category, amount_minor)
values ('10000000-0000-0000-0000-000000000001', '2026-11-17', 'parking', 5000);
select results_eq(
    $$select event_type from car_history
      where event_date < '2026-11-15'
         or (event_date = '2026-11-15' and event_type > 'expense')
         or (event_date = '2026-11-15' and event_type = 'expense' and id < '10000000-0000-0000-0000-000000000001')
      order by event_date desc, event_type, id desc limit 2$$,
    $$values ('mileage'::text)$$, 'A newer expense between page loads does not shift the boundary');
delete from expenses;
select is((select count(*) from car_history), 2::bigint, 'Removing a source entry removes just its event');

select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000002","role":"authenticated"}', true);
select is((select count(*) from car_history where car_id = '10000000-0000-0000-0000-000000000001'),
    0::bigint, 'B cannot read A history by car UUID');
select is((select count(*) from car_history), 3::bigint, 'B still sees all three personal events');
reset role;

select * from finish();
rollback;
