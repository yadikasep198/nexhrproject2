-- =============================================================================
-- NexHR DEMO SEED: PT NUSA MANUFAKTUR INDONESIA (SYNTHETIC DEMO ONLY)
-- IMPORTANT:
--   - Refuses execution in PRODUCTION (app.environment = 'PRODUCTION').
--   - Strictly synthetic data: NO real NIK, NPWP, bank accounts, or PII.
--   - Idempotent (`ON CONFLICT ... DO UPDATE` / `DO NOTHING`) with fixed UUIDs.
--   - Never inherited by newly registered production customer tenants.
-- Structure:
--   1 Demo Company -> 2 Branches (Head Office, Factory Plant)
--   -> 10 Departments -> 20 Employees (exact 2 per department)
-- =============================================================================

DO $$
BEGIN
  IF lower(COALESCE(current_setting('app.environment', true), 'local_dev')) = 'production' THEN
    RAISE EXCEPTION 'DEMO_SEED_BLOCKED: Refusing to seed PT Nusa Manufaktur Indonesia into PRODUCTION.';
  END IF;
END $$;

-- Fixed Demo Identifiers
-- Tenant ID:  11111111-1111-4111-8111-000000000001
-- Company ID: 22222222-2222-4222-8222-000000000001

INSERT INTO public.tenants (id, slug, display_name, status)
VALUES (
  '11111111-1111-4111-8111-000000000001'::uuid,
  'demo-nusa-manufaktur',
  'PT Nusa Manufaktur Indonesia',
  'ACTIVE'
)
ON CONFLICT (id) DO UPDATE
SET
  display_name = EXCLUDED.display_name,
  status = EXCLUDED.status;

INSERT INTO public.companies (
  id, tenant_id, company_code, legal_name, commercial_name, display_name,
  industry, business_type, contact_email, phone, headquarters_address,
  registered_address, operational_address, country, province, city_regency,
  postal_code, timezone, currency, locale, status, is_demo_tenant
)
VALUES (
  '22222222-2222-4222-8222-000000000001'::uuid,
  '11111111-1111-4111-8111-000000000001'::uuid,
  'NMI-DEMO',
  'PT Nusa Manufaktur Indonesia',
  'Nusa Manufaktur',
  'PT Nusa Manufaktur Indonesia',
  'Manufacturing',
  'PT (Sintetis Demo)',
  'demo-hr@nusa-manufaktur-demo.local',
  '+62-21-0000-0001',
  'Kawasan Industri Demo Kav. 10, Bekasi',
  'Gedung Perkantoran Demo Lt. 5, Jakarta Selatan',
  'Kawasan Industri Demo Kav. 10, Bekasi',
  'Indonesia',
  'Jawa Barat',
  'Kabupaten Bekasi',
  '17530',
  'Asia/Jakarta',
  'IDR',
  'id-ID',
  'ACTIVE',
  TRUE
)
ON CONFLICT (id) DO UPDATE
SET
  display_name = EXCLUDED.display_name,
  is_demo_tenant = TRUE;

-- 2 Branches: Head Office & Factory Plant
INSERT INTO public.branches (id, tenant_id, code, name, city, timezone, branch_type, is_archived)
VALUES
  ('33333333-3333-4333-8333-000000000001'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'NMI-HO', 'Head Office', 'Jakarta Selatan', 'Asia/Jakarta', 'HEAD_OFFICE', FALSE),
  ('33333333-3333-4333-8333-000000000002'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'NMI-FAC', 'Factory Plant', 'Kabupaten Bekasi', 'Asia/Jakarta', 'FACTORY', FALSE)
ON CONFLICT (tenant_id, code) DO UPDATE
SET name = EXCLUDED.name, branch_type = EXCLUDED.branch_type;

-- 10 Departments
INSERT INTO public.departments (id, tenant_id, code, name, is_archived)
VALUES
  ('44444444-4444-4444-8444-000000000001'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'PRD', 'Production', FALSE),
  ('44444444-4444-4444-8444-000000000002'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'QC', 'Quality Control', FALSE),
  ('44444444-4444-4444-8444-000000000003'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'MNT', 'Maintenance', FALSE),
  ('44444444-4444-4444-8444-000000000004'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'PPIC', 'PPIC', FALSE),
  ('44444444-4444-4444-8444-000000000005'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'WHS', 'Warehouse & Logistics', FALSE),
  ('44444444-4444-4444-8444-000000000006'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'PRC', 'Purchasing', FALSE),
  ('44444444-4444-4444-8444-000000000007'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'HRGA', 'Human Resources & General Affairs', FALSE),
  ('44444444-4444-4444-8444-000000000008'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'FIN', 'Finance & Accounting', FALSE),
  ('44444444-4444-4444-8444-000000000009'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'SLS', 'Sales & Marketing', FALSE),
  ('44444444-4444-4444-8444-000000000010'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'HSE', 'Health, Safety & Environment', FALSE)
