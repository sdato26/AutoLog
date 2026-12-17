begin;
create extension if not exists pgtap with schema extensions;
set local search_path = public, extensions;
select no_plan();

insert into auth.users (id) values
    ('00000000-0000-0000-0000-000000000001'),
    ('00000000-0000-0000-0000-000000000002');

create function pg_temp.manual(
    p_id uuid default '10000000-0000-0000-0000-000000000001',
    p_user uuid default '00000000-0000-0000-0000-000000000001',
    p_vin text default null,
    p_plate text default null,
    p_mileage integer default 23000,
    p_date date default '2025-02-01',
    p_brand text default 'Škoda',
    p_model text default 'Kodiaq',
    p_year integer default 2020
)
returns jsonb language sql as $$
    select public.create_manual_car(p_user,p_id,p_vin,p_plate,p_mileage,p_date,p_brand,p_model,p_year);
$$;

select ok(not has_function_privilege('authenticated',
    'private.register_car(uuid,uuid,text,text,integer,date,jsonb,boolean)', 'execute'),
    'The shared transaction is internal');
select ok(not has_function_privilege('anon',
    'public.create_manual_car(uuid,uuid,text,text,integer,date,text,text,integer)', 'execute'),
    'Guest cannot create manually');
select ok(not has_function_privilege('authenticated',
    'public.create_manual_car(uuid,uuid,text,text,integer,date,text,text,integer)', 'execute'),
    'A user cannot bypass the Edge session check or choose the owner');
select ok(not has_function_privilege('authenticated',
    'public.create_car_from_vin(uuid,uuid,text,text,integer,date,jsonb)', 'execute'),
    'Replacing the VIN function preserves grants');

set local role service_role;
select throws_ok($$select pg_temp.manual(p_vin => 'BAD')$$, 'P0001','VALIDATION_ERROR','Invalid VIN');
select throws_ok($$select pg_temp.manual(p_brand => ' ')$$, 'P0001','VALIDATION_ERROR','Empty brand');
select throws_ok($$select pg_temp.manual(p_model => repeat('a',121))$$, 'P0001','VALIDATION_ERROR','Long model');
select throws_ok($$select pg_temp.manual(p_year => 1979)$$, 'P0001','VALIDATION_ERROR','Invalid year');
select throws_ok($$select pg_temp.manual(p_mileage => -1)$$, 'P0001','VALIDATION_ERROR','Negative mileage');
select throws_ok($$select pg_temp.manual(p_date => 'infinity')$$, 'P0001','VALIDATION_ERROR','Non-finite date');
select throws_ok($$select create_car_from_vin('00000000-0000-0000-0000-000000000001',
    '10000000-0000-0000-0000-000000000001',null,null,23000,'2025-02-01',null)$$,
    'P0001','VALIDATION_ERROR','VIN preflight cannot omit VIN');
select throws_ok($$select create_car_from_vin('00000000-0000-0000-0000-000000000001',
    '10000000-0000-0000-0000-000000000001','1HGCM82633A004352',null,23000,'2025-02-01',
    '{"vin":"1HGCM82633A004352","provider":"manual"}')$$,
    'P0001','VALIDATION_ERROR','A VIN decode cannot impersonate manual entry');
select is((select count(*) from cars),0::bigint,'Bad requests have no side effects');

