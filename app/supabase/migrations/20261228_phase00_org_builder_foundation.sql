-- =============================================================================
-- NexHR Migration: PHASE 00 — MULTI-TENANT FOUNDATION & DYNAMIC ORG BUILDER
-- Date: 2026-12-28
-- Strictly additive & idempotent. Reuses existing tenants, companies, branches,
-- departments, positions, employees, memberships, roles, permissions tables.
-- Security:
--   - Enforces strict tenant_id isolation via RLS on all new tables.
--   - Prevents self-reporting & circular reporting lines via DB trigger & RPC.
--   - Separates application roles (`memberships`/`roles`) from org positions.
--   - Zero `TO anon` policies. Every `CREATE POLICY` preceded by `DROP POLICY IF EXISTS`.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- -----------------------------------------------------------------------------
-- 1. Extend Company Profile & Branch Types (Tenant-Configurable, Zero Hardcoding)
-- -----------------------------------------------------------------------------
ALTER TABLE IF EXISTS public.companies
  ADD COLUMN IF NOT EXISTS company_code TEXT,
  ADD COLUMN IF NOT EXISTS commercial_name TEXT,
  ADD COLUMN IF NOT EXISTS business_type TEXT,
  ADD COLUMN IF NOT EXISTS website TEXT,
  ADD COLUMN IF NOT EXISTS registered_address TEXT,
  ADD COLUMN IF NOT EXISTS operational_address TEXT,
  ADD COLUMN IF NOT EXISTS country TEXT NOT NULL DEFAULT 'Indonesia',
  ADD COLUMN IF NOT EXISTS province TEXT,
  ADD COLUMN IF NOT EXISTS city_regency TEXT,
  ADD COLUMN IF NOT EXISTS postal_code TEXT,
  ADD COLUMN IF NOT EXISTS status TEXT NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('DRAFT', 'ACTIVE', 'SUSPENDED', 'ARCHIVED')),
  ADD COLUMN IF NOT EXISTS registration_date DATE NOT NULL DEFAULT CURRENT_DATE,
  ADD COLUMN IF NOT EXISTS subscription_id UUID NULL,
  ADD COLUMN IF NOT EXISTS logo_storage_path TEXT NULL,
  ADD COLUMN IF NOT EXISTS is_demo_tenant BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE IF EXISTS public.branches
  ADD COLUMN IF NOT EXISTS branch_type TEXT NOT NULL DEFAULT 'CUSTOM'
    CHECK (branch_type IN ('HEAD_OFFICE', 'FACTORY', 'WAREHOUSE', 'RETAIL_OUTLET', 'REGIONAL_OFFICE', 'CUSTOM')),
  ADD COLUMN IF NOT EXISTS custom_type_label TEXT NULL,
  ADD COLUMN IF NOT EXISTS is_archived BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ NULL;

-- -----------------------------------------------------------------------------
-- 2. Optional Hierarchical Divisions / Subdepartments / Teams / Units
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.divisions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  parent_division_id UUID NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  unit_level TEXT NOT NULL DEFAULT 'DIVISION'
    CHECK (unit_level IN ('DIVISION', 'SUBDEPARTMENT', 'TEAM', 'UNIT')),
  code TEXT NOT NULL CHECK (char_length(trim(code)) > 0),
  name TEXT NOT NULL CHECK (char_length(trim(name)) > 0),
  head_employee_id UUID NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  effective_date DATE NOT NULL DEFAULT CURRENT_DATE,
  is_archived BOOLEAN NOT NULL DEFAULT FALSE,
  archived_at TIMESTAMPTZ NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE INDEX IF NOT EXISTS idx_divisions_tenant_active
  ON public.divisions (tenant_id, is_archived, unit_level);

ALTER TABLE public.divisions ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "divisions_select_tenant" ON public.divisions;
CREATE POLICY "divisions_select_tenant"
  ON public.divisions
  FOR SELECT
  TO authenticated
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS "divisions_manage_tenant" ON public.divisions;
CREATE POLICY "divisions_manage_tenant"
  ON public.divisions
  FOR ALL
  TO authenticated
  USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      public.has_tenant_permission(tenant_id, 'tenant.company.manage')
      OR public.has_tenant_permission(tenant_id, 'hr.org.manage')
    )
  )
  WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      public.has_tenant_permission(tenant_id, 'tenant.company.manage')
      OR public.has_tenant_permission(tenant_id, 'hr.org.manage')
    )
  );