ON CONFLICT (tenant_id, code) DO UPDATE
SET name = EXCLUDED.name;

-- Job Levels (Configurable Grades)
INSERT INTO public.job_levels (id, tenant_id, code, name, rank_order, description)
VALUES
  ('55555555-5555-4555-8555-000000000001'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'LVL-STAFF', 'Staff / Operator', 3, 'Pelaksana operasional & administrasi'),
  ('55555555-5555-4555-8555-000000000002'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'LVL-SPV', 'Supervisor', 5, 'Pengawas tim / lini shift'),
  ('55555555-5555-4555-8555-000000000003'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'LVL-MGR', 'Manager', 7, 'Kepala departemen / unit'),
  ('55555555-5555-4555-8555-000000000004'::uuid, '11111111-1111-4111-8111-000000000001'::uuid, 'LVL-DIR', 'Director', 9, 'Pimpinan eksekutif perusahaan')
ON CONFLICT (tenant_id, code) DO UPDATE
SET name = EXCLUDED.name, rank_order = EXCLUDED.rank_order;

-- 20 Synthetic Employees (Exact 2 per department)
WITH seed_emp(idx, emp_code, full_name, initials, dept_code, branch_code, email, join_dt, work_sched) AS (
  VALUES
    (1, 'NMI-001', 'Bambang Hartono', 'BH', 'PRD', 'NMI-FAC', 'bambang.hartono@nusa-manufaktur-demo.local', '2022-03-01'::date, 'SHIFT-3-PABRIK'),
    (2, 'NMI-002', 'Agus Pratama', 'AP', 'PRD', 'NMI-FAC', 'agus.pratama@nusa-manufaktur-demo.local', '2024-01-15'::date, 'SHIFT-3-PABRIK'),
    (3, 'NMI-003', 'Ratna Sari Dewi', 'RS', 'QC', 'NMI-FAC', 'ratna.sari@nusa-manufaktur-demo.local', '2022-06-10'::date, 'SHIFT-3-PABRIK'),
    (4, 'NMI-004', 'Dimas Prasetyo', 'DP', 'QC', 'NMI-FAC', 'dimas.prasetyo@nusa-manufaktur-demo.local', '2024-04-01'::date, 'SHIFT-3-PABRIK'),
    (5, 'NMI-005', 'Hendra Wijaya', 'HW', 'MNT', 'NMI-FAC', 'hendra.wijaya@nusa-manufaktur-demo.local', '2021-11-01'::date, 'SHIFT-3-PABRIK'),
    (6, 'NMI-006', 'Rizky Maulana', 'RM', 'MNT', 'NMI-FAC', 'rizky.maulana@nusa-manufaktur-demo.local', '2024-07-01'::date, 'SHIFT-3-PABRIK'),
    (7, 'NMI-007', 'Siti Nurhaliza', 'SN', 'PPIC', 'NMI-FAC', 'siti.nurhaliza@nusa-manufaktur-demo.local', '2022-09-12'::date, 'REGULER-PABRIK'),
    (8, 'NMI-008', 'Fajar Nugroho', 'FN', 'PPIC', 'NMI-FAC', 'fajar.nugroho@nusa-manufaktur-demo.local', '2024-08-19'::date, 'REGULER-PABRIK'),
    (9, 'NMI-009', 'Eko Susanto', 'ES', 'WHS', 'NMI-FAC', 'eko.susanto@nusa-manufaktur-demo.local', '2022-02-14'::date, 'SHIFT-GUDANG'),
    (10, 'NMI-010', 'Wahyu Hidayat', 'WH', 'WHS', 'NMI-FAC', 'wahyu.hidayat@nusa-manufaktur-demo.local', '2024-05-06'::date, 'SHIFT-GUDANG'),
    (11, 'NMI-011', 'Maya Puspita', 'MP', 'PRC', 'NMI-HO', 'maya.puspita@nusa-manufaktur-demo.local', '2023-01-09'::date, 'REGULER-HO'),
    (12, 'NMI-012', 'Andi Saputra', 'AS', 'PRC', 'NMI-HO', 'andi.saputra@nusa-manufaktur-demo.local', '2024-09-02'::date, 'REGULER-HO'),
    (13, 'NMI-013', 'Dina Permatasari', 'DP', 'HRGA', 'NMI-HO', 'dina.permatasari@nusa-manufaktur-demo.local', '2021-08-01'::date, 'REGULER-HO'),
    (14, 'NMI-014', 'Taufik Hidayat', 'TH', 'HRGA', 'NMI-FAC', 'taufik.hidayat@nusa-manufaktur-demo.local', '2023-10-01'::date, 'REGULER-PABRIK'),
    (15, 'NMI-015', 'Lestari Wulandari', 'LW', 'FIN', 'NMI-HO', 'lestari.wulandari@nusa-manufaktur-demo.local', '2022-05-16'::date, 'REGULER-HO'),
    (16, 'NMI-016', 'Bagus Santoso', 'BS', 'FIN', 'NMI-HO', 'bagus.santoso@nusa-manufaktur-demo.local', '2024-02-05'::date, 'REGULER-HO'),
    (17, 'NMI-017', 'Kevin Gunawan', 'KG', 'SLS', 'NMI-HO', 'kevin.gunawan@nusa-manufaktur-demo.local', '2022-11-21'::date, 'REGULER-HO'),
    (18, 'NMI-018', 'Nadia Putri', 'NP', 'SLS', 'NMI-HO', 'nadia.putri@nusa-manufaktur-demo.local', '2024-06-10'::date, 'REGULER-HO'),
    (19, 'NMI-019', 'Yusuf Ramadhan', 'YR', 'HSE', 'NMI-FAC', 'yusuf.ramadhan@nusa-manufaktur-demo.local', '2022-04-04'::date, 'REGULER-PABRIK'),
    (20, 'NMI-020', 'Intan Kusuma', 'IK', 'HSE', 'NMI-FAC', 'intan.kusuma@nusa-manufaktur-demo.local', '2024-10-14'::date, 'REGULER-PABRIK')
)
INSERT INTO public.employees (
  id, tenant_id, employee_code, full_name, initials, employment_status,
  department_id, branch_id, work_email, join_date, is_active,
  lifecycle_state, work_schedule_code, is_synthetic_demo
)
SELECT
  ('77777777-7777-4777-8777-' || lpad(s.idx::text, 12, '0'))::uuid,
  '11111111-1111-4111-8111-000000000001'::uuid,
  s.emp_code,
  s.full_name,
  s.initials,
  'PKWTT',
  d.id,
  b.id,
  s.email,
  s.join_dt,
  TRUE,
  'ACTIVE',
  s.work_sched,
  TRUE
