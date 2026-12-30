-- ============================================================================
-- NEXHR — PHASE UI-01F: EMPLOYEE INBOX, ANNOUNCEMENTS & PROFILE
-- Supabase PostgreSQL Migration (17 Tables + Public Directory View + RLS)
-- ============================================================================
-- SECURITY NOTES:
-- 1. Primary authorization is enforced by Supabase RLS using JWT claims:
--      auth.jwt() ->> 'tenant_id'   (UUID)
--      auth.uid()                   (user auth UUID mapped via employees.auth_user_id)
-- 2. NEVER expose service_role key to Android client.
-- 3. Private documents MUST live in private storage buckets accessed only via
--    short-lived signed URLs issued after RLS ownership validation.
-- 4. Employee Directory MUST query `employee_directory_public_view` ONLY —
--    never expose salary, NIK KTP, private address, bank account, NPWP, or health data.

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- ----------------------------------------------------------------------------
-- 1-3. MASTER ORGANIZATION TABLES
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS departments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  parent_department_id UUID REFERENCES departments(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE TABLE IF NOT EXISTS branches (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  city TEXT,
  timezone TEXT NOT NULL DEFAULT 'Asia/Jakarta',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE TABLE IF NOT EXISTS positions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  grade_level TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

-- ----------------------------------------------------------------------------
-- 4-8. EMPLOYEE PROFILE & HISTORY TABLES
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS employees (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  auth_user_id UUID UNIQUE,
  employee_code TEXT NOT NULL,
  full_name TEXT NOT NULL,
  initials TEXT NOT NULL,
  employment_status TEXT NOT NULL, -- PKWTT, PKWT, PROBATION, INTERN
  department_id UUID REFERENCES departments(id),
  branch_id UUID REFERENCES branches(id),
  position_id UUID REFERENCES positions(id),
  manager_employee_id UUID REFERENCES employees(id),
  work_email TEXT NOT NULL,
  work_phone_ext TEXT,
  join_date DATE NOT NULL,
  is_active BOOLEAN NOT NULL DEFAULT true,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, employee_code)
);

CREATE TABLE IF NOT EXISTS employee_contacts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  personal_email TEXT,
  mobile_phone TEXT,
  private_address TEXT, -- RESTRICTED: never exposed in directory view
  city TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS employee_emergency_contacts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  full_name TEXT NOT NULL,
  relationship TEXT NOT NULL,
  phone_number TEXT NOT NULL,
  alternate_phone TEXT,
  city TEXT NOT NULL,
  is_primary BOOLEAN NOT NULL DEFAULT false,
  verification_status TEXT NOT NULL DEFAULT 'PENDING_HR', -- PENDING_HR, VERIFIED, REJECTED
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS employee_employment_history (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  effective_date DATE NOT NULL,
  title TEXT NOT NULL,
  description TEXT NOT NULL,
  status_label TEXT NOT NULL DEFAULT 'ACTIVE',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS employee_activity_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  category TEXT NOT NULL,
  action_title TEXT NOT NULL,
  description TEXT NOT NULL,
  device_info TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ----------------------------------------------------------------------------
-- 9-11. DOCUMENT CENTER & BENEFITS
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS document_categories (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  is_sensitive BOOLEAN NOT NULL DEFAULT true,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE TABLE IF NOT EXISTS employee_documents (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  owner_employee_id UUID REFERENCES employees(id) ON DELETE CASCADE, -- NULL = company policy
  category_id UUID REFERENCES document_categories(id),
  title TEXT NOT NULL,
  issued_date DATE NOT NULL,
  expiry_date DATE,
  status TEXT NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, EXPIRING_SOON, EXPIRED, ARCHIVED
  file_size_bytes BIGINT NOT NULL DEFAULT 0,
  storage_bucket TEXT NOT NULL,
  storage_path TEXT NOT NULL,
  is_private BOOLEAN NOT NULL DEFAULT true,
  reminder_note TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS employee_benefits (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  category TEXT NOT NULL, -- BPJS_KESEHATAN, BPJS_KETENAGAKERJAAN, HEALTH_INSURANCE, ALLOWANCE, FACILITY
  title TEXT NOT NULL,
  provider_name TEXT NOT NULL,
  status_label TEXT NOT NULL,
  coverage_label TEXT NOT NULL,
  membership_number_encrypted TEXT, -- Store encrypted/masked; never log raw
  remaining_balance_label TEXT,
  notes TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ----------------------------------------------------------------------------
-- 12-17. INBOX, PREFERENCES, PUSH TOKENS & ANNOUNCEMENTS
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS notifications (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  recipient_employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  category TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'UNREAD', -- UNREAD, READ, ARCHIVED
  title TEXT NOT NULL,
  body TEXT NOT NULL,
  target_type TEXT NOT NULL DEFAULT 'NONE',
  target_ref_id TEXT,
  required_permission TEXT,
  read_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS notification_preferences (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  push_enabled BOOLEAN NOT NULL DEFAULT true,
  email_enabled BOOLEAN NOT NULL DEFAULT true,
  payroll_alerts BOOLEAN NOT NULL DEFAULT true,
  leave_approval_alerts BOOLEAN NOT NULL DEFAULT true,
  shift_reminders BOOLEAN NOT NULL DEFAULT true,
  announcement_alerts BOOLEAN NOT NULL DEFAULT true,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, employee_id)
);

CREATE TABLE IF NOT EXISTS device_push_tokens (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES employees(id) ON DELETE CASCADE,
  token TEXT NOT NULL, -- Optional FCM/transport token; never exposed to other users
  platform TEXT NOT NULL DEFAULT 'android',
  device_label TEXT,
  is_active BOOLEAN NOT NULL DEFAULT true,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, token)
);

CREATE TABLE IF NOT EXISTS announcements (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  title TEXT NOT NULL,
  summary TEXT NOT NULL,
  full_content TEXT NOT NULL,
  author_name TEXT NOT NULL,
  author_role TEXT NOT NULL,
  must_read BOOLEAN NOT NULL DEFAULT false,
  published_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  valid_until TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS announcement_audiences (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  announcement_id UUID NOT NULL REFERENCES announcements(id) ON DELETE CASCADE,
  scope TEXT NOT NULL, -- COMPANY, BRANCH, DEPARTMENT, EMPLOYEE_GROUP
  target_branch_id UUID REFERENCES branches(id),
  target_department_id UUID REFERENCES departments(id),
  target_group_code TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS announcement_attachments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  announcement_id UUID NOT NULL REFERENCES announcements(id) ON DELETE CASCADE,
  file_name TEXT NOT NULL,
  file_size_bytes BIGINT NOT NULL DEFAULT 0,
  storage_bucket TEXT NOT NULL DEFAULT 'company-announcements-private',
  storage_path TEXT NOT NULL,
  is_private BOOLEAN NOT NULL DEFAULT true,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ----------------------------------------------------------------------------
-- RESTRICTED EMPLOYEE DIRECTORY VIEW (ZERO SENSITIVE FIELDS)
-- ----------------------------------------------------------------------------
CREATE OR REPLACE VIEW employee_directory_public_view
WITH (security_invoker = true) AS
SELECT
  e.id,
  e.tenant_id,
  e.full_name,
  e.initials,
  p.name AS position_name,
  e.department_id,
  d.name AS department_name,
  e.branch_id,
  b.name AS branch_name,
  e.work_email,
  e.work_phone_ext,
  e.is_active
FROM employees e
LEFT JOIN positions p ON p.id = e.position_id
LEFT JOIN departments d ON d.id = e.department_id
LEFT JOIN branches b ON b.id = e.branch_id
WHERE e.is_active = true;

-- ----------------------------------------------------------------------------
-- INDEXES
-- ----------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_notifications_recipient ON notifications (tenant_id, recipient_employee_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_announcements_tenant_pub ON announcements (tenant_id, published_at DESC);
CREATE INDEX IF NOT EXISTS idx_announcement_audiences_ann ON announcement_audiences (announcement_id);
CREATE INDEX IF NOT EXISTS idx_employees_tenant_dept_branch ON employees (tenant_id, department_id, branch_id);
CREATE INDEX IF NOT EXISTS idx_employee_docs_owner ON employee_documents (tenant_id, owner_employee_id, status);
CREATE INDEX IF NOT EXISTS idx_employee_benefits_owner ON employee_benefits (tenant_id, employee_id);
CREATE INDEX IF NOT EXISTS idx_employee_activity_owner ON employee_activity_logs (tenant_id, employee_id, created_at DESC);

-- ----------------------------------------------------------------------------
-- ROW LEVEL SECURITY (RLS) POLICIES
-- ----------------------------------------------------------------------------
ALTER TABLE departments ENABLE ROW LEVEL SECURITY;
ALTER TABLE branches ENABLE ROW LEVEL SECURITY;
ALTER TABLE positions ENABLE ROW LEVEL SECURITY;
ALTER TABLE employees ENABLE ROW LEVEL SECURITY;
ALTER TABLE employee_contacts ENABLE ROW LEVEL SECURITY;
ALTER TABLE employee_emergency_contacts ENABLE ROW LEVEL SECURITY;
ALTER TABLE employee_employment_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE employee_activity_logs ENABLE ROW LEVEL SECURITY;
ALTER TABLE document_categories ENABLE ROW LEVEL SECURITY;
ALTER TABLE employee_documents ENABLE ROW LEVEL SECURITY;
ALTER TABLE employee_benefits ENABLE ROW LEVEL SECURITY;
ALTER TABLE notifications ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification_preferences ENABLE ROW LEVEL SECURITY;
ALTER TABLE device_push_tokens ENABLE ROW LEVEL SECURITY;
ALTER TABLE announcements ENABLE ROW LEVEL SECURITY;
ALTER TABLE announcement_audiences ENABLE ROW LEVEL SECURITY;
ALTER TABLE announcement_attachments ENABLE ROW LEVEL SECURITY;

-- Tenant-scoped catalog read policies
DROP POLICY IF EXISTS tenant_read_departments ON departments;
CREATE POLICY tenant_read_departments ON departments FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);
DROP POLICY IF EXISTS tenant_read_branches ON branches;
CREATE POLICY tenant_read_branches ON branches FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);
DROP POLICY IF EXISTS tenant_read_positions ON positions;
CREATE POLICY tenant_read_positions ON positions FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);
DROP POLICY IF EXISTS tenant_read_doc_categories ON document_categories;
CREATE POLICY tenant_read_doc_categories ON document_categories FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

-- Employee self + same-tenant public directory read
DROP POLICY IF EXISTS tenant_read_employees ON employees;
CREATE POLICY tenant_read_employees ON employees FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

-- Strictly owner-only personal tables
DROP POLICY IF EXISTS owner_read_contacts ON employee_contacts;
CREATE POLICY owner_read_contacts ON employee_contacts FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()));

DROP POLICY IF EXISTS owner_read_emergency_contacts ON employee_emergency_contacts;
CREATE POLICY owner_read_emergency_contacts ON employee_emergency_contacts FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()));

