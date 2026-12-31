-- Phase 09A-R42: make BPJS rate-column validation deterministic.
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
      WHERE right(key, 4) = '_pct'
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