select is(pg_temp.manual() #>> '{car,vin_provider}', 'manual', 'Source is explicit');
select ok((select vin is null and vin_decoded_at is null and specifications='{}'::jsonb
    and current_mileage=23000 and model='Kodiaq' and brand='Škoda' and year=2020 from cars),
    'No synthetic VIN, decoded timestamp or specs');
select is(pg_temp.manual() #>> '{initial_mileage_record,id}', (select id::text from mileage_records),
    'Lost response returns the existing reading');
select is((select count(*) from mileage_records),1::bigint,'One initial reading');
select throws_ok($$select pg_temp.manual(p_brand => 'Other')$$,'P0001','IDEMPOTENCY_CONFLICT','Changed brand');
select throws_ok($$select pg_temp.manual(p_model => 'Other')$$,'P0001','IDEMPOTENCY_CONFLICT','Changed model');
select throws_ok($$select pg_temp.manual(p_year => 2021)$$,'P0001','IDEMPOTENCY_CONFLICT','Changed year');
select throws_ok($$select pg_temp.manual(p_mileage => 1)$$,'P0001','IDEMPOTENCY_CONFLICT','Changed mileage');
select throws_ok($$select pg_temp.manual(p_date => '2025-02-02')$$,'P0001','IDEMPOTENCY_CONFLICT','Changed date');
select throws_ok($$select pg_temp.manual(p_plate => 'NEW')$$,'P0001','IDEMPOTENCY_CONFLICT','Changed plate');
select throws_ok($$select pg_temp.manual(p_vin => 'XW8LD6NS3JH000001')$$,
    'P0001','IDEMPOTENCY_CONFLICT','A VIN cannot be added to a replay');
select throws_ok($$select pg_temp.manual(p_user => '00000000-0000-0000-0000-000000000002')$$,
    'P0001','IDEMPOTENCY_CONFLICT','Other owner cannot replay');
select throws_ok($$select create_car_from_vin('00000000-0000-0000-0000-000000000001',
    '10000000-0000-0000-0000-000000000001','XW8LD6NS3JH000001',null,23000,'2025-02-01',null)$$,
    'P0001','IDEMPOTENCY_CONFLICT','NULL VIN cannot match an automatic request');

select lives_ok($$select pg_temp.manual('10000000-0000-0000-0000-000000000002')$$,
    'One owner can have multiple cars without VIN');
select is(pg_temp.manual('10000000-0000-0000-0000-000000000003',p_vin=>'XW8LD6NS3JH000001')
    #>> '{car,vin}', 'XW8LD6NS3JH000001','Optional VIN is stored');
select throws_ok($$select pg_temp.manual('10000000-0000-0000-0000-000000000004',p_vin=>'XW8LD6NS3JH000001')$$,
    'P0001','VIN_ALREADY_EXISTS','Duplicate VIN for owner');
select lives_ok($$select pg_temp.manual('10000000-0000-0000-0000-000000000004',
    '00000000-0000-0000-0000-000000000002','XW8LD6NS3JH000001')$$,'VIN is scoped to the owner');
select throws_ok($$select create_car_from_vin('00000000-0000-0000-0000-000000000001',
    '10000000-0000-0000-0000-000000000003','XW8LD6NS3JH000001',null,23000,'2025-02-01',null)$$,
    'P0001','IDEMPOTENCY_CONFLICT','Manual car with VIN cannot satisfy automatic preflight');
select throws_ok($$select create_car_from_vin('00000000-0000-0000-0000-000000000001',
    '10000000-0000-0000-0000-000000000005','XW8LD6NS3JH000001',null,23000,'2025-02-01',null)$$,
    'P0001','VIN_ALREADY_EXISTS','VIN duplication across modes is blocked before decoding');
select throws_ok($$update cars set vin_decoded_at=now() where vin_provider='manual'$$,
    '23514',null,'Manual data cannot be marked decoded');
select throws_ok($$update cars set vin_provider='nhtsa_vpic',vin_decoded_at=now() where vin is null$$,
    '23514',null,'Automatic cars must always have a VIN');
reset role;

set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}',true);
select is((select count(*) from cars),3::bigint,'A sees only own cars');
select is((select count(*) from mileage_records),3::bigint,'A sees only own initial readings');
select throws_ok($$update cars set vin_provider='nhtsa_vpic'$$,'42501',null,'Source is immutable to clients');
select throws_ok($$update cars set brand='Other'$$,'42501',null,'Manual fields do not open direct edits');
select throws_ok($$select pg_temp.manual()$$,'42501',null,'Edge-only creation');
update cars set license_plate='EDITED' where id='10000000-0000-0000-0000-000000000001';
update mileage_records set mileage=25000 where car_id='10000000-0000-0000-0000-000000000001';
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000000002","role":"authenticated"}',true);
select is((select count(*) from cars),1::bigint,'B sees only own car');
select is((select count(*) from mileage_records),1::bigint,'B sees only own initial reading');
reset role;

set local role anon;
select throws_ok($$select * from cars$$,'42501',null,'Guest cannot read manual cars');
select throws_ok($$select pg_temp.manual()$$,'42501',null,'Guest cannot create manual cars');
reset role;

set local role service_role;
select is(pg_temp.manual() #>> '{car,license_plate}', 'EDITED', 'Replay preserves later edits');
select is(pg_temp.manual() #>> '{car,current_mileage}', '25000', 'Replay preserves current mileage');
select is(pg_temp.manual() #>> '{initial_mileage_record,mileage}', '23000', 'Replay returns original snapshot');
update cars set status='deleting' where id='10000000-0000-0000-0000-000000000001';
select throws_ok($$select pg_temp.manual()$$, 'P0001','RESOURCE_DELETING','Cannot revive a car during cleanup');
select is(advance_car_deletion('00000000-0000-0000-0000-000000000001',
    '10000000-0000-0000-0000-000000000001'),array[]::text[],'No files to remove');
select throws_ok($$select pg_temp.manual()$$, 'P0001','IDEMPOTENCY_CONFLICT','A delayed retry cannot resurrect a deleted car');
select throws_ok($$select create_car_from_vin('00000000-0000-0000-0000-000000000001',
    '10000000-0000-0000-0000-000000000001','1HGCM82633A004352',null,23000,'2025-02-01',null)$$,
    'P0001','IDEMPOTENCY_CONFLICT','VIN preflight rejects a deleted UUID before any provider is called');
reset role;

create function pg_temp.reject_manual_reading() returns trigger language plpgsql as $$
begin
    raise exception using errcode = '23514', message = 'Test reading failure';
end;
$$;
create trigger reject_manual_reading before insert on public.mileage_records
    for each row execute function pg_temp.reject_manual_reading();
set local role service_role;
select throws_ok($$select pg_temp.manual('10000000-0000-0000-0000-000000000005')$$,
    '23514','Test reading failure','Initial reading failure rolls back manual creation');
select is((select count(*) from cars where id='10000000-0000-0000-0000-000000000005'),
    0::bigint,'No partial car');
reset role;
select * from finish();
rollback;