DROP POLICY IF EXISTS owner_insert_emergency_change ON employee_emergency_contacts;
CREATE POLICY owner_insert_emergency_change ON employee_emergency_contacts FOR INSERT
  WITH CHECK (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND verification_status = 'PENDING_HR'
    AND employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()));

DROP POLICY IF EXISTS owner_read_employment_history ON employee_employment_history;
CREATE POLICY owner_read_employment_history ON employee_employment_history FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()));

DROP POLICY IF EXISTS owner_read_activity_logs ON employee_activity_logs;
CREATE POLICY owner_read_activity_logs ON employee_activity_logs FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()));

-- Documents: owner OR tenant-wide non-private policy
DROP POLICY IF EXISTS owner_or_policy_read_documents ON employee_documents;
CREATE POLICY owner_or_policy_read_documents ON employee_documents FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      (owner_employee_id IS NULL AND is_private = false)
      OR owner_employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid())
    ));

-- Benefits: owner only
DROP POLICY IF EXISTS owner_read_benefits ON employee_benefits;
CREATE POLICY owner_read_benefits ON employee_benefits FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()));

-- Notifications & Preferences & Push Tokens: owner only
DROP POLICY IF EXISTS owner_manage_notifications ON notifications;
CREATE POLICY owner_manage_notifications ON notifications FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND recipient_employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()));

