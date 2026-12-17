begin;

-- Keep the existing unique (user_id, vin) constraint. PostgreSQL allows multiple
-- NULLs, so cars without a VIN need no generated placeholder or special index.
alter table public.cars
    alter column vin drop not null,
    alter column vin_decoded_at drop not null,
    add constraint cars_identity_source check (
        (vin_provider = 'manual' and vin_decoded_at is null and specifications = '{}'::jsonb)
        or (vin_provider <> 'manual' and vin is not null and vin_decoded_at is not null)
    );

-- Both server-only entry points use the same lock, original reading snapshot
-- and uniqueness checks. No change to INSERT/UPDATE grants on cars.
create function private.register_car(
    p_user_id uuid, p_id uuid, p_vin text, p_license_plate text,
    p_initial_mileage integer, p_recorded_on date, p_vehicle jsonb, p_manual boolean
)
returns jsonb language plpgsql security invoker set search_path = ''
as $$
declare
    v_car public.cars%rowtype;
    v_reading public.mileage_records%rowtype;
    v_request private.car_creation_requests%rowtype;
    v_constraint text;
begin
    if p_user_id is null or p_id is null or p_manual is null
        or (not p_manual and p_vin is null)
        or (p_vin is not null and p_vin !~ '^[A-HJ-NPR-Z0-9]{17}$')
        or p_initial_mileage is null or p_initial_mileage < 0
        or p_recorded_on is null or not isfinite(p_recorded_on)
        or (p_license_plate is not null and char_length(btrim(p_license_plate)) not between 1 and 32)
        or (p_manual and p_vehicle is null)
        or (p_vehicle is not null and ((p_vehicle ->> 'provider') = 'manual') is distinct from p_manual)
    then
        raise exception using errcode = 'P0001', message = 'VALIDATION_ERROR';
    end if;

    perform pg_advisory_xact_lock(hashtextextended(p_id::text, 0));
    select * into v_car from public.cars where id = p_id for share;
    if found then
        -- NULL-safe comparison and source are both essential: a manual car
        -- must never satisfy the VIN preflight, even with an identical VIN.
        if v_car.user_id <> p_user_id or v_car.vin is distinct from p_vin
            or (v_car.vin_provider = 'manual') <> p_manual
            or (p_manual and (
                v_car.brand is distinct from (p_vehicle ->> 'brand')
                or v_car.model is distinct from (p_vehicle ->> 'model')
                or v_car.year is distinct from (p_vehicle ->> 'year')::integer
            ))
        then
            raise exception using errcode = 'P0001', message = 'IDEMPOTENCY_CONFLICT';
        end if;
        select * into v_request from private.car_creation_requests where car_id = p_id;
        if not found or v_request.license_plate is distinct from p_license_plate
            or (v_request.initial_reading ->> 'mileage')::integer <> p_initial_mileage
            or (v_request.initial_reading ->> 'recorded_on')::date <> p_recorded_on then
            raise exception using errcode = 'P0001', message = 'IDEMPOTENCY_CONFLICT';
        end if;
        if v_car.status <> 'active' then
            raise exception using errcode = 'P0001', message = 'RESOURCE_DELETING';
        end if;
        return jsonb_build_object('car', to_jsonb(v_car), 'initial_mileage_record', v_request.initial_reading);
    end if;

    if p_vin is not null and exists (
        select 1 from public.cars where user_id = p_user_id and vin = p_vin
    ) then
        raise exception using errcode = 'P0001', message = 'VIN_ALREADY_EXISTS';
    end if;
    -- The VIN path alone calls once before decoding to detect a completed request.
    if p_vehicle is null then
        -- An old retry must fail before we spend quota decoding an unusable UUID.
        -- The existing insert trigger still guards the final write in both modes.
        if exists (select 1 from private.deleted_cars where car_id = p_id) then
            raise exception using errcode = 'P0001', message = 'IDEMPOTENCY_CONFLICT';
        end if;
        return null;
    end if;
    if (p_vehicle ->> 'vin') is distinct from p_vin then
        raise exception using errcode = 'P0001', message = 'VIN_INCOMPLETE';
    end if;

    begin
        insert into public.cars (id, user_id, vin, brand, model, year, license_plate,
                                 current_mileage, specifications, vin_provider, vin_decoded_at)
        values (p_id, p_user_id, p_vin, p_vehicle ->> 'brand', p_vehicle ->> 'model',
                (p_vehicle ->> 'year')::integer, p_license_plate, p_initial_mileage,
                p_vehicle -> 'specifications', p_vehicle ->> 'provider',
                case when not p_manual then now() end)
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
revoke all on function private.register_car(uuid, uuid, text, text, integer, date, jsonb, boolean)
    from public, anon, authenticated;
grant execute on function private.register_car(uuid, uuid, text, text, integer, date, jsonb, boolean)
    to service_role;

-- Preserve the existing signature and grants for older create-car deployments.
create or replace function public.create_car_from_vin(
    p_user_id uuid, p_id uuid, p_vin text, p_license_plate text,
    p_initial_mileage integer, p_recorded_on date, p_decoded jsonb
)
returns jsonb language sql security invoker set search_path = ''
as $$
    select private.register_car(p_user_id, p_id, p_vin, p_license_plate,
                                p_initial_mileage, p_recorded_on, p_decoded, false);
$$;

create function public.create_manual_car(
    p_user_id uuid, p_id uuid, p_vin text, p_license_plate text,
    p_initial_mileage integer, p_recorded_on date, p_brand text, p_model text, p_year integer
)
returns jsonb language plpgsql security invoker set search_path = ''
as $$
begin
    if p_brand is null or char_length(btrim(p_brand)) not between 1 and 120
        or p_model is null or char_length(btrim(p_model)) not between 1 and 120
        or p_brand ~ '[[:cntrl:]]' or p_model ~ '[[:cntrl:]]'
        or p_year is null or p_year not between 1980 and least(2100, extract(year from now() at time zone 'UTC') + 1)
    then
        raise exception using errcode = 'P0001', message = 'VALIDATION_ERROR';
    end if;
    return private.register_car(p_user_id, p_id, p_vin, p_license_plate, p_initial_mileage,
        p_recorded_on, jsonb_build_object(
            'vin', p_vin, 'brand', btrim(p_brand), 'model', btrim(p_model), 'year', p_year,
            'provider', 'manual', 'specifications', '{}'::jsonb
        ), true);
end;
$$;
revoke all on function public.create_manual_car(uuid, uuid, text, text, integer, date, text, text, integer)
    from public, anon, authenticated;
grant execute on function public.create_manual_car(uuid, uuid, text, text, integer, date, text, text, integer)
    to service_role;

commit;
