export type EvidencePersistResult =
  | { status: "uploaded" }
  | { status: "upload_failed" }
  | { status: "metadata_failed"; cleanup_failed: boolean };

export interface EvidencePersistOperations {
  upload: () => Promise<boolean>;
  insertMetadata: () => Promise<boolean>;
  removeUploadedObject: () => Promise<void>;
}

/**
 * Keeps the private Storage object and its database metadata consistent.
 * A failed metadata write triggers best-effort object cleanup; cleanup failure
 * is surfaced explicitly so operators can reconcile the orphan safely.
 */
export async function persistEvidence(
  operations: EvidencePersistOperations,
): Promise<EvidencePersistResult> {
  try {
    if (!(await operations.upload())) return { status: "upload_failed" };
  } catch {
    return { status: "upload_failed" };
  }

  let metadataSaved = false;
  try {
    metadataSaved = await operations.insertMetadata();
  } catch {
    metadataSaved = false;
  }
  if (metadataSaved) return { status: "uploaded" };

  try {
    await operations.removeUploadedObject();
    return { status: "metadata_failed", cleanup_failed: false };
  } catch {
    return { status: "metadata_failed", cleanup_failed: true };
  }
}
