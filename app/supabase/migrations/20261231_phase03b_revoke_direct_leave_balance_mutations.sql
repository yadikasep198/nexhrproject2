-- Phase 03B follow-up: clients must mutate leave balances only through audited RPCs.
-- This migration is intentionally idempotent and contains no data changes.
REVOKE INSERT, UPDATE, DELETE ON TABLE
  public.leave_transactions,
  public.leave_accrual_rules,
  public.leave_accrual_runs,
  public.leave_policy_activation_history,
  public.leave_balances
FROM PUBLIC, anon, authenticated;
