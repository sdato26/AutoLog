begin;

-- Keep only the identifiers needed to acknowledge a lost deletion response.
create table private.deleted_cars (
    car_id uuid primary key,
    user_id uuid not null references auth.users (id) on delete cascade
);
revoke all on private.deleted_cars from public, anon, authenticated;
grant select, insert on private.deleted_cars to service_role;

create function private.reject_deleted_car_id()
returns trigger
language plpgsql security invoker set search_path = ''
as $$
begin
    -- Also used by create_car_from_vin and advance_car_deletion.
    perform pg_advisory_xact_lock(hashtextextended(new.id::text, 0));
    if exists (select 1 from private.deleted_cars where car_id = new.id) then
        raise exception using errcode = 'P0001', message = 'IDEMPOTENCY_CONFLICT';
    end if;
    return new;
end;
$$;
revoke all on function private.reject_deleted_car_id() from public, anon, authenticated;
create trigger cars_reject_deleted_id before insert on public.cars
    for each row execute function private.reject_deleted_car_id();

-- Each call returns the next batch of actual Storage objects. An empty result
-- acknowledges a committed deletion. The Edge Function removes objects via Storage.
create function public.advance_car_deletion(p_user_id uuid, p_car_id uuid)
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
                   order by o.name limit 100);
    if cardinality(paths) = 0 then
        insert into private.deleted_cars (car_id, user_id) values (p_car_id, p_user_id);
        delete from public.cars where id = p_car_id;
    end if;
    return paths;
end;
$$;
revoke all on function public.advance_car_deletion(uuid, uuid) from public, anon, authenticated;
grant execute on function public.advance_car_deletion(uuid, uuid) to service_role;

commit;
