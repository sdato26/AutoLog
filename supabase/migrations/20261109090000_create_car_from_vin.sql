begin;

-- Retain the original plate for retries even after the owner edits the car.
create table private.car_creation_requests (
    car_id uuid primary key references public.cars (id) on delete cascade,
    initial_record_id uuid not null unique references public.mileage_records (id) on delete cascade,
    license_plate text
);
revoke all on private.car_creation_requests from public, anon, authenticated;
grant usage on schema private to service_role;
grant select, insert on private.car_creation_requests to service_role;

-- A null decoding checks for an already completed request before calling the VIN provider.
-- Only the Edge Function may supply the authenticated user and trusted vehicle fields.
create function public.create_car_from_vin(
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
        select * into strict v_reading from public.mileage_records where id = v_request.initial_record_id;
        if v_reading.mileage <> p_initial_mileage or v_reading.recorded_on <> p_recorded_on then
            raise exception using errcode = 'P0001', message = 'IDEMPOTENCY_CONFLICT';
        end if;
        if v_car.status <> 'active' then
            raise exception using errcode = 'P0001', message = 'RESOURCE_DELETING';
        end if;
        return jsonb_build_object('car', to_jsonb(v_car), 'initial_mileage_record', to_jsonb(v_reading));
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
    insert into private.car_creation_requests (car_id, initial_record_id, license_plate)
    values (p_id, v_reading.id, p_license_plate);

    return jsonb_build_object('car', to_jsonb(v_car), 'initial_mileage_record', to_jsonb(v_reading));
end;
$$;

revoke all on function public.create_car_from_vin(uuid, uuid, text, text, integer, date, jsonb)
    from public, anon, authenticated;
grant execute on function public.create_car_from_vin(uuid, uuid, text, text, integer, date, jsonb)
    to service_role;

commit;
