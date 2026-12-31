-- Phase 03C integrity follow-up for legacy schedule tables.
-- Idempotent checks close the gap where compatibility columns pre-existed and
-- Phase 03C's ADD COLUMN IF NOT EXISTS clauses therefore skipped inline checks.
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
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'nex_shift_exchange_version_chk' AND conrelid = 'public.shift_exchange_requests'::regclass) THEN
    ALTER TABLE public.shift_exchange_requests ADD CONSTRAINT nex_shift_exchange_version_chk
      CHECK (version >= 1);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'nex_shift_exchange_distinct_employees_chk' AND conrelid = 'public.shift_exchange_requests'::regclass) THEN
    ALTER TABLE public.shift_exchange_requests ADD CONSTRAINT nex_shift_exchange_distinct_employees_chk
      CHECK (requester_employee_id <> target_employee_id);
  END IF;
END
$constraints$;
