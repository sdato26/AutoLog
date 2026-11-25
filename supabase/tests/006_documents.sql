begin;
create extension if not exists pgtap with schema extensions;
set local search_path = public, extensions;
select no_plan();
insert into auth.users(id) values ('00000000-0000-0000-0000-000000000001'),('00000000-0000-0000-0000-000000000002');
insert into cars(id,user_id,vin,brand,model,year,current_mileage,vin_provider)
values ('10000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000001','1HGCM82633A004352','Honda','Accord',2003,100,'test');

select ok(not has_function_privilege('anon','begin_document_upload(uuid,uuid,text,text,bigint)','execute'),'Guest cannot reserve a file');
select ok(not has_function_privilege('authenticated','document_step(uuid,uuid,text)','execute'),'Clients cannot mark arbitrary bytes as ready');
select ok(not has_function_privilege('authenticated','ack_car_document_cleanup(uuid,uuid,text[])','execute'),'Only the server can acknowledge Storage cleanup');
select ok(not has_table_privilege('authenticated','private.document_ids','select'),'Reservation IDs are private');
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000000002","role":"authenticated"}',true);
select throws_ok($$select begin_document_upload(gen_random_uuid(),'10000000-0000-0000-0000-000000000001','test','test.pdf',12)$$,'PT404','NOT_FOUND','B cannot add a document to A');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000000001","role":"authenticated"}',true);
select throws_ok($$select begin_document_upload(gen_random_uuid(),'10000000-0000-0000-0000-000000000001','test','test.pdf',10485761)$$,'PT413','FILE_TOO_LARGE','Reject over 10 MiB');
select throws_ok($$select begin_document_upload(gen_random_uuid(),'10000000-0000-0000-0000-000000000001',' ','test.pdf',1)$$,'PT400','VALIDATION_ERROR','Require a display name');
select is(begin_document_upload('20000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','test','test.pdf',10485760)->>'storage_path',
    '00000000-0000-0000-0000-000000000001/10000000-0000-0000-0000-000000000001/20000000-0000-0000-0000-000000000001.pdf','Exactly 10 MiB is allowed and path is derived on server');
select throws_ok($$select begin_document_upload('20000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','different','test.pdf',1)$$,'PT409','IDEMPOTENCY_CONFLICT','Changed reservation is rejected');
reset role;
set local role service_role;
select is(document_step('00000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001','inspect')->>'status','uploading','Pending upload is not ready');
select throws_ok($$select document_step('00000000-0000-0000-0000-000000000002','20000000-0000-0000-0000-000000000001','delete')$$,'PT404','NOT_FOUND','B cannot delete a document of A');
select is(cardinality(advance_car_deletion('00000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001')),1,'An unfinished reservation with no object must pass through Storage DELETE');
select throws_ok($$select document_step('00000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001','complete')$$,'PT409','RESOURCE_DELETING','Completion cannot revive a deleting car');
reset role;
select * from finish();
rollback;
