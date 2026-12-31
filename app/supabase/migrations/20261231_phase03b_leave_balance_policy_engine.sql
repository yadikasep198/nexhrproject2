-- =============================================================================
-- NexHR Migration: Phase 03B — Leave Balance & Policy Engine
-- Date: 2026-12-31
-- Strictly additive & idempotent on top of Phase 03A:
--   - 20261227_leave_management_ui01e.sql
--   - 20261230_phase03a_leave_management.sql
--   - 20261230_phase03a_leave_management_remediation.sql
--   - 20261231_phase03a_leave_production_hardening.sql
--
-- Security & Integrity Guarantees:
--   1. Zero direct client INSERT/UPDATE/DELETE on ledger, rules, runs, or history.
--   2. Strict DB-level immutability trigger on public.leave_transactions (no UPDATE/DELETE).
--   3. All SECURITY DEFINER RPCs pin search_path = pg_catalog, public, auth, extensions, pg_temp.
--   4. Zero PUBLIC/anon EXECUTE grants; all RPCs verify auth.uid(), active membership, & RBAC.
--   5. Row-level FOR UPDATE locking on employees + idempotency_key dedup on all mutations.
--   6. Exact balance formula (zero float drift via NUMERIC):
--      available_balance = opening_balance + accrued_balance + carry_over_balance
--                        + adjustment_balance - used_balance - pending_reserved - expired_units
--   7. Zero hardcoded company quotas or unverified statutory assumptions.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. Phase 03B Permissions & Tenant Seeding
-- -----------------------------------------------------------------------------
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('leave.balance.read.own', 'leave', 'Lihat rincian saldo, akrual, kedaluwarsa, dan ledger cuti pribadi', TRUE),
  ('leave.balance.view_team', 'leave', 'Lihat ringkasan saldo cuti anggota tim untuk keputusan persetujuan', TRUE),
  ('leave.balance.manage', 'leave', 'Kelola saldo awal, pemantauan saldo karyawan, dan rekonsiliasi ledger cuti', TRUE),
  ('leave.balance.adjust', 'leave', 'Lakukan penyesuaian atau pembalikan saldo cuti dengan alasan wajib', TRUE),
  ('leave.accrual.run', 'leave', 'Jalankan siklus akrual, carry-over, dan kedaluwarsa saldo cuti tenant', TRUE)
ON CONFLICT (code) DO NOTHING;

CREATE OR REPLACE FUNCTION public.rpc_seed_tenant_leave_permissions(p_tenant_id uuid)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_role record;
  v_perm text;
BEGIN
  FOR v_role IN
    SELECT id, upper(code) AS role_code
    FROM public.roles
    WHERE tenant_id = p_tenant_id AND is_active = true
  LOOP
    FOR v_perm IN
      SELECT unnest(CASE v_role.role_code
        WHEN 'TENANT_OWNER' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.types.manage','leave.policy.manage','leave.calendar.view_company',
          'leave.document.view_authorized','leave.cancel.approve','leave.audit.view',
          'leave.balance.read.own','leave.balance.view_team','leave.balance.manage',
          'leave.balance.adjust','leave.accrual.run'
        ]
        WHEN 'TENANT_ADMIN' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.types.manage','leave.policy.manage','leave.calendar.view_company',
          'leave.document.view_authorized','leave.cancel.approve','leave.audit.view',
          'leave.balance.read.own','leave.balance.view_team','leave.balance.manage',
          'leave.balance.adjust','leave.accrual.run'
        ]
        WHEN 'HR_ADMIN' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.types.manage','leave.policy.manage','leave.calendar.view_company',
          'leave.document.view_authorized','leave.cancel.approve','leave.audit.view',
          'leave.balance.read.own','leave.balance.view_team','leave.balance.manage',
          'leave.balance.adjust','leave.accrual.run'
        ]
        WHEN 'HR_MANAGER' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.types.manage','leave.policy.manage','leave.calendar.view_company',
          'leave.document.view_authorized','leave.cancel.approve','leave.audit.view',
          'leave.balance.read.own','leave.balance.view_team','leave.balance.manage',
          'leave.balance.adjust','leave.accrual.run'
        ]
        WHEN 'BRANCH_MANAGER' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.document.view_authorized','leave.balance.read.own','leave.balance.view_team'
        ]
        WHEN 'DEPARTMENT_MANAGER' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.document.view_authorized','leave.balance.read.own','leave.balance.view_team'
        ]
        WHEN 'SUPERVISOR' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.document.view_authorized','leave.balance.read.own','leave.balance.view_team'
        ]
        ELSE ARRAY[
          'leave.request.own','leave.read.own','leave.balance.read.own'
        ]
      END)
    LOOP
      IF EXISTS (SELECT 1 FROM public.permissions WHERE code = v_perm) THEN
        INSERT INTO public.role_permissions (tenant_id, role_id, permission_code)
        VALUES (p_tenant_id, v_role.id, v_perm)
        ON CONFLICT (tenant_id, role_id, permission_code) DO NOTHING;
      END IF;
    END LOOP;
  END LOOP;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_seed_tenant_leave_permissions(uuid) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_seed_tenant_leave_permissions(uuid) TO service_role;

DO $$
DECLARE
  v_t record;
BEGIN
  FOR v_t IN SELECT id FROM public.tenants LOOP
    PERFORM public.rpc_seed_tenant_leave_permissions(v_t.id);
  END LOOP;
END $$;

-- -----------------------------------------------------------------------------
-- 2. Policy Versioning Extension & Activation History
-- -----------------------------------------------------------------------------
ALTER TABLE public.leave_policies
  ADD COLUMN IF NOT EXISTS eligible_job_level_codes text[] NOT NULL DEFAULT ARRAY[]::text[],
  ADD COLUMN IF NOT EXISTS is_active boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS activated_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS activated_by_user_id uuid NULL REFERENCES auth.users(id);

CREATE TABLE IF NOT EXISTS public.leave_policy_activation_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  leave_policy_id uuid NOT NULL REFERENCES public.leave_policies(id) ON DELETE RESTRICT,
  policy_version integer NOT NULL,
  previous_active boolean NULL,
  new_active boolean NOT NULL,
  reason text NOT NULL DEFAULT '',
  changed_by_user_id uuid NOT NULL REFERENCES auth.users(id),
  actor_role text NOT NULL DEFAULT 'HR_ADMIN',
  changed_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_lp_activation_hist_tenant_policy
  ON public.leave_policy_activation_history (tenant_id, leave_policy_id, changed_at DESC);

ALTER TABLE public.leave_policy_activation_history ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS lp_activation_hist_select ON public.leave_policy_activation_history;
CREATE POLICY lp_activation_hist_select ON public.leave_policy_activation_history
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = leave_policy_activation_history.tenant_id AND m.status = 'ACTIVE'
    )
    AND (
      public.rpc_check_tenant_permission_v2(tenant_id, 'leave.policy.manage')
      OR public.rpc_check_tenant_permission_v2(tenant_id, 'leave.audit.view')
    )
  );

DROP POLICY IF EXISTS lp_activation_hist_deny_ins ON public.leave_policy_activation_history;
CREATE POLICY lp_activation_hist_deny_ins ON public.leave_policy_activation_history
  FOR INSERT TO authenticated WITH CHECK (false);
DROP POLICY IF EXISTS lp_activation_hist_deny_upd ON public.leave_policy_activation_history;
CREATE POLICY lp_activation_hist_deny_upd ON public.leave_policy_activation_history
  FOR UPDATE TO authenticated USING (false) WITH CHECK (false);
DROP POLICY IF EXISTS lp_activation_hist_deny_del ON public.leave_policy_activation_history;
CREATE POLICY lp_activation_hist_deny_del ON public.leave_policy_activation_history
  FOR DELETE TO authenticated USING (false);

