-- Phase 09A-R45: fail closed when payroll approval references unverified or out-of-period statutory rules.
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
  END IF;
  RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS trg_guard_payroll_run_production_rules ON public.payroll_runs;
CREATE TRIGGER trg_guard_payroll_run_production_rules
BEFORE UPDATE OF status ON public.payroll_runs
FOR EACH ROW EXECUTE FUNCTION public.guard_payroll_run_production_rules();
REVOKE ALL ON FUNCTION public.guard_payroll_run_production_rules() FROM PUBLIC, anon, authenticated;
