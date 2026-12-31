import { enforceRateLimit, type RateLimitRpcClient } from "./rate_limit.ts";

const hashKey = async (raw: string) => `sha:${raw}`;

Deno.test("rate limiter denies when service-role client is unavailable", async () => {
  const allowed = await enforceRateLimit({
    adminClient: null,
    actionName: "submit_company_registration",
    clientIp: "203.0.113.10",
    identifier: "Owner@Example.com",
    hashKey,
  });
  if (allowed !== false) throw new Error("Expected fail-closed denial");
});

Deno.test("rate limiter denies when RPC returns an error", async () => {
  const client: RateLimitRpcClient = {
    async rpc() { return { data: true, error: new Error("database unavailable") }; },
  };
  const allowed = await enforceRateLimit({
    adminClient: client,
    actionName: "activate_owner",
    clientIp: "203.0.113.11",
    identifier: "owner@example.com",
    hashKey,
  });
  if (allowed !== false) throw new Error("RPC errors must deny");
});

Deno.test("rate limiter denies when RPC throws", async () => {
  const client: RateLimitRpcClient = {
    async rpc() { throw new Error("network failure"); },
  };
  const allowed = await enforceRateLimit({
    adminClient: client,
    actionName: "accept_invitation",
    clientIp: "203.0.113.12",
    identifier: "member@example.com",
    hashKey,
  });
  if (allowed !== false) throw new Error("Thrown RPC failures must deny");
});

Deno.test("rate limiter allows only literal true and sends bounded policy", async () => {
  let received: unknown;
  const client: RateLimitRpcClient = {
    async rpc(name, args) {
      received = { name, args };
      return { data: true, error: null };
    },
  };
  const allowed = await enforceRateLimit({
    adminClient: client,
    actionName: "submit_company_registration",
    clientIp: "203.0.113.13",
    identifier: "OWNER@EXAMPLE.COM",
    maxAttempts: 5,
    hashKey,
  });
  if (!allowed) throw new Error("Expected successful limiter decision");
  const call = received as { name: string; args: Record<string, unknown> };
  if (call.name !== "rpc_check_auth_rate_limit") throw new Error("Unexpected RPC");
  if (call.args.p_bucket_key !== "sha:submit_company_registration:203.0.113.13:owner@example.com") {
    throw new Error("Bucket key was not normalized and hashed");
  }
  if (call.args.p_max_attempts !== 5 || call.args.p_window_seconds !== 60 || call.args.p_block_seconds !== 300) {
    throw new Error("Unexpected rate-limit policy arguments");
  }
});

Deno.test("rate limiter denies non-boolean truthy RPC results", async () => {
  const client: RateLimitRpcClient = {
    async rpc() { return { data: "true", error: null }; },
  };
  const allowed = await enforceRateLimit({
    adminClient: client,
    actionName: "activate_owner",
    clientIp: "203.0.113.14",
    identifier: "owner@example.com",
    hashKey,
  });
  if (allowed !== false) throw new Error("Only literal true may allow");
});
