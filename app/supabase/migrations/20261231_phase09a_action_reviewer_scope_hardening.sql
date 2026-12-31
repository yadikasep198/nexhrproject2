-- Phase 09A-R13: constrain scoped action visibility to assigned reviewer rows.
-- Tenant-wide roles retain tenant-wide access; scoped reviewers see only their assignments.
DROP POLICY IF EXISTS reg_actions_select_scoped ON public.regulatory_action_items;
CREATE POLICY reg_actions_select_scoped
ON public.regulatory_action_items
FOR SELECT
TO authenticated
USING (
  tenant_id = ((auth.jwt() ->> 'tenant_id')::uuid)
  AND (
    public.rpc_check_tenant_wide_permission(tenant_id, 'regulatory.action.view')
    OR (
      assigned_reviewer_user_id IS NOT NULL
      AND assigned_reviewer_user_id = auth.uid()
      AND public.has_permission(tenant_id, 'regulatory.action.view')
    )
  )
);

DROP POLICY IF EXISTS reg_comments_select_scoped ON public.regulatory_review_comments;
CREATE POLICY reg_comments_select_scoped
ON public.regulatory_review_comments
FOR SELECT
TO authenticated
USING (
  tenant_id = ((auth.jwt() ->> 'tenant_id')::uuid)
  AND (
    public.rpc_check_tenant_wide_permission(tenant_id, 'regulatory.action.view')
    OR EXISTS (
      SELECT 1
      FROM public.regulatory_action_items ai
      WHERE ai.id = regulatory_review_comments.action_item_id
        AND ai.tenant_id = regulatory_review_comments.tenant_id
        AND ai.assigned_reviewer_user_id = auth.uid()
        AND public.has_permission(ai.tenant_id, 'regulatory.action.view')
    )
  )
);

COMMENT ON POLICY reg_actions_select_scoped ON public.regulatory_action_items IS
'Tenant-wide viewers can read tenant actions; scoped viewers can read only actions assigned to their authenticated user.';
COMMENT ON POLICY reg_comments_select_scoped ON public.regulatory_review_comments IS
'Tenant-wide viewers can read tenant action comments; scoped viewers can read comments only for actions assigned to their authenticated user.';
