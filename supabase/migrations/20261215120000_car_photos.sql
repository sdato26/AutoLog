begin;

-- Keep the car active through Storage's final INSERT/UPDATE. Deletion takes
-- the conflicting parent lock before listing files, including late uploads.
create function private.lock_car_photo(p_name text)
returns boolean language plpgsql security definer set search_path = '' as $$
begin
    perform 1 from public.cars c
    where c.user_id = (select auth.uid()) and c.status = 'active'
      and p_name = c.user_id::text || '/' || c.id::text || '/cover.jpg'
    for share;
    return found;
end;
$$;
revoke all on function private.lock_car_photo(text) from public, anon, authenticated;
grant execute on function private.lock_car_photo(text) to authenticated;

-- SELECT is needed for standard upload with upsert and batch removal.
-- Downloads go through car-photo so that a cached response cannot bypass deletion.
create policy car_photos_lookup on storage.objects for select to authenticated using (
    bucket_id = 'car-photos'
    and storage.allow_any_operation(array['object.upload', 'object.delete_many'])
    and exists (
        select 1 from public.cars c
        where c.user_id = (select auth.uid()) and c.status = 'active'
          and storage.objects.name = c.user_id::text || '/' || c.id::text || '/cover.jpg'
    )
);
create policy car_photos_insert on storage.objects for insert to authenticated with check (
    bucket_id = 'car-photos' and storage.allow_only_operation('object.upload')
    and private.lock_car_photo(name)
);
create policy car_photos_replace on storage.objects for update to authenticated using (
    bucket_id = 'car-photos' and storage.allow_only_operation('object.upload')
    and private.lock_car_photo(name)
) with check (
    bucket_id = 'car-photos' and storage.allow_only_operation('object.upload')
    and private.lock_car_photo(name)
);
create policy car_photos_delete on storage.objects for delete to authenticated using (
    bucket_id = 'car-photos' and storage.allow_only_operation('object.delete_many')
    and private.lock_car_photo(name)
);

-- Only the Edge Function can pass the UUID verified by Auth. No public object URL.
create function public.get_car_photos(p_user_id uuid, p_car_id uuid default null)
returns table (car_id uuid, updated_at timestamptz)
language sql stable security invoker set search_path = '' as $$
    select c.id, o.updated_at
    from public.cars c join storage.objects o
      on o.bucket_id = 'car-photos'
     and o.name = c.user_id::text || '/' || c.id::text || '/cover.jpg'
    where c.user_id = p_user_id and c.status = 'active'
      and (p_car_id is null or c.id = p_car_id)
    order by c.id;
$$;
revoke all on function public.get_car_photos(uuid, uuid) from public, anon, authenticated;
grant execute on function public.get_car_photos(uuid, uuid) to service_role;

-- The existing deletion loop must not finish the SQL cascade before the
-- cover is removed via Storage. A legacy delete-car will safely return 503.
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
                   select o.name from storage.objects o
                   where o.bucket_id = 'car-photos'
                     and o.name = p_user_id::text || '/' || p_car_id::text || '/cover.jpg'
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
