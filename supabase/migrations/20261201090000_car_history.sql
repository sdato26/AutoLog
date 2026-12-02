begin;

create view public.car_history (
    car_id, event_type, id, event_date, mileage, title, description, category, amount_minor, currency
) with (security_invoker = true) as
    select car_id, 'mileage'::text, id, recorded_on, mileage,
           null::text, null::text, null::text, null::bigint, null::text
    from public.mileage_records
    union all
    select car_id, 'service', id, performed_on, mileage,
           title, description, null, cost_minor, currency
    from public.service_records
    union all
    select car_id, 'expense', id, spent_on, mileage,
           null, description, category, amount_minor, currency
    from public.expenses;

revoke all on public.car_history from public, anon, authenticated;
grant select on public.car_history to authenticated;

comment on view public.car_history is
    'Read-only vehicle history. The caller sees the underlying records allowed by their RLS policies.';

commit;
