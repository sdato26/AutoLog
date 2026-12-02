begin;

-- Keep the original owner after deletion so retries cannot act on a reused UUID.
create table private.document_ids (
    id uuid primary key,
    user_id uuid not null references auth.users(id) on delete cascade
);
revoke all on private.document_ids from public, anon, authenticated;
grant select, insert on private.document_ids to service_role;
insert into private.document_ids select d.id, c.user_id from public.documents d join public.cars c on c.id = d.car_id;

create function private.reserve_document_id() returns trigger
language plpgsql security invoker set search_path = '' as $$
declare owner_id uuid;
begin
    select user_id into strict owner_id from public.cars where id = new.car_id and status = 'active' for share;
    if new.storage_path <> owner_id::text || '/' || new.car_id::text || '/' || new.id::text || '.pdf' then
        raise exception using errcode = '23514', message = 'INVALID_DOCUMENT_PATH';
    end if;
    insert into private.document_ids values (new.id, owner_id) on conflict do nothing;
    if not found then raise exception using errcode = 'PT409', message = 'IDEMPOTENCY_CONFLICT'; end if;
    return new;
end;
$$;
revoke all on function private.reserve_document_id() from public, anon, authenticated;
create trigger documents_reserve_id before insert on public.documents
    for each row execute function private.reserve_document_id();

create function public.begin_document_upload(id uuid, car_id uuid, name text, original_filename text, size_bytes bigint)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    owner_id uuid := auth.uid();
    car_status text;
    doc public.documents%rowtype;
begin
    if owner_id is null then raise exception using errcode = 'PT401', message = 'UNAUTHORIZED'; end if;
    if $1 is null or $2 is null or coalesce(char_length(btrim($3)),0) not between 1 and 160
        or coalesce(char_length(btrim($4)),0) not between 1 and 255 or $5 is null or $5 < 1 then
        raise exception using errcode = 'PT400', message = 'VALIDATION_ERROR';
    end if;
    if $5 > 10485760 then raise exception using errcode = 'PT413', message = 'FILE_TOO_LARGE'; end if;

    select c.status into car_status from public.cars c where c.id = $2 and c.user_id = owner_id for update;
    if not found then raise exception using errcode = 'PT404', message = 'NOT_FOUND'; end if;
    if car_status <> 'active' then raise exception using errcode = 'PT409', message = 'RESOURCE_DELETING'; end if;

    select d.* into doc from public.documents d where d.car_id = $2 and d.id = $1;
    if not found then
        insert into public.documents(id, car_id, name, original_filename, size_bytes, storage_path)
        values ($1, $2, btrim($3), btrim($4), $5, owner_id::text || '/' || $2::text || '/' || $1::text || '.pdf')
        returning * into doc;
    elsif doc.name <> btrim($3) or doc.original_filename <> btrim($4) or doc.size_bytes <> $5 then
        raise exception using errcode = 'PT409', message = 'IDEMPOTENCY_CONFLICT';
    elsif doc.status = 'deleting' then
        raise exception using errcode = 'PT409', message = 'RESOURCE_DELETING';
    end if;
    return jsonb_build_object('document',to_jsonb(doc),'bucket','car-documents','storage_path',doc.storage_path);
end;
$$;
revoke all on function public.begin_document_upload(uuid,uuid,text,text,bigint) from public, anon, authenticated, service_role;
grant execute on function public.begin_document_upload(uuid,uuid,text,text,bigint) to authenticated;

-- Permit only the standard, non-overwriting upload. Signed uploads, moves,
-- resumable uploads and direct deletes are outside the document lifecycle.
create policy car_documents_upload on storage.objects for insert to authenticated with check (
    bucket_id = 'car-documents' and storage.allow_only_operation('object.upload')
    and exists (select 1 from public.documents d join public.cars c on c.id=d.car_id
                where d.storage_path=storage.objects.name and c.user_id=(select auth.uid())
                  and d.storage_path like c.user_id::text || '/%'
                  and c.status='active' and d.status='uploading')
);
create policy car_documents_download on storage.objects for select to authenticated using (
    bucket_id = 'car-documents' and storage.allow_only_operation('object.get_authenticated')
    and exists (select 1 from public.documents d join public.cars c on c.id=d.car_id
                where d.storage_path=storage.objects.name and c.user_id=(select auth.uid())
                  and d.storage_path like c.user_id::text || '/%'
                  and c.status='active' and d.status='ready')
);

-- Only the Edge Functions can certify the bytes or acknowledge a Storage deletion.
create function public.document_step(p_user_id uuid, p_document_id uuid, p_action text)
returns jsonb language plpgsql security invoker set search_path = '' as $$
declare
    car_status text;
    doc public.documents%rowtype;
