-- Grant table-level SELECT for the reviewer-only RLS policy on private document metadata.
-- RLS remains the authorization boundary; no anonymous or write privileges are added.
GRANT SELECT ON TABLE public.regulatory_documents TO authenticated;
