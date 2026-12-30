-- =============================================================================
-- NexHR Migration: PHASE 10H — RELIABILITY & OPERATIONAL READINESS
-- Date: 2026-12-28
-- Strictly additive & idempotent. Reuses existing tenants/auth model.
-- NOTE: Draft SQL — NOT yet executed against live Supabase (BLOCKED: live
--   Supabase credentials, pg_cron scheduling, Storage replication, centralized
--   APM/alerting, and verified backup/restore drills require live environment).
-- Security:
--   - All operational tables are INTERNAL platform-only (RLS enabled,
--     FOR SELECT USING (false) for tenant/authenticated callers).
--   - Only `service_role` (Edge Functions / internal worker) may execute
--     queue claiming and health/incident recording RPCs.
--   - No `TO anon` policies. Every `CREATE POLICY` is preceded by
--     `DROP POLICY IF EXISTS`.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- -----------------------------------------------------------------------------
-- 1. Operational Background Job Queue (Retry, Backoff, Idempotency, Dead-Letter)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.operational_background_jobs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NULL REFERENCES public.tenants(id) ON DELETE SET NULL,
  job_type TEXT NOT NULL CHECK (char_length(trim(job_type)) > 0),
  idempotency_key TEXT NOT NULL UNIQUE CHECK (char_length(trim(idempotency_key)) > 0),
  correlation_id TEXT NULL,
  payload_summary JSONB NOT NULL DEFAULT '{}'::jsonb,
  status TEXT NOT NULL DEFAULT 'QUEUED'
    CHECK (status IN ('QUEUED', 'RUNNING', 'RETRY_SCHEDULED', 'SUCCEEDED', 'DEAD_LETTER', 'CANCELED')),
  attempt_count INT NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
  max_attempts INT NOT NULL DEFAULT 5 CHECK (max_attempts BETWEEN 1 AND 20),
  next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  locked_by TEXT NULL,
  locked_at TIMESTAMPTZ NULL,
  last_error_redacted TEXT NULL,
  completed_at TIMESTAMPTZ NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_op_jobs_claimable
  ON public.operational_background_jobs (status, next_attempt_at)
  WHERE status IN ('QUEUED', 'RETRY_SCHEDULED');

CREATE INDEX IF NOT EXISTS idx_op_jobs_tenant_status
  ON public.operational_background_jobs (tenant_id, status, created_at DESC);

ALTER TABLE public.operational_background_jobs ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "op_jobs_deny_client_select" ON public.operational_background_jobs;
CREATE POLICY "op_jobs_deny_client_select"
  ON public.operational_background_jobs
  FOR SELECT
  TO authenticated
  USING (false);

