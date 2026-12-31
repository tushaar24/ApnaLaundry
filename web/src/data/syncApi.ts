import { tokenManager } from "./tokenManager";
import type { SyncChanges } from "./rows";

/**
 * /api/laundry/sync wire calls with Bearer auth + one 401-refresh-retry.
 * Port of data/sync/SyncApi.kt.
 */

export class NotLoggedInError extends Error {
  constructor() {
    super("Not logged in");
    this.name = "NotLoggedInError";
  }
}

export interface PushResponse {
  success: boolean;
  applied?: number;
  skipped?: number;
  message?: string;
}

export interface PullResponse {
  success: boolean;
  checkpoint?: number;
  changes?: SyncChanges;
  message?: string;
}

export async function authedFetch(path: string, init?: RequestInit): Promise<Response> {
  let token = await tokenManager.validAccessToken();
  if (!token) throw new NotLoggedInError();
  let res = await fetch(path, {
    ...init,
    headers: { ...(init?.headers ?? {}), Authorization: `Bearer ${token}` },
  });
  if (res.status === 401) {
    token = await tokenManager.forceRefresh();
    if (!token) throw new NotLoggedInError();
    res = await fetch(path, {
      ...init,
      headers: { ...(init?.headers ?? {}), Authorization: `Bearer ${token}` },
    });
    if (res.status === 401) throw new NotLoggedInError();
  }
  return res;
}

/** This browser, as one of the shop's phones (they then number their bills so that none clashes with ours). */
function deviceId(): string {
  let id = localStorage.getItem("bill_device");
  if (!id) localStorage.setItem("bill_device", (id = `web-${crypto.randomUUID()}`));
  return id;
}

const post = (path: string, body: unknown, signal?: AbortSignal) =>
  authedFetch(path, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body), signal });

export const syncApi = {
  /**
   * The bill number of an order being saved, never one another phone got (Android's BillNumbers.kt).
   * Null when the server can't be reached in 3 seconds: the number worked out here is used then, and
   * the server settles a clash. `typed`: the owner's own number ("" = give one).
   */
  async billNumber(ask: { custId: string; createdOn: string; typed: string; suggest: string; mine: { serialNo: string; createdOn: string }[] }): Promise<string | null> {
    try {
      const res = await post(`/api/laundry/ids/bill-number`, ask, AbortSignal.timeout(3000));
      const body = (await res.json()) as { success: boolean; serialNo?: string };
      post(`/api/laundry/ids/bill-phone`, { device: deviceId() }).catch(() => {});
      return (res.ok && body.success && body.serialNo) || null;
    } catch {
      return null;
    }
  },

  async pull(since: number): Promise<PullResponse> {
    const res = await authedFetch(`/api/laundry/sync/pull?since=${since}`);
    return (await res.json()) as PullResponse;
  },

  async push(changes: SyncChanges): Promise<PushResponse> {
    const res = await authedFetch(`/api/laundry/sync/push`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ changes }),
    });
    return (await res.json()) as PushResponse;
  },
};
