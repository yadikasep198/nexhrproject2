export function evidenceStoragePath(tenantId: string, evidenceId: string): string {
  // Keep the path independent of MIME/extension. Reusing an evidence UUID with
  // different content types must contend for the same object key, not create
  // parallel objects that can become orphaned after a metadata uniqueness race.
  return `${tenantId}/${evidenceId}/evidence`;
}

export type EvidencePersistResult =
  | { status: "uploaded" }
  | { status: "upload_failed" }
  | { status: "upload_uncertain" }
  | { status: "metadata_failed"; cleanup_failed: boolean }
  | { status: "metadata_uncertain" };

export interface EvidencePersistOperations {
  upload: () => Promise<boolean>;
  uploadedObjectMatches: () => Promise<boolean | null>;
  insertMetadata: () => Promise<boolean>;
  metadataMatches: () => Promise<boolean | null>;
  removeUploadedObject: () => Promise<void>;
}

export async function persistEvidence(
  operations: EvidencePersistOperations,
): Promise<EvidencePersistResult> {
  let uploadSaved = false;
  try { uploadSaved = await operations.upload(); } catch { uploadSaved = false; }

  if (!uploadSaved) {
    let objectMatches: boolean | null;
    try { objectMatches = await operations.uploadedObjectMatches(); } catch { objectMatches = null; }
    if (objectMatches === null) return { status: "upload_uncertain" };
    if (!objectMatches) return { status: "upload_failed" };
  }

  let metadataSaved = false;
  try { metadataSaved = await operations.insertMetadata(); } catch { metadataSaved = false; }
  if (metadataSaved) return { status: "uploaded" };

  let metadataMatches: boolean | null;
  try { metadataMatches = await operations.metadataMatches(); } catch { metadataMatches = null; }
  if (metadataMatches === true) return { status: "uploaded" };
  if (metadataMatches === null) return { status: "metadata_uncertain" };

  try {
    await operations.removeUploadedObject();
    return { status: "metadata_failed", cleanup_failed: false };
  } catch {
    return { status: "metadata_failed", cleanup_failed: true };
  }
}