begin
    if p_action is null or p_action not in ('inspect','complete','delete','finish_delete') then
        raise exception using errcode = 'PT400', message = 'VALIDATION_ERROR';
    end if;
    select c.status into car_status from public.cars c join public.documents d on c.id=d.car_id
        where c.user_id=p_user_id and d.id=p_document_id for update of c;
    if found then
        select d.* into doc from public.documents d where d.id=p_document_id for update;
    end if;
    if doc.id is null then
        if p_action in ('delete','finish_delete') and exists (
            select 1 from private.document_ids where id=p_document_id and user_id=p_user_id
        ) then return null; end if;
        raise exception using errcode = 'PT404', message = 'NOT_FOUND';
    end if;
    if doc.storage_path <> p_user_id::text || '/' || doc.car_id::text || '/' || doc.id::text || '.pdf' then
        raise exception using errcode = 'PT409', message = 'INVALID_DOCUMENT_PATH';
    end if;
    if p_action = 'delete' then
        update public.documents set status='deleting' where id=doc.id and status <> 'deleting';
    elsif p_action = 'finish_delete' then
        if doc.status <> 'deleting' or exists(select 1 from storage.objects where bucket_id='car-documents' and name=doc.storage_path) then
            raise exception using errcode = 'PT503', message = 'STORAGE_UNAVAILABLE';
        end if;
        delete from public.documents where id=doc.id;
        return null;
    elsif car_status <> 'active' or doc.status = 'deleting' then
        raise exception using errcode = 'PT409', message = 'RESOURCE_DELETING';
    elsif p_action = 'complete' and doc.status='uploading' then
        update public.documents set status='ready' where id=doc.id returning * into doc;
    end if;
    return to_jsonb(doc);
end;
$$;
revoke all on function public.document_step(uuid,uuid,text) from public, anon, authenticated;
grant execute on function public.document_step(uuid,uuid,text) to service_role;

-- The Storage DELETE must also cover reservations whose upload has not finished.
-- Its per-object lock serializes deletion with the upload's final permission check.
create function public.ack_car_document_cleanup(p_user_id uuid, p_car_id uuid, p_paths text[])
returns void language plpgsql security invoker set search_path='' as $$
begin
    perform 1 from public.cars where id=p_car_id and user_id=p_user_id and status='deleting' for update;
    if not found then return; end if;
    delete from public.documents d where d.car_id=p_car_id
        and (p_user_id::text || '/' || p_car_id::text || '/' || d.id::text || '.pdf') = any(p_paths)
        and not exists(select 1 from storage.objects o where o.bucket_id='car-documents'
            and o.name=p_user_id::text || '/' || p_car_id::text || '/' || d.id::text || '.pdf');
end;
$$;
revoke all on function public.ack_car_document_cleanup(uuid,uuid,text[]) from public, anon, authenticated;
grant execute on function public.ack_car_document_cleanup(uuid,uuid,text[]) to service_role;

create or replace function public.advance_car_deletion(p_user_id uuid, p_car_id uuid)
returns text[]
language plpgsql security invoker set search_path = ''
as $$
declare
    car_status text;
    paths text[];
begin
    if p_user_id is null or p_car_id is null then
        raise exception using errcode = 'PT400', message = 'VALIDATION_ERROR';
    end if;
    perform pg_advisory_xact_lock(hashtextextended(p_car_id::text, 0));
    select c.status into car_status from public.cars c
        where c.id = p_car_id and c.user_id = p_user_id for update;
    if not found then
        if exists (select 1 from private.deleted_cars
                   where car_id = p_car_id and user_id = p_user_id) then
            return array[]::text[];
        end if;
        raise exception using errcode = 'PT404', message = 'NOT_FOUND';
    end if;

    if car_status = 'active' then
        update public.cars set status = 'deleting' where id = p_car_id;
    end if;

    -- Include files left without metadata. UUIDs have no LIKE metacharacters.
    paths := array(select o.name from storage.objects o
                   where o.bucket_id = 'car-documents'
                     and o.name like p_user_id::text || '/' || p_car_id::text || '/%'
                   union
                   select p_user_id::text || '/' || p_car_id::text || '/' || d.id::text || '.pdf'
                   from public.documents d where d.car_id=p_car_id
                   order by 1 limit 100);
    if cardinality(paths) = 0 then
        insert into private.deleted_cars (car_id, user_id) values (p_car_id, p_user_id);
        delete from public.cars where id = p_car_id;
    end if;
    return paths;
end;
$$;
commit;
