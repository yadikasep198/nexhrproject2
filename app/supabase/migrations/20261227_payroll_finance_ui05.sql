-- NEXHR PHASE UI-05 — PAYROLL & FINANCE, CALCULATION SNAPSHOTS, BPJS, PPh 21, THR, DISBURSEMENT & PAYSLIPS
-- Reuses UI-01E/01F/02/03/04 tables (employees, departments, branches, approval_instances, permissions, audit_logs).
-- All money columns use NUMERIC(18,2) — NEVER float/double.
-- Status: Draft SQL — NOT yet executed against live Supabase (BLOCKED: live credentials unavailable).

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- =========================================================================
-- 1. SEED GRANULAR PAYROLL & FINANCE PBAC PERMISSIONS
-- =========================================================================

INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('payroll.dashboard.view', 'payroll', 'Lihat ringkasan dashboard payroll sesuai scope', TRUE),
  ('payroll.period.view', 'payroll', 'Lihat daftar & status periode payroll', TRUE),
  ('payroll.period.manage', 'payroll', 'Buat & kelola periode payroll sebelum terkunci', TRUE),
  ('payroll.period.close', 'payroll', 'Tutup & kunci periode payroll selesai', TRUE),
  ('payroll.profile.view', 'payroll', 'Lihat profil payroll karyawan dalam scope', TRUE),
  ('payroll.profile.manage', 'payroll', 'Ajukan perubahan profil gaji karyawan ber-histori', TRUE),
  ('payroll.view_salary', 'payroll', 'Akses nominal gaji (terpisah dari profil HR)', TRUE),
  ('payroll.bank.view_unmasked', 'payroll', 'Lihat nomor rekening bank penuh untuk pembayaran', TRUE),
  ('payroll.tax.view', 'payroll', 'Lihat informasi pajak & NPWP/PTKP karyawan', TRUE),
  ('payroll.component.view', 'payroll', 'Lihat struktur dan komponen penghasilan/potongan', FALSE),
  ('payroll.component.manage', 'payroll', 'Kelola komponen gaji berbasis formula aman', TRUE),
  ('payroll.calculate', 'payroll', 'Jalankan kalkulasi / simulasi payroll deterministik', TRUE),
  ('payroll.run.submit', 'payroll', 'Kirim payroll run ke antrean approval', TRUE),
  ('payroll.approve', 'payroll', 'Setujui atau tolak payroll run (maker-checker)', TRUE),
  ('payroll.lock', 'payroll', 'Kunci payroll run setelah persetujuan akhir', TRUE),
  ('payroll.payment.view', 'payroll', 'Lihat status batch pembayaran & rekonsiliasi', TRUE),
  ('payroll.payment.manage', 'payroll', 'Siapkan payment batch & jadwalkan retry gagal', TRUE),
  ('payroll.payment.confirm', 'payroll', 'Konfirmasi referensi pembayaran manual', TRUE),
  ('payroll.payslip.view_own', 'payroll', 'Lihat slip gaji pribadi milik sendiri', FALSE),
  ('payroll.payslip.view_all', 'payroll', 'Lihat seluruh slip gaji dalam scope tenant', TRUE),
  ('payroll.reimbursement.view', 'payroll', 'Lihat klaim reimbursement karyawan', TRUE),
  ('payroll.reimbursement.approve', 'payroll', 'Setujui/tolak klaim reimbursement', TRUE),
  ('payroll.correction.submit', 'payroll', 'Ajukan permintaan koreksi payroll terkunci', TRUE),
  ('payroll.correction.approve', 'payroll', 'Setujui/tolak koreksi payroll', TRUE),
  ('payroll.report.view', 'payroll', 'Lihat laporan payroll & rekonsiliasi', TRUE),
  ('payroll.report.export', 'payroll', 'Ekspor laporan payroll CSV/XLSX/PDF di server', TRUE),
  ('payroll.accounting.view', 'payroll', 'Lihat jurnal alokasi akuntansi payroll', TRUE),
  ('payroll.audit.view', 'payroll', 'Lihat histori audit payroll', TRUE),
  ('payroll.regulatory.view', 'payroll', 'Lihat inventaris regulasi payroll Indonesia', FALSE)
