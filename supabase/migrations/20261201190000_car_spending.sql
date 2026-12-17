begin;

create function public.get_car_spending(car_id uuid, date_from date default null, date_to date default null)
returns jsonb
language plpgsql stable security invoker
set search_path = ''
as $$
declare
    requested_car alias for $1;
    service_total numeric;
    expense_total numeric;
    unpriced_services bigint;
begin
    if requested_car is null or not isfinite(date_from) or not isfinite(date_to) or date_from > date_to then
        raise sqlstate 'PT400' using message = 'VALIDATION_ERROR';
    end if;
    if not exists (select 1 from public.cars c where c.id = requested_car) then
        raise sqlstate 'PT404' using message = 'NOT_FOUND';
    end if;

    select coalesce(sum(h.amount_minor) filter (where h.event_type = 'service'), 0),
           coalesce(sum(h.amount_minor) filter (where h.event_type = 'expense'), 0),
           count(*) filter (where h.event_type = 'service' and h.amount_minor is null)
      into service_total, expense_total, unpriced_services
      from public.car_history h
     where h.car_id = requested_car
       and h.event_type in ('service', 'expense')
       and (date_from is null or h.event_date >= date_from)
       and (date_to is null or h.event_date <= date_to);

    -- Multiple bigint amounts can sum beyond int64. Keep kopecks exact on the wire.
    return jsonb_build_object(
        'service_minor', service_total::text,
        'expense_minor', expense_total::text,
        'total_minor', (service_total + expense_total)::text,
        'unpriced_services', unpriced_services,
        'currency', 'RUB'
    );
end;
$$;

revoke all on function public.get_car_spending(uuid, date, date) from public, anon, authenticated, service_role;
grant execute on function public.get_car_spending(uuid, date, date) to authenticated;

commit;
