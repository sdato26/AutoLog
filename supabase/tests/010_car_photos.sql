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
insert into mileage_records (car_id,mileage,recorded_on) select id,100,current_date from cars;

select ok(not has_function_privilege('anon','private.lock_car_photo(text)','execute'), 'Guest cannot lock covers');
select ok(not has_function_privilege('anon','get_car_photos(uuid,uuid)','execute'), 'Guest cannot list covers');
select ok(not has_function_privilege('authenticated','get_car_photos(uuid,uuid)','execute'), 'Clients cannot pick an owner');
select ok(has_function_privilege('service_role','get_car_photos(uuid,uuid)','execute'), 'Edge can look up an owner');
select is((select count(*) from pg_policies where schemaname='storage' and tablename='objects'
    and policyname in ('car_photos_lookup','car_photos_insert','car_photos_replace','car_photos_delete')
    and roles = array['authenticated']::name[]), 4::bigint, 'Only authenticated Storage operations have policies');

set local role service_role;
select is((select count(*) from get_car_photos('00000000-0000-0000-0000-000000000001')),
    0::bigint, 'An empty garage cover list needs no placeholder row');
reset role;

set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}',true);
select ok(private.lock_car_photo('00000000-0000-0000-0000-000000000001/10000000-0000-0000-0000-000000000001/cover.jpg'),
    'Owner can write the canonical path');
select ok(not private.lock_car_photo('00000000-0000-0000-0000-000000000001/10000000-0000-0000-0000-000000000001/extra.jpg'),
    'No second file');
select ok(not private.lock_car_photo('00000000-0000-0000-0000-000000000001/10000000-0000-0000-0000-000000000002/cover.jpg'),
    'Owner folder cannot be mixed with a foreign car');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000000002","role":"authenticated"}',true);
select ok(not private.lock_car_photo('00000000-0000-0000-0000-000000000001/10000000-0000-0000-0000-000000000001/cover.jpg'),
    'Knowing the exact path is not enough');
select ok(private.lock_car_photo('00000000-0000-0000-0000-000000000002/10000000-0000-0000-0000-000000000002/cover.jpg'),
    'Second owner can write their own photo');
reset role;

update cars set status='deleting' where id='10000000-0000-0000-0000-000000000002';
set local role authenticated;
select ok(not private.lock_car_photo('00000000-0000-0000-0000-000000000002/10000000-0000-0000-0000-000000000002/cover.jpg'),
    'Uploads finishing during deletion are blocked');
reset role;

select * from finish();
rollback;
