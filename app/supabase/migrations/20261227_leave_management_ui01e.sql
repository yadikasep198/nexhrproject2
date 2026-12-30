-- NEXHR PHASE UI-01E — LEAVE & PERMISSION MANAGEMENT SCHEMA (SUPABASE POSTGRES)
-- Multi-tenant UUID isolation, immutable balance ledger, atomic reservation RPC, private storage & RLS.
-- NOTE: Review legal baseline against UU 13/2003 jo. UU 6/2023 & company regulations before production go-live.

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

CREATE TABLE IF NOT EXISTS public.leave_types (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  description TEXT NOT NULL DEFAULT '',
  unit TEXT NOT NULL CHECK (unit IN ('DAY', 'HOUR')) DEFAULT 'DAY',
  accent_color_key TEXT NOT NULL DEFAULT 'emerald',
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  uses_balance BOOLEAN NOT NULL DEFAULT TRUE,
  allow_half_day BOOLEAN NOT NULL DEFAULT FALSE,
  allow_hourly BOOLEAN NOT NULL DEFAULT FALSE,
  requires_attachment BOOLEAN NOT NULL DEFAULT FALSE,
  attachment_required_after_days INT,
  show_in_summary_grid BOOLEAN NOT NULL DEFAULT TRUE,
  sort_order INT NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE TABLE IF NOT EXISTS public.leave_policies (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  leave_type_id UUID NOT NULL REFERENCES public.leave_types(id) ON DELETE RESTRICT,
  version INT NOT NULL DEFAULT 1,
  source_tier TEXT NOT NULL CHECK (source_tier IN ('STATUTORY_MINIMUM', 'COMPANY_POLICY', 'EMPLOYMENT_CONTRACT', 'TENANT_OVERRIDE')),
  source_reference TEXT NOT NULL,
  effective_from DATE NOT NULL,
  effective_to DATE,
  min_tenure_months INT NOT NULL DEFAULT 0,
  max_consecutive_days INT,
  min_notice_days INT NOT NULL DEFAULT 0,
  allow_negative_balance BOOLEAN NOT NULL DEFAULT FALSE,
  reserve_on_submit BOOLEAN NOT NULL DEFAULT TRUE,
  allow_team_absence_summary BOOLEAN NOT NULL DEFAULT FALSE,
  max_attachment_bytes BIGINT NOT NULL DEFAULT 5242880,
  allowed_attachment_extensions TEXT[] NOT NULL DEFAULT ARRAY['pdf','jpg','jpeg','png'],
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, leave_type_id, version)
);

