begin;
create extension if not exists pgtap with schema extensions;
set local search_path = public, extensions;
set local time zone 'UTC';
select no_plan();

insert into auth.users (id) values
    ('00000000-0000-0000-0000-000000000001'),
    ('00000000-0000-0000-0000-000000000002');
insert into cars (id, user_id, vin, brand, model, year, current_mileage, vin_provider, vin_decoded_at) values
    ('10000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000001',null,'A','One',2020,1000,'manual',null),
    ('10000000-0000-0000-0000-000000000002','00000000-0000-0000-0000-000000000002',null,'B','Two',2020,1000,'manual',null),
    ('10000000-0000-0000-0000-000000000003','00000000-0000-0000-0000-000000000001',null,'A','Other',2022,1000,'manual',null);
insert into mileage_records (car_id, mileage, recorded_on)
    select id, current_mileage, current_date - 5 from cars
    where user_id in ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002');
insert into service_records (id, car_id, title, performed_on, mileage) values
    ('30000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','Service',current_date,1000),
    ('30000000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000002','Service',current_date,1000),
    ('30000000-0000-0000-0000-000000000003','10000000-0000-0000-0000-000000000003','Service',current_date,1000);

set local role anon;
select throws_ok($$select * from service_reminders$$, '42501', null, 'Guest cannot read rules');
select throws_ok($$select * from service_reminder_status$$, '42501', null, 'Guest cannot read status');
select throws_ok($$select * from service_reminder_presets$$, '42501', null, 'Guest cannot read templates');
select throws_ok($$insert into service_reminders default values$$, '42501', null, 'Guest cannot create rules');
select throws_ok($$update service_reminders set title='Bad'$$, '42501', null, 'Guest cannot modify rules');
select throws_ok($$delete from service_reminders$$, '42501', null, 'Guest cannot remove rules');
select throws_ok($$select ack_service_notification(null,null)$$, '42501', null, 'Guest cannot acknowledge');
reset role;

set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}', true);
select is((select count(*) from service_reminder_presets), 11::bigint, 'Eleven starting points');
select is((select count(*) from service_reminder_presets where action='inspect'), 4::bigint, 'Inspection differs from replacement');
-- A VALUES view rejects UPDATE during query rewriting, before checking grants.
select throws_ok($$update service_reminder_presets set interval_km=42$$, '55000', null, 'Catalog is not updatable');
select ok(not has_any_column_privilege(current_user, 'public.service_reminder_presets', 'INSERT, UPDATE')
          and not has_table_privilege(current_user, 'public.service_reminder_presets', 'DELETE'),
          'Authenticated users have no write grants on the catalog');
select is((select count(*) from service_reminder_status), 0::bigint, 'History alone never creates an alert');

insert into service_reminders(id, car_id, service_record_id, preset_code, title, time_zone) values
    ('70000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001',
     '30000000-0000-0000-0000-000000000001','engine_oil','  Oil  ','UTC');
insert into service_reminders(car_id, service_record_id, preset_code, action, interval_km) values
    ('10000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000001','brake_pads','replace',20000);
select is((select title from service_reminders where preset_code='engine_oil'), 'Oil', 'Trim custom display title');
select ok((select interval_km=10000 and interval_months=12 and action='replace'
               and warn_before_km=500 and warn_before_days=7 and due_mileage=11000 and remaining_km=10000
               and due_on=(current_date+interval '12 months')::date and as_of=current_date and interval_used_percent=0
               and status='ok' and priority=0 and reason is null and notification_key is null and not notification_pending
           from service_reminder_status where title='Oil'), 'Oil preset starts at service date and service mileage');
select ok((select interval_km=20000 and interval_months is null and due_on is null and remaining_days is null
               and warn_before_days is null and action='inspect' and title='Тормозные колодки' and time_zone='Europe/Moscow'
           from service_reminder_status where preset_code='brake_pads'), 'Same visit, independent inspection with just a km override');
select throws_ok($$insert into service_reminders(car_id,service_record_id,preset_code)
    values ('10000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000001','unknown')$$,
    'PT400','UNKNOWN_REMINDER_PRESET','Unknown preset rejected');
select throws_ok($$insert into service_reminders(car_id,service_record_id,title,interval_km,last_notification_key)
    values ('10000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000001','Forged',1000,'x')$$,
    '42501',null,'Cannot create a rule with a forged receipt');
