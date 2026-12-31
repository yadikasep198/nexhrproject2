-- Phase 09A-R37: reject negative payroll aggregate amounts at the database boundary.
DO $migration$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='public.payroll_runs'::regclass AND conname='payroll_runs_amounts_nonnegative') THEN
    ALTER TABLE public.payroll_runs ADD CONSTRAINT payroll_runs_amounts_nonnegative CHECK (
      total_gross >= 0 AND total_deductions >= 0 AND total_net >= 0
      AND total_bpjs_employer >= 0 AND total_bpjs_employee >= 0 AND total_pph21 >= 0
    ) NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='public.payroll_run_items'::regclass AND conname='payroll_run_items_amounts_nonnegative') THEN
    ALTER TABLE public.payroll_run_items ADD CONSTRAINT payroll_run_items_amounts_nonnegative CHECK (
      gross_earnings >= 0 AND total_deductions >= 0 AND net_salary >= 0
      AND overtime_pay >= 0 AND bpjs_employee >= 0 AND bpjs_employer >= 0
      AND pph21_amount >= 0 AND reimbursement_total >= 0
    ) NOT VALID;
  END IF;
END
$migration$;
ALTER TABLE public.payroll_runs VALIDATE CONSTRAINT payroll_runs_amounts_nonnegative;
ALTER TABLE public.payroll_run_items VALIDATE CONSTRAINT payroll_run_items_amounts_nonnegative;
