export interface RateLimitRpcClient {
  rpc(
    functionName: string,
    args: {
      p_bucket_key: string;
      p_action_name: string;
      p_max_attempts: number;
      p_window_seconds: number;
      p_block_seconds: number;
    },
  ): Promise<{ data: unknown; error: unknown }>;
}

export interface EnforceRateLimitOptions {
  adminClient: RateLimitRpcClient | null;
  actionName: string;
  clientIp: string;
  identifier: string;
  maxAttempts?: number;
  hashKey: (raw: string) => Promise<string>;
}

/**
 * Fail-closed server-side rate limiting for public and token-bearing auth actions.
 * Missing credentials, RPC errors, thrown failures, and non-true RPC results deny.
 */
export async function enforceRateLimit(options: EnforceRateLimitOptions): Promise<boolean> {
  const {
    adminClient,
    actionName,
    clientIp,
    identifier,
    maxAttempts = 10,
    hashKey,
  } = options;

  if (!adminClient) return false;

  try {
    const bucketKey = await hashKey(`${actionName}:${clientIp}:${identifier.toLowerCase()}`);
    const { data, error } = await adminClient.rpc("rpc_check_auth_rate_limit", {
      p_bucket_key: bucketKey,
      p_action_name: actionName,
      p_max_attempts: maxAttempts,
      p_window_seconds: 60,
      p_block_seconds: 300,
    });
    if (error) return false;
    return data === true;
  } catch {
    return false;
  }
}