select throws_ok($$update service_reminders set preset_code=null$$,'42501',null,'Preset code is immutable');
select throws_ok($$update service_reminders set id=gen_random_uuid()$$,'42501',null,'ID is immutable');
select throws_ok($$update service_reminders set car_id=gen_random_uuid()$$,'42501',null,'Car is immutable');
select throws_ok($$update service_reminders set last_notification_key='x'$$,'42501',null,'No direct receipts');
select throws_ok($$update service_reminders set action='replace'$$,'42501',null,'No spoofing inspection action');
select throws_ok($$update service_reminders set service_record_id='30000000-0000-0000-0000-000000000003' where title='Oil'$$,
    '23503',null,'Cannot use history from another owned car');
select throws_ok($$update service_reminders set service_record_id='30000000-0000-0000-0000-000000000002' where title='Oil'$$,
    '23503',null,'Cannot use another owner’s service');
select throws_ok($$update service_reminders set interval_km=null, interval_months=null$$,'23514',null,'Interval required');
select throws_ok($$update service_reminders set interval_km=0$$,'23514',null,'Positive mileage interval');
select throws_ok($$update service_reminders set interval_months=1201$$,'23514',null,'Bound calendar arithmetic');
select throws_ok($$update service_reminders set interval_months=-1$$,'23514',null,'Negative month interval refused');
select throws_ok($$update service_reminders set warn_before_km=interval_km$$,'23514',null,'Early alert cannot cover entire cycle');
select throws_ok($$update service_reminders set warn_before_days=1 where preset_code='brake_pads'$$,
    '23514',null,'No calendar alert on a distance-only rule');
select throws_ok($$update service_reminders set warn_before_days=336 where title='Oil'$$,
    '23514',null,'Advance warning must not cover the entire calendar cycle');
select throws_ok($$update service_reminders set title='  '$$,'23514',null,'Title is mandatory');
select throws_ok($$update service_reminders set title=' oil ' where preset_code='brake_pads'$$,'23505',null,'Duplicate label on one car');
select throws_ok($$update service_reminders set time_zone='Not/AZone'$$,'PT400','INVALID_TIME_ZONE','Unknown zone cannot poison the feed');
select throws_ok($$select ack_service_notification(null, null)$$,'PT400','VALIDATION_ERROR','Receipt needs both reminder ID and key');

select add_mileage_record('20000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001',10499,current_date);
select is((select status from service_reminder_status where title='Oil'),'ok','One kilometre outside the warning window');
update service_reminders set warn_before_km=501 where title='Oil';
select ok((select status='soon' and remaining_km=501 and notification_pending from service_reminder_status where title='Oil'),
          'Changing the warning threshold takes effect immediately');
update service_reminders set warn_before_km=null where title='Oil';
update mileage_records set mileage=10500 where id='20000000-0000-0000-0000-000000000001';
select ok((select status='soon' and priority=1 and reason='mileage' and remaining_km=500
          and interval_used_percent=95 and notification_pending and notification_key like '%:soon'
          from service_reminder_status where title='Oil'), 'Exact warning boundary is included after PATCH');
select set_config('test.soon_key', (select notification_key from service_reminder_status where title='Oil'), true);
select is((select ack_service_notification(id, notification_key) from service_reminder_status where title='Oil'),
          '{"acknowledged":true}'::jsonb, 'Confirm display');
select ok((select not notification_pending and status='soon' and notification_key=current_setting('test.soon_key')
          from service_reminder_status where title='Oil'), 'Receipt suppresses the notification, not the highlight');
update mileage_records set mileage=10999 where id='20000000-0000-0000-0000-000000000001';
select ok((select not notification_pending and interval_used_percent=99 from service_reminder_status where title='Oil'),
          'No duplicate and no rounding to 100 before deadline');
update mileage_records set mileage=11000 where id='20000000-0000-0000-0000-000000000001';
select ok((select status='due' and priority=2 and remaining_km=0 and notification_pending
          and notification_key like '%:due' and interval_used_percent=100 from service_reminder_status where title='Oil'),
          'At the threshold a second phase is available');
select throws_ok($$select ack_service_notification('70000000-0000-0000-0000-000000000001', current_setting('test.soon_key'))$$,
          'PT409', 'REMINDER_CHANGED', 'Delayed warning receipt cannot silence a due notification');
