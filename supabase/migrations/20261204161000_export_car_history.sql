begin;

create function public.export_car_history(car_id uuid, date_from date default null, date_to date default null)
returns text
language plpgsql stable security invoker
set search_path = ''
as $$
declare
    requested_car alias for $1;
    row_count integer;
    rows_csv text;
    header constant text := 'date;type;mileage_km;title;description;category;amount;currency';
begin
    if auth.uid() is null or coalesce(auth.jwt()->>'is_anonymous', 'false') = 'true' then
        raise sqlstate 'PT401' using message = 'UNAUTHORIZED';
    end if;
    if requested_car is null or not isfinite(date_from) or not isfinite(date_to) or date_from > date_to then
        raise sqlstate 'PT400' using message = 'VALIDATION_ERROR';
    end if;
    if not exists (select 1 from public.cars c where c.id = requested_car and c.user_id = auth.uid()) then
        raise sqlstate 'PT404' using message = 'NOT_FOUND';
    end if;

    -- One snapshot and one scalar result: PostgREST's row cap cannot truncate the file.
    select count(*), string_agg(
        concat_ws(';',
            to_char(h.event_date, 'YYYY-MM-DD'), h.event_type, coalesce(h.mileage::text, ''),
            escaped.title, escaped.description, coalesce(h.category, ''),
            case when h.amount_minor is null then ''
                 else (h.amount_minor / 100)::text || ',' || lpad((h.amount_minor % 100)::text, 2, '0') end,
            coalesce(h.currency, '')
        ),
        E'\r\n' order by h.event_date desc, h.event_type asc, h.id desc
    )
    into row_count, rows_csv
    from (
        select j.*
        from public.car_history j
        where j.car_id = requested_car
          and (date_from is null or j.event_date >= date_from)
          and (date_to is null or j.event_date <= date_to)
        order by j.event_date desc, j.event_type asc, j.id desc
        limit 20001
    ) h
    cross join lateral (
        select
            case when h.title is null then '' else '"' ||
                replace((case when h.title ~ '^[[:space:][:cntrl:] ]*[=+@＋＝＠－-]'
                              or left(h.title, 1) in (E'\t', E'\r', E'\n') then chr(39) else '' end) || h.title, '"', '""') || '"' end as title,
            case when h.description is null then '' else '"' ||
                replace((case when h.description ~ '^[[:space:][:cntrl:] ]*[=+@＋＝＠－-]'
                              or left(h.description, 1) in (E'\t', E'\r', E'\n') then chr(39) else '' end) || h.description, '"', '""') || '"' end as description
    ) escaped;

    if row_count > 20000 or octet_length(rows_csv) > 4000000 then
        raise sqlstate 'PT413' using message = 'EXPORT_TOO_LARGE';
    end if;
    return chr(65279) || header || E'\r\n' || coalesce(rows_csv || E'\r\n', '');
end;
$$;

revoke all on function public.export_car_history(uuid, date, date) from public, anon, authenticated, service_role;
grant execute on function public.export_car_history(uuid, date, date) to authenticated;

commit;