-- -----------------------------------------------------------------------------
-- 3. Configurable Job Levels / Grades (Tenant-Owned)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.job_levels (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  code TEXT NOT NULL CHECK (char_length(trim(code)) > 0),
  name TEXT NOT NULL CHECK (char_length(trim(name)) > 0),
  rank_order INT NOT NULL DEFAULT 10 CHECK (rank_order >= 1),
  description TEXT NOT NULL DEFAULT '',
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  is_archived BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE INDEX IF NOT EXISTS idx_job_levels_tenant_rank
  ON public.job_levels (tenant_id, rank_order)
  WHERE is_archived = FALSE;

ALTER TABLE public.job_levels ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "job_levels_select_tenant" ON public.job_levels;
CREATE POLICY "job_levels_select_tenant"
  ON public.job_levels
  FOR SELECT
  TO authenticated
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS "job_levels_manage_tenant" ON public.job_levels;
CREATE POLICY "job_levels_manage_tenant"
  ON public.job_levels
  FOR ALL
  TO authenticated
  USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      public.has_tenant_permission(tenant_id, 'tenant.company.manage')
      OR public.has_tenant_permission(tenant_id, 'hr.org.manage')
    )
  )
  WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      public.has_tenant_permission(tenant_id, 'tenant.company.manage')
      OR public.has_tenant_permission(tenant_id, 'hr.org.manage')
    )
  );

-- -----------------------------------------------------------------------------
-- 4. Link Departments, Positions & Employees to Dynamic Org Builder Units
-- -----------------------------------------------------------------------------
ALTER TABLE IF EXISTS public.departments
  ADD COLUMN IF NOT EXISTS division_id UUID NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS head_employee_id UUID NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS is_archived BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ NULL;

ALTER TABLE IF EXISTS public.positions
  ADD COLUMN IF NOT EXISTS name TEXT NULL,
  ADD COLUMN IF NOT EXISTS title TEXT NULL,
  ADD COLUMN IF NOT EXISTS department_id UUID NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS division_id UUID NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS job_level_id UUID NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS is_archived BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE IF EXISTS public.employees
  ADD COLUMN IF NOT EXISTS division_id UUID NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS job_level_id UUID NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS employment_type TEXT NOT NULL DEFAULT 'FULL_TIME',
  ADD COLUMN IF NOT EXISTS lifecycle_state TEXT NOT NULL DEFAULT 'ACTIVE'
    CHECK (lifecycle_state IN ('DRAFT', 'ACTIVE', 'ON_LEAVE', 'SUSPENDED', 'RESIGNED', 'TERMINATED', 'ARCHIVED')),
  ADD COLUMN IF NOT EXISTS work_schedule_code TEXT NULL,
  ADD COLUMN IF NOT EXISTS is_synthetic_demo BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ NULL;

-- -----------------------------------------------------------------------------
-- 5. Historical Reporting Lines + Anti-Cycle & Same-Tenant Trigger
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.reporting_lines (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE CASCADE,
  manager_employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE CASCADE,
  effective_from DATE NOT NULL DEFAULT CURRENT_DATE,
  effective_to DATE NULL,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_by UUID NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (employee_id <> manager_employee_id),
  CHECK (effective_to IS NULL OR effective_to >= effective_from)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_reporting_lines_active_emp
  ON public.reporting_lines (tenant_id, employee_id)
  WHERE is_active = TRUE;

ALTER TABLE public.reporting_lines ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "reporting_lines_select_tenant" ON public.reporting_lines;
CREATE POLICY "reporting_lines_select_tenant"
  ON public.reporting_lines
  FOR SELECT
  TO authenticated
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS "reporting_lines_manage_tenant" ON public.reporting_lines;
CREATE POLICY "reporting_lines_manage_tenant"
  ON public.reporting_lines
  FOR ALL
  TO authenticated
  USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      public.has_tenant_permission(tenant_id, 'tenant.company.manage')
      OR public.has_tenant_permission(tenant_id, 'hr.org.manage')
    )
  )
  WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      public.has_tenant_permission(tenant_id, 'tenant.company.manage')
      OR public.has_tenant_permission(tenant_id, 'hr.org.manage')
    )
  );