select set_config('test.due_key',(select notification_key from service_reminder_status where title='Oil'), true);
select ack_service_notification('70000000-0000-0000-0000-000000000001',current_setting('test.due_key'));
update mileage_records set mileage=11200 where id='20000000-0000-0000-0000-000000000001';
select ok((select status='overdue' and priority=3 and remaining_km=-200 and not notification_pending
           and interval_used_percent=100 and notification_key=current_setting('test.due_key')
           from service_reminder_status where title='Oil'), 'Overdue shows a signed deficit but no third alert');
select is(ack_service_notification('70000000-0000-0000-0000-000000000001',current_setting('test.due_key')),
          '{"acknowledged":true}'::jsonb, 'An acknowledgement can be retried');
update mileage_records set mileage=10800 where id='20000000-0000-0000-0000-000000000001';
select ok((select status='soon' and not notification_pending from service_reminder_status where title='Oil'),
          'A mileage correction does not replay a weaker phase');
delete from mileage_records where id='20000000-0000-0000-0000-000000000001';
select ok((select status='ok' and current_mileage=1000 and notification_key is null from service_reminder_status where title='Oil'),
          'Deleting a wrong reading removes the highlight');

-- Calendar-only, clamping at month ends, earlier of two thresholds and reassignment.
insert into service_records(id,car_id,title,performed_on,mileage) values
    ('30000000-0000-0000-0000-000000000004','10000000-0000-0000-0000-000000000001','Next visit','2024-01-31',1000);
insert into service_reminders(id,car_id,service_record_id,title,interval_months,time_zone) values
    ('70000000-0000-0000-0000-000000000004','10000000-0000-0000-0000-000000000001',
     '30000000-0000-0000-0000-000000000004','Calendar',1,'Asia/Vladivostok');
select ok((select due_on=date '2024-02-29' and due_mileage is null and remaining_km is null
      and as_of=(statement_timestamp() at time zone 'Asia/Vladivostok')::date
      from service_reminder_status where title='Calendar'), 'Calendar addition clamps to leap day and uses the chosen zone');
update service_records set performed_on='2025-01-31' where id='30000000-0000-0000-0000-000000000004';
select is((select due_on from service_reminder_status where title='Calendar'),date '2025-02-28','Editing the visit updates the non-leap deadline');

update service_reminders set time_zone='Pacific/Kiritimati' where title='Calendar';
update service_reminders set time_zone='Pacific/Pago_Pago' where preset_code='brake_pads';
select ok((select as_of=(statement_timestamp() at time zone 'Pacific/Kiritimati')::date from service_reminder_status where title='Calendar')
      and (select as_of=(statement_timestamp() at time zone 'Pacific/Pago_Pago')::date from service_reminder_status where preset_code='brake_pads')
      and (select count(distinct as_of) from service_reminder_status) >= 2, 'Calendar day follows each rule across the date line');
update service_reminders set interval_months=48, time_zone='UTC' where title='Calendar';
update service_records set performed_on=(current_date+7-interval '48 months')::date
    where id='30000000-0000-0000-0000-000000000004';
select ok((select status='soon' and reason='date' and remaining_days=7 and notification_pending
          from service_reminder_status where title='Calendar'),'Seven days before the date without a new reading');
update service_reminders set warn_before_days=0 where title='Calendar';
select is((select status from service_reminder_status where title='Calendar'),'ok','Zero disables advance warning only');
update service_records set performed_on=(current_date-interval '48 months')::date
    where id='30000000-0000-0000-0000-000000000004';
select ok((select status='due' and reason='date' and remaining_days=0 and notification_pending
          from service_reminder_status where title='Calendar'),'A due date works without distance');
update service_reminders set interval_km=1000 where title='Calendar';
update service_records set mileage=0 where id='30000000-0000-0000-0000-000000000004';
select ok((select reason='both' and status='due' and interval_used_percent=100
          from service_reminder_status where title='Calendar'), 'Both limits fire as one reminder');
update service_records set performed_on=performed_on-1 where id='30000000-0000-0000-0000-000000000004';
select ok((select status='overdue' and remaining_days=-1 and reason='date'
          from service_reminder_status where title='Calendar'), 'The most urgent criterion wins');
select set_config('test.calendar_key',(select notification_key from service_reminder_status where title='Calendar'),true);
update service_reminders set notifications_enabled=false where title='Calendar';
select throws_ok($$select ack_service_notification('70000000-0000-0000-0000-000000000004',current_setting('test.calendar_key'))$$,
    'PT409','REMINDER_CHANGED','A muted notification cannot be acknowledged later');
select ok((select status='overdue' and not notification_pending and notification_key is null
          from service_reminder_status where title='Calendar'), 'Muted rule still appears in the app');
