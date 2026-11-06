-- AutoLog MVP: schema, constraints and explicit API privileges.
-- Creation of cars/mileage and the file lifecycle are added in later migrations.
begin;

create schema if not exists private;
revoke all on schema private from public, anon, authenticated;
grant usage on schema private to authenticated;
revoke create on schema public from public, anon, authenticated;

-- Keep new application tables closed until their migration grants access.
alter default privileges in schema public
    revoke all on tables from public, anon, authenticated;

create table public.cars (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references auth.users (id) on delete restrict,
    vin text not null,
    brand text not null,
    model text not null,
    year integer not null,
    license_plate text,
    current_mileage integer not null default 0,
    specifications jsonb not null default '{}'::jsonb,
    vin_provider text not null,
    vin_decoded_at timestamptz not null default now(),
    status text not null default 'active',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint cars_owner_vin_key unique (user_id, vin),
    constraint cars_vin_format check (vin ~ '^[A-HJ-NPR-Z0-9]{17}$'),
    constraint cars_brand_length check (char_length(btrim(brand)) between 1 and 120),
    constraint cars_model_length check (char_length(btrim(model)) between 1 and 120),
    constraint cars_year_range check (year between 1980 and 2100),
    constraint cars_license_plate_length check (
        license_plate is null or char_length(btrim(license_plate)) between 1 and 32
    ),
    constraint cars_mileage_nonnegative check (current_mileage >= 0),
    constraint cars_specifications_object check (jsonb_typeof(specifications) = 'object'),
    constraint cars_provider_length check (char_length(btrim(vin_provider)) between 1 and 64),
    constraint cars_status_valid check (status in ('active', 'deleting'))
);

create table public.mileage_records (
    id uuid primary key default gen_random_uuid(),
    car_id uuid not null references public.cars (id) on delete cascade,
    mileage integer not null,
    recorded_on date not null,
    created_at timestamptz not null default now(),
    constraint mileage_records_mileage_nonnegative check (mileage >= 0)
);

create table public.service_records (
    id uuid primary key default gen_random_uuid(),
    car_id uuid not null references public.cars (id) on delete cascade,
    title text not null,
    description text,
    performed_on date not null,
    mileage integer not null,
    cost_minor bigint,
    currency text not null default 'RUB',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint service_records_title_length check (char_length(btrim(title)) between 1 and 160),
    constraint service_records_description_length check (char_length(description) <= 2000),
    constraint service_records_mileage_nonnegative check (mileage >= 0),
    constraint service_records_cost_nonnegative check (cost_minor is null or cost_minor >= 0),
    constraint service_records_currency_valid check (currency = 'RUB')
);

create table public.expenses (
    id uuid primary key default gen_random_uuid(),
    car_id uuid not null references public.cars (id) on delete cascade,
    category text not null,
    description text,
    amount_minor bigint not null,
    currency text not null default 'RUB',
    spent_on date not null,
    mileage integer,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint expenses_category_valid check (
        category in ('fuel', 'parking', 'washing', 'insurance', 'tax', 'accessories', 'other')
    ),
    constraint expenses_description_length check (char_length(description) <= 2000),
    constraint expenses_amount_positive check (amount_minor > 0),
    constraint expenses_currency_valid check (currency = 'RUB'),
    constraint expenses_mileage_nonnegative check (mileage is null or mileage >= 0)
);

create table public.documents (
    id uuid primary key default gen_random_uuid(),
    car_id uuid not null references public.cars (id) on delete cascade,
    name text not null,
    original_filename text not null,
    storage_path text not null unique,
    mime_type text not null default 'application/pdf',
    size_bytes bigint not null,
    status text not null default 'uploading',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint documents_name_length check (char_length(btrim(name)) between 1 and 160),
    constraint documents_filename_length check (
        char_length(btrim(original_filename)) between 1 and 255
    ),
    constraint documents_path_format check (
        storage_path ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/'
        and storage_path = split_part(storage_path, '/', 1)
            || '/' || car_id::text || '/' || id::text || '.pdf'
    ),
    constraint documents_mime_valid check (mime_type = 'application/pdf'),
    constraint documents_size_valid check (size_bytes between 1 and 10485760),
    constraint documents_status_valid check (status in ('uploading', 'ready', 'deleting'))
);

-- These indexes also cover owner/FK lookups used by RLS.
create index cars_owner_history_idx on public.cars (user_id, created_at desc, id desc);
create index mileage_records_history_idx
    on public.mileage_records (car_id, recorded_on desc, id desc);
create index service_records_history_idx
    on public.service_records (car_id, performed_on desc, id desc);
create index expenses_history_idx on public.expenses (car_id, spent_on desc, id desc);
create index documents_history_idx on public.documents (car_id, created_at desc, id desc);

create function private.set_updated_at()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
    new.updated_at := clock_timestamp();
    return new;
end;
$$;
revoke all on function private.set_updated_at() from public, anon, authenticated;

create trigger cars_updated_at before update on public.cars
    for each row execute function private.set_updated_at();
create trigger service_records_updated_at before update on public.service_records
    for each row execute function private.set_updated_at();