CREATE TABLE IF NOT EXISTS public.leave_accrual_rules (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  leave_policy_id UUID NOT NULL REFERENCES public.leave_policies(id) ON DELETE CASCADE,
  frequency_label TEXT NOT NULL,
  amount_per_cycle NUMERIC(8,2) NOT NULL CHECK (amount_per_cycle >= 0),
  max_balance_cap NUMERIC(8,2),
  prorate_on_join BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE IF NOT EXISTS public.holiday_calendars (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID, -- NULL for national holidays shared across tenants
  holiday_date DATE NOT NULL,
  name TEXT NOT NULL,
  is_national BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.leave_requests (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  request_number TEXT NOT NULL,
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL,
  leave_type_id UUID NOT NULL REFERENCES public.leave_types(id) ON DELETE RESTRICT,
  unit TEXT NOT NULL CHECK (unit IN ('DAY', 'HOUR')) DEFAULT 'DAY',
  start_date DATE NOT NULL,
  end_date DATE NOT NULL,
  half_day_period TEXT NOT NULL CHECK (half_day_period IN ('FULL_DAY', 'MORNING', 'AFTERNOON')) DEFAULT 'FULL_DAY',
  start_time TIME,
  end_time TIME,
  duration_units NUMERIC(8,2) NOT NULL CHECK (duration_units > 0),
  working_days_count INT NOT NULL CHECK (working_days_count >= 0),
  reason TEXT NOT NULL,
  additional_note TEXT NOT NULL DEFAULT '',
  delegate_name TEXT NOT NULL DEFAULT '',
  status TEXT NOT NULL CHECK (status IN ('DRAFT','PENDING','APPROVED','REJECTED','CANCELLED','NEEDS_REVISION','AWAITING_DOCUMENT')),
  decision_note TEXT,
  idempotency_key TEXT NOT NULL,
  submitted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (end_date >= start_date),
  UNIQUE (tenant_id, idempotency_key),
  UNIQUE (tenant_id, request_number)
);

CREATE TABLE IF NOT EXISTS public.leave_request_attachments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  leave_request_id UUID NOT NULL REFERENCES public.leave_requests(id) ON DELETE RESTRICT,
  file_name TEXT NOT NULL,
  extension TEXT NOT NULL,
  size_bytes BIGINT NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 10485760),
  storage_path TEXT NOT NULL, -- private bucket path: leave-attachments/{tenant_id}/{employee_id}/{request_id}/...
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Immutable balance ledger (no UPDATE/DELETE allowed for client roles)
CREATE TABLE IF NOT EXISTS public.leave_transactions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL,
  leave_type_id UUID NOT NULL REFERENCES public.leave_types(id) ON DELETE RESTRICT,
  transaction_type TEXT NOT NULL CHECK (transaction_type IN (
    'OPENING_BALANCE','ACCRUAL','USAGE','REVERSAL','CARRY_OVER','ADJUSTMENT','EXPIRATION','RESERVATION','RESERVATION_RELEASE'
  )),
  quantity NUMERIC(8,2) NOT NULL,
  effective_date DATE NOT NULL,
  reference_id UUID,
  created_by UUID NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  reason TEXT NOT NULL,
  source TEXT NOT NULL,
  is_expired BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS public.leave_calendar_entries (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL,
  entry_date DATE NOT NULL,
  kind TEXT NOT NULL,
  title TEXT NOT NULL,
  subtitle TEXT,
  reference_request_id UUID REFERENCES public.leave_requests(id) ON DELETE SET NULL
);

-- Derived read-only balance view
CREATE OR REPLACE VIEW public.leave_balances
WITH (security_invoker = true) AS
SELECT
  tenant_id,
  employee_id,
  leave_type_id,
  COALESCE(SUM(CASE WHEN transaction_type IN ('OPENING_BALANCE','ACCRUAL','CARRY_OVER') THEN quantity
                    WHEN transaction_type = 'ADJUSTMENT' AND quantity >= 0 THEN quantity ELSE 0 END), 0) AS total_quota,
  COALESCE(SUM(CASE WHEN transaction_type = 'USAGE' THEN ABS(quantity)
                    WHEN transaction_type = 'REVERSAL' THEN -ABS(quantity)
                    WHEN transaction_type = 'ADJUSTMENT' AND quantity < 0 THEN ABS(quantity) ELSE 0 END), 0) AS permanent_used,
  GREATEST(0, COALESCE(SUM(CASE WHEN transaction_type = 'RESERVATION' THEN ABS(quantity)
                                WHEN transaction_type = 'RESERVATION_RELEASE' THEN -ABS(quantity) ELSE 0 END), 0)) AS pending_reserved,
  COALESCE(SUM(CASE WHEN transaction_type = 'EXPIRATION' THEN ABS(quantity) ELSE 0 END), 0) AS expired_units
FROM public.leave_transactions
WHERE is_expired = FALSE
GROUP BY tenant_id, employee_id, leave_type_id;

-- Indexes for multi-tenant query performance
CREATE INDEX IF NOT EXISTS idx_leave_requests_tenant_emp_dates ON public.leave_requests (tenant_id, employee_id, start_date DESC);
CREATE INDEX IF NOT EXISTS idx_leave_requests_tenant_status ON public.leave_requests (tenant_id, status);
CREATE INDEX IF NOT EXISTS idx_leave_tx_tenant_emp_type ON public.leave_transactions (tenant_id, employee_id, leave_type_id, effective_date);
CREATE INDEX IF NOT EXISTS idx_holidays_date ON public.holiday_calendars (tenant_id, holiday_date);

-- Row Level Security (strict multi-tenant isolation)
ALTER TABLE public.leave_types ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.leave_policies ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.leave_accrual_rules ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.leave_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.leave_request_attachments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.leave_transactions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.leave_calendar_entries ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.holiday_calendars ENABLE ROW LEVEL SECURITY;

-- Employees read only their own tenant's active leave types, policies & accrual rules
DROP POLICY IF EXISTS leave_types_select_tenant ON public.leave_types;
CREATE POLICY leave_types_select_tenant ON public.leave_types
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid AND is_active = TRUE);

DROP POLICY IF EXISTS leave_policies_select_tenant ON public.leave_policies;
CREATE POLICY leave_policies_select_tenant ON public.leave_policies
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS leave_accrual_rules_select_tenant ON public.leave_accrual_rules;
CREATE POLICY leave_accrual_rules_select_tenant ON public.leave_accrual_rules
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

-- Employees read only their own requests; managers/HR require server-checked scope claim or membership join
DROP POLICY IF EXISTS leave_requests_select_own ON public.leave_requests;
CREATE POLICY leave_requests_select_own ON public.leave_requests
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id = auth.uid()
  );

-- Direct client INSERT/UPDATE/DELETE blocked on leave_transactions & approved requests;
-- use SECURITY DEFINER RPC (`rpc_submit_leave_request`, `rpc_cancel_leave_request`) with row locking.
DROP POLICY IF EXISTS leave_transactions_select_own ON public.leave_transactions;
CREATE POLICY leave_transactions_select_own ON public.leave_transactions
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id = auth.uid()
  );

DROP POLICY IF EXISTS leave_attachments_select_own ON public.leave_request_attachments;
CREATE POLICY leave_attachments_select_own ON public.leave_request_attachments
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND EXISTS (
      SELECT 1 FROM public.leave_requests r
      WHERE r.id = leave_request_id
        AND r.employee_id = auth.uid()
        AND r.tenant_id = leave_request_attachments.tenant_id
    )
  );

DROP POLICY IF EXISTS leave_calendar_entries_select_own ON public.leave_calendar_entries;
CREATE POLICY leave_calendar_entries_select_own ON public.leave_calendar_entries
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id = auth.uid()
  );

DROP POLICY IF EXISTS holidays_select_accessible ON public.holiday_calendars;
CREATE POLICY holidays_select_accessible ON public.holiday_calendars
  FOR SELECT USING (tenant_id IS NULL OR tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);
