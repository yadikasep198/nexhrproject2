-- Phase 09A: align server-side Regulatory RLS with the app PBAC matrix.
-- Global catalogue reads are no longer granted to every authenticated user.
-- Role permissions are seeded for system roles and kept tenant-specific.

INSERT INTO public.permissions (code, module, description, is_sensitive)
VALUES
 ('regulatory.registry.view','regulatory','View the national regulatory catalogue',false),
 ('regulatory.registry.manage','regulatory','Manage the tenant regulatory workspace',true),
 ('regulatory.source.verify','regulatory','Perform source review actions',true),
 ('regulatory.change.register','regulatory','Register regulatory change events',true),
 ('regulatory.analysis.view','regulatory','View preliminary regulatory analysis',false),
 ('regulatory.analysis.request','regulatory','Request server-side preliminary analysis',true),
 ('regulatory.impact.view_all','regulatory','View all tenant regulatory impact assessments',true),
 ('regulatory.impact.view_payroll','regulatory','View payroll regulatory impact assessments',true),
 ('regulatory.impact.view_dept','regulatory','View department-scoped regulatory impact assessments',true),
 ('regulatory.impact.view_operational','regulatory','View operational regulatory impact assessments',true),
 ('regulatory.impact.manage','regulatory','Manage tenant regulatory impact assessments',true),
 ('regulatory.action.view','regulatory','View tenant regulatory action items',true),
 ('regulatory.action.manage','regulatory','Manage tenant regulatory action items',true),
 ('regulatory.review.approve','regulatory','Approve tenant regulatory review actions',true),
 ('regulatory.policy_announcement.view','regulatory','View official regulatory policy announcements',false),
 ('regulatory.audit.view','regulatory','View tenant regulatory audit records',true)
ON CONFLICT (code) DO UPDATE
SET module = EXCLUDED.module,
    description = EXCLUDED.description,
    is_sensitive = EXCLUDED.is_sensitive;