ON CONFLICT (code) DO NOTHING;

-- =========================================================================
-- 2. VERSIONED RULE TABLES (BPJS & PPh 21)
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.bpjs_rule_versions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  version TEXT NOT NULL UNIQUE,
  source_regulation TEXT NOT NULL,
  effective_date DATE NOT NULL,
  end_date DATE,
  kes_employer_pct NUMERIC(5,2) NOT NULL,
  kes_employee_pct NUMERIC(5,2) NOT NULL,
  kes_salary_cap NUMERIC(18,2) NOT NULL,
  jht_employer_pct NUMERIC(5,2) NOT NULL,
  jht_employee_pct NUMERIC(5,2) NOT NULL,
  jp_employer_pct NUMERIC(5,2) NOT NULL,
  jp_employee_pct NUMERIC(5,2) NOT NULL,
  jp_salary_cap NUMERIC(18,2) NOT NULL,
  jkm_employer_pct NUMERIC(5,2) NOT NULL,
  jkp_info_cap NUMERIC(18,2) NOT NULL,
  is_verified_for_production BOOLEAN NOT NULL DEFAULT FALSE,
  verified_date DATE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.tax_rule_versions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  version TEXT NOT NULL UNIQUE,
  source_regulation TEXT NOT NULL,
  effective_date DATE NOT NULL,
  end_date DATE,
  bracket_payload JSONB NOT NULL,
  is_verified_for_production BOOLEAN NOT NULL DEFAULT FALSE,
  verified_date DATE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =========================================================================
-- 3. PAYROLL PERIODS, STRUCTURES, PROFILES & HISTORY
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.payroll_periods (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  company_id UUID,
  branch_id UUID REFERENCES public.branches(id) ON DELETE SET NULL,
  name TEXT NOT NULL,
  frequency TEXT NOT NULL CHECK (frequency IN ('MONTHLY', 'WEEKLY', 'BIWEEKLY', 'CUSTOM')),
  start_date DATE NOT NULL,
  end_date DATE NOT NULL,
  cut_off_date DATE NOT NULL,
  payment_date DATE NOT NULL,
  tax_month INT NOT NULL CHECK (tax_month BETWEEN 1 AND 12),
  status TEXT NOT NULL CHECK (status IN ('DRAFT','CALCULATING','VALIDATION_REQUIRED','PENDING_APPROVAL','APPROVED','PROCESSING_PAYMENT','PARTIALLY_PAID','PAID','REJECTED','LOCKED')) DEFAULT 'DRAFT',
  is_locked BOOLEAN NOT NULL DEFAULT FALSE,
  created_by_user_id UUID NOT NULL REFERENCES auth.users(id),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (end_date >= start_date)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_payroll_periods_scope ON public.payroll_periods(tenant_id, COALESCE(branch_id, '00000000-0000-0000-0000-000000000000'::uuid), start_date, end_date);

CREATE TABLE IF NOT EXISTS public.salary_structures (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  name TEXT NOT NULL,
  grade TEXT NOT NULL,
  effective_date DATE NOT NULL,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, name, grade)
);

CREATE TABLE IF NOT EXISTS public.salary_components (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  category TEXT NOT NULL CHECK (category IN ('EARNING', 'DEDUCTION')),
  formula_type TEXT NOT NULL CHECK (formula_type IN ('FIXED','PERCENT_OF_BASIC','PERCENT_OF_GROSS','DAILY_RATE','HOURLY_OVERTIME')),
  default_value NUMERIC(18,4) NOT NULL CHECK (default_value >= 0),
  is_taxable BOOLEAN NOT NULL DEFAULT TRUE,
  included_in_bpjs_kes_base BOOLEAN NOT NULL DEFAULT FALSE,
  included_in_bpjs_tk_base BOOLEAN NOT NULL DEFAULT FALSE,
  is_fixed BOOLEAN NOT NULL DEFAULT TRUE,
  is_recurring BOOLEAN NOT NULL DEFAULT TRUE,
  effective_date DATE NOT NULL,
  requires_approval BOOLEAN NOT NULL DEFAULT TRUE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE TABLE IF NOT EXISTS public.salary_profiles (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  branch_id UUID REFERENCES public.branches(id) ON DELETE SET NULL,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  structure_id UUID REFERENCES public.salary_structures(id) ON DELETE SET NULL,
  salary_type TEXT NOT NULL CHECK (salary_type IN ('MONTHLY', 'DAILY')) DEFAULT 'MONTHLY',
  basic_salary NUMERIC(18,2) NOT NULL CHECK (basic_salary >= 0),
  fixed_allowance NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (fixed_allowance >= 0),
  effective_date DATE NOT NULL,
  bank_name TEXT,
  bank_account_encrypted TEXT, -- Encrypt at rest / expose masked in general views
  bank_account_last4 TEXT,
  bank_verified BOOLEAN NOT NULL DEFAULT FALSE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, employee_id, effective_date)
);

