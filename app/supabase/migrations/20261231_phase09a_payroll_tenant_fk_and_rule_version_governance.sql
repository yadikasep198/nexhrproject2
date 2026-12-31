-- Phase 09A-R41: tenant-bound payroll foreign keys and governed rule versions.
CREATE UNIQUE INDEX IF NOT EXISTS uq_employees_tenant_id_id ON public.employees(tenant_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_payroll_periods_tenant_id_id ON public.payroll_periods(tenant_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_payroll_runs_tenant_id_id ON public.payroll_runs(tenant_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_payroll_run_items_tenant_id_id ON public.payroll_run_items(tenant_id, id);

DO $constraints$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='salary_profiles_employee_tenant_fk') THEN
    ALTER TABLE public.salary_profiles ADD CONSTRAINT salary_profiles_employee_tenant_fk FOREIGN KEY (tenant_id, employee_id) REFERENCES public.employees(tenant_id, id) ON DELETE RESTRICT NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='tax_profiles_employee_tenant_fk') THEN
    ALTER TABLE public.tax_profiles ADD CONSTRAINT tax_profiles_employee_tenant_fk FOREIGN KEY (tenant_id, employee_id) REFERENCES public.employees(tenant_id, id) ON DELETE RESTRICT NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='bpjs_profiles_employee_tenant_fk') THEN
    ALTER TABLE public.bpjs_profiles ADD CONSTRAINT bpjs_profiles_employee_tenant_fk FOREIGN KEY (tenant_id, employee_id) REFERENCES public.employees(tenant_id, id) ON DELETE RESTRICT NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='payroll_runs_period_tenant_fk') THEN
    ALTER TABLE public.payroll_runs ADD CONSTRAINT payroll_runs_period_tenant_fk FOREIGN KEY (tenant_id, period_id) REFERENCES public.payroll_periods(tenant_id, id) ON DELETE RESTRICT NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='payroll_run_items_run_tenant_fk') THEN
    ALTER TABLE public.payroll_run_items ADD CONSTRAINT payroll_run_items_run_tenant_fk FOREIGN KEY (tenant_id, run_id) REFERENCES public.payroll_runs(tenant_id, id) ON DELETE CASCADE NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='payroll_run_items_employee_tenant_fk') THEN
    ALTER TABLE public.payroll_run_items ADD CONSTRAINT payroll_run_items_employee_tenant_fk FOREIGN KEY (tenant_id, employee_id) REFERENCES public.employees(tenant_id, id) ON DELETE RESTRICT NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='payroll_input_snapshots_run_tenant_fk') THEN
    ALTER TABLE public.payroll_input_snapshots ADD CONSTRAINT payroll_input_snapshots_run_tenant_fk FOREIGN KEY (tenant_id, run_id) REFERENCES public.payroll_runs(tenant_id, id) ON DELETE RESTRICT NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='payroll_input_snapshots_period_tenant_fk') THEN
    ALTER TABLE public.payroll_input_snapshots ADD CONSTRAINT payroll_input_snapshots_period_tenant_fk FOREIGN KEY (tenant_id, period_id) REFERENCES public.payroll_periods(tenant_id, id) ON DELETE RESTRICT NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='payroll_input_snapshots_employee_tenant_fk') THEN
    ALTER TABLE public.payroll_input_snapshots ADD CONSTRAINT payroll_input_snapshots_employee_tenant_fk FOREIGN KEY (tenant_id, employee_id) REFERENCES public.employees(tenant_id, id) ON DELETE RESTRICT NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='payroll_calculation_details_item_tenant_fk') THEN
    ALTER TABLE public.payroll_calculation_details ADD CONSTRAINT payroll_calculation_details_item_tenant_fk FOREIGN KEY (tenant_id, run_item_id) REFERENCES public.payroll_run_items(tenant_id, id) ON DELETE CASCADE NOT VALID;
  END IF;
END
$constraints$;

ALTER TABLE public.salary_profiles VALIDATE CONSTRAINT salary_profiles_employee_tenant_fk;
ALTER TABLE public.tax_profiles VALIDATE CONSTRAINT tax_profiles_employee_tenant_fk;
ALTER TABLE public.bpjs_profiles VALIDATE CONSTRAINT bpjs_profiles_employee_tenant_fk;
ALTER TABLE public.payroll_runs VALIDATE CONSTRAINT payroll_runs_period_tenant_fk;
ALTER TABLE public.payroll_run_items VALIDATE CONSTRAINT payroll_run_items_run_tenant_fk;
ALTER TABLE public.payroll_run_items VALIDATE CONSTRAINT payroll_run_items_employee_tenant_fk;
ALTER TABLE public.payroll_input_snapshots VALIDATE CONSTRAINT payroll_input_snapshots_run_tenant_fk;
ALTER TABLE public.payroll_input_snapshots VALIDATE CONSTRAINT payroll_input_snapshots_period_tenant_fk;
ALTER TABLE public.payroll_input_snapshots VALIDATE CONSTRAINT payroll_input_snapshots_employee_tenant_fk;
ALTER TABLE public.payroll_calculation_details VALIDATE CONSTRAINT payroll_calculation_details_item_tenant_fk;

