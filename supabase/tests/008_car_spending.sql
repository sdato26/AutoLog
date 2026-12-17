begin;
create extension if not exists pgtap with schema extensions;
set local search_path = public, extensions;
select no_plan();

insert into auth.users (id) values
    ('00000000-0000-0000-0000-000000000001'),
    ('00000000-0000-0000-0000-000000000002');
insert into cars (id, user_id, vin, brand, model, year, current_mileage, vin_provider) values
    ('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', '1HGCM82633A004352', 'Honda', 'Accord', 2003, 1000, 'test'),
    ('10000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000002', '1HGCM82633A004352', 'Honda', 'Accord', 2003, 1000, 'test'),
    ('10000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000001', '1HGCM82633A004353', 'Honda', 'Accord', 2003, 1000, 'test');
insert into service_records (car_id, performed_on, title, mileage, cost_minor) values
    ('10000000-0000-0000-0000-000000000001', '2026-11-15', 'Replacement', 1000, 450050),
    ('10000000-0000-0000-0000-000000000001', '2026-11-16', 'Warranty', 1000, 0),
    ('10000000-0000-0000-0000-000000000001', '2026-11-16', 'Inspection', 1000, null);
insert into expenses (car_id, spent_on, category, amount_minor) values
    ('10000000-0000-0000-0000-000000000001', '2026-10-31', 'washing', 999),
    ('10000000-0000-0000-0000-000000000001', '2026-11-16', 'parking', 15025),
    ('10000000-0000-0000-0000-000000000001', '2026-12-01', 'parking', 1),
    ('10000000-0000-0000-0000-000000000002', '2026-11-16', 'other', 777),
    ('10000000-0000-0000-0000-000000000003', '2026-11-16', 'other', 228);

set local role anon;
select throws_ok($$select get_car_spending('10000000-0000-0000-0000-000000000001')$$,
    '42501', null, 'Guest cannot read totals');
reset role;

set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}', true);
select is(get_car_spending('10000000-0000-0000-0000-000000000001', '2026-11-15', '2026-11-16'),
    '{"service_minor":"450050","expense_minor":"15025","total_minor":"465075","unpriced_services":1,"currency":"RUB"}'::jsonb,
    'Both dates included, exact kopecks, only the requested car and one unknown cost');
select is(get_car_spending('10000000-0000-0000-0000-000000000001', '2026-11-15', '2026-11-15')->>'total_minor',
    '450050', 'Single day');
select is(get_car_spending('10000000-0000-0000-0000-000000000001')->>'total_minor', '466075', 'Whole history');
select is(get_car_spending('10000000-0000-0000-0000-000000000001', date_to => '2026-11-14')->>'total_minor',
    '999', 'Open start date');
select is(get_car_spending('10000000-0000-0000-0000-000000000001', date_from => '2026-11-17')->>'total_minor',
    '1', 'Open end date');
select is(get_car_spending('10000000-0000-0000-0000-000000000001', '2026-11-01', '2026-11-10'),
    '{"service_minor":"0","expense_minor":"0","total_minor":"0","unpriced_services":0,"currency":"RUB"}'::jsonb,
    'Accessible empty period is zero');
select throws_ok($$select get_car_spending('10000000-0000-0000-0000-000000000001', '2026-12-01','2026-11-01')$$,
    'PT400', 'VALIDATION_ERROR', 'Reversed period');
select throws_ok($$select get_car_spending('10000000-0000-0000-0000-000000000001', date_to => 'infinity')$$,
    'PT400', 'VALIDATION_ERROR', 'Non-finite date');
select throws_ok($$select get_car_spending(null)$$, 'PT400', 'VALIDATION_ERROR', 'Car UUID required');
select throws_ok($$select get_car_spending('10000000-0000-0000-0000-000000000002')$$,
    'PT404', 'NOT_FOUND', 'A cannot read B totals');
select throws_ok($$select get_car_spending('10000000-0000-0000-0000-000000000004')$$,
    'PT404', 'NOT_FOUND', 'Unknown and inaccessible cars have the same response');

update service_records set cost_minor = 100
where car_id = '10000000-0000-0000-0000-000000000001' and cost_minor is null;
delete from expenses where car_id = '10000000-0000-0000-0000-000000000001' and spent_on = '2026-11-16';
select is(get_car_spending('10000000-0000-0000-0000-000000000001', '2026-11-15', '2026-11-16'),
    '{"service_minor":"450150","expense_minor":"0","total_minor":"450150","unpriced_services":0,"currency":"RUB"}'::jsonb,
    'Editing and deleting source rows updates totals');

insert into expenses (car_id, spent_on, category, amount_minor)
select '10000000-0000-0000-0000-000000000001', '2030-01-01', 'other',
       case when n <= 2 then 9223372036854775807::bigint else 1 end
from generate_series(1,503) as n;
select is(get_car_spending('10000000-0000-0000-0000-000000000001', '2030-01-01','2030-01-01')->>'total_minor',
    '18446744073709552115', 'Exact total above int64 across more than 500 rows');

select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000002","role":"authenticated"}', true);
select is(get_car_spending('10000000-0000-0000-0000-000000000002')->>'total_minor', '777', 'B sees personal totals');
select throws_ok($$select get_car_spending('10000000-0000-0000-0000-000000000001')$$,
    'PT404', 'NOT_FOUND', 'B cannot read A totals');
reset role;
select * from finish();
rollback;
