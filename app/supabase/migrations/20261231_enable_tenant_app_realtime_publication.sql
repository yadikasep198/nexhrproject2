DO $$
DECLARE t text; added_count integer := 0; missing text[] := ARRAY[]::text[]; unsafe text[] := ARRAY[]::text[];
BEGIN
 IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname='supabase_realtime') THEN
  CREATE PUBLICATION supabase_realtime;
 END IF;
 FOREACH t IN ARRAY ARRAY['tenants','companies','branches','departments','divisions','positions','job_levels','reporting_lines','employees','memberships','attendance_records','attendance_events','attendance_daily_summaries','attendance_corrections','attendance_exception_records','attendance_clarification_requests','attendance_selfie_evidence','shifts','shift_assignments','schedule_assignments','schedule_assignment_history','schedule_exceptions','work_schedules','holiday_calendars','leave_requests','leave_transactions','leave_calendar_entries','leave_status_history','leave_approval_steps','overtime_requests','overtime_approval_history','overtime_execution_records','overtime_calculation_results','overtime_payroll_references','notifications','announcements','announcement_audiences','approval_instances','approval_steps','workflow_instances','workflow_tasks','workflow_assignments','payroll_periods','payroll_runs','payroll_run_items','payslips','payroll_corrections','employee_documents','employee_employment_history','employee_lifecycle_events','employee_movements','employee_profile_correction_requests','hr_requests','hr_cases','self_service_requests','employee_tasks','employee_activity_logs','anomaly_events','anomaly_findings','anomaly_investigations','experience_analytics_snapshots','tenant_onboarding_journeys','tenant_onboarding_steps','tenant_onboarding_tasks','tenant_lifecycle_events','support_tickets','support_ticket_messages','customer_feedback'] LOOP
  IF to_regclass(format('public.%I',t)) IS NULL THEN missing := array_append(missing,t);
  ELSE
   IF NOT EXISTS (SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname='public' AND c.relname=t AND c.relrowsecurity) THEN
    unsafe := array_append(unsafe,t);
   ELSE
    IF NOT EXISTS (SELECT 1 FROM pg_publication_tables WHERE pubname='supabase_realtime' AND schemaname='public' AND tablename=t) THEN
     EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I',t); added_count := added_count + 1;
    END IF;
   END IF;
  END IF;
 END LOOP;
 IF cardinality(unsafe)>0 THEN RAISE EXCEPTION 'Realtime publication blocked: RLS not enabled on %',unsafe; END IF;
 RAISE NOTICE 'Realtime publication tables added %, missing optional tables %',added_count,missing;
END $$;
