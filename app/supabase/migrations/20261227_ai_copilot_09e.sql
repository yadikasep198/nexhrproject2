-- =========================================================================
-- NEXHR PHASE 09E: AI COPILOT & SECURE AI ORCHESTRATION
-- Migration: 20261227_ai_copilot_09e.sql
-- Security model:
--   * Zero API keys in APK or readable by client RLS.
--   * Tenant isolation + owner_user_id isolation on conversations/messages.
--   * UU No. 27 Tahun 2022 (PDP) retention & PII minimization metadata.
--   * pgvector extension is NOT assumed enabled in starter environments;
--     lexical/FTS fallback is provided and vector column stays optional.
--   * Platform Super Admin is web-only and excluded from Android execution.
-- =========================================================================

-- 1. GRANULAR COPILOT PERMISSIONS
INSERT INTO public.permissions (code, description) VALUES
  ('copilot.use', 'Access NexHR AI Copilot assistant'),
  ('copilot.history.manage', 'Create, clear, and delete own Copilot conversations'),
  ('copilot.feedback.submit', 'Submit helpfulness/inaccuracy feedback on AI answers'),
  ('copilot.context.attendance', 'Allow attendance summary context & tools'),
  ('copilot.context.leave', 'Allow leave balance and status context & tools'),
  ('copilot.context.payroll_own', 'Allow own payslip explainability context'),
  ('copilot.context.payroll_all', 'Allow company payroll run & anomaly tools (Payroll/Finance only)'),
  ('copilot.context.team', 'Allow direct team scope tools (Supervisor+)'),
  ('copilot.context.department', 'Allow department scope tools (Manager+)'),
  ('copilot.context.hr_policy', 'Allow internal HR SOP & policy retrieval'),
  ('copilot.context.regulatory', 'Allow Indonesian regulatory knowledge retrieval (Phase 09A)'),
  ('copilot.context.workflow', 'Allow Universal Workflow tracking & draft tools (Phase 09D)'),
  ('copilot.context.workforce', 'Allow Workforce analytics summary tools (Phase 09C)'),
  ('copilot.tools.draft', 'Allow safe non-destructive workflow/draft creation requiring confirmation'),
  ('copilot.governance.view', 'View tenant AI governance settings, telemetry, and tool audit logs'),
  ('copilot.governance.manage', 'Toggle AI Copilot enablement and retention policies for tenant'),
  ('copilot.usage.view', 'View daily request, token, and latency observability metrics'),
  ('copilot.safety.view', 'View AI safety and prompt injection defense audit events')
ON CONFLICT (code) DO NOTHING;

-- 2. SERVER-ONLY AI PROVIDER & MODEL CONFIGURATION
-- Clients have ZERO direct SELECT/WRITE policy on ai_provider_configs.
CREATE TABLE IF NOT EXISTS public.ai_provider_configs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  provider_code TEXT NOT NULL UNIQUE CHECK (provider_code IN ('OPENAI_COMPATIBLE', 'GEMINI_SERVER', 'ANTHROPIC_COMPATIBLE', 'INTERNAL_GATEWAY')),
  display_name TEXT NOT NULL,
  endpoint_base_url TEXT NOT NULL DEFAULT '',
  secret_env_var_name TEXT NOT NULL DEFAULT 'AI_PROVIDER_API_KEY',
  is_active BOOLEAN NOT NULL DEFAULT FALSE,
  connection_status TEXT NOT NULL CHECK (connection_status IN ('BLOCKED_NO_CREDENTIALS', 'CONFIGURED_READY', 'DISABLED')) DEFAULT 'BLOCKED_NO_CREDENTIALS',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.ai_model_configs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  provider_id UUID NOT NULL REFERENCES public.ai_provider_configs(id) ON DELETE CASCADE,
  model_name TEXT NOT NULL,
  task_type TEXT NOT NULL CHECK (task_type IN ('CHAT_REASONING', 'EMBEDDING', 'SUMMARIZATION')),
  max_input_tokens INT NOT NULL DEFAULT 8000 CHECK (max_input_tokens > 0),
  max_output_tokens INT NOT NULL DEFAULT 1500 CHECK (max_output_tokens > 0),
  timeout_ms INT NOT NULL DEFAULT 15000 CHECK (timeout_ms >= 1000),
  is_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (provider_id, model_name, task_type)
);