CREATE TABLE IF NOT EXISTS public.tax_profiles (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  npwp_encrypted TEXT,
  npwp_masked TEXT,
  ptkp_status TEXT NOT NULL CHECK (ptkp_status IN ('TK/0','TK/1','K/0','TK/2','TK/3','K/1','K/2','K/3')),
  tax_method TEXT NOT NULL CHECK (tax_method IN ('GROSS','GROSS_UP','NET')) DEFAULT 'GROSS',
  is_permanent_employee BOOLEAN NOT NULL DEFAULT TRUE,
  tax_verified BOOLEAN NOT NULL DEFAULT FALSE,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, employee_id)
);

CREATE TABLE IF NOT EXISTS public.bpjs_profiles (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  kes_enrolled BOOLEAN NOT NULL DEFAULT TRUE,
  jht_enrolled BOOLEAN NOT NULL DEFAULT TRUE,
  jp_enrolled BOOLEAN NOT NULL DEFAULT TRUE,
  jkk_rate_pct NUMERIC(5,2) NOT NULL DEFAULT 0.24,
  jkm_enrolled BOOLEAN NOT NULL DEFAULT TRUE,
  bpjs_verified BOOLEAN NOT NULL DEFAULT FALSE,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, employee_id)
);

-- =========================================================================
-- 4. PAYROLL RUNS, SNAPSHOTS, EXCEPTIONS, CORRECTIONS, PAYMENTS & PAYSLIPS
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.payroll_runs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  period_id UUID NOT NULL REFERENCES public.payroll_periods(id) ON DELETE RESTRICT,
  run_code TEXT NOT NULL,
  idempotency_key TEXT NOT NULL,
  engine_version TEXT NOT NULL,
  formula_version TEXT NOT NULL,
  bpjs_rule_version TEXT NOT NULL,
  tax_rule_version TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('DRAFT','CALCULATING','VALIDATION_REQUIRED','PENDING_APPROVAL','APPROVED','PROCESSING_PAYMENT','PARTIALLY_PAID','PAID','REJECTED','LOCKED')) DEFAULT 'DRAFT',
  maker_user_id UUID NOT NULL REFERENCES auth.users(id),
  checker_user_id UUID REFERENCES auth.users(id),
  approved_at TIMESTAMPTZ,
  rejection_reason TEXT,
  total_gross NUMERIC(18,2) NOT NULL DEFAULT 0,
  total_deductions NUMERIC(18,2) NOT NULL DEFAULT 0,
  total_net NUMERIC(18,2) NOT NULL DEFAULT 0,
  total_bpjs_employer NUMERIC(18,2) NOT NULL DEFAULT 0,
  total_bpjs_employee NUMERIC(18,2) NOT NULL DEFAULT 0,
  total_pph21 NUMERIC(18,2) NOT NULL DEFAULT 0,
  input_snapshot_hash TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);

CREATE TABLE IF NOT EXISTS public.payroll_run_items (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  run_id UUID NOT NULL REFERENCES public.payroll_runs(id) ON DELETE CASCADE,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  gross_earnings NUMERIC(18,2) NOT NULL,
  total_deductions NUMERIC(18,2) NOT NULL,
  net_salary NUMERIC(18,2) NOT NULL,
  overtime_pay NUMERIC(18,2) NOT NULL DEFAULT 0,
  bpjs_employee NUMERIC(18,2) NOT NULL DEFAULT 0,
  bpjs_employer NUMERIC(18,2) NOT NULL DEFAULT 0,
  pph21_amount NUMERIC(18,2) NOT NULL DEFAULT 0,
  pph21_breakdown_note TEXT NOT NULL DEFAULT '',
  reimbursement_total NUMERIC(18,2) NOT NULL DEFAULT 0,
  UNIQUE (tenant_id, run_id, employee_id)
);

