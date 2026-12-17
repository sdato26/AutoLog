begin;
create extension if not exists pgtap with schema extensions;
set local search_path = public, extensions;
select no_plan();

insert into auth.users (id) values
    ('00000000-0000-0000-0000-000000000001'),
    ('00000000-0000-0000-0000-000000000002');

insert into cars (id, user_id, vin, brand, model, year, current_mileage, vin_provider)
values ('10000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000001',
        '1HGCM82633A004352','Honda','Accord',2003,100,'test'),
       ('10000000-0000-0000-0000-000000000002','00000000-0000-0000-0000-000000000002',
        '1HGCM82633A004352','Honda','Accord',2003,100,'test');
insert into mileage_records (car_id,mileage,recorded_on)
    select id,100,current_date from cars;

select ok(not has_function_privilege('anon','advance_car_deletion(uuid,uuid)','execute'), 'Guest cannot start a deletion');
select ok(not has_function_privilege('authenticated','advance_car_deletion(uuid,uuid)','execute'), 'Clients cannot impersonate a caller');
select ok(not has_table_privilege('authenticated','private.deleted_cars','select'), 'Deletion receipts are private');
select ok(not has_table_privilege('authenticated','public.cars','delete'), 'The client cannot bypass cleanup');

set local role service_role;
select throws_ok($$select advance_car_deletion('00000000-0000-0000-0000-000000000002',
    '10000000-0000-0000-0000-000000000001')$$,'PT404','NOT_FOUND','Another user cannot delete the car');
select throws_ok($$select advance_car_deletion('00000000-0000-0000-0000-000000000002',
    '10000000-0000-0000-0000-ffffffffffff')$$,'PT404','NOT_FOUND','Unknown UUID gives the same error');
select is(advance_car_deletion('00000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001'),
    array[]::text[], 'Deleting an empty folder completes immediately');
select is((select count(*) from mileage_records where car_id='10000000-0000-0000-0000-000000000001'),0::bigint,'Readings of the deleted car are gone');
select is((select count(*) from mileage_records where car_id='10000000-0000-0000-0000-000000000002'),1::bigint,'Other car and readings remain');
select is(advance_car_deletion('00000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001'),
    array[]::text[], 'The owner can repeat a completed request');
select throws_ok($$select advance_car_deletion('00000000-0000-0000-0000-000000000002',
    '10000000-0000-0000-0000-000000000001')$$,'PT404','NOT_FOUND','Only the original owner gets the acknowledgement');
select throws_ok($$insert into cars (id,user_id,vin,brand,model,year,current_mileage,vin_provider)
    values ('10000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000001',
    '1HGCM82633A004352','Honda','Accord',2003,100,'test')$$,'P0001','IDEMPOTENCY_CONFLICT','An old create cannot resurrect the deleted UUID');
reset role;
select * from finish();
rollback;
