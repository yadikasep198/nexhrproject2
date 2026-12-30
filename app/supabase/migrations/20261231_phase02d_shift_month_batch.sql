create or replace function public.rpc_resolve_assigned_shifts_for_month(
  p_tenant_id uuid,
  p_year integer,
  p_month integer
) returns jsonb
language plpgsql
security invoker
set search_path = pg_catalog, public, auth, extensions, pg_temp
as $$
declare
  v_start date;
  v_end date;
  v_rows jsonb;
begin
  if p_year < 2000 or p_year > 2100 or p_month < 1 or p_month > 12 then
    raise exception 'Periode kalender tidak valid.';
  end if;

  v_start := make_date(p_year, p_month, 1);
  v_end := (v_start + interval '1 month - 1 day')::date;

  select coalesce(
    jsonb_agg(
      public.rpc_resolve_assigned_shift(p_tenant_id, null, d.work_date::date)
      || jsonb_build_object('work_date', d.work_date::date)
      order by d.work_date
    ),
    '[]'::jsonb
  )
  into v_rows
  from generate_series(v_start::timestamp, v_end::timestamp, interval '1 day') as d(work_date);

  return jsonb_build_object('assignments', v_rows);
end;
$$;

revoke all on function public.rpc_resolve_assigned_shifts_for_month(uuid, integer, integer) from public, anon;
grant execute on function public.rpc_resolve_assigned_shifts_for_month(uuid, integer, integer) to authenticated;