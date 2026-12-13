begin;

-- A retry of create-car still receives the original response after the initial
-- reading changes or is removed. The snapshot is private and cascades with the car.
alter table private.car_creation_requests add column initial_reading jsonb;

update private.car_creation_requests as r
set initial_reading = to_jsonb(m)
from public.mileage_records as m
where m.id = r.initial_record_id;

alter table private.car_creation_requests
    alter column initial_reading set not null,
    drop column initial_record_id;

-- A delayed retry of add_mileage_record must not bring a deleted reading back.
create table private.deleted_mileage_records (
    id uuid primary key,
    car_id uuid not null references public.cars (id) on delete cascade
);
create index deleted_mileage_records_car_idx on private.deleted_mileage_records (car_id);
revoke all on private.deleted_mileage_records from public, anon, authenticated;

grant update (mileage, recorded_on) on public.mileage_records to authenticated;
grant delete on public.mileage_records to authenticated;
create policy mileage_records_update_own on public.mileage_records for update to authenticated
    using (private.owns_car(car_id, true))
    with check (private.owns_car(car_id, true));
create policy mileage_records_delete_own on public.mileage_records for delete to authenticated
    using (private.owns_car(car_id, true));

create function private.lock_car_for_mileage_edit()
returns trigger
language plpgsql security definer set search_path = ''
as $$
declare
    car_status text;
begin
    -- PATCH/DELETE already hold a reading lock. Fail quickly if add or
    -- delete-car owns the parent lock, so a cascade cannot deadlock with this write.
    begin
        select c.status into car_status from public.cars c
        where c.id = old.car_id for no key update nowait;
    exception when lock_not_available then
        raise sqlstate 'PT409' using message = 'MILEAGE_BUSY';
    end;

    if not found then
        if tg_op = 'DELETE' then
            -- FK cascade after the parent has already been deleted.
            return old;
        end if;
        raise sqlstate 'PT404' using message = 'NOT_FOUND';
    end if;
    if car_status <> 'active' then
        raise sqlstate 'PT409' using message = 'RESOURCE_DELETING';
    end if;

    if tg_op = 'DELETE' then
        insert into private.deleted_mileage_records (id, car_id) values (old.id, old.car_id);
        return old;
    end if;
    if new.id is distinct from old.id or new.car_id is distinct from old.car_id
        or new.created_at is distinct from old.created_at then
        raise sqlstate 'PT400' using message = 'VALIDATION_ERROR';
    end if;
    if new.mileage is null or new.mileage < 0
        or new.recorded_on is null or not isfinite(new.recorded_on) then
        raise sqlstate 'PT400' using message = 'VALIDATION_ERROR';
    end if;
    return new;
end;
$$;

create function private.finish_mileage_edit()
returns trigger
language plpgsql security definer set search_path = ''
as $$
declare
    latest_mileage integer;
begin
    if tg_op = 'INSERT' then
        if exists (select 1 from private.deleted_mileage_records d where d.id = new.id) then
            raise sqlstate 'PT409' using message = 'IDEMPOTENCY_CONFLICT';
        end if;
        -- create_car_from_vin and add_mileage_record set the initial/current mileage.
        return null;
    end if;

    if not exists (select 1 from public.cars c where c.id = old.car_id) then
        return null; -- FK cascade
    end if;

    if tg_op = 'UPDATE' then
        if exists (
            select 1 from public.mileage_records m
            where m.car_id = new.car_id and m.recorded_on < new.recorded_on and m.mileage > new.mileage
        ) or exists (
            select 1 from public.mileage_records m
            where m.car_id = new.car_id and m.recorded_on > new.recorded_on and m.mileage < new.mileage
        ) then
            raise sqlstate 'PT409' using message = 'MILEAGE_OUT_OF_ORDER';
        end if;
    end if;

    select max(m.mileage) into latest_mileage
    from public.mileage_records m where m.car_id = old.car_id;
    if latest_mileage is null then
        raise sqlstate 'PT409' using message = 'MILEAGE_LAST_RECORD';
    end if;
    update public.cars c set current_mileage = latest_mileage
    where c.id = old.car_id and c.current_mileage is distinct from latest_mileage;
    return null;
end;
$$;

