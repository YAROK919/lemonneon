// Cloudflare Workers Web Crypto enforces a ceiling of 100,000 PBKDF2 iterations.
export const PBKDF2_ITERATIONS = 100_000;
const SALT_BYTES = 16;
const HASH_BYTES = 32;
const SESSION_BYTES = 32;
const SHARE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

const textEncoder = new TextEncoder();

export function bytesToHex(bytes: Uint8Array): string {
  let out = "";
  for (let i = 0; i < bytes.length; i++) {
    out += bytes[i].toString(16).padStart(2, "0");
  }
  return out;
}

export function hexToBytes(hex: string): Uint8Array | null {
  if (hex.length === 0 || hex.length % 2 !== 0 || !/^[0-9a-fA-F]+$/.test(hex)) {
    return null;
  }
  const bytes = new Uint8Array(hex.length / 2);
  for (let i = 0; i < bytes.length; i++) {
    bytes[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16);
  }
  return bytes;
}

export function timingSafeEqualBytes(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a[i] ^ b[i];
  }
  return diff === 0;
}

export function timingSafeEqualStrings(a: string, b: string): boolean {
  const aBytes = textEncoder.encode(a);
  const bBytes = textEncoder.encode(b);
  // Mix lengths into the accumulator so comparison time stays uniform when lengths differ.
  const maxLen = Math.max(aBytes.length, bBytes.length);
  let diff = aBytes.length ^ bBytes.length;
  for (let i = 0; i < maxLen; i++) {
    const left = i < aBytes.length ? aBytes[i] : 0;
    const right = i < bBytes.length ? bBytes[i] : 0;
    diff |= left ^ right;
  }
  return diff === 0;
}

export async function sha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", textEncoder.encode(value));
  return bytesToHex(new Uint8Array(digest));
}

async function derivePasswordKey(password: string, salt: Uint8Array): Promise<Uint8Array> {
  const keyMaterial = await crypto.subtle.importKey(
    "raw",
    textEncoder.encode(password),
    "PBKDF2",
    false,
    ["deriveBits"],
  );
  const bits = await crypto.subtle.deriveBits(
    {
      name: "PBKDF2",
      hash: "SHA-256",
      salt: salt as unknown as BufferSource,
      iterations: PBKDF2_ITERATIONS,
    },
    keyMaterial,
    HASH_BYTES * 8,
  );
  return new Uint8Array(bits);
}

export async function hashPassword(password: string): Promise<{ hash: string; salt: string }> {
  const saltBytes = crypto.getRandomValues(new Uint8Array(SALT_BYTES));
  const hashBytes = await derivePasswordKey(password, saltBytes);
  return {
    hash: bytesToHex(hashBytes),
    salt: bytesToHex(saltBytes),
  };
}

const DUMMY_PASSWORD_SALT_HEX = "0123456789abcdef0123456789abcdef";
const DUMMY_PASSWORD_HASH_HEX = "0000000000000000000000000000000000000000000000000000000000000000";

export async function verifyPassword(
  password: string,
  storedHashHex: string,
  storedSaltHex: string,
): Promise<boolean> {
  const saltBytes = hexToBytes(storedSaltHex);
  const expectedBytes = hexToBytes(storedHashHex);
  if (!saltBytes || !expectedBytes || expectedBytes.length !== HASH_BYTES) {
    return false;
  }
  const derived = await derivePasswordKey(password, saltBytes);
  return timingSafeEqualBytes(derived, expectedBytes);
}

/** Run an equivalent PBKDF2 derivation for unknown usernames to reduce timing-based enumeration. */
export async function verifyPasswordDummy(password: string): Promise<void> {
  await verifyPassword(password, DUMMY_PASSWORD_HASH_HEX, DUMMY_PASSWORD_SALT_HEX);
}

export function generateSessionToken(): string {
  const raw = crypto.getRandomValues(new Uint8Array(SESSION_BYTES));
  return `lmn_${bytesToHex(raw)}`;
}

export function generateShareCode(length = 4): string {
  const random = crypto.getRandomValues(new Uint8Array(length));
  let suffix = "";
  for (let i = 0; i < length; i++) {
    suffix += SHARE_ALPHABET[random[i] % SHARE_ALPHABET.length];
  }
  return `LMN-${suffix}`;
}
