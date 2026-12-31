export type EvidencePersistResult =
  | { status: "uploaded" }
  | { status: "upload_failed" }
  | { status: "upload_uncertain" }
  | { status: "metadata_failed"; cleanup_failed: boolean }
  | { status: "metadata_uncertain" };

export interface EvidencePersistOperations {
  upload: () => Promise<boolean>;
  uploadedObjectExists: () => Promise<boolean | null>;
  insertMetadata: () => Promise<boolean>;
  metadataExists: () => Promise<boolean | null>;
  removeUploadedObject: () => Promise<void>;
}

/** Reconcile ambiguous remote writes before taking compensating action. */
export async function persistEvidence(
  operations: EvidencePersistOperations,
): Promise<EvidencePersistResult> {
  let uploadSaved = false;
  try {
    uploadSaved = await operations.upload();
  } catch {
    uploadSaved = false;
  }

  if (!uploadSaved) {
    let objectPresent: boolean | null;
    try {
      objectPresent = await operations.uploadedObjectExists();
    } catch {
      objectPresent = null;
    }
    if (objectPresent === null) return { status: "upload_uncertain" };
    if (!objectPresent) return { status: "upload_failed" };
  }

  let metadataSaved = false;
  try {
    metadataSaved = await operations.insertMetadata();
  } catch {
    metadataSaved = false;
  }
  if (metadataSaved) return { status: "uploaded" };

  let metadataPresent: boolean | null;
  try {
    metadataPresent = await operations.metadataExists();
  } catch {
    metadataPresent = null;
  }
  if (metadataPresent === true) return { status: "uploaded" };
  if (metadataPresent === null) return { status: "metadata_uncertain" };

  try {
    await operations.removeUploadedObject();
    return { status: "metadata_failed", cleanup_failed: false };
  } catch {
    return { status: "metadata_failed", cleanup_failed: true };
  }
}
