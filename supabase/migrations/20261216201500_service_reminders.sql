begin;

-- Suggested starting points, not measurements of component wear.
-- Method and source schedules: docs/service-reminders.md.
create view public.service_reminder_presets (code, title, action, interval_km, interval_months)
with (security_invoker = true) as values
    ('engine_oil',    'Моторное масло',              'replace', 10000, 12),
    ('oil_filter',    'Масляный фильтр',             'replace', 10000, 12),
    ('air_filter',    'Воздушный фильтр двигателя',  'replace', 25000, 24),
    ('cabin_filter',  'Салонный фильтр',             'replace', 15000, 12),
    ('spark_plugs',   'Свечи зажигания',             'replace', 40000, null),
    ('brake_fluid',   'Тормозная жидкость',          'replace', 35000, 24),
    ('coolant',       'Охлаждающая жидкость',       'replace', 95000, 54),
    ('brake_pads',    'Тормозные колодки',           'inspect', 10000, 12),
    ('brake_discs',   'Тормозные диски',             'inspect', 10000, 12),
    ('battery',       'Аккумулятор',                 'inspect', 10000, 12),
    ('tires',         'Шины',                        'inspect', 10000, 12);
revoke all on public.service_reminder_presets from public, anon, authenticated, service_role;
grant select on public.service_reminder_presets to authenticated;

-- One visit may cover several parts. Each reminder explicitly names the
-- service record that started its current cycle, never a title search.
create unique index service_records_car_id_id_idx on public.service_records(car_id, id);

create table public.service_reminders (
    id uuid primary key default gen_random_uuid(),
    car_id uuid not null references public.cars(id) on delete cascade,
    service_record_id uuid not null,
    preset_code text,
    action text not null default 'replace' check (action in ('replace', 'inspect')),
    title text not null,
    interval_km integer,
    interval_months integer,
    warn_before_km integer,
    warn_before_days integer,
    time_zone text not null default 'Europe/Moscow',
    notifications_enabled boolean not null default true,
    last_notification_key text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint service_reminders_source_fk foreign key (car_id, service_record_id)
        references public.service_records(car_id, id) on delete cascade,
    constraint service_reminders_title_valid check (
        char_length(title) between 1 and 160 and title !~ '[[:cntrl:]]'
    ),
    constraint service_reminders_interval_required check (interval_km is not null or interval_months is not null),
    constraint service_reminders_interval_km_valid check (interval_km > 0),
    constraint service_reminders_months_valid check (interval_months between 1 and 1200),
    constraint service_reminders_km_notice_valid check (
        warn_before_km is null or (interval_km is not null and warn_before_km >= 0 and warn_before_km < interval_km)
    ),
    constraint service_reminders_days_notice_valid check (
        warn_before_days is null or (interval_months is not null and warn_before_days >= 0
            and warn_before_days < interval_months::bigint * 28)
    )
);
create index service_reminders_source_idx on public.service_reminders(car_id, service_record_id);
create unique index service_reminders_title_idx on public.service_reminders(car_id, lower(title));

create function private.validate_service_reminder()
returns trigger language plpgsql security invoker set search_path = ''
as $$
declare
    preset public.service_reminder_presets%rowtype;
begin
    if tg_op = 'INSERT' and new.preset_code is not null then
        select * into preset from public.service_reminder_presets p where p.code = new.preset_code;
        if not found then
            raise sqlstate 'PT400' using message = 'UNKNOWN_REMINDER_PRESET';
        end if;
        -- Snapshot defaults on explicit opt-in. Future catalog changes do not move existing deadlines.
        new.title := coalesce(new.title, preset.title);
        new.action := preset.action;
        if new.interval_km is null and new.interval_months is null then
            new.interval_km := preset.interval_km;
            new.interval_months := preset.interval_months;
        end if;
    end if;
    new.title := btrim(new.title);
    if new.time_zone is null or (new.time_zone <> 'UTC' and (
        position('/' in new.time_zone) = 0 or
        not exists (select 1 from pg_catalog.pg_timezone_names z where z.name = new.time_zone)
    )) then
        raise sqlstate 'PT400' using message = 'INVALID_TIME_ZONE';
    end if;
    return new;
end;
$$;
revoke all on function private.validate_service_reminder() from public, anon, authenticated;

create trigger service_reminders_active_car before insert or update or delete on public.service_reminders
    for each row execute function private.require_active_car();
create trigger service_reminders_validate before insert or update of title, time_zone on public.service_reminders
    for each row execute function private.validate_service_reminder();
create trigger service_reminders_updated_at before update on public.service_reminders
    for each row execute function private.set_updated_at();

revoke all on public.service_reminders from public, anon, authenticated;
grant select, delete on public.service_reminders to authenticated;
grant insert (id, car_id, service_record_id, preset_code, action, title, interval_km, interval_months,
              warn_before_km, warn_before_days, time_zone, notifications_enabled)
    on public.service_reminders to authenticated;
grant update (service_record_id, title, interval_km, interval_months,
              warn_before_km, warn_before_days, time_zone, notifications_enabled)
    on public.service_reminders to authenticated;
grant all on public.service_reminders to service_role;