-- 3. TENANT AI GOVERNANCE & QUOTA SETTINGS
CREATE TABLE IF NOT EXISTS public.ai_feature_settings (
  tenant_id UUID PRIMARY KEY,
  ai_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  allowed_roles TEXT[] NOT NULL DEFAULT ARRAY['EMPLOYEE','SUPERVISOR','DEPARTMENT_MANAGER','BRANCH_MANAGER','HR_ADMIN','HR_MANAGER','PAYROLL_ADMIN','FINANCE','TENANT_ADMIN','TENANT_OWNER'],
  allowed_tools TEXT[] NOT NULL DEFAULT ARRAY[
    'get_my_attendance_summary',
    'get_my_leave_balance',
    'get_my_payslip_explainability',
    'get_team_attendance_summary',
    'get_department_workforce_summary',
    'get_pending_workflows',
    'get_hr_policy_docs',
    'get_regulatory_reference',
    'get_payroll_anomaly_summary',
    'draft_leave_request',
    'draft_workflow_item',
    'summarize_analytics_period'
  ],
  daily_user_request_limit INT NOT NULL DEFAULT 30 CHECK (daily_user_request_limit BETWEEN 1 AND 500),
  daily_tenant_request_limit INT NOT NULL DEFAULT 500 CHECK (daily_tenant_request_limit BETWEEN 10 AND 50000),
  conversation_retention_days INT NOT NULL DEFAULT 90 CHECK (conversation_retention_days BETWEEN 7 AND 365),
  store_minimal_history_only BOOLEAN NOT NULL DEFAULT TRUE,
  cross_border_processing_approved BOOLEAN NOT NULL DEFAULT FALSE,
  legal_privacy_review_status TEXT NOT NULL DEFAULT 'PERLU TINJAUAN LEGAL (UU 27/2022 PDP)',
  updated_by UUID REFERENCES auth.users(id),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 4. RAG KNOWLEDGE SOURCES, DOCUMENTS & CHUNKS (TENANT + PERMISSION AWARE)
CREATE TABLE IF NOT EXISTS public.ai_knowledge_sources (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID, -- NULL = global verified system/regulatory source
  source_code TEXT NOT NULL,
  title TEXT NOT NULL,
  classification TEXT NOT NULL CHECK (classification IN ('PUBLIC_FEATURE_DOC', 'TENANT_POLICY', 'TENANT_SOP', 'REGULATORY_KNOWLEDGE', 'WORKFLOW_GUIDE')),
  sync_status TEXT NOT NULL DEFAULT 'LOCAL_SEED_ONLY',
  last_synced_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, source_code)
);