FROM seed_emp s
JOIN public.departments d ON d.tenant_id = '11111111-1111-4111-8111-000000000001'::uuid AND d.code = s.dept_code
JOIN public.branches b ON b.tenant_id = '11111111-1111-4111-8111-000000000001'::uuid AND b.code = s.branch_code
ON CONFLICT (tenant_id, employee_code) DO UPDATE
SET
  full_name = EXCLUDED.full_name,
  department_id = EXCLUDED.department_id,
  branch_id = EXCLUDED.branch_id,
  work_schedule_code = EXCLUDED.work_schedule_code,
  is_synthetic_demo = TRUE;

-- Safe Demo Cleanup (ONLY removes synthetic demo tenant rows; never touches customer tenants)
CREATE OR REPLACE FUNCTION public.cleanup_pt_nusa_manufaktur_demo(p_confirm TEXT)
RETURNS INT
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_demo_tenant CONSTANT UUID := '11111111-1111-4111-8111-000000000001'::uuid;
  v_deleted INT := 0;
BEGIN
  IF lower(COALESCE(current_setting('app.environment', true), 'local_dev')) = 'production' THEN
    RAISE EXCEPTION 'Refusing demo cleanup in PRODUCTION.';
  END IF;
  IF p_confirm IS DISTINCT FROM 'CONFIRM_CLEANUP_DEMO_NMI' THEN
    RAISE EXCEPTION 'Invalid confirmation token.';
  END IF;

  DELETE FROM public.reporting_lines WHERE tenant_id = v_demo_tenant;
  DELETE FROM public.employees WHERE tenant_id = v_demo_tenant AND is_synthetic_demo = TRUE;
  GET DIAGNOSTICS v_deleted = ROW_COUNT;
  RETURN v_deleted;
END;
$$;

REVOKE ALL ON FUNCTION public.cleanup_pt_nusa_manufaktur_demo(TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.cleanup_pt_nusa_manufaktur_demo(TEXT) TO service_role;