alter table public.service_reminders enable row level security;
create policy service_reminders_owner on public.service_reminders for all to authenticated
    using (private.owns_car(car_id, true))
    with check (private.owns_car(car_id, true));

-- Read from the live odometer and the actual service entry, including edits.
-- No periodic job or changes to the old mileage RPC are needed to advance dates.
create view public.service_reminder_status with (security_invoker = true) as
with targets as (
    select r.id, r.car_id, r.service_record_id, r.preset_code, r.action, r.title, r.notifications_enabled,
           r.interval_km, r.interval_months, r.time_zone, r.last_notification_key,
           case when r.interval_km is not null
                then coalesce(r.warn_before_km, least(500, r.interval_km / 10)) end as warn_before_km,
           case when r.interval_months is not null
                then coalesce(r.warn_before_days, 7) end as warn_before_days,
           c.current_mileage, s.mileage as service_mileage, s.performed_on,
           (statement_timestamp() at time zone r.time_zone)::date as as_of,
           s.mileage::bigint + r.interval_km as due_mileage,
           case when r.interval_months is not null
                then (s.performed_on + make_interval(months => r.interval_months))::date end as due_on
    from public.service_reminders r
    join public.cars c on c.id = r.car_id
    join public.service_records s on s.car_id = r.car_id and s.id = r.service_record_id
    where c.status = 'active' and c.user_id = (select auth.uid())
      -- A legacy non-calendar date must not break every other car's feed.
      and s.performed_on between date '0001-01-01' and date '9999-12-31'
), remaining as (
    select t.*, due_mileage - current_mileage as remaining_km, due_on - as_of as remaining_days
    from targets t
), levels as (
    select d.*,
           case when remaining_km < 0 then 3 when remaining_km = 0 then 2
                when remaining_km <= warn_before_km then 1 else 0 end as km_level,
           case when remaining_days < 0 then 3 when remaining_days = 0 then 2
                when remaining_days <= warn_before_days then 1 else 0 end as day_level
    from remaining d
), ranked as (
    select l.*, greatest(km_level, day_level) as priority,
           md5(jsonb_build_array(id, service_record_id, due_mileage, due_on)::text) as cycle
    from levels l
), alerts as (
    select x.*, case when notifications_enabled and priority > 0
               then cycle || case when priority = 1 then ':soon' else ':due' end end as notification_key
    from ranked x
)
select id, car_id, service_record_id, preset_code, action, title, interval_km, interval_months, warn_before_km, warn_before_days,
       time_zone, notifications_enabled, current_mileage, service_mileage, performed_on, as_of,
       due_mileage, due_on, remaining_km, remaining_days, priority,
       -- Floor before clamping: a positive remainder must never show 100%.
       least(100, greatest(0,
           (current_mileage::bigint - service_mileage) * 100 / interval_km,
           (as_of - performed_on)::bigint * 100 / (due_on - performed_on)
       ))::integer as interval_used_percent,
       case priority when 3 then 'overdue' when 2 then 'due' when 1 then 'soon' else 'ok' end as status,
       case when priority = 0 then null when km_level = day_level then 'both'
            when km_level > day_level then 'mileage' else 'date' end as reason,
       notification_key,
       (notification_key is not null and last_notification_key is distinct from notification_key
           and last_notification_key is distinct from (cycle || ':due')) as notification_pending
from alerts;

revoke all on public.service_reminder_status from public, anon, authenticated, service_role;
grant select on public.service_reminder_status to authenticated;

-- Only an actual display is acknowledged. Reading the garage is side-effect free.
-- The key covers the cycle and phase, not today's mileage or the number of days left.
create function public.ack_service_notification(reminder_id uuid, notification_key text)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    caller uuid := auth.uid();
    expected_key text;
    pending boolean;
begin
    if caller is null then
        raise sqlstate 'PT401' using message = 'UNAUTHORIZED';
    end if;
    if reminder_id is null or notification_key is null or notification_key !~ '^[0-9a-f]{32}:(soon|due)$' then
        raise sqlstate 'PT400' using message = 'VALIDATION_ERROR';
    end if;
    perform 1 from public.service_reminders r join public.cars c on c.id = r.car_id
    where r.id = reminder_id and c.user_id = caller and c.status = 'active'
    for update of r;
    if not found then
        raise sqlstate 'PT404' using message = 'NOT_FOUND';
    end if;

    select v.notification_key, v.notification_pending into expected_key, pending
    from public.service_reminder_status v where v.id = reminder_id;
    if not found or expected_key is distinct from notification_key then
        raise sqlstate 'PT409' using message = 'REMINDER_CHANGED';
    end if;
    if pending then
        update public.service_reminders set last_notification_key = expected_key where id = reminder_id;
    end if;
    return jsonb_build_object('acknowledged', true);
end;
$$;
revoke all on function public.ack_service_notification(uuid, text) from public, anon, authenticated, service_role;
grant execute on function public.ack_service_notification(uuid, text) to authenticated;

comment on view public.service_reminder_status is 'Live per-part deadlines for owned active cars. Acknowledgements never hide the status.';
comment on column public.service_reminders.last_notification_key is 'Server-only receipt for the last displayed phase of a service cycle.';
commit;
