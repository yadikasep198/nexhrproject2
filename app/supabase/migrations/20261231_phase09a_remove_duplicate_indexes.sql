-- Remove exact duplicate non-constraint indexes while retaining the canonical names.
DROP INDEX IF EXISTS public.idx_att_location_events_emp_time;
DROP INDEX IF EXISTS public.idx_attendance_records_emp_date_desc;
DROP INDEX IF EXISTS public.idx_notifications_recipient;