CREATE TABLE IF NOT EXISTS public.payroll_calculation_details (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  run_item_id UUID NOT NULL REFERENCES public.payroll_run_items(id) ON DELETE CASCADE,
  component_code TEXT NOT NULL,
  label TEXT NOT NULL,
  category TEXT NOT NULL CHECK (category IN ('EARNING', 'DEDUCTION')),
  amount NUMERIC(18,2) NOT NULL,
  is_taxable BOOLEAN NOT NULL,
  is_employer_only BOOLEAN NOT NULL DEFAULT FALSE,
  explanation TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS public.payroll_exceptions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  run_id UUID NOT NULL REFERENCES public.payroll_runs(id) ON DELETE CASCADE,
  employee_id UUID REFERENCES public.employees(id) ON DELETE SET NULL,
  exception_type TEXT NOT NULL,
  severity TEXT NOT NULL CHECK (severity IN ('INFO','WARNING','CRITICAL')),
  message TEXT NOT NULL,
  is_resolved BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.payroll_corrections (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  run_id UUID NOT NULL REFERENCES public.payroll_runs(id) ON DELETE RESTRICT,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  field_label TEXT NOT NULL,
  previous_value NUMERIC(18,2) NOT NULL,
  corrected_value NUMERIC(18,2) NOT NULL,
  reason TEXT NOT NULL,
  requester_user_id UUID NOT NULL REFERENCES auth.users(id),
  approver_user_id UUID REFERENCES auth.users(id),
  status TEXT NOT NULL CHECK (status IN ('PENDING_APPROVAL','APPROVED','REJECTED')) DEFAULT 'PENDING_APPROVAL',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.reimbursement_requests (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  category TEXT NOT NULL,
  description TEXT NOT NULL,
  amount NUMERIC(18,2) NOT NULL CHECK (amount > 0),
  receipt_storage_path_private TEXT,
  approval_status TEXT NOT NULL CHECK (approval_status IN ('PENDING','APPROVED','REJECTED')) DEFAULT 'PENDING',
  payment_status TEXT NOT NULL CHECK (payment_status IN ('UNPAID','INCLUDED_IN_PAYROLL','PAID')) DEFAULT 'UNPAID',
  is_duplicate_flagged BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (receipt_storage_path_private IS NULL OR (receipt_storage_path_private NOT LIKE 'http%' AND receipt_storage_path_private NOT LIKE '%/public/%'))
);

CREATE TABLE IF NOT EXISTS public.thr_records (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  period_label TEXT NOT NULL,
  months_of_service INT NOT NULL CHECK (months_of_service >= 0),
  monthly_wage_basis NUMERIC(18,2) NOT NULL,
  thr_amount NUMERIC(18,2) NOT NULL,
  formula_explanation TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('DRAFT','PENDING_APPROVAL','APPROVED','PAID')) DEFAULT 'DRAFT',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.payment_batches (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  run_id UUID NOT NULL REFERENCES public.payroll_runs(id) ON DELETE RESTRICT,
  batch_code TEXT NOT NULL,
  payment_date DATE NOT NULL,
  payment_method TEXT NOT NULL,
  total_amount NUMERIC(18,2) NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('NOT_PREPARED','PREPARED','PENDING_APPROVAL','READY_FOR_PAYMENT','PROCESSING','PARTIALLY_PAID','PAID','FAILED','CANCELLED')) DEFAULT 'PREPARED',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, batch_code)
);