CREATE OR REPLACE FUNCTION public.seed_regulatory_system_role_permissions()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'
AS $function$
BEGIN
  DELETE FROM public.role_permissions
  WHERE tenant_id = NEW.tenant_id
    AND role_id = NEW.id
    AND permission_code LIKE 'regulatory.%';

  IF NEW.is_system IS TRUE THEN
    INSERT INTO public.role_permissions (tenant_id, role_id, permission_code)
    SELECT NEW.tenant_id, NEW.id, mapping.permission_code
    FROM (VALUES
      ('SUPERVISOR','regulatory.registry.view'),
      ('SUPERVISOR','regulatory.impact.view_operational'),
      ('SUPERVISOR','regulatory.policy_announcement.view'),
      ('DEPARTMENT_MANAGER','regulatory.registry.view'),
      ('DEPARTMENT_MANAGER','regulatory.impact.view_dept'),
      ('DEPARTMENT_MANAGER','regulatory.action.view'),
      ('DEPARTMENT_MANAGER','regulatory.policy_announcement.view'),
      ('BRANCH_MANAGER','regulatory.registry.view'),
      ('BRANCH_MANAGER','regulatory.impact.view_dept'),
      ('BRANCH_MANAGER','regulatory.action.view'),
      ('BRANCH_MANAGER','regulatory.policy_announcement.view'),
      ('HR_ADMIN','regulatory.registry.view'),
      ('HR_ADMIN','regulatory.change.register'),
      ('HR_ADMIN','regulatory.analysis.view'),
      ('HR_ADMIN','regulatory.impact.view_all'),
      ('HR_ADMIN','regulatory.impact.manage'),
      ('HR_ADMIN','regulatory.action.view'),
      ('HR_ADMIN','regulatory.action.manage'),
      ('HR_ADMIN','regulatory.audit.view'),
      ('HR_ADMIN','regulatory.policy_announcement.view'),
      ('HR_MANAGER','regulatory.registry.view'),
      ('HR_MANAGER','regulatory.registry.manage'),
      ('HR_MANAGER','regulatory.source.verify'),
      ('HR_MANAGER','regulatory.change.register'),
      ('HR_MANAGER','regulatory.analysis.view'),
      ('HR_MANAGER','regulatory.analysis.request'),
      ('HR_MANAGER','regulatory.impact.view_all'),
      ('HR_MANAGER','regulatory.impact.manage'),
      ('HR_MANAGER','regulatory.action.view'),
      ('HR_MANAGER','regulatory.action.manage'),
      ('HR_MANAGER','regulatory.review.approve'),
      ('HR_MANAGER','regulatory.audit.view'),
      ('HR_MANAGER','regulatory.policy_announcement.view'),
      ('PAYROLL_ADMIN','regulatory.registry.view'),
      ('PAYROLL_ADMIN','regulatory.analysis.view'),
      ('PAYROLL_ADMIN','regulatory.impact.view_payroll'),
      ('PAYROLL_ADMIN','regulatory.action.view'),
      ('PAYROLL_ADMIN','regulatory.audit.view'),
      ('PAYROLL_ADMIN','regulatory.policy_announcement.view'),
      ('FINANCE','regulatory.registry.view'),
      ('FINANCE','regulatory.analysis.view'),
      ('FINANCE','regulatory.impact.view_payroll'),
      ('FINANCE','regulatory.action.view'),
      ('FINANCE','regulatory.audit.view'),
      ('FINANCE','regulatory.policy_announcement.view'),
      ('TENANT_ADMIN','regulatory.registry.view'),
      ('TENANT_ADMIN','regulatory.change.register'),
      ('TENANT_ADMIN','regulatory.analysis.view'),
      ('TENANT_ADMIN','regulatory.impact.view_all'),
      ('TENANT_ADMIN','regulatory.action.view'),
      ('TENANT_ADMIN','regulatory.action.manage'),
      ('TENANT_ADMIN','regulatory.audit.view'),
      ('TENANT_ADMIN','regulatory.policy_announcement.view'),
      ('TENANT_OWNER','regulatory.registry.view'),
      ('TENANT_OWNER','regulatory.source.verify'),
      ('TENANT_OWNER','regulatory.analysis.view'),
      ('TENANT_OWNER','regulatory.impact.view_all'),
      ('TENANT_OWNER','regulatory.action.view'),
      ('TENANT_OWNER','regulatory.review.approve'),
      ('TENANT_OWNER','regulatory.audit.view'),
      ('TENANT_OWNER','regulatory.policy_announcement.view'),
      ('EMPLOYEE','regulatory.policy_announcement.view')
    ) AS mapping(role_code, permission_code)
    WHERE mapping.role_code = NEW.code
    ON CONFLICT (tenant_id, role_id, permission_code) DO NOTHING;
  END IF;
  RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS trg_seed_regulatory_system_role_permissions ON public.roles;
CREATE TRIGGER trg_seed_regulatory_system_role_permissions
AFTER INSERT OR UPDATE OF tenant_id, code, is_system
ON public.roles
FOR EACH ROW
EXECUTE FUNCTION public.seed_regulatory_system_role_permissions();

-- Backfill existing system roles, preserving custom-role permission assignments.
DO $$
DECLARE
  v_role record;