revoke all on function private.lock_car_for_mileage_edit() from public, anon, authenticated;
revoke all on function private.finish_mileage_edit() from public, anon, authenticated;

create trigger mileage_records_lock_car_for_edit before update or delete on public.mileage_records
    for each row execute function private.lock_car_for_mileage_edit();
create trigger mileage_records_finish_edit after insert or update or delete on public.mileage_records
    for each row execute function private.finish_mileage_edit();

comment on table public.mileage_records is
    'Owners add readings through add_mileage_record and may correct or remove readings on active cars.';

create or replace function public.create_car_from_vin(
    p_user_id uuid,
    p_id uuid,
    p_vin text,
    p_license_plate text,
    p_initial_mileage integer,
    p_recorded_on date,
    p_decoded jsonb
)
returns jsonb
language plpgsql
security invoker
set search_path = ''
as $$
declare
    v_car public.cars%rowtype;
    v_reading public.mileage_records%rowtype;
    v_request private.car_creation_requests%rowtype;
    v_constraint text;
begin
    if p_user_id is null or p_id is null or p_vin is null or p_vin !~ '^[A-HJ-NPR-Z0-9]{17}$'
        or p_initial_mileage is null or p_initial_mileage < 0 or p_recorded_on is null
        or (p_license_plate is not null and char_length(btrim(p_license_plate)) not between 1 and 32)
    then
        raise exception using errcode = 'P0001', message = 'VALIDATION_ERROR';
    end if;

    -- Serialize requests for the same client UUID. The unique VIN constraint
    -- separately handles concurrent requests with different UUIDs.
    perform pg_advisory_xact_lock(hashtextextended(p_id::text, 0));
    select * into v_car from public.cars where id = p_id for share;
    if found then
        if v_car.user_id <> p_user_id or v_car.vin <> p_vin then
            raise exception using errcode = 'P0001', message = 'IDEMPOTENCY_CONFLICT';
        end if;

        select * into v_request from private.car_creation_requests where car_id = p_id;
        if not found or v_request.license_plate is distinct from p_license_plate then
            raise exception using errcode = 'P0001', message = 'IDEMPOTENCY_CONFLICT';
        end if;
        if (v_request.initial_reading ->> 'mileage')::integer <> p_initial_mileage
            or (v_request.initial_reading ->> 'recorded_on')::date <> p_recorded_on then
            raise exception using errcode = 'P0001', message = 'IDEMPOTENCY_CONFLICT';
        end if;
        if v_car.status <> 'active' then
            raise exception using errcode = 'P0001', message = 'RESOURCE_DELETING';
        end if;
        return jsonb_build_object('car', to_jsonb(v_car), 'initial_mileage_record', v_request.initial_reading);
    end if;

    if exists (select 1 from public.cars where user_id = p_user_id and vin = p_vin) then
        raise exception using errcode = 'P0001', message = 'VIN_ALREADY_EXISTS';
    end if;
    if p_decoded is null then
        return null;
    end if;
    if (p_decoded ->> 'vin') is distinct from p_vin then
        raise exception using errcode = 'P0001', message = 'VIN_INCOMPLETE';
    end if;

    begin
        insert into public.cars (id, user_id, vin, brand, model, year, license_plate,
                                 current_mileage, specifications, vin_provider)
        values (p_id, p_user_id, p_vin, p_decoded ->> 'brand', p_decoded ->> 'model',
                (p_decoded ->> 'year')::integer, p_license_plate, p_initial_mileage,
                p_decoded -> 'specifications', p_decoded ->> 'provider')
        returning * into v_car;
    exception when unique_violation then
        get stacked diagnostics v_constraint = constraint_name;
        if v_constraint = 'cars_owner_vin_key' then
            raise exception using errcode = 'P0001', message = 'VIN_ALREADY_EXISTS';
        end if;
        raise;
    end;
    insert into public.mileage_records (car_id, mileage, recorded_on)
    values (p_id, p_initial_mileage, p_recorded_on)
    returning * into v_reading;
    insert into private.car_creation_requests (car_id, initial_reading, license_plate)
    values (p_id, to_jsonb(v_reading), p_license_plate);

    return jsonb_build_object('car', to_jsonb(v_car), 'initial_mileage_record', to_jsonb(v_reading));
end;
$$;

commit;