-- -----------------------------------------------------------------------------
-- 3. Additive Upgrade: public.leave_accrual_rules + Hardened RLS
-- -----------------------------------------------------------------------------
ALTER TABLE public.leave_accrual_rules
  ADD COLUMN IF NOT EXISTS accrual_frequency text NOT NULL DEFAULT 'ANNUAL',
  ADD COLUMN IF NOT EXISTS proration_method text NOT NULL DEFAULT 'MONTHLY_JOIN_DATE',
  ADD COLUMN IF NOT EXISTS carry_over_enabled boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS max_carry_over_units numeric(8,2) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS carry_over_expiry_months integer NULL,
  ADD COLUMN IF NOT EXISTS expiration_months integer NULL,
  ADD COLUMN IF NOT EXISTS eligible_employment_statuses text[] NOT NULL DEFAULT ARRAY['PKWTT','PKWT','PROBATION'],
  ADD COLUMN IF NOT EXISTS eligible_job_level_codes text[] NOT NULL DEFAULT ARRAY[]::text[],
  ADD COLUMN IF NOT EXISTS min_service_months integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS is_active boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS effective_from date NOT NULL DEFAULT CURRENT_DATE,
  ADD COLUMN IF NOT EXISTS effective_to date NULL,
  ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now(),
  ADD COLUMN IF NOT EXISTS updated_by_user_id uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lar_frequency_chk' AND conrelid = 'public.leave_accrual_rules'::regclass) THEN
    ALTER TABLE public.leave_accrual_rules
      ADD CONSTRAINT lar_frequency_chk CHECK (accrual_frequency IN ('NONE','MONTHLY','ANNUAL','ANNIVERSARY','PER_CYCLE'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lar_proration_chk' AND conrelid = 'public.leave_accrual_rules'::regclass) THEN
    ALTER TABLE public.leave_accrual_rules
      ADD CONSTRAINT lar_proration_chk CHECK (proration_method IN ('NONE','MONTHLY_JOIN_DATE','DAILY_CALENDAR','FIRST_HALF_CUTOFF'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lar_carry_over_chk' AND conrelid = 'public.leave_accrual_rules'::regclass) THEN
    ALTER TABLE public.leave_accrual_rules
      ADD CONSTRAINT lar_carry_over_chk CHECK (max_carry_over_units >= 0);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lar_expiry_months_chk' AND conrelid = 'public.leave_accrual_rules'::regclass) THEN
    ALTER TABLE public.leave_accrual_rules
      ADD CONSTRAINT lar_expiry_months_chk CHECK (
        (carry_over_expiry_months IS NULL OR carry_over_expiry_months > 0)
        AND (expiration_months IS NULL OR expiration_months > 0)
        AND min_service_months >= 0
      );
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lar_effective_window_chk' AND conrelid = 'public.leave_accrual_rules'::regclass) THEN
    ALTER TABLE public.leave_accrual_rules
      ADD CONSTRAINT lar_effective_window_chk CHECK (effective_to IS NULL OR effective_to >= effective_from);
  END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uq_leave_accrual_rules_tenant_policy
  ON public.leave_accrual_rules (tenant_id, leave_policy_id);

CREATE INDEX IF NOT EXISTS idx_leave_accrual_rules_tenant_active
  ON public.leave_accrual_rules (tenant_id, is_active, effective_from DESC);

ALTER TABLE public.leave_accrual_rules ENABLE ROW LEVEL SECURITY;

-- Replace stale JWT-only RLS policy from UI-01E
DROP POLICY IF EXISTS accrual_select_tenant ON public.leave_accrual_rules;
DROP POLICY IF EXISTS leave_accrual_rules_select_tenant ON public.leave_accrual_rules;
CREATE POLICY leave_accrual_rules_select_tenant ON public.leave_accrual_rules
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = leave_accrual_rules.tenant_id AND m.status = 'ACTIVE'
    )
  );

DROP POLICY IF EXISTS lar_deny_client_ins ON public.leave_accrual_rules;
CREATE POLICY lar_deny_client_ins ON public.leave_accrual_rules
  FOR INSERT TO authenticated WITH CHECK (false);
DROP POLICY IF EXISTS lar_deny_client_upd ON public.leave_accrual_rules;
CREATE POLICY lar_deny_client_upd ON public.leave_accrual_rules
  FOR UPDATE TO authenticated USING (false) WITH CHECK (false);
DROP POLICY IF EXISTS lar_deny_client_del ON public.leave_accrual_rules;
CREATE POLICY lar_deny_client_del ON public.leave_accrual_rules
  FOR DELETE TO authenticated USING (false);

-- -----------------------------------------------------------------------------
-- 4. Immutable Leave Transaction Ledger Hardening
-- -----------------------------------------------------------------------------
ALTER TABLE public.leave_transactions
  ADD COLUMN IF NOT EXISTS idempotency_key text NULL,
  ADD COLUMN IF NOT EXISTS policy_id uuid NULL REFERENCES public.leave_policies(id) ON DELETE RESTRICT,
  ADD COLUMN IF NOT EXISTS policy_version integer NULL,
  ADD COLUMN IF NOT EXISTS expires_at date NULL,
  ADD COLUMN IF NOT EXISTS reverses_transaction_id uuid NULL REFERENCES public.leave_transactions(id) ON DELETE RESTRICT,
  ADD COLUMN IF NOT EXISTS actor_role text NOT NULL DEFAULT 'SYSTEM',
  ADD COLUMN IF NOT EXISTS metadata jsonb NOT NULL DEFAULT '{}'::jsonb;

CREATE UNIQUE INDEX IF NOT EXISTS uq_leave_tx_tenant_idempotency
  ON public.leave_transactions (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_leave_tx_expires_at
  ON public.leave_transactions (tenant_id, expires_at)
  WHERE expires_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_leave_tx_reverses
  ON public.leave_transactions (tenant_id, reverses_transaction_id)
  WHERE reverses_transaction_id IS NOT NULL;

-- Hard immutability: block ALL UPDATE and DELETE on public.leave_transactions
CREATE OR REPLACE FUNCTION public.trg_block_leave_transactions_mutation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'Ledger leave_transactions bersifat immutable; koreksi wajib menggunakan entri REVERSAL atau ADJUSTMENT.';
END;
$$;

REVOKE ALL ON FUNCTION public.trg_block_leave_transactions_mutation() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS block_leave_transactions_update_delete ON public.leave_transactions;
CREATE TRIGGER block_leave_transactions_update_delete
  BEFORE UPDATE OR DELETE ON public.leave_transactions
  FOR EACH ROW
  EXECUTE FUNCTION public.trg_block_leave_transactions_mutation();

-- -----------------------------------------------------------------------------
-- 5. Accrual / Carry-Over / Expiration Batch Run Audit Table
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.leave_accrual_runs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  run_type text NOT NULL CHECK (run_type IN ('ACCRUAL','CARRY_OVER_EXPIRATION','RECONCILIATION')),
  period_key text NOT NULL CHECK (char_length(trim(period_key)) > 0),
  leave_type_id uuid NULL REFERENCES public.leave_types(id) ON DELETE RESTRICT,
  policy_id uuid NULL REFERENCES public.leave_policies(id) ON DELETE RESTRICT,
  policy_version integer NULL,
  status text NOT NULL CHECK (status IN ('COMPLETED','PARTIAL','FAILED')),
  processed_count integer NOT NULL DEFAULT 0 CHECK (processed_count >= 0),
  skipped_count integer NOT NULL DEFAULT 0 CHECK (skipped_count >= 0),
  total_units_applied numeric(12,2) NOT NULL DEFAULT 0,
  error_summary text NOT NULL DEFAULT '',
  idempotency_key text NOT NULL,
  executed_by_user_id uuid NOT NULL REFERENCES auth.users(id),
  actor_role text NOT NULL DEFAULT 'HR_ADMIN',
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_leave_accrual_runs_tenant_created
  ON public.leave_accrual_runs (tenant_id, created_at DESC);

ALTER TABLE public.leave_accrual_runs ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS leave_accrual_runs_select ON public.leave_accrual_runs;
CREATE POLICY leave_accrual_runs_select ON public.leave_accrual_runs
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = leave_accrual_runs.tenant_id AND m.status = 'ACTIVE'
    )
    AND (
      public.rpc_check_tenant_permission_v2(tenant_id, 'leave.accrual.run')
      OR public.rpc_check_tenant_permission_v2(tenant_id, 'leave.balance.manage')
      OR public.rpc_check_tenant_permission_v2(tenant_id, 'leave.audit.view')
    )
  );

DROP POLICY IF EXISTS larun_deny_client_ins ON public.leave_accrual_runs;
CREATE POLICY larun_deny_client_ins ON public.leave_accrual_runs
  FOR INSERT TO authenticated WITH CHECK (false);
DROP POLICY IF EXISTS larun_deny_client_upd ON public.leave_accrual_runs;
CREATE POLICY larun_deny_client_upd ON public.leave_accrual_runs
  FOR UPDATE TO authenticated USING (false) WITH CHECK (false);
DROP POLICY IF EXISTS larun_deny_client_del ON public.leave_accrual_runs;
CREATE POLICY larun_deny_client_del ON public.leave_accrual_runs
  FOR DELETE TO authenticated USING (false);

-- -----------------------------------------------------------------------------
-- 6. Upgraded Derived Read-Only Balance View (100% Backward Compatible + Phase 03B)
--    Preserves all 7 UI-01E/03A columns AND adds exact Phase 03B breakdown columns.
--    Note: PostgreSQL CREATE OR REPLACE VIEW requires keeping existing column names
--    and positions intact while appending new columns at the end.
-- -----------------------------------------------------------------------------
CREATE OR REPLACE VIEW public.leave_balances
WITH (security_invoker = true) AS
SELECT
  tenant_id,
  employee_id,
  leave_type_id,
  COALESCE(SUM(CASE
    WHEN transaction_type IN ('OPENING_BALANCE','ACCRUAL','CARRY_OVER') THEN quantity
    WHEN transaction_type = 'ADJUSTMENT' AND quantity >= 0 THEN quantity
    ELSE 0
  END), 0)::numeric(12,2) AS total_quota,
  GREATEST(0, COALESCE(SUM(CASE
    WHEN transaction_type = 'USAGE' THEN ABS(quantity)
    WHEN transaction_type = 'REVERSAL' THEN -ABS(quantity)
    WHEN transaction_type = 'ADJUSTMENT' AND quantity < 0 THEN ABS(quantity)
    ELSE 0
  END), 0))::numeric(12,2) AS permanent_used,
  GREATEST(0, COALESCE(SUM(CASE
    WHEN transaction_type = 'RESERVATION' THEN ABS(quantity)
    WHEN transaction_type = 'RESERVATION_RELEASE' THEN -ABS(quantity)
    ELSE 0
  END), 0))::numeric(12,2) AS pending_reserved,
  COALESCE(SUM(CASE
    WHEN transaction_type = 'EXPIRATION' THEN ABS(quantity)
    ELSE 0
  END), 0)::numeric(12,2) AS expired_units,
  -- Phase 03B audit-ready breakdown columns
  COALESCE(SUM(CASE WHEN transaction_type = 'OPENING_BALANCE' THEN quantity ELSE 0 END), 0)::numeric(12,2) AS opening_balance,
  COALESCE(SUM(CASE WHEN transaction_type = 'ACCRUAL' THEN quantity ELSE 0 END), 0)::numeric(12,2) AS accrued_balance,
  COALESCE(SUM(CASE WHEN transaction_type = 'CARRY_OVER' THEN quantity ELSE 0 END), 0)::numeric(12,2) AS carry_over_balance,
  COALESCE(SUM(CASE WHEN transaction_type = 'ADJUSTMENT' THEN quantity ELSE 0 END), 0)::numeric(12,2) AS adjustment_balance,
  GREATEST(0, COALESCE(SUM(CASE
    WHEN transaction_type = 'USAGE' THEN ABS(quantity)
    WHEN transaction_type = 'REVERSAL' THEN -ABS(quantity)
    ELSE 0
  END), 0))::numeric(12,2) AS used_balance,
  (
    COALESCE(SUM(CASE WHEN transaction_type = 'OPENING_BALANCE' THEN quantity ELSE 0 END), 0)
    + COALESCE(SUM(CASE WHEN transaction_type = 'ACCRUAL' THEN quantity ELSE 0 END), 0)
    + COALESCE(SUM(CASE WHEN transaction_type = 'CARRY_OVER' THEN quantity ELSE 0 END), 0)
    + COALESCE(SUM(CASE WHEN transaction_type = 'ADJUSTMENT' THEN quantity ELSE 0 END), 0)
    - GREATEST(0, COALESCE(SUM(CASE
        WHEN transaction_type = 'USAGE' THEN ABS(quantity)
        WHEN transaction_type = 'REVERSAL' THEN -ABS(quantity)
        ELSE 0
      END), 0))
    - GREATEST(0, COALESCE(SUM(CASE
        WHEN transaction_type = 'RESERVATION' THEN ABS(quantity)
        WHEN transaction_type = 'RESERVATION_RELEASE' THEN -ABS(quantity)
        ELSE 0
      END), 0))
    - COALESCE(SUM(CASE WHEN transaction_type = 'EXPIRATION' THEN ABS(quantity) ELSE 0 END), 0)
  )::numeric(12,2) AS available_balance
FROM public.leave_transactions
WHERE is_expired = FALSE
GROUP BY tenant_id, employee_id, leave_type_id;

-- -----------------------------------------------------------------------------
-- 7. Internal Helper: Resolve Active Actor Role
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_internal_resolve_leave_actor_role(
  p_tenant_id uuid,
  p_user_id uuid
)
RETURNS text
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
  SELECT COALESCE(
    (
      SELECT upper(r.code)
      FROM public.memberships m
      JOIN public.roles r ON r.id = m.role_id
      WHERE m.tenant_id = p_tenant_id
        AND m.user_id = p_user_id
        AND m.status = 'ACTIVE'
      ORDER BY r.is_system_role DESC, r.code ASC
      LIMIT 1
    ),
    'EMPLOYEE'
  );
$$;

REVOKE ALL ON FUNCTION public.rpc_internal_resolve_leave_actor_role(uuid, uuid) FROM PUBLIC, anon, authenticated;

-- -----------------------------------------------------------------------------
-- 8. RPC 1: Upsert Leave Accrual Rule (Policy-Version Linked)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_upsert_leave_accrual_rule_v2(
  p_tenant_id uuid,
  p_leave_policy_id uuid,
  p_accrual_frequency text,
  p_amount_per_cycle numeric,
  p_max_balance_cap numeric DEFAULT NULL,
  p_prorate_on_join boolean DEFAULT true,
  p_proration_method text DEFAULT 'MONTHLY_JOIN_DATE',
  p_carry_over_enabled boolean DEFAULT false,
  p_max_carry_over_units numeric DEFAULT 0,
  p_carry_over_expiry_months integer DEFAULT NULL,
  p_expiration_months integer DEFAULT NULL,
  p_min_service_months integer DEFAULT 0,
  p_eligible_employment_statuses text[] DEFAULT ARRAY['PKWTT','PKWT','PROBATION'],
  p_eligible_job_level_codes text[] DEFAULT ARRAY[]::text[],
  p_effective_from date DEFAULT CURRENT_DATE,
  p_effective_to date DEFAULT NULL,
  p_is_active boolean DEFAULT true
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_role text;
  v_policy public.leave_policies%ROWTYPE;
  v_rule public.leave_accrual_rules%ROWTYPE;
  v_freq text := upper(trim(COALESCE(p_accrual_frequency, 'ANNUAL')));
  v_pror text := upper(trim(COALESCE(p_proration_method, 'MONTHLY_JOIN_DATE')));
  v_label text;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Sesi tidak terautentikasi.'; END IF;
  IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.policy.manage') THEN
    RAISE EXCEPTION 'Tidak memiliki izin mengelola aturan akrual cuti.';
  END IF;

  IF v_freq NOT IN ('NONE','MONTHLY','ANNUAL','ANNIVERSARY','PER_CYCLE') THEN
    RAISE EXCEPTION 'Frekuensi akrual tidak valid: %', v_freq;
  END IF;
  IF v_pror NOT IN ('NONE','MONTHLY_JOIN_DATE','DAILY_CALENDAR','FIRST_HALF_CUTOFF') THEN
    RAISE EXCEPTION 'Metode prorasi tidak valid: %', v_pror;
  END IF;
  IF COALESCE(p_amount_per_cycle, -1) < 0 THEN
    RAISE EXCEPTION 'Jumlah akrual per siklus tidak boleh negatif.';
  END IF;
  IF p_max_balance_cap IS NOT NULL AND p_max_balance_cap < 0 THEN
    RAISE EXCEPTION 'Batas maksimum saldo tidak boleh negatif.';
  END IF;
  IF COALESCE(p_max_carry_over_units, -1) < 0 THEN
    RAISE EXCEPTION 'Batas maksimum carry-over tidak boleh negatif.';
  END IF;
  IF p_effective_to IS NOT NULL AND p_effective_to < p_effective_from THEN
    RAISE EXCEPTION 'Tanggal selesai aturan tidak boleh lebih awal dari tanggal berlaku.';
  END IF;
  IF COALESCE(p_min_service_months, 0) < 0 THEN
    RAISE EXCEPTION 'Minimum masa kerja tidak boleh negatif.';
  END IF;

  SELECT * INTO v_policy
  FROM public.leave_policies
  WHERE id = p_leave_policy_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Kebijakan cuti tidak ditemukan pada tenant ini.'; END IF;

  v_role := public.rpc_internal_resolve_leave_actor_role(p_tenant_id, v_uid);
  v_label := CASE v_freq
    WHEN 'MONTHLY' THEN 'Bulanan'
    WHEN 'ANNUAL' THEN 'Tahunan'
    WHEN 'ANNIVERSARY' THEN 'Ulang Tahun Kerja'
    WHEN 'PER_CYCLE' THEN 'Per Siklus'
    ELSE 'Tidak Ada Akrual'
  END;

  UPDATE public.leave_policies
  SET eligible_job_level_codes = COALESCE(p_eligible_job_level_codes, ARRAY[]::text[]),
      eligible_employment_statuses = COALESCE(p_eligible_employment_statuses, ARRAY['PKWTT','PKWT','PROBATION']),
      updated_by_user_id = v_uid,
      updated_at = now()
  WHERE id = v_policy.id AND tenant_id = p_tenant_id;

  INSERT INTO public.leave_accrual_rules (
    tenant_id, leave_policy_id, frequency_label, amount_per_cycle, max_balance_cap,
    prorate_on_join, accrual_frequency, proration_method, carry_over_enabled,
    max_carry_over_units, carry_over_expiry_months, expiration_months,
    eligible_employment_statuses, eligible_job_level_codes, min_service_months,
    is_active, effective_from, effective_to, updated_by_user_id, updated_at
  ) VALUES (
    p_tenant_id, v_policy.id, v_label, p_amount_per_cycle, p_max_balance_cap,
    COALESCE(p_prorate_on_join, true), v_freq, v_pror, COALESCE(p_carry_over_enabled, false),
    COALESCE(p_max_carry_over_units, 0), p_carry_over_expiry_months, p_expiration_months,
    COALESCE(p_eligible_employment_statuses, ARRAY['PKWTT','PKWT','PROBATION']),
    COALESCE(p_eligible_job_level_codes, ARRAY[]::text[]),
    COALESCE(p_min_service_months, 0),
    COALESCE(p_is_active, true), p_effective_from, p_effective_to, v_uid, now()
  )
  ON CONFLICT (tenant_id, leave_policy_id) DO UPDATE SET
    frequency_label = EXCLUDED.frequency_label,
    amount_per_cycle = EXCLUDED.amount_per_cycle,
    max_balance_cap = EXCLUDED.max_balance_cap,
    prorate_on_join = EXCLUDED.prorate_on_join,
    accrual_frequency = EXCLUDED.accrual_frequency,
    proration_method = EXCLUDED.proration_method,
    carry_over_enabled = EXCLUDED.carry_over_enabled,
    max_carry_over_units = EXCLUDED.max_carry_over_units,
    carry_over_expiry_months = EXCLUDED.carry_over_expiry_months,
    expiration_months = EXCLUDED.expiration_months,
    eligible_employment_statuses = EXCLUDED.eligible_employment_statuses,
    eligible_job_level_codes = EXCLUDED.eligible_job_level_codes,
    min_service_months = EXCLUDED.min_service_months,
    is_active = EXCLUDED.is_active,
    effective_from = EXCLUDED.effective_from,
    effective_to = EXCLUDED.effective_to,
    updated_by_user_id = v_uid,
    updated_at = now()
  RETURNING * INTO v_rule;

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (
    p_tenant_id, 'LEAVE_ACCRUAL_RULE', v_rule.id, 'ACCRUAL_RULE_UPSERTED', v_uid, v_role,
    'Aturan akrual ' || v_freq || ' (' || p_amount_per_cycle::text || ') untuk kebijakan v' || v_policy.version
  );

  RETURN jsonb_build_object('accrual_rule', to_jsonb(v_rule));
END;
$$;

-- -----------------------------------------------------------------------------
-- 9. RPC 2: Activate / Deactivate Leave Policy Version (Non-Retroactive)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_set_leave_policy_active_v2(
  p_tenant_id uuid,
  p_leave_policy_id uuid,
  p_is_active boolean,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_role text;
  v_policy public.leave_policies%ROWTYPE;
  v_prev boolean;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Sesi tidak terautentikasi.'; END IF;
  IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.policy.manage') THEN
    RAISE EXCEPTION 'Tidak memiliki izin mengaktifkan/menonaktifkan kebijakan cuti.';
  END IF;
  IF char_length(trim(COALESCE(p_reason, ''))) < 5 THEN
    RAISE EXCEPTION 'Alasan perubahan status kebijakan wajib diisi minimal 5 karakter.';
  END IF;

  SELECT * INTO v_policy
  FROM public.leave_policies
  WHERE id = p_leave_policy_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Kebijakan cuti tidak ditemukan.'; END IF;

  v_prev := v_policy.is_active;
  v_role := public.rpc_internal_resolve_leave_actor_role(p_tenant_id, v_uid);

  UPDATE public.leave_policies
  SET is_active = p_is_active,
      activated_at = CASE WHEN p_is_active THEN now() ELSE activated_at END,
      activated_by_user_id = CASE WHEN p_is_active THEN v_uid ELSE activated_by_user_id END,
      updated_by_user_id = v_uid,
      updated_at = now()
  WHERE id = v_policy.id AND tenant_id = p_tenant_id
  RETURNING * INTO v_policy;

  INSERT INTO public.leave_policy_activation_history (
    tenant_id, leave_policy_id, policy_version, previous_active, new_active,
    reason, changed_by_user_id, actor_role
  ) VALUES (
    p_tenant_id, v_policy.id, v_policy.version, v_prev, p_is_active,
    trim(p_reason), v_uid, v_role
  );

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (
    p_tenant_id, 'LEAVE_POLICY', v_policy.id,
    CASE WHEN p_is_active THEN 'POLICY_ACTIVATED' ELSE 'POLICY_DEACTIVATED' END,
    v_uid, v_role,
    'Versi kebijakan v' || v_policy.version || ': ' || trim(p_reason)
  );

  RETURN jsonb_build_object('leave_policy', to_jsonb(v_policy));
END;
$$;

-- -----------------------------------------------------------------------------
-- 10. RPC 3: Grant Opening Balance (Idempotent, Non-Destructive)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_grant_opening_balance_v2(
  p_tenant_id uuid,
  p_employee_id uuid,
  p_leave_type_id uuid,
  p_quantity numeric,
  p_effective_date date,
  p_expires_at date DEFAULT NULL,
  p_reason text DEFAULT 'Saldo awal tahun',
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_role text;
  v_emp public.employees%ROWTYPE;
  v_type public.leave_types%ROWTYPE;
  v_policy public.leave_policies%ROWTYPE;
  v_existing public.leave_transactions%ROWTYPE;
  v_tx public.leave_transactions%ROWTYPE;
  v_idem text := NULLIF(trim(COALESCE(p_idempotency_key, '')), '');
  v_bal jsonb;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Sesi tidak terautentikasi.'; END IF;
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.balance.manage')
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.balance.adjust')
  ) THEN
    RAISE EXCEPTION 'Tidak memiliki izin menetapkan saldo awal cuti.';
  END IF;
  IF COALESCE(p_quantity, 0) <= 0 THEN
    RAISE EXCEPTION 'Jumlah saldo awal harus lebih besar dari 0.';
  END IF;
  IF char_length(trim(COALESCE(p_reason, ''))) < 5 THEN
    RAISE EXCEPTION 'Alasan pemberian saldo awal wajib diisi minimal 5 karakter.';
  END IF;
  IF p_expires_at IS NOT NULL AND p_expires_at < p_effective_date THEN
    RAISE EXCEPTION 'Tanggal kedaluwarsa tidak boleh lebih awal dari tanggal efektif.';
  END IF;

  IF v_idem IS NULL THEN
    RAISE EXCEPTION 'idempotency_key wajib disediakan.';
  END IF;

  SELECT * INTO v_existing
  FROM public.leave_transactions
  WHERE tenant_id = p_tenant_id AND idempotency_key = v_idem;
  IF FOUND THEN
    RETURN jsonb_build_object('transaction', to_jsonb(v_existing), 'idempotent_replay', true);
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = p_employee_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.'; END IF;

  SELECT * INTO v_type FROM public.leave_types WHERE id = p_leave_type_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Jenis cuti tidak ditemukan pada tenant ini.'; END IF;

  SELECT * INTO v_policy
  FROM public.leave_policies
  WHERE tenant_id = p_tenant_id AND leave_type_id = v_type.id AND is_active = true
  ORDER BY version DESC LIMIT 1;

  v_role := public.rpc_internal_resolve_leave_actor_role(p_tenant_id, v_uid);

  INSERT INTO public.leave_transactions (
    tenant_id, employee_id, leave_type_id, transaction_type, quantity,
    effective_date, created_by, reason, source, idempotency_key,
    policy_id, policy_version, expires_at, actor_role, metadata
  ) VALUES (
    p_tenant_id, v_emp.id, v_type.id, 'OPENING_BALANCE', round(p_quantity, 2),
    p_effective_date, v_uid, trim(p_reason), 'HR_OPENING_BALANCE', v_idem,
    v_policy.id, v_policy.version, p_expires_at, v_role,
    jsonb_build_object('operation', 'OPENING_BALANCE')
  ) RETURNING * INTO v_tx;

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (
    p_tenant_id, 'LEAVE_TRANSACTION', v_tx.id, 'OPENING_BALANCE_GRANTED', v_uid, v_role,
    'Saldo awal ' || v_type.code || ' +' || v_tx.quantity::text || ' untuk karyawan ' || v_emp.id::text
  );

  SELECT to_jsonb(lb) INTO v_bal
  FROM public.leave_balances lb
  WHERE lb.tenant_id = p_tenant_id AND lb.employee_id = v_emp.id AND lb.leave_type_id = v_type.id;

  RETURN jsonb_build_object('transaction', to_jsonb(v_tx), 'balance', v_bal, 'idempotent_replay', false);
END;
$$;

-- -----------------------------------------------------------------------------
-- 11. RPC 4: Adjust / Reverse Leave Balance (Atomic, Reason Mandatory, Locked)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_adjust_leave_balance_v2(
  p_tenant_id uuid,
  p_employee_id uuid,
  p_leave_type_id uuid,
  p_quantity numeric,
  p_effective_date date,
  p_reason text,
  p_idempotency_key text,
  p_is_reversal boolean DEFAULT false,
  p_reverses_transaction_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_role text;
  v_emp public.employees%ROWTYPE;
  v_type public.leave_types%ROWTYPE;
  v_policy public.leave_policies%ROWTYPE;
  v_existing public.leave_transactions%ROWTYPE;
  v_orig public.leave_transactions%ROWTYPE;
  v_tx public.leave_transactions%ROWTYPE;
  v_idem text := NULLIF(trim(COALESCE(p_idempotency_key, '')), '');
  v_avail numeric := 0;
  v_delta numeric := round(COALESCE(p_quantity, 0), 2);
  v_tx_type text;
  v_bal jsonb;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Sesi tidak terautentikasi.'; END IF;
  IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.balance.adjust') THEN
    RAISE EXCEPTION 'Tidak memiliki izin melakukan penyesuaian saldo cuti.';
  END IF;
  IF v_idem IS NULL THEN RAISE EXCEPTION 'idempotency_key wajib disediakan.'; END IF;
  IF char_length(trim(COALESCE(p_reason, ''))) < 5 THEN
    RAISE EXCEPTION 'Alasan penyesuaian saldo wajib diisi minimal 5 karakter.';
  END IF;
  IF v_delta = 0 THEN
    RAISE EXCEPTION 'Nilai penyesuaian saldo tidak boleh nol.';
  END IF;

  SELECT * INTO v_existing
  FROM public.leave_transactions
  WHERE tenant_id = p_tenant_id AND idempotency_key = v_idem;
  IF FOUND THEN
    RETURN jsonb_build_object('transaction', to_jsonb(v_existing), 'idempotent_replay', true);
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = p_employee_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.'; END IF;

  SELECT * INTO v_type FROM public.leave_types WHERE id = p_leave_type_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Jenis cuti tidak ditemukan pada tenant ini.'; END IF;

  SELECT * INTO v_policy
  FROM public.leave_policies
  WHERE tenant_id = p_tenant_id AND leave_type_id = v_type.id AND is_active = true
  ORDER BY version DESC LIMIT 1;

  IF p_is_reversal THEN
    IF p_reverses_transaction_id IS NULL THEN
      RAISE EXCEPTION 'Entri REVERSAL wajib mereferensikan transaksi asal.';
    END IF;
    SELECT * INTO v_orig
    FROM public.leave_transactions
    WHERE id = p_reverses_transaction_id AND tenant_id = p_tenant_id AND employee_id = v_emp.id AND leave_type_id = v_type.id;
    IF NOT FOUND THEN RAISE EXCEPTION 'Transaksi asal untuk pembalikan tidak ditemukan.'; END IF;
    IF EXISTS (
      SELECT 1 FROM public.leave_transactions
      WHERE tenant_id = p_tenant_id AND reverses_transaction_id = v_orig.id
    ) THEN
      RAISE EXCEPTION 'Transaksi ini sudah pernah dibalik (double reversal ditolak).';
    END IF;
    v_tx_type := 'REVERSAL';
    v_delta := abs(v_orig.quantity);
  ELSE
    v_tx_type := 'ADJUSTMENT';
    IF v_delta < 0 AND COALESCE(v_policy.allow_negative_balance, false) = false THEN
      SELECT COALESCE(lb.available_balance, 0) INTO v_avail
      FROM public.leave_balances lb
      WHERE lb.tenant_id = p_tenant_id AND lb.employee_id = v_emp.id AND lb.leave_type_id = v_type.id;
      IF COALESCE(v_avail, 0) + v_delta < 0 THEN
        RAISE EXCEPTION 'Penyesuaian menyebabkan saldo negatif (tersedia: %, penyesuaian: %).', COALESCE(v_avail, 0), v_delta;
      END IF;
    END IF;
  END IF;

  v_role := public.rpc_internal_resolve_leave_actor_role(p_tenant_id, v_uid);

  INSERT INTO public.leave_transactions (
    tenant_id, employee_id, leave_type_id, transaction_type, quantity,
    effective_date, reference_id, created_by, reason, source,
    idempotency_key, policy_id, policy_version, reverses_transaction_id, actor_role, metadata
  ) VALUES (
    p_tenant_id, v_emp.id, v_type.id, v_tx_type, v_delta,
    p_effective_date, p_reverses_transaction_id, v_uid, trim(p_reason), 'HR_MANUAL_ADJUSTMENT',
    v_idem, v_policy.id, v_policy.version, p_reverses_transaction_id, v_role,
    jsonb_build_object('is_reversal', p_is_reversal)
  ) RETURNING * INTO v_tx;

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (
    p_tenant_id, 'LEAVE_TRANSACTION', v_tx.id,
    CASE WHEN p_is_reversal THEN 'BALANCE_REVERSED' ELSE 'BALANCE_ADJUSTED' END,
    v_uid, v_role,
    v_type.code || ' ' || v_tx_type || ' (' || v_delta::text || '): ' || trim(p_reason)
  );

  SELECT to_jsonb(lb) INTO v_bal
  FROM public.leave_balances lb
  WHERE lb.tenant_id = p_tenant_id AND lb.employee_id = v_emp.id AND lb.leave_type_id = v_type.id;

  RETURN jsonb_build_object('transaction', to_jsonb(v_tx), 'balance', v_bal, 'idempotent_replay', false);
END;
$$;

-- -----------------------------------------------------------------------------
-- 12. RPC 5: Run Idempotent Leave Accrual Cycle
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_run_leave_accrual_v2(
  p_tenant_id uuid,
  p_leave_type_id uuid,
  p_period_key text,
  p_as_of_date date,
  p_idempotency_key text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_role text;
  v_period text := upper(trim(COALESCE(p_period_key, '')));
  v_idem text := NULLIF(trim(COALESCE(p_idempotency_key, '')), '');
  v_existing_run public.leave_accrual_runs%ROWTYPE;
  v_run public.leave_accrual_runs%ROWTYPE;
  v_type public.leave_types%ROWTYPE;
  v_policy public.leave_policies%ROWTYPE;
  v_rule public.leave_accrual_rules%ROWTYPE;
  v_emp record;
  v_processed integer := 0;
  v_skipped integer := 0;
  v_total_units numeric(12,2) := 0;
  v_tenure_start date;
  v_tenure_months integer;
  v_amount numeric(12,2);
  v_current_avail numeric(12,2);
  v_room numeric(12,2);
  v_tx_idem text;
  v_expires_at date;
  v_days_in_month integer;
  v_remaining_days integer;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Sesi tidak terautentikasi.'; END IF;
  IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.accrual.run') THEN
    RAISE EXCEPTION 'Tidak memiliki izin menjalankan akrual cuti.';
  END IF;
  IF v_period = '' OR v_idem IS NULL THEN
    RAISE EXCEPTION 'period_key dan idempotency_key wajib diisi.';
  END IF;

  SELECT * INTO v_existing_run
  FROM public.leave_accrual_runs
  WHERE tenant_id = p_tenant_id AND idempotency_key = v_idem;
  IF FOUND THEN
    RETURN jsonb_build_object('run', to_jsonb(v_existing_run), 'idempotent_replay', true);
  END IF;

  SELECT * INTO v_type FROM public.leave_types WHERE id = p_leave_type_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Jenis cuti tidak ditemukan pada tenant ini.'; END IF;
  IF NOT v_type.uses_balance THEN RAISE EXCEPTION 'Jenis cuti ini tidak menggunakan saldo.'; END IF;

  SELECT * INTO v_policy
  FROM public.leave_policies
  WHERE tenant_id = p_tenant_id
    AND leave_type_id = v_type.id
    AND is_active = true
    AND effective_from <= p_as_of_date
    AND (effective_to IS NULL OR effective_to >= p_as_of_date)
  ORDER BY version DESC LIMIT 1;
  IF NOT FOUND THEN RAISE EXCEPTION 'Tidak ada kebijakan aktif untuk jenis cuti ini pada tanggal tersebut.'; END IF;

  SELECT * INTO v_rule
  FROM public.leave_accrual_rules
  WHERE tenant_id = p_tenant_id
    AND leave_policy_id = v_policy.id
    AND is_active = true
    AND effective_from <= p_as_of_date
    AND (effective_to IS NULL OR effective_to >= p_as_of_date);
  IF NOT FOUND THEN RAISE EXCEPTION 'Aturan akrual aktif belum dikonfigurasi untuk kebijakan v%.', v_policy.version; END IF;
  IF v_rule.accrual_frequency = 'NONE' OR v_rule.amount_per_cycle <= 0 THEN
    RAISE EXCEPTION 'Frekuensi akrual diset NONE atau jumlah per siklus 0.';
  END IF;

  v_role := public.rpc_internal_resolve_leave_actor_role(p_tenant_id, v_uid);

  FOR v_emp IN
    SELECT e.id, e.employment_status, e.join_date, e.employment_start_date, jl.code AS job_level_code
    FROM public.employees e
    LEFT JOIN public.job_levels jl ON jl.id = e.job_level_id AND jl.tenant_id = e.tenant_id
    WHERE e.tenant_id = p_tenant_id
      AND COALESCE(upper(e.lifecycle_state), 'ACTIVE') IN ('ACTIVE', 'PROBATION', 'ONBOARDING')
    FOR UPDATE OF e
  LOOP
    -- Eligibility: employment status
    IF array_length(v_rule.eligible_employment_statuses, 1) > 0
       AND NOT (upper(COALESCE(v_emp.employment_status, '')) = ANY(v_rule.eligible_employment_statuses)) THEN
      v_skipped := v_skipped + 1;
      CONTINUE;
    END IF;

    -- Eligibility: job level codes (if configured)
    IF array_length(v_rule.eligible_job_level_codes, 1) > 0
       AND (v_emp.job_level_code IS NULL OR NOT (upper(v_emp.job_level_code) = ANY(v_rule.eligible_job_level_codes))) THEN
      v_skipped := v_skipped + 1;
      CONTINUE;
    END IF;

    -- Eligibility: minimum service period
    v_tenure_start := COALESCE(v_emp.employment_start_date, v_emp.join_date);
    IF v_tenure_start IS NOT NULL THEN
      v_tenure_months := (EXTRACT(YEAR FROM age(p_as_of_date, v_tenure_start))::integer * 12) +
                         EXTRACT(MONTH FROM age(p_as_of_date, v_tenure_start))::integer;
      IF v_tenure_months < GREATEST(COALESCE(v_rule.min_service_months, 0), COALESCE(v_policy.min_tenure_months, 0)) THEN
        v_skipped := v_skipped + 1;
        CONTINUE;
      END IF;
    END IF;

    -- Idempotency per (tenant, employee, leave_type, period)
    v_tx_idem := 'accrual|' || v_type.id::text || '|' || v_emp.id::text || '|' || v_period;
    IF EXISTS (SELECT 1 FROM public.leave_transactions WHERE tenant_id = p_tenant_id AND idempotency_key = v_tx_idem) THEN
      v_skipped := v_skipped + 1;
      CONTINUE;
    END IF;

    -- Proration computation (join date in same cycle)
    v_amount := v_rule.amount_per_cycle;
    IF v_rule.prorate_on_join AND v_tenure_start IS NOT NULL THEN
      IF v_rule.proration_method = 'FIRST_HALF_CUTOFF'
         AND date_trunc('month', v_tenure_start) = date_trunc('month', p_as_of_date) THEN
        v_amount := CASE WHEN EXTRACT(DAY FROM v_tenure_start) <= 15 THEN v_rule.amount_per_cycle ELSE round(v_rule.amount_per_cycle / 2.0, 2) END;
      ELSIF v_rule.proration_method = 'DAILY_CALENDAR'
         AND date_trunc('month', v_tenure_start) = date_trunc('month', p_as_of_date) THEN
        v_days_in_month := EXTRACT(DAY FROM (date_trunc('month', p_as_of_date) + interval '1 month - 1 day'))::integer;
        v_remaining_days := GREATEST(0, v_days_in_month - EXTRACT(DAY FROM v_tenure_start)::integer + 1);
        v_amount := round(v_rule.amount_per_cycle * (v_remaining_days::numeric / GREATEST(1, v_days_in_month)::numeric), 2);
      ELSIF v_rule.proration_method = 'MONTHLY_JOIN_DATE'
         AND v_rule.accrual_frequency = 'ANNUAL'
         AND EXTRACT(YEAR FROM v_tenure_start) = EXTRACT(YEAR FROM p_as_of_date) THEN
        v_amount := round(v_rule.amount_per_cycle * ((12 - EXTRACT(MONTH FROM v_tenure_start)::integer + 1)::numeric / 12.0), 2);
      END IF;
    END IF;

    -- Max balance cap enforcement
    IF v_rule.max_balance_cap IS NOT NULL THEN
      SELECT COALESCE(lb.available_balance, 0) INTO v_current_avail
      FROM public.leave_balances lb
      WHERE lb.tenant_id = p_tenant_id AND lb.employee_id = v_emp.id AND lb.leave_type_id = v_type.id;
      v_room := GREATEST(0, v_rule.max_balance_cap - COALESCE(v_current_avail, 0));
      v_amount := LEAST(v_amount, v_room);
    END IF;

    IF v_amount <= 0 THEN
      v_skipped := v_skipped + 1;
      CONTINUE;
    END IF;

    v_expires_at := CASE
      WHEN v_rule.expiration_months IS NOT NULL THEN (p_as_of_date + make_interval(months => v_rule.expiration_months))::date
      ELSE NULL
    END;

    INSERT INTO public.leave_transactions (
      tenant_id, employee_id, leave_type_id, transaction_type, quantity,
      effective_date, created_by, reason, source, idempotency_key,
      policy_id, policy_version, expires_at, actor_role, metadata
    ) VALUES (
      p_tenant_id, v_emp.id, v_type.id, 'ACCRUAL', round(v_amount, 2),
      p_as_of_date, v_uid, 'Akrual otomatis periode ' || v_period, 'ACCRUAL_ENGINE', v_tx_idem,
      v_policy.id, v_policy.version, v_expires_at, v_role,
      jsonb_build_object('period_key', v_period, 'frequency', v_rule.accrual_frequency, 'proration', v_rule.proration_method)
    );

    v_processed := v_processed + 1;
    v_total_units := v_total_units + round(v_amount, 2);
  END LOOP;

  INSERT INTO public.leave_accrual_runs (
    tenant_id, run_type, period_key, leave_type_id, policy_id, policy_version,
    status, processed_count, skipped_count, total_units_applied, idempotency_key,
    executed_by_user_id, actor_role
  ) VALUES (
    p_tenant_id, 'ACCRUAL', v_period, v_type.id, v_policy.id, v_policy.version,
    'COMPLETED', v_processed, v_skipped, v_total_units, v_idem, v_uid, v_role
  ) RETURNING * INTO v_run;

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (
    p_tenant_id, 'LEAVE_ACCRUAL_RUN', v_run.id, 'ACCRUAL_CYCLE_EXECUTED', v_uid, v_role,
    'Akrual ' || v_type.code || ' periode ' || v_period || ': ' || v_processed || ' diproses, ' || v_skipped || ' dilewati, total +' || v_total_units::text
  );

  RETURN jsonb_build_object('run', to_jsonb(v_run), 'idempotent_replay', false);
END;
$$;

-- -----------------------------------------------------------------------------
-- 13. RPC 6: Run Idempotent Carry-Over & Expiration Cycle
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_run_leave_carry_over_and_expiration_v2(
  p_tenant_id uuid,
  p_leave_type_id uuid,
  p_period_key text,
  p_as_of_date date,
  p_idempotency_key text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_role text;
  v_period text := upper(trim(COALESCE(p_period_key, '')));
  v_idem text := NULLIF(trim(COALESCE(p_idempotency_key, '')), '');
  v_existing_run public.leave_accrual_runs%ROWTYPE;
  v_run public.leave_accrual_runs%ROWTYPE;
  v_type public.leave_types%ROWTYPE;
  v_policy public.leave_policies%ROWTYPE;
  v_rule public.leave_accrual_rules%ROWTYPE;
  v_emp record;
  v_avail numeric(12,2);
  v_carry numeric(12,2);
  v_expire numeric(12,2);
  v_carry_expiry date;
  v_processed integer := 0;
  v_skipped integer := 0;
  v_total_units numeric(12,2) := 0;
  v_tx_idem text;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Sesi tidak terautentikasi.'; END IF;
  IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.accrual.run') THEN
    RAISE EXCEPTION 'Tidak memiliki izin menjalankan carry-over dan kedaluwarsa cuti.';
  END IF;
  IF v_period = '' OR v_idem IS NULL THEN
    RAISE EXCEPTION 'period_key dan idempotency_key wajib diisi.';
  END IF;

  SELECT * INTO v_existing_run
  FROM public.leave_accrual_runs
  WHERE tenant_id = p_tenant_id AND idempotency_key = v_idem;
  IF FOUND THEN
    RETURN jsonb_build_object('run', to_jsonb(v_existing_run), 'idempotent_replay', true);
  END IF;

  SELECT * INTO v_type FROM public.leave_types WHERE id = p_leave_type_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Jenis cuti tidak ditemukan.'; END IF;

  SELECT * INTO v_policy
  FROM public.leave_policies
  WHERE tenant_id = p_tenant_id AND leave_type_id = v_type.id AND is_active = true
  ORDER BY version DESC LIMIT 1;
  IF NOT FOUND THEN RAISE EXCEPTION 'Kebijakan aktif tidak ditemukan untuk jenis cuti ini.'; END IF;

  SELECT * INTO v_rule
  FROM public.leave_accrual_rules
  WHERE tenant_id = p_tenant_id AND leave_policy_id = v_policy.id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Aturan akrual/carry-over belum dikonfigurasi.'; END IF;

  v_role := public.rpc_internal_resolve_leave_actor_role(p_tenant_id, v_uid);
  v_carry_expiry := CASE
    WHEN v_rule.carry_over_expiry_months IS NOT NULL THEN (p_as_of_date + make_interval(months => v_rule.carry_over_expiry_months))::date
    ELSE NULL
  END;

  FOR v_emp IN
    SELECT e.id
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
    FOR UPDATE OF e
  LOOP
    v_tx_idem := 'carryexp|' || v_type.id::text || '|' || v_emp.id::text || '|' || v_period;
    IF EXISTS (SELECT 1 FROM public.leave_transactions WHERE tenant_id = p_tenant_id AND idempotency_key LIKE v_tx_idem || '%') THEN
      v_skipped := v_skipped + 1;
      CONTINUE;
    END IF;

    SELECT COALESCE(lb.available_balance, 0) INTO v_avail
    FROM public.leave_balances lb
    WHERE lb.tenant_id = p_tenant_id AND lb.employee_id = v_emp.id AND lb.leave_type_id = v_type.id;

    v_avail := COALESCE(v_avail, 0);
    IF v_avail <= 0 THEN
      v_skipped := v_skipped + 1;
      CONTINUE;
    END IF;

    IF v_rule.carry_over_enabled AND v_rule.max_carry_over_units > 0 THEN
      v_carry := LEAST(v_avail, v_rule.max_carry_over_units);
    ELSE
      v_carry := 0;
    END IF;
    v_expire := GREATEST(0, round(v_avail - v_carry, 2));

    -- Zero-sum conservation for carried units: expire old pool & re-grant as CARRY_OVER with expiry date
    IF v_expire > 0 THEN
      INSERT INTO public.leave_transactions (
        tenant_id, employee_id, leave_type_id, transaction_type, quantity,
        effective_date, created_by, reason, source, idempotency_key,
        policy_id, policy_version, actor_role, metadata
      ) VALUES (
        p_tenant_id, v_emp.id, v_type.id, 'EXPIRATION', v_expire,
        p_as_of_date, v_uid, 'Kedaluwarsa sisa cuti periode ' || v_period, 'EXPIRATION_ENGINE', v_tx_idem || '|exp',
        v_policy.id, v_policy.version, v_role, jsonb_build_object('period_key', v_period, 'available_before', v_avail)
      );
      v_total_units := v_total_units + v_expire;
    END IF;

    IF v_carry > 0 THEN
      -- Mark carry-over tracking entry without inflating total balance beyond v_carry
      INSERT INTO public.leave_transactions (
        tenant_id, employee_id, leave_type_id, transaction_type, quantity,
        effective_date, created_by, reason, source, idempotency_key,
        policy_id, policy_version, expires_at, actor_role, metadata
      ) VALUES (
        p_tenant_id, v_emp.id, v_type.id, 'EXPIRATION', v_carry,
        p_as_of_date, v_uid, 'Penutupan pool sebelum carry-over ' || v_period, 'CARRY_OVER_ENGINE', v_tx_idem || '|close',
        v_policy.id, v_policy.version, NULL, v_role, jsonb_build_object('period_key', v_period)
      );
      INSERT INTO public.leave_transactions (
        tenant_id, employee_id, leave_type_id, transaction_type, quantity,
        effective_date, created_by, reason, source, idempotency_key,
        policy_id, policy_version, expires_at, actor_role, metadata
      ) VALUES (
        p_tenant_id, v_emp.id, v_type.id, 'CARRY_OVER', v_carry,
        p_as_of_date, v_uid, 'Carry-over saldo dari periode ' || v_period, 'CARRY_OVER_ENGINE', v_tx_idem || '|carry',
        v_policy.id, v_policy.version, v_carry_expiry, v_role, jsonb_build_object('period_key', v_period)
      );
    END IF;

    v_processed := v_processed + 1;
  END LOOP;

  INSERT INTO public.leave_accrual_runs (
    tenant_id, run_type, period_key, leave_type_id, policy_id, policy_version,
    status, processed_count, skipped_count, total_units_applied, idempotency_key,
    executed_by_user_id, actor_role
  ) VALUES (
    p_tenant_id, 'CARRY_OVER_EXPIRATION', v_period, v_type.id, v_policy.id, v_policy.version,
    'COMPLETED', v_processed, v_skipped, v_total_units, v_idem, v_uid, v_role
  ) RETURNING * INTO v_run;

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (
    p_tenant_id, 'LEAVE_ACCRUAL_RUN', v_run.id, 'CARRY_OVER_EXPIRATION_EXECUTED', v_uid, v_role,
    'Carry-over & kedaluwarsa ' || v_type.code || ' periode ' || v_period || ': ' || v_processed || ' karyawan diproses'
  );

  RETURN jsonb_build_object('run', to_jsonb(v_run), 'idempotent_replay', false);
END;
$$;

-- -----------------------------------------------------------------------------
-- 14. RPC 7: Reconcile Ledger Against Derived Balance View
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_reconcile_leave_balance_ledger_v2(
  p_tenant_id uuid,
  p_employee_id uuid DEFAULT NULL,
  p_leave_type_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_role text;
  v_checked integer := 0;
  v_mismatches jsonb := '[]'::jsonb;
  v_rec record;
  v_raw_avail numeric(12,2);
  v_view_avail numeric(12,2);
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Sesi tidak terautentikasi.'; END IF;
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.balance.manage')
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.accrual.run')
  ) THEN
    RAISE EXCEPTION 'Tidak memiliki izin melakukan rekonsiliasi saldo cuti.';
  END IF;

  FOR v_rec IN
    SELECT
      lb.tenant_id, lb.employee_id, lb.leave_type_id,
      lb.total_quota, lb.permanent_used, lb.pending_reserved, lb.expired_units,
      lb.available_balance
    FROM public.leave_balances lb
    WHERE lb.tenant_id = p_tenant_id
      AND (p_employee_id IS NULL OR lb.employee_id = p_employee_id)
      AND (p_leave_type_id IS NULL OR lb.leave_type_id = p_leave_type_id)
  LOOP
    v_checked := v_checked + 1;
    v_view_avail := v_rec.available_balance;
    v_raw_avail := round(v_rec.total_quota - v_rec.permanent_used - v_rec.pending_reserved - v_rec.expired_units, 2);
    IF abs(v_view_avail - v_raw_avail) > 0.001 THEN
      v_mismatches := v_mismatches || jsonb_build_object(
        'employee_id', v_rec.employee_id,
        'leave_type_id', v_rec.leave_type_id,
        'view_available', v_view_avail,
        'legacy_available', v_raw_avail,
        'drift', round(v_view_avail - v_raw_avail, 2)
      );
    END IF;
  END LOOP;

  v_role := public.rpc_internal_resolve_leave_actor_role(p_tenant_id, v_uid);
  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (
    p_tenant_id, 'LEAVE_BALANCE_RECONCILIATION', NULL, 'BALANCE_RECONCILED', v_uid, v_role,
    'Rekonsiliasi ' || v_checked || ' baris saldo, drift ditemukan: ' || jsonb_array_length(v_mismatches)
  );

  RETURN jsonb_build_object(
    'checked_count', v_checked,
    'mismatch_count', jsonb_array_length(v_mismatches),
    'is_consistent', (jsonb_array_length(v_mismatches) = 0),
    'mismatches', v_mismatches,
    'checked_at', now()
  );
END;
$$;

-- -----------------------------------------------------------------------------
-- 15. RPC 8: Get Leave Balance Detail (Employee Own / Manager Team / HR)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_get_leave_balance_detail_v2(
  p_tenant_id uuid,
  p_employee_id uuid DEFAULT NULL,
  p_leave_type_id uuid DEFAULT NULL,
  p_tx_limit integer DEFAULT 100
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_actor_emp public.employees%ROWTYPE;
  v_target_emp_id uuid;
  v_can_manage boolean;
  v_can_team boolean;
  v_limit integer := LEAST(GREATEST(COALESCE(p_tx_limit, 100), 1), 200);
  v_breakdowns jsonb;
  v_transactions jsonb;
  v_rules jsonb;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Sesi tidak terautentikasi.'; END IF;
  IF NOT EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.status = 'ACTIVE'
  ) THEN
    RAISE EXCEPTION 'Akses ditolak untuk tenant ini.';
  END IF;

  SELECT * INTO v_actor_emp FROM public.employees WHERE tenant_id = p_tenant_id AND user_id = v_uid LIMIT 1;
  v_target_emp_id := COALESCE(p_employee_id, v_actor_emp.id);

  v_can_manage := public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.balance.manage')
               OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.balance.adjust');
  v_can_team := public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.balance.view_team')
             OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.view_team');

  IF v_target_emp_id IS NULL THEN
    RAISE EXCEPTION 'Profil karyawan tidak ditemukan.';
  END IF;

  IF v_actor_emp.id IS DISTINCT FROM v_target_emp_id THEN
    IF NOT v_can_manage THEN
      IF NOT (v_can_team AND EXISTS (
        SELECT 1 FROM public.employees te
        WHERE te.id = v_target_emp_id AND te.tenant_id = p_tenant_id
          AND (
            te.manager_employee_id = v_actor_emp.id
            OR (v_actor_emp.department_id IS NOT NULL AND te.department_id = v_actor_emp.department_id)
          )
      )) THEN
        RAISE EXCEPTION 'Tidak memiliki izin melihat rincian saldo karyawan ini.';
      END IF;
    END IF;
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'tenant_id', lt.tenant_id,
    'employee_id', v_target_emp_id,
    'leave_type_id', lt.id,
    'leave_type_code', lt.code,
    'leave_type_name', lt.name,
    'unit', lt.unit,
    'uses_balance', lt.uses_balance,
    'opening_balance', COALESCE(lb.opening_balance, 0),
    'accrued_balance', COALESCE(lb.accrued_balance, 0),
    'carry_over_balance', COALESCE(lb.carry_over_balance, 0),
    'adjustment_balance', COALESCE(lb.adjustment_balance, 0),
    'used_balance', COALESCE(lb.used_balance, 0),
    'pending_reserved', COALESCE(lb.pending_reserved, 0),
    'expired_units', COALESCE(lb.expired_units, 0),
    'available_balance', COALESCE(lb.available_balance, 0),
    'total_quota', COALESCE(lb.total_quota, 0),
    'has_ledger_data', (lb.leave_type_id IS NOT NULL),
    'next_expiry_date', (
      SELECT MIN(tx.expires_at)
      FROM public.leave_transactions tx
      WHERE tx.tenant_id = p_tenant_id
        AND tx.employee_id = v_target_emp_id
        AND tx.leave_type_id = lt.id
        AND tx.is_expired = false
        AND tx.expires_at IS NOT NULL
        AND tx.expires_at >= CURRENT_DATE
    ),
    'active_policy_version', (
      SELECT lp.version FROM public.leave_policies lp
      WHERE lp.tenant_id = p_tenant_id AND lp.leave_type_id = lt.id AND lp.is_active = true
      ORDER BY lp.version DESC LIMIT 1
    ),
    'legal_verification_status', COALESCE((
      SELECT lp.legal_verification_status FROM public.leave_policies lp
      WHERE lp.tenant_id = p_tenant_id AND lp.leave_type_id = lt.id AND lp.is_active = true
      ORDER BY lp.version DESC LIMIT 1
    ), 'NEEDS_LEGAL_CONFIGURATION')
  ) ORDER BY lt.sort_order ASC, lt.code ASC), '[]'::jsonb)
  INTO v_breakdowns
  FROM public.leave_types lt
  LEFT JOIN public.leave_balances lb
    ON lb.tenant_id = lt.tenant_id AND lb.leave_type_id = lt.id AND lb.employee_id = v_target_emp_id
  WHERE lt.tenant_id = p_tenant_id
    AND (p_leave_type_id IS NULL OR lt.id = p_leave_type_id);

  SELECT COALESCE(jsonb_agg(to_jsonb(t) ORDER BY t.created_at DESC), '[]'::jsonb)
  INTO v_transactions
  FROM (
    SELECT
      id, tenant_id, employee_id, leave_type_id, transaction_type, quantity,
      effective_date, reference_id, created_by, created_at, reason, source,
      idempotency_key, policy_id, policy_version, expires_at,
      reverses_transaction_id, actor_role, metadata
    FROM public.leave_transactions
    WHERE tenant_id = p_tenant_id
      AND employee_id = v_target_emp_id
      AND (p_leave_type_id IS NULL OR leave_type_id = p_leave_type_id)
    ORDER BY created_at DESC
    LIMIT v_limit
  ) t;

  SELECT COALESCE(jsonb_agg(to_jsonb(r) ORDER BY r.updated_at DESC), '[]'::jsonb)
  INTO v_rules
  FROM public.leave_accrual_rules r
  WHERE r.tenant_id = p_tenant_id;

  RETURN jsonb_build_object(
    'employee_id', v_target_emp_id,
    'breakdowns', v_breakdowns,
    'transactions', v_transactions,
    'accrual_rules', v_rules
  );
END;
$$;

-- -----------------------------------------------------------------------------
-- 16. RPC 9: HR / Manager Balance Overview & Accrual Run History
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_get_hr_leave_balance_overview_v2(
  p_tenant_id uuid,
  p_leave_type_id uuid DEFAULT NULL,
  p_limit integer DEFAULT 100
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_actor_emp public.employees%ROWTYPE;
  v_can_manage boolean;
  v_can_team boolean;
  v_limit integer := LEAST(GREATEST(COALESCE(p_limit, 100), 1), 200);
  v_rows jsonb;
  v_runs jsonb;
  v_rules jsonb;
  v_activation_hist jsonb;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Sesi tidak terautentikasi.'; END IF;
  IF NOT EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.status = 'ACTIVE'
  ) THEN
    RAISE EXCEPTION 'Akses ditolak untuk tenant ini.';
  END IF;

  v_can_manage := public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.balance.manage')
               OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.balance.adjust')
               OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.accrual.run');
  v_can_team := public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.balance.view_team')
             OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.view_team');

  IF NOT (v_can_manage OR v_can_team) THEN
    RAISE EXCEPTION 'Tidak memiliki izin melihat ringkasan saldo karyawan.';
  END IF;

  SELECT * INTO v_actor_emp FROM public.employees WHERE tenant_id = p_tenant_id AND user_id = v_uid LIMIT 1;

  SELECT COALESCE(jsonb_agg(row_json ORDER BY row_json->>'employee_name' ASC), '[]'::jsonb)
  INTO v_rows
  FROM (
    SELECT jsonb_build_object(
      'employee_id', e.id,
      'employee_name', COALESCE(e.full_name, e.employee_code, 'Karyawan'),
      'employment_status', COALESCE(e.employment_status, 'PKWTT'),
      'department_id', e.department_id,
      'job_level_code', jl.code,
      'leave_type_id', lt.id,
      'leave_type_code', lt.code,
      'leave_type_name', lt.name,
      'opening_balance', COALESCE(lb.opening_balance, 0),
      'accrued_balance', COALESCE(lb.accrued_balance, 0),
      'carry_over_balance', COALESCE(lb.carry_over_balance, 0),
      'adjustment_balance', COALESCE(lb.adjustment_balance, 0),
      'used_balance', COALESCE(lb.used_balance, 0),
      'pending_reserved', COALESCE(lb.pending_reserved, 0),
      'expired_units', COALESCE(lb.expired_units, 0),
      'available_balance', COALESCE(lb.available_balance, 0)
    ) AS row_json
    FROM public.employees e
    CROSS JOIN public.leave_types lt
    LEFT JOIN public.job_levels jl ON jl.id = e.job_level_id AND jl.tenant_id = e.tenant_id
    LEFT JOIN public.leave_balances lb
      ON lb.tenant_id = e.tenant_id AND lb.employee_id = e.id AND lb.leave_type_id = lt.id
    WHERE e.tenant_id = p_tenant_id
      AND lt.tenant_id = p_tenant_id
      AND lt.uses_balance = true
      AND (p_leave_type_id IS NULL OR lt.id = p_leave_type_id)
      AND (
        v_can_manage
        OR e.manager_employee_id = v_actor_emp.id
        OR (v_actor_emp.department_id IS NOT NULL AND e.department_id = v_actor_emp.department_id)
      )
    LIMIT v_limit
  ) sub;

  IF v_can_manage THEN
    SELECT COALESCE(jsonb_agg(to_jsonb(r) ORDER BY r.created_at DESC), '[]'::jsonb)
    INTO v_runs
    FROM (
      SELECT * FROM public.leave_accrual_runs
      WHERE tenant_id = p_tenant_id
      ORDER BY created_at DESC LIMIT 30
    ) r;

    SELECT COALESCE(jsonb_agg(to_jsonb(h) ORDER BY h.changed_at DESC), '[]'::jsonb)
    INTO v_activation_hist
    FROM (
      SELECT * FROM public.leave_policy_activation_history
      WHERE tenant_id = p_tenant_id
      ORDER BY changed_at DESC LIMIT 30
    ) h;
  ELSE
    v_runs := '[]'::jsonb;
    v_activation_hist := '[]'::jsonb;
  END IF;

  SELECT COALESCE(jsonb_agg(to_jsonb(ar) ORDER BY ar.updated_at DESC), '[]'::jsonb)
  INTO v_rules
  FROM public.leave_accrual_rules ar
  WHERE ar.tenant_id = p_tenant_id;

  RETURN jsonb_build_object(
    'rows', v_rows,
    'accrual_runs', v_runs,
    'accrual_rules', v_rules,
    'policy_activation_history', v_activation_hist
  );
END;
$$;

-- -----------------------------------------------------------------------------
-- 17. Strict Least-Privilege Execution Grants (Zero PUBLIC / anon)
-- -----------------------------------------------------------------------------
REVOKE ALL ON FUNCTION public.rpc_upsert_leave_accrual_rule_v2(uuid, uuid, text, numeric, numeric, boolean, text, boolean, numeric, integer, integer, integer, text[], text[], date, date, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_leave_accrual_rule_v2(uuid, uuid, text, numeric, numeric, boolean, text, boolean, numeric, integer, integer, integer, text[], text[], date, date, boolean) TO authenticated, service_role;

REVOKE ALL ON FUNCTION public.rpc_set_leave_policy_active_v2(uuid, uuid, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_set_leave_policy_active_v2(uuid, uuid, boolean, text) TO authenticated, service_role;

REVOKE ALL ON FUNCTION public.rpc_grant_opening_balance_v2(uuid, uuid, uuid, numeric, date, date, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_grant_opening_balance_v2(uuid, uuid, uuid, numeric, date, date, text, text) TO authenticated, service_role;

REVOKE ALL ON FUNCTION public.rpc_adjust_leave_balance_v2(uuid, uuid, uuid, numeric, date, text, text, boolean, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_adjust_leave_balance_v2(uuid, uuid, uuid, numeric, date, text, text, boolean, uuid) TO authenticated, service_role;

REVOKE ALL ON FUNCTION public.rpc_run_leave_accrual_v2(uuid, uuid, text, date, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_run_leave_accrual_v2(uuid, uuid, text, date, text) TO authenticated, service_role;

REVOKE ALL ON FUNCTION public.rpc_run_leave_carry_over_and_expiration_v2(uuid, uuid, text, date, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_run_leave_carry_over_and_expiration_v2(uuid, uuid, text, date, text) TO authenticated, service_role;

REVOKE ALL ON FUNCTION public.rpc_reconcile_leave_balance_ledger_v2(uuid, uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_reconcile_leave_balance_ledger_v2(uuid, uuid, uuid) TO authenticated, service_role;

REVOKE ALL ON FUNCTION public.rpc_get_leave_balance_detail_v2(uuid, uuid, uuid, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_leave_balance_detail_v2(uuid, uuid, uuid, integer) TO authenticated, service_role;

REVOKE ALL ON FUNCTION public.rpc_get_hr_leave_balance_overview_v2(uuid, uuid, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_hr_leave_balance_overview_v2(uuid, uuid, integer) TO authenticated, service_role;

-- -----------------------------------------------------------------------------
-- 18. Realtime Publication Enrollment
-- -----------------------------------------------------------------------------
DO $$
DECLARE
  v_tbl text;
BEGIN
  IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
    FOREACH v_tbl IN ARRAY ARRAY[
      'leave_accrual_rules',
      'leave_accrual_runs',
      'leave_policy_activation_history'
    ] LOOP
      IF NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = v_tbl
      ) THEN
        EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', v_tbl);
      END IF;
    END LOOP;
  END IF;
END $$;