CREATE TABLE IF NOT EXISTS public.ai_knowledge_documents (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  source_id UUID NOT NULL REFERENCES public.ai_knowledge_sources(id) ON DELETE CASCADE,
  tenant_id UUID, -- NULL = global; UUID = strictly isolated to one tenant
  title TEXT NOT NULL,
  version_label TEXT NOT NULL DEFAULT 'v1',
  effective_date DATE NOT NULL DEFAULT CURRENT_DATE,
  expiration_date DATE,
  section_ref TEXT NOT NULL DEFAULT '',
  internal_route TEXT NOT NULL DEFAULT '',
  required_permissions TEXT[] NOT NULL DEFAULT ARRAY['copilot.use'],
  verification_status TEXT NOT NULL DEFAULT 'PENDING_VERIFICATION',
  is_verified BOOLEAN NOT NULL DEFAULT FALSE,
  is_revoked BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_ai_docs_tenant_active ON public.ai_knowledge_documents(tenant_id, is_revoked);

CREATE TABLE IF NOT EXISTS public.ai_document_chunks (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  document_id UUID NOT NULL REFERENCES public.ai_knowledge_documents(id) ON DELETE CASCADE,
  tenant_id UUID,
  chunk_index INT NOT NULL CHECK (chunk_index >= 0),
  content_sanitized TEXT NOT NULL,
  content_tsv TSVECTOR GENERATED ALWAYS AS (to_tsvector('simple', content_sanitized)) STORED,
  -- NOTE: Optional vector column requires pgvector (`CREATE EXTENSION IF NOT EXISTS vector;`)
  -- which is NOT assumed enabled in starter DBs. Keep lexical TSVECTOR fallback active.
  embedding_dims INT,
  metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
  UNIQUE (document_id, chunk_index)
);
CREATE INDEX IF NOT EXISTS idx_ai_chunks_tsv ON public.ai_document_chunks USING GIN(content_tsv);
CREATE INDEX IF NOT EXISTS idx_ai_chunks_tenant ON public.ai_document_chunks(tenant_id);

-- 5. CONVERSATIONS & MESSAGES (STRICT OWNER + TENANT + RETENTION)
CREATE TABLE IF NOT EXISTS public.ai_conversations (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  owner_user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  owner_employee_id TEXT NOT NULL,
  owner_role TEXT NOT NULL,
  page_context TEXT NOT NULL DEFAULT 'HOME',
  title TEXT NOT NULL DEFAULT 'Percakapan AI',
  retention_days INT NOT NULL DEFAULT 90 CHECK (retention_days BETWEEN 7 AND 365),
  expires_at TIMESTAMPTZ NOT NULL DEFAULT (now() + INTERVAL '90 days'),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_ai_conv_owner ON public.ai_conversations(tenant_id, owner_user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS public.ai_messages (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  conversation_id UUID NOT NULL REFERENCES public.ai_conversations(id) ON DELETE CASCADE,
  tenant_id UUID NOT NULL,
  owner_user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  is_from_user BOOLEAN NOT NULL,
  content_minimized TEXT NOT NULL,
  confidence TEXT,
  citations_json JSONB NOT NULL DEFAULT '[]'::jsonb,
  pii_redaction_count INT NOT NULL DEFAULT 0,
  tools_used TEXT[] NOT NULL DEFAULT ARRAY[]::TEXT[],
  data_timestamp_iso TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_ai_msg_conv ON public.ai_messages(conversation_id, created_at ASC);

-- 6. TOOL REGISTRY, EXECUTION AUDIT, USAGE TELEMETRY, SAFETY & FEEDBACK
CREATE TABLE IF NOT EXISTS public.ai_tool_definitions (
  tool_name TEXT PRIMARY KEY,
  description TEXT NOT NULL,
  required_permission TEXT NOT NULL,
  is_read_only BOOLEAN NOT NULL DEFAULT TRUE,
  requires_confirmation BOOLEAN NOT NULL DEFAULT FALSE,
  allowed_params TEXT[] NOT NULL DEFAULT ARRAY[]::TEXT[],
  is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE IF NOT EXISTS public.ai_tool_execution_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  actor_user_id UUID NOT NULL REFERENCES auth.users(id),
  actor_employee_id TEXT NOT NULL,
  actor_role TEXT NOT NULL,
  tool_name TEXT NOT NULL REFERENCES public.ai_tool_definitions(tool_name),
  params_summary TEXT NOT NULL DEFAULT '',
  status TEXT NOT NULL CHECK (status IN ('SUCCESS', 'DENIED_PERMISSION', 'DENIED_SCOPE', 'INVALID_PARAMS', 'ERROR')),
  executed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_ai_tool_logs_tenant ON public.ai_tool_execution_logs(tenant_id, executed_at DESC);

CREATE TABLE IF NOT EXISTS public.ai_usage_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  actor_user_id UUID NOT NULL REFERENCES auth.users(id),
  actor_employee_id TEXT NOT NULL,
  provider_status TEXT NOT NULL DEFAULT 'BLOCKED_NO_CREDENTIALS',
  prompt_tokens INT NOT NULL DEFAULT 0,
  completion_tokens INT NOT NULL DEFAULT 0,
  latency_ms BIGINT NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_ai_usage_daily ON public.ai_usage_logs(tenant_id, actor_user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS public.ai_safety_events (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  actor_user_id UUID REFERENCES auth.users(id),
  actor_employee_id TEXT,
  category TEXT NOT NULL,
  severity TEXT NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
  detail TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_ai_safety_tenant ON public.ai_safety_events(tenant_id, created_at DESC);

CREATE TABLE IF NOT EXISTS public.ai_feedback (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  conversation_id UUID NOT NULL REFERENCES public.ai_conversations(id) ON DELETE CASCADE,
  message_id UUID NOT NULL REFERENCES public.ai_messages(id) ON DELETE CASCADE,
  actor_user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  feedback_type TEXT NOT NULL CHECK (feedback_type IN ('HELPFUL', 'NOT_HELPFUL', 'REPORT_INACCURATE')),
  note TEXT NOT NULL DEFAULT '',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 7. RETENTION CLEANUP FUNCTION (UU 27/2022 PDP DATA MINIMIZATION)
CREATE OR REPLACE FUNCTION public.ai_purge_expired_conversations()
RETURNS INT
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_deleted INT;
BEGIN
  DELETE FROM public.ai_conversations
  WHERE expires_at < now();
  GET DIAGNOSTICS v_deleted = ROW_COUNT;
  RETURN v_deleted;
END;
$$;

-- 8. TENANT-ISOLATED LEXICAL RAG SEARCH RPC (NO PGVECTOR REQUIRED)
CREATE OR REPLACE FUNCTION public.ai_retrieve_grounded_chunks(
  p_query TEXT,
  p_user_permissions TEXT[]
)
RETURNS TABLE (
  document_id UUID,
  title TEXT,
  version_label TEXT,
  section_ref TEXT,
  internal_route TEXT,
  verification_status TEXT,
  is_verified BOOLEAN,
  content_sanitized TEXT,
  rank_score REAL
)
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path = public, auth
AS $$
  SELECT
    d.id AS document_id,
    d.title,
    d.version_label,
    d.section_ref,
    d.internal_route,
    d.verification_status,
    d.is_verified,
    c.content_sanitized,
    ts_rank(c.content_tsv, plainto_tsquery('simple', coalesce(p_query, ''))) AS rank_score
  FROM public.ai_document_chunks c
  JOIN public.ai_knowledge_documents d ON d.id = c.document_id
  WHERE d.is_revoked = FALSE
    AND (d.tenant_id IS NULL OR d.tenant_id = (auth.jwt() ->> 'tenant_id')::uuid)
    AND (d.expiration_date IS NULL OR d.expiration_date >= CURRENT_DATE)
    AND (d.required_permissions && coalesce(p_user_permissions, ARRAY[]::TEXT[]))
  ORDER BY rank_score DESC, d.effective_date DESC
  LIMIT 6;
$$;

-- 9. ROW LEVEL SECURITY (STRICT ZERO-TRUST TENANT & OWNER ISOLATION)
ALTER TABLE public.ai_provider_configs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_model_configs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_feature_settings ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_knowledge_sources ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_knowledge_documents ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_document_chunks ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_conversations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_messages ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_tool_definitions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_tool_execution_logs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_usage_logs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_safety_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_feedback ENABLE ROW LEVEL SECURITY;

-- Explicitly NO client policies on ai_provider_configs / ai_model_configs (deny all client access)

DROP POLICY IF EXISTS ai_settings_tenant_select ON public.ai_feature_settings;
CREATE POLICY ai_settings_tenant_select ON public.ai_feature_settings
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS ai_sources_tenant_select ON public.ai_knowledge_sources;
CREATE POLICY ai_sources_tenant_select ON public.ai_knowledge_sources
  FOR SELECT USING (tenant_id IS NULL OR tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS ai_docs_tenant_select ON public.ai_knowledge_documents;
CREATE POLICY ai_docs_tenant_select ON public.ai_knowledge_documents
  FOR SELECT USING (
    is_revoked = FALSE
    AND (tenant_id IS NULL OR tenant_id = (auth.jwt() ->> 'tenant_id')::uuid)
  );

DROP POLICY IF EXISTS ai_chunks_tenant_select ON public.ai_document_chunks;
CREATE POLICY ai_chunks_tenant_select ON public.ai_document_chunks
  FOR SELECT USING (
    EXISTS (
      SELECT 1 FROM public.ai_knowledge_documents d
      WHERE d.id = document_id
        AND d.is_revoked = FALSE
        AND (d.tenant_id IS NULL OR d.tenant_id = (auth.jwt() ->> 'tenant_id')::uuid)
    )
  );

DROP POLICY IF EXISTS ai_conv_owner_all ON public.ai_conversations;
CREATE POLICY ai_conv_owner_all ON public.ai_conversations
  FOR ALL
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid AND owner_user_id = auth.uid())
  WITH CHECK (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid AND owner_user_id = auth.uid());

DROP POLICY IF EXISTS ai_msg_owner_all ON public.ai_messages;
CREATE POLICY ai_msg_owner_all ON public.ai_messages
  FOR ALL
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid AND owner_user_id = auth.uid())
  WITH CHECK (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid AND owner_user_id = auth.uid());

DROP POLICY IF EXISTS ai_tools_auth_select ON public.ai_tool_definitions;
CREATE POLICY ai_tools_auth_select ON public.ai_tool_definitions
  FOR SELECT USING (auth.role() = 'authenticated' AND is_active = TRUE);

DROP POLICY IF EXISTS ai_tool_logs_tenant_select ON public.ai_tool_execution_logs;
CREATE POLICY ai_tool_logs_tenant_select ON public.ai_tool_execution_logs
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS ai_usage_tenant_select ON public.ai_usage_logs;
CREATE POLICY ai_usage_tenant_select ON public.ai_usage_logs
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS ai_safety_tenant_select ON public.ai_safety_events;
CREATE POLICY ai_safety_tenant_select ON public.ai_safety_events
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS ai_feedback_owner_all ON public.ai_feedback;
CREATE POLICY ai_feedback_owner_all ON public.ai_feedback
  FOR ALL
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid AND actor_user_id = auth.uid())
  WITH CHECK (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid AND actor_user_id = auth.uid());

-- =========================================================================
-- ROLLBACK NOTES (execute manually only if reverting Phase 09E):
-- DROP FUNCTION IF EXISTS public.ai_retrieve_grounded_chunks;
-- DROP FUNCTION IF EXISTS public.ai_purge_expired_conversations;
-- DROP TABLE IF EXISTS public.ai_feedback, public.ai_safety_events,
--   public.ai_usage_logs, public.ai_tool_execution_logs, public.ai_tool_definitions,
--   public.ai_messages, public.ai_conversations, public.ai_document_chunks,
--   public.ai_knowledge_documents, public.ai_knowledge_sources,
--   public.ai_feature_settings, public.ai_model_configs, public.ai_provider_configs CASCADE;
-- =========================================================================
