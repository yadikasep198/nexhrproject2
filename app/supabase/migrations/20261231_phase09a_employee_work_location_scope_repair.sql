-- Phase 09A-R19: repair employee work-location assignment authorization after fail-closed scope enforcement.
-- Branch/department permissions are evaluated against the target employee's current organization.
-- Tenant-wide permissions remain supported by the same helper.

CREATE OR REPLACE FUNCTION public.rpc_assign_employee_work_location(
  p_tenant_id uuid,
  p_employee_id uuid,
  p_work_location_id uuid,
  p_is_primary boolean DEFAULT false,
  p_is_active boolean DEFAULT true
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'pg_temp'
AS $function$
DECLARE
  v_uid uuid := auth.uid();
  v_employee_branch_id uuid;
  v_employee_department_id uuid;
  v_location_branch_id uuid;
  v_row record;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Autentikasi diperlukan.';
  END IF;

  SELECT e.branch_id, e.department_id
    INTO v_employee_branch_id, v_employee_department_id
  FROM public.employees e
  WHERE e.id = p_employee_id
    AND e.tenant_id = p_tenant_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.';
  END IF;

  SELECT w.branch_id
    INTO v_location_branch_id
  FROM public.work_locations w
  WHERE w.id = p_work_location_id
    AND w.tenant_id = p_tenant_id
  FOR SHARE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Lokasi kerja tidak ditemukan pada tenant ini.';
  END IF;

  IF v_location_branch_id IS NOT NULL
     AND v_location_branch_id IS DISTINCT FROM v_employee_branch_id THEN
    RAISE EXCEPTION 'Lokasi kerja tidak berada pada cabang karyawan.';
  END IF;

  IF NOT (
    public.rpc_check_tenant_permission_v2(
      p_tenant_id,
      'attendance.location.manage',
      v_employee_branch_id,
      v_employee_department_id,
      p_employee_id
    )
    OR public.rpc_check_tenant_permission_v2(
      p_tenant_id,
      'tenant.manage',
      v_employee_branch_id,
      v_employee_department_id,
      p_employee_id
    )
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan lokasi kerja diperlukan pada cakupan karyawan ini.';
  END IF;

  IF p_is_primary THEN
    UPDATE public.employee_work_locations
    SET is_primary = false
    WHERE tenant_id = p_tenant_id
      AND employee_id = p_employee_id;
  END IF;

  INSERT INTO public.employee_work_locations (
    tenant_id, employee_id, work_location_id, is_primary, is_active, created_by
  ) VALUES (
    p_tenant_id, p_employee_id, p_work_location_id,
    COALESCE(p_is_primary, false), COALESCE(p_is_active, true), v_uid
  )
  ON CONFLICT (tenant_id, employee_id, work_location_id) DO UPDATE SET
    is_primary = EXCLUDED.is_primary,
    is_active = EXCLUDED.is_active
  RETURNING * INTO v_row;

  RETURN jsonb_build_object('assignment', to_jsonb(v_row));
END;
$function$;

COMMENT ON FUNCTION public.rpc_assign_employee_work_location(uuid, uuid, uuid, boolean, boolean) IS
'Assigns a work location only after checking the target employee branch, department and employee scope; rejects cross-branch location assignment.';
