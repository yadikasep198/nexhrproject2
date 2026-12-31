-- Phase 09A-R58: bind immutable payroll input snapshots to exact verified statutory and component rule versions.
-- Approval revalidates the binding; snapshot INSERT validates it at creation through the existing RPC.
CREATE OR REPLACE FUNCTION public.guard_payroll_run_production_rules()
RETURNS trigger
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path TO 'pg_catalog', 'public', 'pg_temp'
AS $function$
DECLARE
  v_period_start date;
  v_period_end date;
  v_bpjs_valid boolean;
  v_tax_valid boolean;
  v_snapshot record;
  v_component_count integer;
  v_verified_component_count integer;
BEGIN
  IF NEW.status = 'LOCKED' AND OLD.status = 'PENDING_APPROVAL' THEN
    IF length(btrim(NEW.engine_version)) = 0
       OR length(btrim(NEW.formula_version)) = 0
       OR length(btrim(NEW.bpjs_rule_version)) = 0
       OR length(btrim(NEW.tax_rule_version)) = 0 THEN
      RAISE EXCEPTION 'Payroll approval blocked: engine, formula, BPJS, and PPh 21 versions must be specified.';
    END IF;

    SELECT start_date, end_date INTO v_period_start, v_period_end
    FROM public.payroll_periods
    WHERE id = NEW.period_id AND tenant_id = NEW.tenant_id;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Payroll approval blocked: payroll period does not belong to the run tenant.';
    END IF;

    SELECT EXISTS (
      SELECT 1 FROM public.bpjs_rule_versions r
      WHERE r.version = NEW.bpjs_rule_version
        AND r.is_verified_for_production = true
        AND r.verified_date IS NOT NULL AND r.verified_date <= CURRENT_DATE
        AND r.effective_date <= v_period_start
        AND (r.end_date IS NULL OR r.end_date >= v_period_end)
    ) INTO v_bpjs_valid;
    IF NOT v_bpjs_valid THEN
      RAISE EXCEPTION 'Payroll approval blocked: BPJS rule version is missing, unverified, or not effective for the full payroll period.';
    END IF;

    SELECT EXISTS (
      SELECT 1 FROM public.tax_rule_versions r
      WHERE r.version = NEW.tax_rule_version
        AND r.is_verified_for_production = true
        AND r.verified_date IS NOT NULL AND r.verified_date <= CURRENT_DATE
        AND r.effective_date <= v_period_start
        AND (r.end_date IS NULL OR r.end_date >= v_period_end)
    ) INTO v_tax_valid;
    IF NOT v_tax_valid THEN
      RAISE EXCEPTION 'Payroll approval blocked: PPh 21 rule version is missing, unverified, or not effective for the full payroll period.';
    END IF;

    FOR v_snapshot IN
      SELECT s.input_payload
      FROM public.payroll_input_snapshots s
      WHERE s.tenant_id = NEW.tenant_id
        AND s.run_id = NEW.id
        AND s.period_id = NEW.period_id
    LOOP
      IF v_snapshot.input_payload ->> 'engine_version' IS DISTINCT FROM NEW.engine_version
         OR v_snapshot.input_payload ->> 'formula_version' IS DISTINCT FROM NEW.formula_version
         OR v_snapshot.input_payload ->> 'bpjs_rule_version' IS DISTINCT FROM NEW.bpjs_rule_version
         OR v_snapshot.input_payload ->> 'tax_rule_version' IS DISTINCT FROM NEW.tax_rule_version THEN
        RAISE EXCEPTION 'Payroll approval blocked: snapshot engine, formula, BPJS, or PPh 21 version is not bound to the payroll run.';
      END IF;

      IF jsonb_typeof(v_snapshot.input_payload -> 'component_version_ids') IS DISTINCT FROM 'array' THEN
        RAISE EXCEPTION 'Payroll approval blocked: snapshot component_version_ids must be a JSON array.';
      END IF;
      IF jsonb_array_length(v_snapshot.input_payload -> 'component_version_ids') = 0 THEN
        RAISE EXCEPTION 'Payroll approval blocked: snapshot must identify the exact component_version_ids used.';
      END IF;

      IF EXISTS (
        SELECT 1
        FROM jsonb_array_elements_text(v_snapshot.input_payload -> 'component_version_ids') AS item(value)
        WHERE item.value !~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
      ) THEN
        RAISE EXCEPTION 'Payroll approval blocked: snapshot contains an invalid component version identifier.';
      END IF;

      SELECT count(DISTINCT item.value)::integer
      INTO v_component_count
      FROM jsonb_array_elements_text(v_snapshot.input_payload -> 'component_version_ids') AS item(value);

      SELECT count(DISTINCT cv.id)::integer
      INTO v_verified_component_count
      FROM public.payroll_component_versions cv
      WHERE cv.tenant_id = NEW.tenant_id
        AND cv.id IN (
          SELECT item.value::uuid
          FROM jsonb_array_elements_text(v_snapshot.input_payload -> 'component_version_ids') AS item(value)
        )
        AND cv.is_verified_for_production = true
        AND cv.effective_date <= v_period_start
        AND (cv.end_date IS NULL OR cv.end_date >= v_period_end);

      IF v_component_count <> v_verified_component_count THEN
        RAISE EXCEPTION 'Payroll approval blocked: one or more component versions are missing, cross-tenant, unverified, or not effective for the full payroll period.';
      END IF;
    END LOOP;
  END IF;
  RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS trg_guard_payroll_run_production_rules ON public.payroll_runs;
CREATE TRIGGER trg_guard_payroll_run_production_rules
BEFORE UPDATE OF status ON public.payroll_runs
FOR EACH ROW EXECUTE FUNCTION public.guard_payroll_run_production_rules();

REVOKE ALL ON FUNCTION public.guard_payroll_run_production_rules() FROM PUBLIC, anon, authenticated;
