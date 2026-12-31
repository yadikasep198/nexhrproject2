-- Phase 09A-R44: prevent direct RPC invocation of an internal payroll trigger function.
REVOKE ALL ON FUNCTION public.guard_payroll_rule_version() FROM PUBLIC, anon, authenticated;