BEGIN
  FOR v_role IN
    SELECT id, tenant_id, code, is_system
    FROM public.roles
    WHERE is_system IS TRUE
  LOOP
    DELETE FROM public.role_permissions
    WHERE tenant_id = v_role.tenant_id
      AND role_id = v_role.id
      AND permission_code LIKE 'regulatory.%';

    INSERT INTO public.role_permissions (tenant_id, role_id, permission_code)
    SELECT v_role.tenant_id, v_role.id, mapping.permission_code
    FROM (VALUES
      ('SUPERVISOR','regulatory.registry.view'),
      ('SUPERVISOR','regulatory.impact.view_operational'),
      ('SUPERVISOR','regulatory.policy_announcement.view'),
      ('DEPARTMENT_MANAGER','regulatory.registry.view'),
      ('DEPARTMENT_MANAGER','regulatory.impact.view_dept'),
      ('DEPARTMENT_MANAGER','regulatory.action.view'),
      ('DEPARTMENT_MANAGER','regulatory.policy_announcement.view'),
      ('BRANCH_MANAGER','regulatory.registry.view'),
      ('BRANCH_MANAGER','regulatory.impact.view_dept'),
      ('BRANCH_MANAGER','regulatory.action.view'),
      ('BRANCH_MANAGER','regulatory.policy_announcement.view'),
      ('HR_ADMIN','regulatory.registry.view'),
      ('HR_ADMIN','regulatory.change.register'),
      ('HR_ADMIN','regulatory.analysis.view'),
      ('HR_ADMIN','regulatory.impact.view_all'),
      ('HR_ADMIN','regulatory.impact.manage'),
      ('HR_ADMIN','regulatory.action.view'),
      ('HR_ADMIN','regulatory.action.manage'),
      ('HR_ADMIN','regulatory.audit.view'),
      ('HR_ADMIN','regulatory.policy_announcement.view'),
      ('HR_MANAGER','regulatory.registry.view'),
      ('HR_MANAGER','regulatory.registry.manage'),
      ('HR_MANAGER','regulatory.source.verify'),
      ('HR_MANAGER','regulatory.change.register'),
      ('HR_MANAGER','regulatory.analysis.view'),
      ('HR_MANAGER','regulatory.analysis.request'),
      ('HR_MANAGER','regulatory.impact.view_all'),
      ('HR_MANAGER','regulatory.impact.manage'),
      ('HR_MANAGER','regulatory.action.view'),
      ('HR_MANAGER','regulatory.action.manage'),
      ('HR_MANAGER','regulatory.review.approve'),
      ('HR_MANAGER','regulatory.audit.view'),
      ('HR_MANAGER','regulatory.policy_announcement.view'),
      ('PAYROLL_ADMIN','regulatory.registry.view'),
      ('PAYROLL_ADMIN','regulatory.analysis.view'),
      ('PAYROLL_ADMIN','regulatory.impact.view_payroll'),
      ('PAYROLL_ADMIN','regulatory.action.view'),
      ('PAYROLL_ADMIN','regulatory.audit.view'),
      ('PAYROLL_ADMIN','regulatory.policy_announcement.view'),
      ('FINANCE','regulatory.registry.view'),
      ('FINANCE','regulatory.analysis.view'),
      ('FINANCE','regulatory.impact.view_payroll'),
      ('FINANCE','regulatory.action.view'),
      ('FINANCE','regulatory.audit.view'),
      ('FINANCE','regulatory.policy_announcement.view'),
      ('TENANT_ADMIN','regulatory.registry.view'),
      ('TENANT_ADMIN','regulatory.change.register'),
      ('TENANT_ADMIN','regulatory.analysis.view'),
      ('TENANT_ADMIN','regulatory.impact.view_all'),
      ('TENANT_ADMIN','regulatory.action.view'),
      ('TENANT_ADMIN','regulatory.action.manage'),
      ('TENANT_ADMIN','regulatory.audit.view'),
      ('TENANT_ADMIN','regulatory.policy_announcement.view'),
      ('TENANT_OWNER','regulatory.registry.view'),
      ('TENANT_OWNER','regulatory.source.verify'),
      ('TENANT_OWNER','regulatory.analysis.view'),
      ('TENANT_OWNER','regulatory.impact.view_all'),
      ('TENANT_OWNER','regulatory.action.view'),
      ('TENANT_OWNER','regulatory.review.approve'),
      ('TENANT_OWNER','regulatory.audit.view'),
      ('TENANT_OWNER','regulatory.policy_announcement.view'),
      ('EMPLOYEE','regulatory.policy_announcement.view')
    ) AS mapping(role_code, permission_code)
    WHERE mapping.role_code = v_role.code
    ON CONFLICT (tenant_id, role_id, permission_code) DO NOTHING;
  END LOOP;
