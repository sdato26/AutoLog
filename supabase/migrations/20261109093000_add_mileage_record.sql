begin;

create function public.add_mileage_record(
    id uuid,
    car_id uuid,
    mileage integer,
    recorded_on date
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    requested_id alias for $1;
    requested_car_id alias for $2;
    requested_mileage alias for $3;
    requested_date alias for $4;
    caller_id uuid := auth.uid();
    car public.cars%rowtype;
    reading public.mileage_records%rowtype;
    latest_mileage integer;
begin
    if caller_id is null then
        raise sqlstate 'PT401' using message = 'UNAUTHORIZED';
    end if;
    if requested_id is null or requested_car_id is null
        or requested_mileage is null or requested_mileage < 0
        or requested_date is null or not isfinite(requested_date) then
        raise sqlstate 'PT400' using message = 'VALIDATION_ERROR';
    end if;

    -- Lock the owned car before reading the history. Concurrent writes for this
    -- car validate against the committed history left by the previous writer.
    select c.* into car
    from public.cars as c
    where c.id = requested_car_id and c.user_id = caller_id
    for update;
    if not found then
        raise sqlstate 'PT404' using message = 'NOT_FOUND';
    end if;
    if car.status <> 'active' then
        raise sqlstate 'PT409' using message = 'RESOURCE_DELETING';
    end if;

    select m.* into reading from public.mileage_records as m where m.id = requested_id;
    if found then
        if reading.car_id <> requested_car_id or reading.mileage <> requested_mileage
            or reading.recorded_on <> requested_date then
            raise sqlstate 'PT409' using message = 'IDEMPOTENCY_CONFLICT';
        end if;
        return jsonb_build_object('record', to_jsonb(reading), 'current_mileage', car.current_mileage);
    end if;

    if exists (
        select 1 from public.mileage_records as m
        where m.car_id = requested_car_id
            and m.recorded_on <= requested_date
            and m.mileage > requested_mileage
    ) or exists (
        select 1 from public.mileage_records as m
        where m.car_id = requested_car_id
            and m.recorded_on > requested_date
            and m.mileage < requested_mileage
    ) then
        raise sqlstate 'PT409' using message = 'MILEAGE_OUT_OF_ORDER';
    end if;

    insert into public.mileage_records (id, car_id, mileage, recorded_on)
    values (requested_id, requested_car_id, requested_mileage, requested_date)
    on conflict on constraint mileage_records_pkey do nothing
    returning * into reading;
    if not found then
        -- A different car can race for the same client UUID without sharing the car lock.
        raise sqlstate 'PT409' using message = 'IDEMPOTENCY_CONFLICT';
    end if;

    select max(m.mileage) into latest_mileage
    from public.mileage_records as m where m.car_id = requested_car_id;
    if car.current_mileage is distinct from latest_mileage then
        update public.cars as c
        set current_mileage = latest_mileage
        where c.id = requested_car_id and c.user_id = caller_id;
    end if;

    return jsonb_build_object('record', to_jsonb(reading), 'current_mileage', latest_mileage);
end;
$$;

revoke all on function public.add_mileage_record(uuid, uuid, integer, date)
    from public, anon, authenticated, service_role;
grant execute on function public.add_mileage_record(uuid, uuid, integer, date)
    to authenticated;

comment on table public.mileage_records is
    'Append-only odometer history. Authenticated owners add readings through add_mileage_record.';

commit;