create trigger expenses_updated_at before update on public.expenses
    for each row execute function private.set_updated_at();
create trigger documents_updated_at before update on public.documents
    for each row execute function private.set_updated_at();

-- Invoker security deliberately keeps cars RLS in effect; this helper does not
-- grant access to another owner's rows and is not exposed by the Data API.
create function private.owns_car(p_car_id uuid, p_require_active boolean default false)
returns boolean
language sql
stable
security invoker
set search_path = ''
as $$
    select exists (
        select 1 from public.cars as car
        where car.id = p_car_id
          and car.user_id = (select auth.uid())
          and (not p_require_active or car.status = 'active')
    );
$$;
revoke all on function private.owns_car(uuid, boolean) from public, anon, authenticated;
grant execute on function private.owns_car(uuid, boolean) to authenticated;

-- The parent lock closes the gap between an active-state check and a concurrent
-- transition to deletion. Trusted server maintenance may operate on deleting cars.
create function private.require_active_car()
returns trigger
language plpgsql
security invoker
set search_path = ''
as $$
declare
    target_car_id uuid;
begin
    if current_user = 'authenticated' then
        if tg_op = 'DELETE' then
            target_car_id := old.car_id;
        else
            target_car_id := new.car_id;
        end if;

        perform car.id from public.cars as car
        where car.id = target_car_id
          and car.user_id = (select auth.uid())
          and car.status = 'active'
        for share;

        if not found then
            raise exception using errcode = '42501', message = 'CAR_NOT_WRITABLE';
        end if;
    end if;

    if tg_op = 'DELETE' then
        return old;
    end if;
    return new;
end;
$$;
revoke all on function private.require_active_car() from public, anon, authenticated;

create trigger service_records_active_car
    before insert or update or delete on public.service_records
    for each row execute function private.require_active_car();
create trigger expenses_active_car
    before insert or update or delete on public.expenses
    for each row execute function private.require_active_car();

-- Explicit table and column privileges prevent edits of owner, VIN, mileage,
-- foreign keys, lifecycle states and server-generated timestamps.
revoke all on table public.cars, public.mileage_records, public.service_records,
    public.expenses, public.documents from public, anon, authenticated;
grant select on table public.cars, public.mileage_records, public.service_records,
    public.expenses, public.documents to authenticated;
grant update (license_plate) on public.cars to authenticated;
grant insert (id, car_id, title, description, performed_on, mileage, cost_minor, currency)
    on public.service_records to authenticated;
grant update (title, description, performed_on, mileage, cost_minor, currency)
    on public.service_records to authenticated;
grant delete on public.service_records to authenticated;
grant insert (id, car_id, category, description, amount_minor, currency, spent_on, mileage)
    on public.expenses to authenticated;
grant update (category, description, amount_minor, currency, spent_on, mileage)
    on public.expenses to authenticated;
grant delete on public.expenses to authenticated;
grant all on table public.cars, public.mileage_records, public.service_records,
    public.expenses, public.documents to service_role;

alter table public.cars enable row level security;
alter table public.mileage_records enable row level security;
alter table public.service_records enable row level security;
alter table public.expenses enable row level security;
alter table public.documents enable row level security;

create policy cars_select_own on public.cars for select to authenticated
    using (user_id = (select auth.uid()));
create policy cars_update_own on public.cars for update to authenticated
    using (user_id = (select auth.uid()) and status = 'active')
    with check (user_id = (select auth.uid()) and status = 'active');

create policy mileage_records_select_own on public.mileage_records for select to authenticated
    using (private.owns_car(car_id));

create policy service_records_select_own on public.service_records for select to authenticated
    using (private.owns_car(car_id));
create policy service_records_insert_own on public.service_records for insert to authenticated
    with check (private.owns_car(car_id, true));
create policy service_records_update_own on public.service_records for update to authenticated
    using (private.owns_car(car_id, true)) with check (private.owns_car(car_id, true));
create policy service_records_delete_own on public.service_records for delete to authenticated
    using (private.owns_car(car_id, true));

create policy expenses_select_own on public.expenses for select to authenticated
    using (private.owns_car(car_id));
create policy expenses_insert_own on public.expenses for insert to authenticated
    with check (private.owns_car(car_id, true));
create policy expenses_update_own on public.expenses for update to authenticated
    using (private.owns_car(car_id, true)) with check (private.owns_car(car_id, true));
create policy expenses_delete_own on public.expenses for delete to authenticated
    using (private.owns_car(car_id, true));

create policy documents_select_own on public.documents for select to authenticated
    using (private.owns_car(car_id));

comment on table public.cars is 'Vehicles; trusted server creation, client may edit license_plate only.';
comment on table public.mileage_records is 'Append-only odometer history; client writes require a future RPC.';
comment on table public.service_records is 'Service history; cost_minor is RUB kopecks, null means unknown.';
comment on table public.expenses is 'Independent costs in RUB kopecks; service costs are not duplicated here.';
comment on table public.documents is 'PDF metadata only; Storage lifecycle is implemented separately.';

commit;
