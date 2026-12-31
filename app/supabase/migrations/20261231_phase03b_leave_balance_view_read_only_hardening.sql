-- Phase 03B read-only view hardening.
-- leave_balances is an aggregate security-invoker view and must never expose
-- direct client write privileges; all balance mutations use audited RPCs.
REVOKE INSERT, UPDATE, DELETE ON TABLE public.leave_balances
  FROM PUBLIC, anon, authenticated;
