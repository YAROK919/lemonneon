import type { Env } from "./types";

const textDecoder = new TextDecoder("utf-8", { fatal: false, ignoreBOM: false });
const textEncoder = new TextEncoder();

const MAX_AUTH_HEADER_LENGTH = 256;
const WINDOWS_RESERVED_NAMES = new Set([
  "CON", "PRN", "AUX", "NUL",
  "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
  "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
]);

export class HttpError extends Error {
  readonly status: number;
  readonly code: string;
  readonly extra?: Record<string, unknown>;
  readonly headers?: Record<string, string>;

  constructor(
    status: number,
    code: string,
    message: string,
    extra?: Record<string, unknown>,
    headers?: Record<string, string>,
  ) {
    super(message);
    this.status = status;
    this.code = code;
    this.extra = extra;
    this.headers = headers;
  }
}

export function corsHeaders(env: Env): Headers {
  const headers = new Headers();
  const origin = env.CORS_ORIGIN?.trim() || "*";
  headers.set("Access-Control-Allow-Origin", origin);
  headers.set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
  headers.set("Access-Control-Allow-Headers", "Content-Type, Authorization");
  headers.set("Access-Control-Max-Age", "86400");
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("X-Frame-Options", "DENY");
  headers.set("Referrer-Policy", "no-referrer");
  headers.set("Cache-Control", "no-store");
  if (origin !== "*") {
    headers.set("Vary", "Origin");
  }
  return headers;
}

export function jsonResponse(
  data: unknown,
  status: number,
  env: Env,
  extraHeaders?: Record<string, string>,
): Response {
  const headers = corsHeaders(env);
  headers.set("Content-Type", "application/json; charset=utf-8");
  if (extraHeaders) {
    for (const [k, v] of Object.entries(extraHeaders)) {
      headers.set(k, v);
    }
  }
  return new Response(JSON.stringify(data), { status, headers });
}

export function errorResponse(
  status: number,
  code: string,
  message: string,
  env: Env,
  extra?: Record<string, unknown>,
  extraHeaders?: Record<string, string>,
): Response {
  return jsonResponse(
    {
      ok: false,
      code,
      error: { code, message },
      ...(extra ?? {}),
    },
    status,
    env,
    extraHeaders,
  );
}

export function preflightResponse(env: Env): Response {
  return new Response(null, { status: 204, headers: corsHeaders(env) });
}

export function utf8ByteLength(value: string): number {
  return textEncoder.encode(value).byteLength;
}

/**
 * Stream the request body with an exact UTF-8 byte ceiling so clients cannot bypass
 * size checks by omitting or spoofing the Content-Length header.
 */
export async function readJsonBody<T = Record<string, unknown>>(
  request: Request,
  maxBytes: number,
): Promise<T> {
  const declared = request.headers.get("Content-Length");
  if (declared) {
    const parsedLength = Number(declared);
    if (Number.isFinite(parsedLength) && parsedLength > maxBytes) {
      throw new HttpError(413, "payload_too_large", `Request body exceeds ${maxBytes} bytes.`);
    }
  }

  if (!request.body) {
    throw new HttpError(400, "invalid_json", "Request body is required.");
  }

  const reader = request.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;

  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (!value) continue;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel().catch(() => undefined);
        throw new HttpError(413, "payload_too_large", `Request body exceeds ${maxBytes} bytes.`);
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }

  if (total === 0) {
    throw new HttpError(400, "invalid_json", "Request body cannot be empty.");
  }

  const combined = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    combined.set(chunk, offset);
    offset += chunk.byteLength;
  }

  const rawText = textDecoder.decode(combined);
  let parsed: unknown;
  try {
    parsed = JSON.parse(rawText);
  } catch {
    throw new HttpError(400, "invalid_json", "Malformed JSON request body.");
  }

  if (parsed === null || typeof parsed !== "object" || Array.isArray(parsed)) {
    throw new HttpError(400, "invalid_json", "JSON request body must be an object.");
  }

  return parsed as T;
}

export function extractBearerToken(request: Request): string | null {
  const header = request.headers.get("Authorization");
  if (!header || header.length > MAX_AUTH_HEADER_LENGTH) return null;
  const match = /^Bearer\s+(\S+)$/i.exec(header.trim());
  return match ? match[1] : null;
}

export function extractClientIp(request: Request): string {
  const cfIp = request.headers.get("CF-Connecting-IP")?.trim();
  if (cfIp) return cfIp.slice(0, 64);
  const forwarded = request.headers.get("X-Forwarded-For")?.split(",")[0]?.trim();
  if (forwarded) return forwarded.slice(0, 64);
  return "unknown";
}

export function isWindowsReservedName(name: string): boolean {
  const stem = name.trim().replace(/[. ]+$/, "").split(".")[0]?.toUpperCase() ?? "";
  return WINDOWS_RESERVED_NAMES.has(stem);
}

/**
 * Strip control characters and redact secrets accidentally included in uploaded logs
 * or crash snippets before persisting to D1 or forwarding to the AI provider.
 */
export function sanitizeLogText(input: string, extraSecrets?: ReadonlyArray<string | undefined>): string {
  let text = input
    .replace(/\r\n/g, "\n")
    .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, "");

  if (extraSecrets) {
    for (const secret of extraSecrets) {
      const trimmed = secret?.trim();
      if (trimmed && trimmed.length >= 6 && text.includes(trimmed)) {
        text = text.split(trimmed).join("<redacted>");
      }
    }
  }

  return text
    .replace(/(--accessToken\s+)("[^"]*"|\S+)/gi, "$1<redacted>")
    .replace(/(Authorization\s*:\s*(?:Bearer|Basic|Token)\s+)(\S+)/gi, "$1<redacted>")
    .replace(/(\bBearer\s+)([A-Za-z0-9._~+/=-]{12,})/gi, "$1<redacted>")
    .replace(/(x-api-key\s*[:=]\s*)(\S+)/gi, "$1<redacted>")
    .replace(/(OWNER_BOOTSTRAP_SECRET\s*[:=]\s*)(\S+)/gi, "$1<redacted>")
    .replace(/(lmn_[0-9a-f]{32,})/gi, "<redacted>")
    .replace(/(\$2[aby]\$\d{2}\$[./A-Za-z0-9]{40,})/g, "<redacted>")
    .replace(/(sk-[A-Za-z0-9_-]{16,})/g, "<redacted>")
    .replace(/\beyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\b/g, "<redacted_jwt>")
    .replace(/([A-Za-z]:[/\\]Users[/\\])([^/\\\r\n:"*?<>|]+)/gi, "$1<USER>")
    .replace(/(\/Users\/|\/home\/)([^/\r\n:"*?<>|]+)/g, "$1<USER>");
}

export function sanitizeFilename(name: string): string {
  const base = name.replace(/\\/g, "/").split("/").pop() ?? "";
  const cleaned = base
    .replace(/[\u0000-\u001F\u007F<>:"|?*]/g, "_")
    .replace(/^\.+/, "")
    .trim();
  if (!cleaned || cleaned === "." || cleaned === ".." || isWindowsReservedName(cleaned)) {
    return "attachment.txt";
  }
  return cleaned.slice(0, 120);
}

export function parsePositiveInt(raw: string | undefined, fallback: number): number {
  if (!raw) return fallback;
  const value = Number.parseInt(raw.trim(), 10);
  if (!Number.isFinite(value) || value <= 0) return fallback;
  return value;
}

export function escapeLikePattern(raw: string): string {
  return raw.replace(/[\\%_]/g, "\\$&");
}