CREATE TABLE IF NOT EXISTS public.payment_transactions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  batch_id UUID NOT NULL REFERENCES public.payment_batches(id) ON DELETE CASCADE,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  bank_name TEXT NOT NULL,
  masked_account TEXT NOT NULL,
  amount NUMERIC(18,2) NOT NULL CHECK (amount >= 0),
  status TEXT NOT NULL CHECK (status IN ('READY_FOR_PAYMENT','PROCESSING','PAID','FAILED','CANCELLED')) DEFAULT 'READY_FOR_PAYMENT',
  payment_reference TEXT,
  failure_reason TEXT,
  confirmed_by_user_id UUID REFERENCES auth.users(id),
  confirmed_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS public.payslips (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  run_item_id UUID NOT NULL REFERENCES public.payroll_run_items(id) ON DELETE RESTRICT,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  period_label TEXT NOT NULL,
  private_storage_path TEXT NOT NULL,
  issued_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (private_storage_path NOT LIKE 'http%' AND private_storage_path NOT LIKE '%/public/%')
);

CREATE TABLE IF NOT EXISTS public.payroll_audit_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  actor_user_id UUID NOT NULL REFERENCES auth.users(id),
  action TEXT NOT NULL,
  target_type TEXT NOT NULL,
  target_id TEXT NOT NULL,
  detail JSONB NOT NULL DEFAULT '{}'::jsonb,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =========================================================================
-- 5. ATOMIC MAKER-CHECKER RPC (ANTI SELF-APPROVAL, NO DOUBLE APPROVAL)
-- =========================================================================

CREATE OR REPLACE FUNCTION public.rpc_approve_payroll_run(
  p_run_id UUID,
  p_approve BOOLEAN,
  p_rejection_reason TEXT DEFAULT ''
)
RETURNS public.payroll_runs
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_run public.payroll_runs%ROWTYPE;
BEGIN
  SELECT * INTO v_run FROM public.payroll_runs WHERE id = p_run_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Payroll run not found';
  END IF;

  IF NOT public.has_tenant_permission(v_run.tenant_id, 'payroll.approve') THEN
    RAISE EXCEPTION 'Unauthorized: payroll.approve required';
  END IF;

  IF v_run.maker_user_id = auth.uid() THEN
    RAISE EXCEPTION 'Self-approval forbidden (maker-checker enforced)';
  END IF;

  IF v_run.status <> 'PENDING_APPROVAL' THEN
    RAISE EXCEPTION 'Duplicate or invalid transition from status %', v_run.status;
  END IF;

  IF NOT p_approve AND length(trim(COALESCE(p_rejection_reason, ''))) < 5 THEN
    RAISE EXCEPTION 'Rejection reason must be at least 5 characters';
  END IF;

  UPDATE public.payroll_runs
  SET status = CASE WHEN p_approve THEN 'LOCKED' ELSE 'REJECTED' END,
      checker_user_id = auth.uid(),
      approved_at = now(),
      rejection_reason = CASE WHEN p_approve THEN NULL ELSE trim(p_rejection_reason) END
  WHERE id = v_run.id
  RETURNING * INTO v_run;

  INSERT INTO public.payroll_audit_logs (tenant_id, actor_user_id, action, target_type, target_id, detail)
  VALUES (
    v_run.tenant_id,
    auth.uid(),
    CASE WHEN p_approve THEN 'RUN_APPROVED_LOCKED' ELSE 'RUN_REJECTED' END,
    'payroll_runs',
    v_run.id::text,
    jsonb_build_object('reason', p_rejection_reason)
  );

  RETURN v_run;
END;
$$;

-- =========================================================================
-- 6. STRICT ROW LEVEL SECURITY (TENANT + SALARY/TAX/BANK + OWN PAYSLIP)
-- =========================================================================

ALTER TABLE public.payroll_periods ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.salary_structures ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.salary_components ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.salary_profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.tax_profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.bpjs_profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_runs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_run_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_calculation_details ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_exceptions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_corrections ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.reimbursement_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.thr_records ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payment_batches ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payment_transactions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payslips ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_audit_logs ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS payroll_periods_select ON public.payroll_periods;
CREATE POLICY payroll_periods_select ON public.payroll_periods FOR SELECT TO authenticated
  USING (public.has_tenant_permission(tenant_id, 'payroll.period.view'));