CREATE OR REPLACE FUNCTION public.guard_payroll_rule_version()
RETURNS trigger
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path TO 'pg_catalog', 'public', 'pg_temp'
AS $function$
DECLARE
  v_overlap boolean;
  v_key text;
  v_value text;
BEGIN
  IF TG_OP = 'DELETE' THEN
    IF OLD.is_verified_for_production THEN
      RAISE EXCEPTION 'Verified payroll rule versions are immutable; publish a new version.';
    END IF;
    RETURN OLD;
  END IF;
  IF TG_OP = 'UPDATE' AND OLD.is_verified_for_production THEN
    RAISE EXCEPTION 'Verified payroll rule versions are immutable; publish a new version.';
  END IF;
  IF length(btrim(NEW.version)) = 0 OR length(btrim(NEW.source_regulation)) = 0 THEN
    RAISE EXCEPTION 'Payroll rule version and source regulation are required.';
  END IF;
  IF NEW.end_date IS NOT NULL AND NEW.end_date < NEW.effective_date THEN
    RAISE EXCEPTION 'Rule end_date cannot precede effective_date.';
  END IF;
  IF NEW.is_verified_for_production AND NEW.verified_date IS NULL THEN
    RAISE EXCEPTION 'Production verification date is required for verified rules.';
  END IF;

  IF TG_TABLE_NAME = 'bpjs_rule_versions' THEN
    FOR v_key, v_value IN
      SELECT key, value FROM jsonb_each_text(to_jsonb(NEW))
      WHERE key LIKE '%\_pct' ESCAPE '\\'
    LOOP
      IF v_value::numeric < 0 OR v_value::numeric > 100 THEN
        RAISE EXCEPTION 'BPJS percentage % must be between 0 and 100.', v_key;
      END IF;
    END LOOP;
    IF NEW.kes_salary_cap < 0 OR NEW.jp_salary_cap < 0 OR NEW.jkp_info_cap < 0 THEN
      RAISE EXCEPTION 'BPJS salary caps cannot be negative.';
    END IF;
  ELSE
    IF jsonb_typeof(NEW.bracket_payload) NOT IN ('array', 'object')
       OR NEW.bracket_payload = '{}'::jsonb OR NEW.bracket_payload = '[]'::jsonb THEN
      RAISE EXCEPTION 'PPh 21 bracket_payload must be a non-empty JSON array or object.';
    END IF;
  END IF;

  PERFORM pg_advisory_xact_lock(hashtext(TG_TABLE_NAME), 91357);
  EXECUTE format(
    'SELECT EXISTS (SELECT 1 FROM public.%I r
      WHERE r.id IS DISTINCT FROM $1
        AND $2 <= COALESCE(r.end_date, ''infinity''::date)
        AND r.effective_date <= COALESCE($3, ''infinity''::date))',
    TG_TABLE_NAME
  ) INTO v_overlap USING NEW.id, NEW.effective_date, NEW.end_date;
  IF v_overlap THEN
    RAISE EXCEPTION 'Payroll rule effective dates overlap an existing version in %.', TG_TABLE_NAME;
  END IF;
  RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS trg_guard_bpjs_rule_version ON public.bpjs_rule_versions;
CREATE TRIGGER trg_guard_bpjs_rule_version BEFORE INSERT OR UPDATE OR DELETE ON public.bpjs_rule_versions FOR EACH ROW EXECUTE FUNCTION public.guard_payroll_rule_version();
DROP TRIGGER IF EXISTS trg_guard_tax_rule_version ON public.tax_rule_versions;
CREATE TRIGGER trg_guard_tax_rule_version BEFORE INSERT OR UPDATE OR DELETE ON public.tax_rule_versions FOR EACH ROW EXECUTE FUNCTION public.guard_payroll_rule_version();

DO $checks$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='bpjs_profile_jkk_rate_range') THEN
    ALTER TABLE public.bpjs_profiles ADD CONSTRAINT bpjs_profile_jkk_rate_range CHECK (jkk_rate_pct BETWEEN 0 AND 100) NOT VALID;
  END IF;
END
$checks$;
ALTER TABLE public.bpjs_profiles VALIDATE CONSTRAINT bpjs_profile_jkk_rate_range;

ALTER TABLE public.salary_profiles FORCE ROW LEVEL SECURITY;
ALTER TABLE public.tax_profiles FORCE ROW LEVEL SECURITY;
ALTER TABLE public.bpjs_profiles FORCE ROW LEVEL SECURITY;
ALTER TABLE public.salary_components FORCE ROW LEVEL SECURITY;
ALTER TABLE public.bpjs_rule_versions FORCE ROW LEVEL SECURITY;
ALTER TABLE public.tax_rule_versions FORCE ROW LEVEL SECURITY;