END
$$;

CREATE OR REPLACE FUNCTION public.has_current_tenant_regulatory_permission(p_permission_code text)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'
AS $function$
  SELECT CASE
    WHEN auth.uid() IS NULL THEN false
    WHEN coalesce(auth.jwt() ->> 'tenant_id', '') !~* '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$' THEN false
    ELSE public.has_tenant_permission((auth.jwt() ->> 'tenant_id')::uuid, p_permission_code)
  END;
$function$;

REVOKE ALL ON FUNCTION public.has_current_tenant_regulatory_permission(text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.has_current_tenant_regulatory_permission(text) TO authenticated;

DROP POLICY IF EXISTS reg_sources_select_auth ON public.regulatory_sources;
CREATE POLICY reg_sources_select_registry_access ON public.regulatory_sources
FOR SELECT TO authenticated
USING (public.has_current_tenant_regulatory_permission('regulatory.registry.view'));

DROP POLICY IF EXISTS reg_versions_select_auth ON public.regulatory_versions;
CREATE POLICY reg_versions_select_registry_access ON public.regulatory_versions
FOR SELECT TO authenticated
USING (public.has_current_tenant_regulatory_permission('regulatory.registry.view'));

DROP POLICY IF EXISTS reg_articles_select_auth ON public.regulatory_articles;
CREATE POLICY reg_articles_select_registry_access ON public.regulatory_articles
FOR SELECT TO authenticated
USING (public.has_current_tenant_regulatory_permission('regulatory.registry.view'));

DROP POLICY IF EXISTS reg_rels_select_auth ON public.regulatory_relationships;
CREATE POLICY reg_rels_select_registry_access ON public.regulatory_relationships
FOR SELECT TO authenticated
USING (public.has_current_tenant_regulatory_permission('regulatory.registry.view'));

DROP POLICY IF EXISTS reg_changes_select_auth ON public.regulatory_change_events;
CREATE POLICY reg_changes_select_registry_access ON public.regulatory_change_events
FOR SELECT TO authenticated
USING (public.has_current_tenant_regulatory_permission('regulatory.registry.view'));

DROP POLICY IF EXISTS reg_analysis_select_auth ON public.regulatory_analysis;
CREATE POLICY reg_analysis_select_authorized ON public.regulatory_analysis
FOR SELECT TO authenticated
USING (public.has_current_tenant_regulatory_permission('regulatory.analysis.view'));

DROP POLICY IF EXISTS regulatory_obligations_select_verified ON public.regulatory_obligations;
CREATE POLICY regulatory_obligations_select_verified_authorized ON public.regulatory_obligations
FOR SELECT TO authenticated
USING (
  verification_status = 'VERIFIED'
  AND public.has_current_tenant_regulatory_permission('regulatory.registry.view')
);

DROP POLICY IF EXISTS regulatory_refs_select ON public.regulatory_references;
CREATE POLICY regulatory_refs_select_registry_access ON public.regulatory_references
FOR SELECT TO authenticated
USING (
  tenant_id IS NULL
  OR (
    tenant_id::text = auth.jwt() ->> 'tenant_id'
    AND public.has_current_tenant_regulatory_permission('regulatory.registry.view')
  )
);

DROP POLICY IF EXISTS reg_verif_select_auth ON public.regulatory_verification_records;
CREATE POLICY reg_verif_select_platform_reviewer ON public.regulatory_verification_records
FOR SELECT TO authenticated
USING (public.is_platform_super_admin());

REVOKE ALL ON FUNCTION public.seed_regulatory_system_role_permissions() FROM PUBLIC, anon, authenticated;