update service_reminders set interval_km=2147483647, notifications_enabled=true where title='Calendar';
update service_records set mileage=2147483647 where id='30000000-0000-0000-0000-000000000004';
select is((select due_mileage from service_reminder_status where title='Calendar'),4294967294::bigint,
          'Large mileage calculations do not overflow');

insert into service_records(id,car_id,title,performed_on,mileage) values
    ('30000000-0000-0000-0000-000000000005','10000000-0000-0000-0000-000000000001','Service',current_date,1000);
select is((select service_record_id from service_reminder_status where title='Oil'),
    '30000000-0000-0000-0000-000000000001'::uuid,'A similar title is not proof of a replacement');
update service_reminders set service_record_id='30000000-0000-0000-0000-000000000005' where title='Oil';
select add_mileage_record('20000000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001',11001,current_date);
select ok((select notification_pending and notification_key<>current_setting('test.due_key') and status='overdue'
           from service_reminder_status where title='Oil'),'A new visit starts a new cycle even with identical targets');
select throws_ok($$select ack_service_notification('70000000-0000-0000-0000-000000000001',current_setting('test.due_key'))$$,
          'PT409','REMINDER_CHANGED','Stale cycle receipt is rejected');
delete from service_records where id='30000000-0000-0000-0000-000000000004';
select is((select count(*) from service_reminders where title='Calendar'),0::bigint,'Deleting the anchor removes its rule');
select is((select count(*) from service_reminders),2::bigint,'Unrelated reminders survive');

select set_config('test.owner_key',(select notification_key from service_reminder_status where title='Oil'), true);
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000000002","role":"authenticated"}',true);
select is((select count(*) from service_reminders),0::bigint,'B cannot read A’s reminders');
select is((select count(*) from service_reminder_status),0::bigint,'B cannot read A’s alerts');
select throws_ok($$insert into service_reminders(car_id,service_record_id,preset_code)
    values ('10000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000001','air_filter')$$,
    '42501',null,'B cannot create a reminder on A’s car');
with changed as (update service_reminders set interval_km=1 returning id)
select is(count(*),0::bigint,'B cannot update A’s rules') from changed;
with removed as (delete from service_reminders returning id)
select is(count(*),0::bigint,'B cannot delete A’s rules') from removed;
select throws_ok($$select ack_service_notification('70000000-0000-0000-0000-000000000001',current_setting('test.owner_key'))$$,
    'PT404','NOT_FOUND','Knowing the current key cannot bypass ownership');
select throws_ok($$select ack_service_notification(gen_random_uuid(),current_setting('test.owner_key'))$$,
    'PT404','NOT_FOUND','Unknown and foreign reminders behave alike');
insert into service_reminders(car_id,service_record_id,title,interval_km)
    values ('10000000-0000-0000-0000-000000000002','30000000-0000-0000-0000-000000000002','Oil',5);
select ok((select status='ok' and warn_before_km=0 from service_reminder_status where title='Oil'),
          'B can create the same label and short intervals are not immediately due');
delete from service_reminders where title='Oil';
select is((select count(*) from service_reminder_status),0::bigint,'Owner can disable tracking by deleting the rule');
select is((select count(*) from service_records),1::bigint,'Removing the rule preserves service history');
select set_config('request.jwt.claims','{"role":"authenticated"}',true);
select is((select count(*) from service_reminder_status),0::bigint,'Missing identity sees nothing');
select throws_ok($$select ack_service_notification('70000000-0000-0000-0000-000000000001',current_setting('test.owner_key'))$$,
    'PT401','UNAUTHORIZED','Missing identity cannot acknowledge');

reset role;
update cars set status='deleting' where id='10000000-0000-0000-0000-000000000001';
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}',true);
select is((select count(*) from service_reminder_status),0::bigint,'No alerts while a car is being removed');
with changed as (update service_reminders set interval_km=20000 returning id)
select is(count(*),0::bigint,'Deleting car cannot be edited') from changed;
select throws_ok($$select ack_service_notification('70000000-0000-0000-0000-000000000001',current_setting('test.owner_key'))$$,
    'PT404','NOT_FOUND','Deleting car cannot be acknowledged');
reset role;
delete from cars where id='10000000-0000-0000-0000-000000000001';
select is((select count(*) from service_reminders where car_id='10000000-0000-0000-0000-000000000001'),0::bigint,
          'Deleting the car clears rules and receipts');

select * from finish();
rollback;
