-- Invalidate tenant membership permission snapshots whenever a role permission changes.
-- Auth sessions carry permission_epoch; server-side policy checks remain authoritative.
CREATE OR REPLACE FUNCTION public.bump_membership_permission_epoch_for_role_permissions()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    UPDATE public.memberships
    SET permission_epoch = COALESCE(permission_epoch, 0) + 1
    WHERE tenant_id = NEW.tenant_id
      AND role_id = NEW.role_id;
    RETURN NEW;
  ELSIF TG_OP = 'DELETE' THEN
    UPDATE public.memberships
    SET permission_epoch = COALESCE(permission_epoch, 0) + 1
    WHERE tenant_id = OLD.tenant_id
      AND role_id = OLD.role_id;
    RETURN OLD;
  ELSE
    -- A permission code change within the same role invalidates that role once.
    IF OLD.tenant_id = NEW.tenant_id AND OLD.role_id = NEW.role_id THEN
      UPDATE public.memberships
      SET permission_epoch = COALESCE(permission_epoch, 0) + 1
      WHERE tenant_id = NEW.tenant_id
        AND role_id = NEW.role_id;
    ELSE
      UPDATE public.memberships
      SET permission_epoch = COALESCE(permission_epoch, 0) + 1
      WHERE tenant_id = OLD.tenant_id
        AND role_id = OLD.role_id;

      UPDATE public.memberships
      SET permission_epoch = COALESCE(permission_epoch, 0) + 1
      WHERE tenant_id = NEW.tenant_id
        AND role_id = NEW.role_id;
    END IF;
    RETURN NEW;
  END IF;
END;
$$;

REVOKE ALL ON FUNCTION public.bump_membership_permission_epoch_for_role_permissions() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_role_permissions_bump_membership_epoch ON public.role_permissions;
CREATE TRIGGER trg_role_permissions_bump_membership_epoch
AFTER INSERT OR UPDATE OF tenant_id, role_id, permission_code OR DELETE
ON public.role_permissions
FOR EACH ROW
EXECUTE FUNCTION public.bump_membership_permission_epoch_for_role_permissions();
