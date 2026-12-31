-- Phase 03C compatibility bridge for tenants whose scheduling tables predate
-- the Phase 02D canonical schema. All additions are nullable or have safe defaults;
-- Phase 03C's main migration applies its canonical policies and indexes afterward.

ALTER TABLE IF EXISTS public.schedule_assignments
  ADD COLUMN IF NOT EXISTS work_schedule_id uuid NULL
    REFERENCES public.work_schedules(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS status text NOT NULL DEFAULT 'PUBLISHED',
  ADD COLUMN IF NOT EXISTS source_type text NOT NULL DEFAULT 'MANUAL',
  ADD COLUMN IF NOT EXISTS source_ref_id uuid NULL,
  ADD COLUMN IF NOT EXISTS work_date date NULL,
  ADD COLUMN IF NOT EXISTS idempotency_key text NULL,
  ADD COLUMN IF NOT EXISTS approved_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS approved_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS version integer NOT NULL DEFAULT 1;

ALTER TABLE IF EXISTS public.shift_exchange_requests
  ADD COLUMN IF NOT EXISTS requester_assignment_id uuid NULL
    REFERENCES public.schedule_assignments(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS target_assignment_id uuid NULL
    REFERENCES public.schedule_assignments(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS requester_date date NULL,
  ADD COLUMN IF NOT EXISTS target_date date NULL,
  ADD COLUMN IF NOT EXISTS requester_shift_id uuid NULL REFERENCES public.shifts(id) ON DELETE RESTRICT,
  ADD COLUMN IF NOT EXISTS target_shift_id uuid NULL REFERENCES public.shifts(id) ON DELETE RESTRICT,
  ADD COLUMN IF NOT EXISTS reason text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS status text NOT NULL DEFAULT 'PENDING',
  ADD COLUMN IF NOT EXISTS validation_warnings jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS decision_note text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS decided_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS decided_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS version integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS idempotency_key text NULL,
  ADD COLUMN IF NOT EXISTS created_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now(),
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now(),
  ADD COLUMN IF NOT EXISTS work_date date NULL,
  ADD COLUMN IF NOT EXISTS team_id uuid NULL;

DO $constraints$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'nex_schedule_assignments_status_chk' AND conrelid = 'public.schedule_assignments'::regclass) THEN
    ALTER TABLE public.schedule_assignments ADD CONSTRAINT nex_schedule_assignments_status_chk
      CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PUBLISHED', 'CANCELLED', 'ARCHIVED'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'nex_schedule_assignments_source_type_chk' AND conrelid = 'public.schedule_assignments'::regclass) THEN
    ALTER TABLE public.schedule_assignments ADD CONSTRAINT nex_schedule_assignments_source_type_chk
      CHECK (source_type IN ('MANUAL', 'BULK', 'ROTATION', 'EXCHANGE'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'nex_schedule_assignments_version_chk' AND conrelid = 'public.schedule_assignments'::regclass) THEN
    ALTER TABLE public.schedule_assignments ADD CONSTRAINT nex_schedule_assignments_version_chk
      CHECK (version >= 1);
  END IF;
  IF to_regclass('public.shift_exchange_requests') IS NOT NULL THEN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'nex_shift_exchange_version_chk' AND conrelid = 'public.shift_exchange_requests'::regclass) THEN
      ALTER TABLE public.shift_exchange_requests ADD CONSTRAINT nex_shift_exchange_version_chk
        CHECK (version >= 1);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'nex_shift_exchange_distinct_employees_chk' AND conrelid = 'public.shift_exchange_requests'::regclass) THEN
      ALTER TABLE public.shift_exchange_requests ADD CONSTRAINT nex_shift_exchange_distinct_employees_chk
        CHECK (requester_employee_id <> target_employee_id);
    END IF;
  END IF;
END
$constraints$;

CREATE UNIQUE INDEX IF NOT EXISTS idx_schedule_assignments_idempotency
  ON public.schedule_assignments (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;

DO $indexes$
BEGIN
  IF to_regclass('public.shift_exchange_requests') IS NOT NULL THEN
    CREATE UNIQUE INDEX IF NOT EXISTS idx_shift_exchange_idempotency
      ON public.shift_exchange_requests (tenant_id, idempotency_key)
      WHERE idempotency_key IS NOT NULL;
  END IF;
END
$indexes$;