CREATE OR REPLACE FUNCTION public.trg_validate_reporting_line()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_emp_tenant UUID;
  v_mgr_tenant UUID;
  v_has_cycle BOOLEAN;
BEGIN
  IF NEW.employee_id = NEW.manager_employee_id THEN
    RAISE EXCEPTION 'Self-reporting is prohibited (employee_id = manager_employee_id)';
  END IF;

  SELECT tenant_id INTO v_emp_tenant FROM public.employees WHERE id = NEW.employee_id;
  SELECT tenant_id INTO v_mgr_tenant FROM public.employees WHERE id = NEW.manager_employee_id;

  IF v_emp_tenant IS NULL OR v_mgr_tenant IS NULL THEN
    RAISE EXCEPTION 'Employee or manager not found';
  END IF;

  IF v_emp_tenant <> NEW.tenant_id OR v_mgr_tenant <> NEW.tenant_id THEN
    RAISE EXCEPTION 'Cross-tenant reporting line is prohibited';
  END IF;

  IF NEW.is_active THEN
    WITH RECURSIVE chain AS (
      SELECT NEW.manager_employee_id AS node_id, 1 AS depth
      UNION ALL
      SELECT rl.manager_employee_id, c.depth + 1
      FROM public.reporting_lines rl
      JOIN chain c ON rl.employee_id = c.node_id
      WHERE rl.tenant_id = NEW.tenant_id
        AND rl.is_active = TRUE
        AND rl.id IS DISTINCT FROM NEW.id
        AND c.depth < 64
    )
    SELECT EXISTS (SELECT 1 FROM chain WHERE node_id = NEW.employee_id)
    INTO v_has_cycle;

    IF v_has_cycle THEN
      RAISE EXCEPTION 'Circular reporting relationship detected';
    END IF;
  END IF;

  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_reporting_lines_validate ON public.reporting_lines;
CREATE TRIGGER trg_reporting_lines_validate
  BEFORE INSERT OR UPDATE ON public.reporting_lines
  FOR EACH ROW
  EXECUTE FUNCTION public.trg_validate_reporting_line();

CREATE OR REPLACE FUNCTION public.rpc_assign_reporting_line(
  p_tenant_id UUID,
  p_employee_id UUID,
  p_manager_employee_id UUID,
  p_effective_from DATE DEFAULT CURRENT_DATE
)
RETURNS public.reporting_lines
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_row public.reporting_lines;
BEGIN
  IF p_tenant_id <> (auth.jwt() ->> 'tenant_id')::uuid THEN
    RAISE EXCEPTION 'Cross-tenant assignment denied';
  END IF;

  IF NOT (
    public.has_tenant_permission(p_tenant_id, 'tenant.company.manage')
    OR public.has_tenant_permission(p_tenant_id, 'hr.org.manage')
  ) THEN
    RAISE EXCEPTION 'Insufficient permission to modify reporting lines';
  END IF;

  UPDATE public.reporting_lines
  SET is_active = FALSE, effective_to = COALESCE(p_effective_from, CURRENT_DATE)
  WHERE tenant_id = p_tenant_id
    AND employee_id = p_employee_id
    AND is_active = TRUE;

  INSERT INTO public.reporting_lines (
    tenant_id,
    employee_id,
    manager_employee_id,
    effective_from,
    is_active,
    created_by
  )
  VALUES (
    p_tenant_id,
    p_employee_id,
    p_manager_employee_id,
    COALESCE(p_effective_from, CURRENT_DATE),
    TRUE,
    auth.uid()
  )
  RETURNING * INTO v_row;

  UPDATE public.employees
  SET manager_employee_id = p_manager_employee_id, updated_at = now()
  WHERE id = p_employee_id AND tenant_id = p_tenant_id;

  RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_assign_reporting_line(UUID, UUID, UUID, DATE) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_assign_reporting_line(UUID, UUID, UUID, DATE) TO authenticated;