DROP POLICY IF EXISTS salary_profiles_select ON public.salary_profiles;
CREATE POLICY salary_profiles_select ON public.salary_profiles FOR SELECT TO authenticated
  USING (public.has_tenant_permission(tenant_id, 'payroll.view_salary'));

DROP POLICY IF EXISTS tax_profiles_select ON public.tax_profiles;
CREATE POLICY tax_profiles_select ON public.tax_profiles FOR SELECT TO authenticated
  USING (public.has_tenant_permission(tenant_id, 'payroll.tax.view'));

DROP POLICY IF EXISTS bpjs_profiles_select ON public.bpjs_profiles;
CREATE POLICY bpjs_profiles_select ON public.bpjs_profiles FOR SELECT TO authenticated
  USING (public.has_tenant_permission(tenant_id, 'payroll.profile.view'));

DROP POLICY IF EXISTS salary_components_select ON public.salary_components;
CREATE POLICY salary_components_select ON public.salary_components FOR SELECT TO authenticated
  USING (public.has_tenant_permission(tenant_id, 'payroll.component.view'));

DROP POLICY IF EXISTS payroll_runs_select ON public.payroll_runs;
CREATE POLICY payroll_runs_select ON public.payroll_runs FOR SELECT TO authenticated
  USING (public.has_tenant_permission(tenant_id, 'payroll.view_salary'));

DROP POLICY IF EXISTS payroll_run_items_select ON public.payroll_run_items;
CREATE POLICY payroll_run_items_select ON public.payroll_run_items FOR SELECT TO authenticated
  USING (public.has_tenant_permission(tenant_id, 'payroll.view_salary'));

DROP POLICY IF EXISTS payment_batches_select ON public.payment_batches;
CREATE POLICY payment_batches_select ON public.payment_batches FOR SELECT TO authenticated
  USING (public.has_tenant_permission(tenant_id, 'payroll.payment.view'));

DROP POLICY IF EXISTS payment_tx_select ON public.payment_transactions;
CREATE POLICY payment_tx_select ON public.payment_transactions FOR SELECT TO authenticated
  USING (public.has_tenant_permission(tenant_id, 'payroll.payment.view'));

DROP POLICY IF EXISTS payslips_select_own_or_all ON public.payslips;
CREATE POLICY payslips_select_own_or_all ON public.payslips FOR SELECT TO authenticated
  USING (
    public.has_tenant_permission(tenant_id, 'payroll.payslip.view_all')
    OR EXISTS (
      SELECT 1 FROM public.employees e
      WHERE e.id = payslips.employee_id
        AND e.tenant_id = payslips.tenant_id
        AND e.auth_user_id = auth.uid()
    )
  );

DROP POLICY IF EXISTS payroll_audit_select ON public.payroll_audit_logs;
CREATE POLICY payroll_audit_select ON public.payroll_audit_logs FOR SELECT TO authenticated
  USING (public.has_tenant_permission(tenant_id, 'payroll.audit.view'));

-- =========================================================================
-- 7. PRIVATE STORAGE BUCKET NOTE (payslips-private)
-- =========================================================================
-- Bucket `payslips-private` MUST be created with public = false.
-- File path format: payslips-private/{tenant_id}/{employee_id}/{yyyy-mm}.pdf
-- Never allow public read; issue short-lived signed URLs via Edge Function
-- checking ownership (auth.uid() == employee.user_id) or `payroll.payslip.view_all`.

-- =========================================================================
-- 8. ROLLBACK GUIDE (manual execution only; verify backups first)
-- =========================================================================
-- DROP FUNCTION IF EXISTS public.rpc_approve_payroll_run(UUID, BOOLEAN, TEXT);
-- DROP TABLE IF EXISTS public.payroll_audit_logs, public.payslips, public.payment_transactions,
--   public.payment_batches, public.thr_records, public.reimbursement_requests,
--   public.payroll_corrections, public.payroll_exceptions, public.payroll_calculation_details,
--   public.payroll_run_items, public.payroll_runs, public.bpjs_profiles, public.tax_profiles,
--   public.salary_profiles, public.salary_components, public.salary_structures,
--   public.payroll_periods, public.tax_rule_versions, public.bpjs_rule_versions;
-- DELETE FROM public.permissions WHERE code LIKE 'payroll.%';