-- -----------------------------------------------------------------------------
-- 2. Operational Health Check Snapshots (Internal Only)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.operational_health_snapshots (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  component_name TEXT NOT NULL CHECK (char_length(trim(component_name)) > 0),
  check_type TEXT NOT NULL CHECK (check_type IN ('LIVENESS', 'READINESS', 'DEPENDENCY', 'BUSINESS')),
  environment TEXT NOT NULL CHECK (environment IN ('LOCAL_DEV', 'AUTOMATED_TEST', 'STAGING', 'PRODUCTION')),
  status TEXT NOT NULL CHECK (status IN ('HEALTHY', 'DEGRADED', 'DOWN', 'UNKNOWN')),
  latency_ms INT NULL CHECK (latency_ms IS NULL OR latency_ms >= 0),
  redacted_detail TEXT NOT NULL DEFAULT '',
  correlation_id TEXT NULL,
  checked_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_op_health_component_time
  ON public.operational_health_snapshots (component_name, environment, checked_at DESC);

ALTER TABLE public.operational_health_snapshots ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "op_health_deny_client_select" ON public.operational_health_snapshots;
CREATE POLICY "op_health_deny_client_select"
  ON public.operational_health_snapshots
  FOR SELECT
  TO authenticated
  USING (false);

-- -----------------------------------------------------------------------------
-- 3. Operational Incidents Register (SEV-1 .. SEV-4, Internal Only)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.operational_incidents (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  incident_code TEXT NOT NULL UNIQUE CHECK (incident_code ~ '^INC-[0-9]{4}-[0-9]{3,}$'),
  severity TEXT NOT NULL CHECK (severity IN ('SEV-1', 'SEV-2', 'SEV-3', 'SEV-4')),
  status TEXT NOT NULL DEFAULT 'OPEN'
    CHECK (status IN ('OPEN', 'CONTAINED', 'RECOVERING', 'RESOLVED', 'POST_INCIDENT_REVIEW')),
  affected_tenant_id UUID NULL REFERENCES public.tenants(id) ON DELETE SET NULL,
  component_name TEXT NOT NULL,
  impact_summary TEXT NOT NULL,
  owner_label TEXT NOT NULL DEFAULT 'UNASSIGNED',
  timeline_events JSONB NOT NULL DEFAULT '[]'::jsonb,
  root_cause_summary TEXT NULL,
  preventive_action TEXT NULL,
  opened_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  contained_at TIMESTAMPTZ NULL,
  resolved_at TIMESTAMPTZ NULL,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_op_incidents_status_severity
  ON public.operational_incidents (status, severity, opened_at DESC);

ALTER TABLE public.operational_incidents ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "op_incidents_deny_client_select" ON public.operational_incidents;
CREATE POLICY "op_incidents_deny_client_select"
  ON public.operational_incidents
  FOR SELECT
  TO authenticated
  USING (false);

-- -----------------------------------------------------------------------------
-- 4. Schema Migration Verification Ledger (Internal Only)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.schema_migration_checks (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  migration_name TEXT NOT NULL UNIQUE,
  checksum_sha256 TEXT NOT NULL,
  environment TEXT NOT NULL CHECK (environment IN ('LOCAL_DEV', 'AUTOMATED_TEST', 'STAGING', 'PRODUCTION')),
  applied_by TEXT NOT NULL,
  rollback_note TEXT NOT NULL,
  verification_status TEXT NOT NULL CHECK (verification_status IN ('DRAFT', 'APPLIED', 'VERIFIED', 'ROLLED_BACK')),
  verified_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE public.schema_migration_checks ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "schema_migration_checks_deny_client_select" ON public.schema_migration_checks;
CREATE POLICY "schema_migration_checks_deny_client_select"
  ON public.schema_migration_checks
  FOR SELECT
  TO authenticated
  USING (false);

-- -----------------------------------------------------------------------------
-- 5. Hardened Internal Worker RPCs (SECURITY DEFINER, service_role ONLY)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_enqueue_idempotent_job(
  p_job_type TEXT,
  p_idempotency_key TEXT,
  p_tenant_id UUID DEFAULT NULL,
  p_payload_summary JSONB DEFAULT '{}'::jsonb,
  p_max_attempts INT DEFAULT 5,
  p_correlation_id TEXT DEFAULT NULL
)
RETURNS public.operational_background_jobs
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_row public.operational_background_jobs;
BEGIN
  IF char_length(trim(COALESCE(p_job_type, ''))) = 0 THEN
    RAISE EXCEPTION 'job_type is required';
  END IF;
  IF char_length(trim(COALESCE(p_idempotency_key, ''))) = 0 THEN
    RAISE EXCEPTION 'idempotency_key is required';
  END IF;
  IF p_max_attempts < 1 OR p_max_attempts > 20 THEN
    RAISE EXCEPTION 'max_attempts must be between 1 and 20';
  END IF;

  INSERT INTO public.operational_background_jobs (
    tenant_id,
    job_type,
    idempotency_key,
    correlation_id,
    payload_summary,
    max_attempts
  )
  VALUES (
    p_tenant_id,
    trim(p_job_type),
    trim(p_idempotency_key),
    p_correlation_id,
    COALESCE(p_payload_summary, '{}'::jsonb),
    p_max_attempts
  )
  ON CONFLICT (idempotency_key) DO NOTHING
  RETURNING * INTO v_row;

  IF v_row.id IS NULL THEN
    SELECT * INTO v_row
    FROM public.operational_background_jobs
    WHERE idempotency_key = trim(p_idempotency_key);
  END IF;

  RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_enqueue_idempotent_job(TEXT, TEXT, UUID, JSONB, INT, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_enqueue_idempotent_job(TEXT, TEXT, UUID, JSONB, INT, TEXT) TO service_role;

CREATE OR REPLACE FUNCTION public.rpc_claim_next_retry_job(
  p_worker_id TEXT,
  p_lock_timeout_seconds INT DEFAULT 300
)
RETURNS public.operational_background_jobs
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_row public.operational_background_jobs;
BEGIN
  IF char_length(trim(COALESCE(p_worker_id, ''))) = 0 THEN
    RAISE EXCEPTION 'worker_id is required';
  END IF;

  WITH candidate AS (
    SELECT id
    FROM public.operational_background_jobs
    WHERE (
      (status IN ('QUEUED', 'RETRY_SCHEDULED') AND next_attempt_at <= now())
      OR (status = 'RUNNING' AND locked_at < now() - make_interval(secs => GREATEST(30, p_lock_timeout_seconds)))
    )
    ORDER BY next_attempt_at ASC, created_at ASC
    LIMIT 1
    FOR UPDATE SKIP LOCKED
  )
  UPDATE public.operational_background_jobs j
  SET
    status = 'RUNNING',
    locked_by = trim(p_worker_id),
    locked_at = now(),
    attempt_count = j.attempt_count + 1,
    updated_at = now()
  FROM candidate
  WHERE j.id = candidate.id
  RETURNING j.* INTO v_row;

  RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_claim_next_retry_job(TEXT, INT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_claim_next_retry_job(TEXT, INT) TO service_role;

CREATE OR REPLACE FUNCTION public.rpc_complete_or_retry_job(
  p_job_id UUID,
  p_worker_id TEXT,
  p_succeeded BOOLEAN,
  p_error_redacted TEXT DEFAULT NULL,
  p_base_backoff_seconds INT DEFAULT 30,
  p_max_backoff_seconds INT DEFAULT 3600
)
RETURNS public.operational_background_jobs
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_row public.operational_background_jobs;
  v_delay_seconds INT;
BEGIN
  SELECT * INTO v_row
  FROM public.operational_background_jobs
  WHERE id = p_job_id
  FOR UPDATE;

  IF v_row.id IS NULL THEN
    RAISE EXCEPTION 'job not found';
  END IF;
  IF v_row.status <> 'RUNNING' OR v_row.locked_by IS DISTINCT FROM trim(p_worker_id) THEN
    RAISE EXCEPTION 'job is not locked by worker %', p_worker_id;
  END IF;

  IF p_succeeded THEN
    UPDATE public.operational_background_jobs
    SET
      status = 'SUCCEEDED',
      completed_at = now(),
      locked_by = NULL,
      locked_at = NULL,
      last_error_redacted = NULL,
      updated_at = now()
    WHERE id = p_job_id
    RETURNING * INTO v_row;
  ELSIF v_row.attempt_count >= v_row.max_attempts THEN
    UPDATE public.operational_background_jobs
    SET
      status = 'DEAD_LETTER',
      locked_by = NULL,
      locked_at = NULL,
      last_error_redacted = left(COALESCE(p_error_redacted, 'max attempts exhausted'), 500),
      updated_at = now()
    WHERE id = p_job_id
    RETURNING * INTO v_row;
  ELSE
    v_delay_seconds := LEAST(
      GREATEST(10, p_max_backoff_seconds),
      GREATEST(5, p_base_backoff_seconds) * (2 ^ GREATEST(0, v_row.attempt_count - 1))::INT
    );
    UPDATE public.operational_background_jobs
    SET
      status = 'RETRY_SCHEDULED',
      next_attempt_at = now() + make_interval(secs => v_delay_seconds),
      locked_by = NULL,
      locked_at = NULL,
      last_error_redacted = left(COALESCE(p_error_redacted, 'transient failure'), 500),
      updated_at = now()
    WHERE id = p_job_id
    RETURNING * INTO v_row;
  END IF;

  RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_complete_or_retry_job(UUID, TEXT, BOOLEAN, TEXT, INT, INT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_complete_or_retry_job(UUID, TEXT, BOOLEAN, TEXT, INT, INT) TO service_role;

-- -----------------------------------------------------------------------------
-- 6. Rollback Reference (manual execution only; verify DB backup first)
-- -----------------------------------------------------------------------------
-- DROP FUNCTION IF EXISTS public.rpc_complete_or_retry_job(UUID, TEXT, BOOLEAN, TEXT, INT, INT);
-- DROP FUNCTION IF EXISTS public.rpc_claim_next_retry_job(TEXT, INT);
-- DROP FUNCTION IF EXISTS public.rpc_enqueue_idempotent_job(TEXT, TEXT, UUID, JSONB, INT, TEXT);
-- DROP TABLE IF EXISTS public.schema_migration_checks;
-- DROP TABLE IF EXISTS public.operational_incidents;
-- DROP TABLE IF EXISTS public.operational_health_snapshots;
-- DROP TABLE IF EXISTS public.operational_background_jobs;
