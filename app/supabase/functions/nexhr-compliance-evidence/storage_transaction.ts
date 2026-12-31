export type EvidencePersistResult =
  | { status: "uploaded" }
  | { status: "upload_failed" }
  | { status: "metadata_failed"; cleanup_failed: boolean }
  | { status: "metadata_uncertain" };

export interface EvidencePersistOperations {
  upload: () => Promise<boolean>;
  insertMetadata: () => Promise<boolean>;
  metadataExists: () => Promise<boolean | null>;
  removeUploadedObject: () => Promise<void>;
}

/**
 * Keeps Storage and metadata consistent. After an unsuccessful or ambiguous
 * metadata insert, verify the exact metadata identity before deleting the
 * object. If verification itself fails, retain the object and surface an
 * uncertain result rather than risk deleting an object with committed metadata.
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
