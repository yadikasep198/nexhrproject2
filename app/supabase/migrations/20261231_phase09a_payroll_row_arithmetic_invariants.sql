-- Phase 09A-R39: enforce arithmetic invariants at the payroll row boundary.
DO $migration$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='public.payroll_calculation_details'::regclass AND conname='payroll_calculation_details_amount_nonnegative') THEN
    ALTER TABLE public.payroll_calculation_details ADD CONSTRAINT payroll_calculation_details_amount_nonnegative CHECK (amount >= 0) NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='public.payroll_run_items'::regclass AND conname='payroll_run_items_net_reconciles') THEN
    ALTER TABLE public.payroll_run_items ADD CONSTRAINT payroll_run_items_net_reconciles CHECK (net_salary = gross_earnings - total_deductions) NOT VALID;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='public.payroll_runs'::regclass AND conname='payroll_runs_net_reconciles') THEN
    ALTER TABLE public.payroll_runs ADD CONSTRAINT payroll_runs_net_reconciles CHECK (total_net = total_gross - total_deductions) NOT VALID;
  END IF;
END
$migration$;
ALTER TABLE public.payroll_calculation_details VALIDATE CONSTRAINT payroll_calculation_details_amount_nonnegative;
ALTER TABLE public.payroll_run_items VALIDATE CONSTRAINT payroll_run_items_net_reconciles;
ALTER TABLE public.payroll_runs VALIDATE CONSTRAINT payroll_runs_net_reconciles;
