export type RecordData = Record<string, any>;
let token = "";
let pending: Promise<boolean> | undefined;
export const mobile = location.pathname.startsWith("/app/");
const root = "/api/v1";
async function auth(action: string, data?: RecordData) {
  const r = await fetch(
    root + (mobile ? "/auth/mobile/" : "/auth/web/") + action,
    {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-Park-Web": "1" },
      body: JSON.stringify(data),
    },
  );
  const json = await r.json();
  if (!r.ok) throw Error(json.error?.message ?? "Không thể đăng nhập");
  token = json.access_token;
  return json.user;
}
export const login = (data: RecordData) => auth("login", data);
export function refresh() {
  return (pending ??= auth("refresh")
    .then(() => true)
    .catch(() => {
      token = "";
      window.dispatchEvent(new Event("signedout"));
      return false;
    })
    .finally(() => {
      pending = undefined;
    }));
}
async function send(
  path: string,
  options: RequestInit,
  again = true,
): Promise<Response> {
  const sent = token;
  const r = await fetch(root + path, {
    ...options,
    headers: {
      ...options.headers,
      Authorization: "Bearer " + sent,
      "X-Park-Web": "1",
    },
  });
  if (
    r.status === 401 &&
    token &&
    again &&
    (sent !== token || (await refresh()))
  )
    return send(path, options, false);
  if (!r.ok) {
    const data = await r.json().catch(() => null);
    throw Error(
      data?.error?.details?.[0]?.msg ||
        data?.error?.message ||
        "Yêu cầu thất bại (" + r.status + ")",
    );
  }
  return r;
}
export async function api(
  path: string,
  method = "GET",
  data?: RecordData,
  key = crypto.randomUUID(),
) {
  const r = await send(path, {
    method,
    headers: { "Content-Type": "application/json", "Idempotency-Key": key },
    body: JSON.stringify(data),
  });
  if (path.endsWith("/logout")) token = "";
  return r.status === 204 ? null : r.json();
}
export async function stream(
  signal: AbortSignal,
  change: () => void,
  online: (v: boolean) => void,
) {
  let delay = 1000;
  while (!signal.aborted) {
    try {
      const r = await send("/events/stream", { signal });
      const reader = r.body!.pipeThrough(new TextDecoderStream()).getReader();
      online(true);
      delay = 1000;
      let buffer = "";
      while (!signal.aborted) {
        const { done, value } = await reader.read();
        if (done) break;
        buffer += value;
        const messages = buffer.split("\n\n");
        buffer = messages.pop()!;
        if (messages.some((x) => x.startsWith("data:"))) change();
      }
    } catch {
      if (signal.aborted) return;
    }
    online(false);
    await new Promise((resolve) => setTimeout(resolve, delay));
    delay = Math.min(delay * 2, 30000);
  }
}