DROP POLICY IF EXISTS owner_update_notifications ON notifications;
CREATE POLICY owner_update_notifications ON notifications FOR UPDATE
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND recipient_employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()))
  WITH CHECK (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND recipient_employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()));

DROP POLICY IF EXISTS owner_manage_notif_prefs ON notification_preferences;
CREATE POLICY owner_manage_notif_prefs ON notification_preferences FOR ALL
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()))
  WITH CHECK (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()));

DROP POLICY IF EXISTS owner_manage_push_tokens ON device_push_tokens;
CREATE POLICY owner_manage_push_tokens ON device_push_tokens FOR ALL
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()))
  WITH CHECK (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_id IN (SELECT id FROM employees WHERE auth_user_id = auth.uid()));

-- Announcements: tenant-scoped with audience matching
-- NOTE: Add EMPLOYEE_GROUP membership join once employee_group_memberships table is provisioned.
DROP POLICY IF EXISTS tenant_audience_read_announcements ON announcements;
CREATE POLICY tenant_audience_read_announcements ON announcements FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND EXISTS (
      SELECT 1 FROM announcement_audiences aa
      JOIN employees me ON me.auth_user_id = auth.uid() AND me.tenant_id = announcements.tenant_id
      WHERE aa.announcement_id = announcements.id
        AND (
          aa.scope = 'COMPANY'
          OR (aa.scope = 'BRANCH' AND aa.target_branch_id = me.branch_id)
          OR (aa.scope = 'DEPARTMENT' AND aa.target_department_id = me.department_id)
        )
    ));

DROP POLICY IF EXISTS tenant_read_announcement_audiences ON announcement_audiences;
CREATE POLICY tenant_read_announcement_audiences ON announcement_audiences FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS tenant_read_announcement_attachments ON announcement_attachments;
CREATE POLICY tenant_read_announcement_attachments ON announcement_attachments FOR SELECT
  USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

-- ----------------------------------------------------------------------------
-- PRIVATE SUPABASE STORAGE BUCKET POLICY NOTES (Run in Storage configuration)
-- ----------------------------------------------------------------------------
-- Buckets (public = false):
--   - employee-docs-private
--   - payroll-private
--   - identity-private
--   - company-announcements-private
-- Example policy on storage.objects:
--   CREATE POLICY "owner_read_private_employee_docs"
--   ON storage.objects FOR SELECT
--   USING (
--     bucket_id IN ('employee-docs-private', 'payroll-private', 'identity-private')
--     AND (storage.foldername(name))[1] = (auth.jwt() ->> 'tenant_id')
--     AND (storage.foldername(name))[2] = (
--       SELECT id::text FROM public.employees WHERE auth_user_id = auth.uid()
--     )
--   );
