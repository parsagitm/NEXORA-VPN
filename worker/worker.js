var __defProp = Object.defineProperty;
var __name = (target, value) => __defProp(target, "name", { value, configurable: true });

// worker.js
var VERSION = "0.4.1";
var SESSION_DAYS = 7;
var PBKDF2_ITERATIONS = 1e5;
var RESEND_URL = "https://api.resend.com/emails";
var EMAIL_FROM = "NEXORA VPN <noreply@parsaprogrammer.ir>";
var EMAIL_TO = "parsaprogrammer6@gmail.com";
var SERVERS = [
  {
    id: "de-01",
    country: "Germany",
    name: "Germany 01",
    flag: "\u{1F1E9}\u{1F1EA}",
    status: "coming_soon"
  },
  {
    id: "nl-01",
    country: "Netherlands",
    name: "Netherlands 01",
    flag: "\u{1F1F3}\u{1F1F1}",
    status: "coming_soon"
  },
  {
    id: "fi-01",
    country: "Finland",
    name: "Finland 01",
    flag: "\u{1F1EB}\u{1F1EE}",
    status: "coming_soon"
  }
];
var MODES = [
  { id: "free", name: "NEXORA FREE" },
  { id: "normal", name: "\u062D\u0627\u0644\u062A \u0639\u0627\u062F\u06CC" },
  { id: "game", name: "\u062D\u0627\u0644\u062A \u0628\u0627\u0632\u06CC" },
  { id: "social", name: "\u062D\u0627\u0644\u062A \u0627\u062C\u062A\u0645\u0627\u0639\u06CC" },
  { id: "premium_canada", name: "Canada Premium" }
];
var encoder = new TextEncoder();
function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
      "Access-Control-Allow-Headers": "Content-Type, Authorization",
      "Cache-Control": "no-store"
    }
  });
}
__name(json, "json");
function safeErrorInfo(error, secrets = []) {
  let message = String(error?.message ?? error ?? "");
  for (const secret of secrets) {
    if (secret) {
      message = message.split(String(secret)).join("[redacted]");
    }
  }
  return {
    name: String(error?.name ?? "Error"),
    message: message.slice(0, 300)
  };
}
__name(safeErrorInfo, "safeErrorInfo");
function normalizeDigits(value) {
  return String(value ?? "").replace(/[۰-۹]/g, (d) => "\u06F0\u06F1\u06F2\u06F3\u06F4\u06F5\u06F6\u06F7\u06F8\u06F9".indexOf(d)).replace(/[٠-٩]/g, (d) => "\u0660\u0661\u0662\u0663\u0664\u0665\u0666\u0667\u0668\u0669".indexOf(d));
}
__name(normalizeDigits, "normalizeDigits");
function normalizePhone(value) {
  return normalizeDigits(value).trim().replace(/[\s()-]/g, "");
}
__name(normalizePhone, "normalizePhone");
function randomBytes(length) {
  const bytes = new Uint8Array(length);
  crypto.getRandomValues(bytes);
  return bytes;
}
__name(randomBytes, "randomBytes");
function toBase64Url(bytes) {
  let binary = "";
  for (const byte of bytes) {
    binary += String.fromCharCode(byte);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}
__name(toBase64Url, "toBase64Url");
function fromBase64Url(value) {
  const base64 = String(value).replace(/-/g, "+").replace(/_/g, "/");
  const padded = base64 + "=".repeat((4 - base64.length % 4) % 4);
  const binary = atob(padded);
  return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}
__name(fromBase64Url, "fromBase64Url");
async function sha256Base64Url(value) {
  const digest = await crypto.subtle.digest(
    "SHA-256",
    encoder.encode(value)
  );
  return toBase64Url(new Uint8Array(digest));
}
__name(sha256Base64Url, "sha256Base64Url");
async function makePasswordHash(password) {
  const salt = randomBytes(16);
  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(password),
    "PBKDF2",
    false,
    ["deriveBits"]
  );
  const bits = await crypto.subtle.deriveBits(
    {
      name: "PBKDF2",
      salt,
      iterations: PBKDF2_ITERATIONS,
      hash: "SHA-256"
    },
    key,
    256
  );
  const hash = new Uint8Array(bits);
  return `pbkdf2$${PBKDF2_ITERATIONS}$${toBase64Url(salt)}$${toBase64Url(hash)}`;
}
__name(makePasswordHash, "makePasswordHash");
async function verifyPassword(password, storedHash) {
  try {
    const parts = String(storedHash).split("$");
    if (parts.length !== 4 || parts[0] !== "pbkdf2") {
      return false;
    }
    const iterations = Number(parts[1]);
    if (!Number.isInteger(iterations) || iterations < 1 || iterations > 1e6) {
      return false;
    }
    const salt = fromBase64Url(parts[2]);
    const expectedHash = fromBase64Url(parts[3]);
    const key = await crypto.subtle.importKey(
      "raw",
      encoder.encode(password),
      "PBKDF2",
      false,
      ["deriveBits"]
    );
    const bits = await crypto.subtle.deriveBits(
      {
        name: "PBKDF2",
        salt,
        iterations,
        hash: "SHA-256"
      },
      key,
      expectedHash.length * 8
    );
    const actualHash = new Uint8Array(bits);
    if (actualHash.length !== expectedHash.length) {
      return false;
    }
    let difference = 0;
    for (let i = 0; i < actualHash.length; i++) {
      difference |= actualHash[i] ^ expectedHash[i];
    }
    return difference === 0;
  } catch {
    return false;
  }
}
__name(verifyPassword, "verifyPassword");
async function createSession(env, userId) {
  const token = toBase64Url(randomBytes(32));
  const tokenHash = await sha256Base64Url(token);
  const expiresAt = new Date(
    Date.now() + SESSION_DAYS * 24 * 60 * 60 * 1e3
  ).toISOString();
  await env.DB.prepare(`
    INSERT INTO sessions (user_id, token_hash, expires_at)
    VALUES (?, ?, ?)
  `).bind(userId, tokenHash, expiresAt).run();
  return { token, expires_at: expiresAt };
}
__name(createSession, "createSession");
async function authenticatedUser(request, env) {
  const authorization = request.headers.get("Authorization") || "";
  const match = authorization.match(/^Bearer\s+(.+)$/i);
  if (!match) {
    return null;
  }
  const token = match[1].trim();
  if (!token || token.length > 500) {
    return null;
  }
  const tokenHash = await sha256Base64Url(token);
  const user = await env.DB.prepare(`
    SELECT
      users.id,
      users.phone,
      users.first_name,
      users.last_name,
      users.created_at,
      users.is_banned,
      users.banned_at
    FROM sessions
    INNER JOIN users ON users.id = sessions.user_id
    WHERE sessions.token_hash = ?
      AND sessions.expires_at > ?
    LIMIT 1
  `).bind(tokenHash, (/* @__PURE__ */ new Date()).toISOString()).first();
  return user || null;
}
__name(authenticatedUser, "authenticatedUser");
function publicUser(user) {
  return {
    id: user.id,
    phone: user.phone,
    first_name: user.first_name,
    last_name: user.last_name,
    created_at: user.created_at
  };
}
__name(publicUser, "publicUser");
async function handleRegister(request, env) {
  let body;
  try {
    body = await request.json();
  } catch {
    return json({
      success: false,
      message: "\u062F\u0631\u062E\u0648\u0627\u0633\u062A \u0646\u0627\u0645\u0639\u062A\u0628\u0631 \u0627\u0633\u062A."
    }, 400);
  }
  if (!body || typeof body !== "object" || Array.isArray(body)) {
    return json({
      success: false,
      message: "\u062F\u0631\u062E\u0648\u0627\u0633\u062A \u0646\u0627\u0645\u0639\u062A\u0628\u0631 \u0627\u0633\u062A."
    }, 400);
  }
  const phone = normalizePhone(body.phone);
  const firstName = String(body.first_name ?? "").trim();
  const lastName = String(body.last_name ?? "").trim();
  const password = String(body.password ?? "");
  if (!/^\+?[0-9]{7,15}$/.test(phone)) {
    return json({
      success: false,
      message: "\u0634\u0645\u0627\u0631\u0647 \u062A\u0644\u0641\u0646 \u0645\u0639\u062A\u0628\u0631 \u0646\u06CC\u0633\u062A."
    }, 400);
  }
  if (firstName.length < 1 || firstName.length > 80 || lastName.length < 1 || lastName.length > 80) {
    return json({
      success: false,
      message: "\u0646\u0627\u0645 \u06CC\u0627 \u0646\u0627\u0645 \u062E\u0627\u0646\u0648\u0627\u062F\u06AF\u06CC \u0645\u0639\u062A\u0628\u0631 \u0646\u06CC\u0633\u062A."
    }, 400);
  }
  if (password.length < 8 || password.length > 128) {
    return json({
      success: false,
      message: "\u0631\u0645\u0632 \u0639\u0628\u0648\u0631 \u0628\u0627\u06CC\u062F \u062D\u062F\u0627\u0642\u0644 \u06F8 \u0648 \u062D\u062F\u0627\u06A9\u062B\u0631 \u06F1\u06F2\u06F8 \u06A9\u0627\u0631\u0627\u06A9\u062A\u0631 \u0628\u0627\u0634\u062F."
    }, 400);
  }
  try {
    const existing = await env.DB.prepare(`
      SELECT id, is_banned FROM users WHERE phone = ? LIMIT 1
    `).bind(phone).first();
    if (existing?.is_banned) {
      return json({ success: false, code: "ACCOUNT_BANNED", message: "این شماره در NEXORA VPN مسدود شده است." }, 403);
    }
    if (existing) {
      return json({
        success: false,
        message: "\u0627\u06CC\u0646 \u0634\u0645\u0627\u0631\u0647 \u062A\u0644\u0641\u0646 \u0642\u0628\u0644\u0627\u064B \u062B\u0628\u062A \u0634\u062F\u0647 \u0627\u0633\u062A."
      }, 409);
    }
  } catch (error) {
    console.error("register: duplicate check failed", safeErrorInfo(error, [phone, password]));
    return json({
      success: false,
      message: "\u062B\u0628\u062A\u200C\u0646\u0627\u0645 \u0627\u0646\u062C\u0627\u0645 \u0646\u0634\u062F. \u0644\u0637\u0641\u0627\u064B \u06A9\u0645\u06CC \u0628\u0639\u062F \u062F\u0648\u0628\u0627\u0631\u0647 \u062A\u0644\u0627\u0634 \u06A9\u0646\u06CC\u062F."
    }, 500);
  }
  let passwordHash;
  try {
    passwordHash = await makePasswordHash(password);
  } catch (error) {
    console.error("register: password hashing failed", safeErrorInfo(error, [phone, password]));
    return json({
      success: false,
      message: "\u062B\u0628\u062A\u200C\u0646\u0627\u0645 \u0627\u0646\u062C\u0627\u0645 \u0646\u0634\u062F. \u0644\u0637\u0641\u0627\u064B \u06A9\u0645\u06CC \u0628\u0639\u062F \u062F\u0648\u0628\u0627\u0631\u0647 \u062A\u0644\u0627\u0634 \u06A9\u0646\u06CC\u062F."
    }, 500);
  }
  let userId;
  try {
    const result = await env.DB.prepare(`
      INSERT INTO users (phone, first_name, last_name, password_hash)
      SELECT ?, ?, ?, ?
      WHERE NOT EXISTS (SELECT 1 FROM users WHERE phone = ?)
    `).bind(phone, firstName, lastName, passwordHash, phone).run();
    if (result.meta.changes === 0) {
      return json({
        success: false,
        message: "\u0627\u06CC\u0646 \u0634\u0645\u0627\u0631\u0647 \u062A\u0644\u0641\u0646 \u0642\u0628\u0644\u0627\u064B \u062B\u0628\u062A \u0634\u062F\u0647 \u0627\u0633\u062A."
      }, 409);
    }
    userId = result.meta.last_row_id;
  } catch (error) {
    if (/UNIQUE constraint failed/i.test(String(error?.message ?? error))) {
      return json({
        success: false,
        message: "\u0627\u06CC\u0646 \u0634\u0645\u0627\u0631\u0647 \u062A\u0644\u0641\u0646 \u0642\u0628\u0644\u0627\u064B \u062B\u0628\u062A \u0634\u062F\u0647 \u0627\u0633\u062A."
      }, 409);
    }
    console.error("register: user insert failed", safeErrorInfo(error, [phone, password, passwordHash]));
    return json({
      success: false,
      message: "\u062B\u0628\u062A\u200C\u0646\u0627\u0645 \u0627\u0646\u062C\u0627\u0645 \u0646\u0634\u062F. \u0644\u0637\u0641\u0627\u064B \u06A9\u0645\u06CC \u0628\u0639\u062F \u062F\u0648\u0628\u0627\u0631\u0647 \u062A\u0644\u0627\u0634 \u06A9\u0646\u06CC\u062F."
    }, 500);
  }
  try {
    const user = await env.DB.prepare(`
      SELECT id, phone, first_name, last_name, created_at
      FROM users
      WHERE id = ?
    `).bind(userId).first();
    if (!user) {
      throw new Error("user row not found after insert");
    }
    const session = await createSession(env, userId);
    return json({
      success: true,
      message: "\u062B\u0628\u062A\u200C\u0646\u0627\u0645 \u0628\u0627 \u0645\u0648\u0641\u0642\u06CC\u062A \u0627\u0646\u062C\u0627\u0645 \u0634\u062F.",
      user: publicUser(user),
      token: session.token,
      expires_at: session.expires_at
    }, 201);
  } catch (error) {
    console.error("register: post-insert step failed", safeErrorInfo(error, [phone, password, passwordHash]));
    return json({
      success: false,
      account_created: true,
      message: "\u062D\u0633\u0627\u0628 \u0634\u0645\u0627 \u0627\u06CC\u062C\u0627\u062F \u0634\u062F \u0627\u0645\u0627 \u0648\u0631\u0648\u062F \u062E\u0648\u062F\u06A9\u0627\u0631 \u0627\u0646\u062C\u0627\u0645 \u0646\u0634\u062F. \u0644\u0637\u0641\u0627\u064B \u0628\u0627 \u0647\u0645\u06CC\u0646 \u0645\u0634\u062E\u0635\u0627\u062A \u0648\u0627\u0631\u062F \u0634\u0648\u06CC\u062F."
    }, 500);
  }
}
__name(handleRegister, "handleRegister");
async function handleLogin(request, env) {
  let body;
  try {
    body = await request.json();
  } catch {
    return json({
      success: false,
      message: "\u062F\u0631\u062E\u0648\u0627\u0633\u062A \u0646\u0627\u0645\u0639\u062A\u0628\u0631 \u0627\u0633\u062A."
    }, 400);
  }
  const phone = normalizePhone(body.phone);
  const password = String(body.password ?? "");
  if (!/^\+?[0-9]{7,15}$/.test(phone) || password.length < 1 || password.length > 128) {
    return json({
      success: false,
      message: "\u0634\u0645\u0627\u0631\u0647 \u062A\u0644\u0641\u0646 \u06CC\u0627 \u0631\u0645\u0632 \u0639\u0628\u0648\u0631 \u0627\u0634\u062A\u0628\u0627\u0647 \u0627\u0633\u062A."
    }, 401);
  }
  const user = await env.DB.prepare(`
    SELECT id, phone, first_name, last_name, password_hash, created_at, is_banned
    FROM users
    WHERE phone = ?
    LIMIT 1
  `).bind(phone).first();
  if (!user || !await verifyPassword(password, user.password_hash)) {
    return json({
      success: false,
      message: "\u0634\u0645\u0627\u0631\u0647 \u062A\u0644\u0641\u0646 \u06CC\u0627 \u0631\u0645\u0632 \u0639\u0628\u0648\u0631 \u0627\u0634\u062A\u0628\u0627\u0647 \u0627\u0633\u062A."
    }, 401);
  }
  if (user.is_banned) {
    return json({ success: false, code: "ACCOUNT_BANNED", message: "این شماره در NEXORA VPN مسدود شده است." }, 403);
  }
  const session = await createSession(env, user.id);
  return json({
    success: true,
    message: "\u0648\u0631\u0648\u062F \u0628\u0627 \u0645\u0648\u0641\u0642\u06CC\u062A \u0627\u0646\u062C\u0627\u0645 \u0634\u062F.",
    user: publicUser(user),
    token: session.token,
    expires_at: session.expires_at
  });
}
__name(handleLogin, "handleLogin");
async function handleMe(request, env) {
  const user = await authenticatedUser(request, env);
  if (!user) {
    return json({ success: false, code: "SESSION_INVALID", message: "نشست معتبر نیست. دوباره وارد شوید." }, 401);
  }
  if (user.is_banned) {
    return json({ success: false, code: "ACCOUNT_BANNED", message: "کاربر شما در NEXORA VPN توسط مدیر حذف شدید!" }, 403);
  }
  return json({ success: true, user: publicUser(user) });
}
__name(handleMe, "handleMe");
async function handleLogout(request, env) {
  const authorization = request.headers.get("Authorization") || "";
  const match = authorization.match(/^Bearer\s+(.+)$/i);
  if (!match) {
    return json({
      success: false,
      message: "\u062A\u0648\u06A9\u0646 \u0627\u0631\u0633\u0627\u0644 \u0646\u0634\u062F\u0647 \u0627\u0633\u062A."
    }, 401);
  }
  const token = match[1].trim();
  const tokenHash = await sha256Base64Url(token);
  await env.DB.prepare(`
    DELETE FROM sessions
    WHERE token_hash = ?
  `).bind(tokenHash).run();
  return json({
    success: true,
    message: "\u062E\u0631\u0648\u062C \u0628\u0627 \u0645\u0648\u0641\u0642\u06CC\u062A \u0627\u0646\u062C\u0627\u0645 \u0634\u062F."
  });
}
__name(handleLogout, "handleLogout");
function escapeHtml(value) {
  return String(value ?? "").replace(/[&<>"']/g, (char) => {
    const entities = {
      "&": "&amp;",
      "<": "&lt;",
      ">": "&gt;",
      '"': "&quot;",
      "'": "&#39;"
    };
    return entities[char];
  });
}
__name(escapeHtml, "escapeHtml");
async function handleConfigRequest(request, env) {
  const user = await authenticatedUser(request, env);
  if (user?.is_banned) return json({ success: false, code: "ACCOUNT_BANNED", message: "کاربر شما در NEXORA VPN توسط مدیر حذف شدید!" }, 403);
  if (!user) {
    return json({
      success: false,
      message: "\u0628\u0631\u0627\u06CC \u062F\u0631\u062E\u0648\u0627\u0633\u062A \u06A9\u0627\u0646\u0641\u06CC\u06AF \u0627\u0628\u062A\u062F\u0627 \u0648\u0627\u0631\u062F \u062D\u0633\u0627\u0628 \u062E\u0648\u062F \u0634\u0648\u06CC\u062F."
    }, 401);
  }
  let body;
  try {
    body = await request.json();
  } catch {
    return json({
      success: false,
      message: "\u0627\u0637\u0644\u0627\u0639\u0627\u062A \u062F\u0631\u062E\u0648\u0627\u0633\u062A \u0645\u0639\u062A\u0628\u0631 \u0646\u06CC\u0633\u062A."
    }, 400);
  }
  const serverId = String(body.server_id ?? body.server ?? "").trim();
  const modeId = String(body.mode ?? "").trim();
  const volume = String(body.volume ?? "").trim();
  const expiry = String(body.expiry ?? "").trim();
  const note = String(body.note ?? body.description ?? "").trim();
  const deviceCount = Number(normalizeDigits(body.device_count ?? 1));
  const server = SERVERS.find((item) => item.id === serverId) || (serverId === "ca-premium-request" ? { id: "ca-premium-request", country: "Canada", name: "Canada Premium (request)", flag: "\u{1F1E8}\u{1F1E6}", status: "request_only" } : null);
  const mode = MODES.find((item) => item.id === modeId);
  if (!server) {
    return json({
      success: false,
      message: "\u0633\u0631\u0648\u0631 \u0627\u0646\u062A\u062E\u0627\u0628\u200C\u0634\u062F\u0647 \u0645\u0639\u062A\u0628\u0631 \u0646\u06CC\u0633\u062A."
    }, 400);
  }
  if (!mode) {
    return json({
      success: false,
      message: "\u062D\u0627\u0644\u062A \u0627\u0646\u062A\u062E\u0627\u0628\u200C\u0634\u062F\u0647 \u0645\u0639\u062A\u0628\u0631 \u0646\u06CC\u0633\u062A."
    }, 400);
  }
  if (volume.length < 1 || volume.length > 50 || expiry.length < 1 || expiry.length > 50) {
    return json({
      success: false,
      message: "\u062D\u062C\u0645 \u06CC\u0627 \u0645\u062F\u062A \u0627\u0639\u062A\u0628\u0627\u0631 \u0645\u0639\u062A\u0628\u0631 \u0646\u06CC\u0633\u062A."
    }, 400);
  }
  if (!Number.isInteger(deviceCount) || deviceCount < 1 || deviceCount > 10) {
    return json({
      success: false,
      message: "\u062A\u0639\u062F\u0627\u062F \u062F\u0633\u062A\u06AF\u0627\u0647 \u0628\u0627\u06CC\u062F \u0628\u06CC\u0646 \u06F1 \u062A\u0627 \u06F1\u06F0 \u0628\u0627\u0634\u062F."
    }, 400);
  }
  if (note.length > 1e3) {
    return json({
      success: false,
      message: "\u062A\u0648\u0636\u06CC\u062D\u0627\u062A \u0646\u0628\u0627\u06CC\u062F \u0628\u06CC\u0634\u062A\u0631 \u0627\u0632 \u06F1\u06F0\u06F0\u06F0 \u06A9\u0627\u0631\u0627\u06A9\u062A\u0631 \u0628\u0627\u0634\u062F."
    }, 400);
  }
  const requestStatus = mode.id === "free" ? "pending_review" : "pending_payment";
  let requestId;
  try {
    const result = await env.DB.prepare(`
      INSERT INTO config_requests
      (user_id, volume, expiry, server_id, mode, note, device_count, status)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?)
    `).bind(
      user.id,
      volume,
      expiry,
      server.id,
      mode.id,
      note || null,
      deviceCount,
      requestStatus
    ).run();
    requestId = result.meta.last_row_id;
  } catch {
    return json({
      success: false,
      message: "\u0630\u062E\u06CC\u0631\u0647 \u062F\u0631\u062E\u0648\u0627\u0633\u062A \u062F\u0631 \u062F\u06CC\u062A\u0627\u0628\u06CC\u0633 \u0646\u0627\u0645\u0648\u0641\u0642 \u0628\u0648\u062F."
    }, 500);
  }
  const fullName = `${user.first_name} ${user.last_name}`;
  const requestedAt = (/* @__PURE__ */ new Date()).toISOString();
  const html = `
    <div style="font-family:Arial,sans-serif;direction:rtl;text-align:right;line-height:2">
      <h2>\u062F\u0631\u062E\u0648\u0627\u0633\u062A \u06A9\u0627\u0646\u0641\u06CC\u06AF \u062C\u062F\u06CC\u062F NEXORA VPN</h2>
      <hr>
      <p><b>\u0634\u0645\u0627\u0631\u0647 \u062F\u0631\u062E\u0648\u0627\u0633\u062A:</b> ${escapeHtml(requestId)}</p>
      <p><b>\u0646\u0627\u0645 \u06A9\u0627\u0631\u0628\u0631:</b> ${escapeHtml(fullName)}</p>
      <p><b>\u0634\u0645\u0627\u0631\u0647 \u062A\u0644\u0641\u0646:</b> ${escapeHtml(user.phone)}</p>
      <p><b>\u0634\u0646\u0627\u0633\u0647 \u06A9\u0627\u0631\u0628\u0631:</b> ${escapeHtml(user.id)}</p>
      <p><b>\u062D\u062C\u0645 \u06A9\u0627\u0646\u0641\u06CC\u06AF:</b> ${escapeHtml(volume)}</p>
      <p><b>\u0645\u062F\u062A \u0627\u0639\u062A\u0628\u0627\u0631:</b> ${escapeHtml(expiry)}</p>
      <p><b>\u062A\u0639\u062F\u0627\u062F \u062F\u0633\u062A\u06AF\u0627\u0647 \u0645\u062C\u0627\u0632:</b> ${escapeHtml(deviceCount)} \u062F\u0633\u062A\u06AF\u0627\u0647</p>
      <p><b>\u0633\u0631\u0648\u0631:</b> ${escapeHtml(server.name)} ${escapeHtml(server.flag)}</p>
      <p><b>\u0634\u0646\u0627\u0633\u0647 \u0633\u0631\u0648\u0631:</b> ${escapeHtml(server.id)}</p>
      <p><b>\u062D\u0627\u0644\u062A:</b> ${escapeHtml(mode.name)}</p>
      <p><b>\u062A\u0648\u0636\u06CC\u062D\u0627\u062A:</b><br>${escapeHtml(note || "\u0628\u062F\u0648\u0646 \u062A\u0648\u0636\u06CC\u062D\u0627\u062A")}</p>
      <hr>
      <p><b>\u0648\u0636\u0639\u06CC\u062A:</b> ${escapeHtml(requestStatus)}</p>
      <p><b>\u0632\u0645\u0627\u0646 \u062F\u0631\u062E\u0648\u0627\u0633\u062A (UTC):</b> ${escapeHtml(requestedAt)}</p>
    </div>
  `;
  if (!env.RESEND_API_KEY) {
    return json({
      success: true,
      message: "\u062F\u0631\u062E\u0648\u0627\u0633\u062A \u0630\u062E\u06CC\u0631\u0647 \u0634\u062F\u060C \u0627\u0645\u0627 \u0633\u0631\u0648\u06CC\u0633 \u0627\u06CC\u0645\u06CC\u0644 \u062A\u0646\u0638\u06CC\u0645 \u0646\u0634\u062F\u0647 \u0627\u0633\u062A.",
      request_id: requestId,
      device_count: deviceCount,
      status: requestStatus,
      email_sent: false
    });
  }
  try {
    const response = await fetch(RESEND_URL, {
      method: "POST",
      headers: {
        "Authorization": `Bearer ${env.RESEND_API_KEY}`,
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        from: EMAIL_FROM,
        to: [EMAIL_TO],
        subject: `\u062F\u0631\u062E\u0648\u0627\u0633\u062A \u06A9\u0627\u0646\u0641\u06CC\u06AF \u0634\u0645\u0627\u0631\u0647 ${requestId} - ${fullName}`,
        html
      })
    });
    if (!response.ok) {
      return json({
        success: true,
        message: "\u062F\u0631\u062E\u0648\u0627\u0633\u062A \u0630\u062E\u06CC\u0631\u0647 \u0634\u062F\u060C \u0627\u0645\u0627 \u0627\u0631\u0633\u0627\u0644 \u0627\u06CC\u0645\u06CC\u0644 \u0646\u0627\u0645\u0648\u0641\u0642 \u0628\u0648\u062F.",
        request_id: requestId,
        device_count: deviceCount,
        status: requestStatus,
        email_sent: false
      });
    }
  } catch {
    return json({
      success: true,
      message: "\u062F\u0631\u062E\u0648\u0627\u0633\u062A \u0630\u062E\u06CC\u0631\u0647 \u0634\u062F\u060C \u0627\u0645\u0627 \u0627\u0631\u062A\u0628\u0627\u0637 \u0628\u0627 \u0633\u0631\u0648\u06CC\u0633 \u0627\u06CC\u0645\u06CC\u0644 \u0628\u0631\u0642\u0631\u0627\u0631 \u0646\u0634\u062F.",
      request_id: requestId,
      device_count: deviceCount,
      status: requestStatus,
      email_sent: false
    });
  }
  return json({
    success: true,
    message: "\u062F\u0631\u062E\u0648\u0627\u0633\u062A \u0634\u0645\u0627 \u0628\u0627 \u0645\u0648\u0641\u0642\u06CC\u062A \u062B\u0628\u062A \u0634\u062F \u0648 \u0628\u0631\u0627\u06CC \u0628\u0631\u0631\u0633\u06CC \u0645\u062F\u06CC\u0631 \u0627\u0631\u0633\u0627\u0644 \u06AF\u0631\u062F\u06CC\u062F.",
    request_id: requestId,
    device_count: deviceCount,
    status: requestStatus,
    email_sent: true
  });
}
__name(handleConfigRequest, "handleConfigRequest");
async function handleMyConfigs(request, env) {
  const user = await authenticatedUser(request, env);
  if (!user) return json({ success: false, code: "SESSION_INVALID", message: "نشست معتبر نیست." }, 401);
  if (user.is_banned) return json({ success: false, code: "ACCOUNT_BANNED", message: "حساب کاربری مسدود است." }, 403);
  const rows = await env.DB.prepare(`SELECT id, volume, expiry, server_id, mode, config_text, created_at, updated_at FROM config_requests WHERE user_id=? AND status='assigned' AND config_text IS NOT NULL ORDER BY id DESC LIMIT 100`).bind(user.id).all();
  return json({ success: true, configs: rows.results || [] });
}
__name(handleMyConfigs, "handleMyConfigs");
async function handleAdminConfigRequests(request, env) {
  if (!adminAuthorized(request, env)) return json({ success: false, message: "دسترسی مدیر تأیید نشد." }, 401);
  const rows = await env.DB.prepare(`SELECT cr.id, cr.user_id, cr.volume, cr.expiry, cr.server_id, cr.mode, cr.note, cr.device_count, cr.status, cr.created_at, u.phone, u.first_name, u.last_name FROM config_requests cr INNER JOIN users u ON u.id=cr.user_id WHERE cr.status IN ('pending_review','pending_payment') ORDER BY cr.id DESC LIMIT 500`).all();
  return json({ success: true, requests: rows.results || [] });
}
__name(handleAdminConfigRequests, "handleAdminConfigRequests");
async function handleAdminAssignConfig(request, env, requestId) {
  if (!adminAuthorized(request, env)) return json({ success: false, message: "دسترسی مدیر تأیید نشد." }, 401);
  let body;
  try { body = await request.json(); } catch { return json({ success: false, message: "درخواست نامعتبر است." }, 400); }
  const configText = String(body.config_text || "").trim();
  if (configText.length > 8192) return json({ success: false, message: "حجم کانفیگ بیش از حد مجاز است." }, 400);
  let parsed;
  try { parsed = new URL(configText); } catch { parsed = null; }
  if (!parsed || parsed.protocol !== "vless:" || !parsed.username || !parsed.hostname || !/^\d+$/.test(parsed.port || "") || Number(parsed.port) < 1 || Number(parsed.port) > 65535) {
    return json({ success: false, message: "لینک VLESS معتبر نیست." }, 400);
  }
  const result = await env.DB.prepare(`UPDATE config_requests SET config_text=?, status='assigned', updated_at=? WHERE id=? AND status IN ('pending_review','pending_payment')`).bind(configText, new Date().toISOString(), requestId).run();
  if (!result.meta.changes) return json({ success: false, message: "درخواست پیدا نشد یا قبلاً تعیین تکلیف شده است." }, 404);
  return json({ success: true, message: "کانفیگ با موفقیت به حساب کاربر تخصیص یافت." });
}
__name(handleAdminAssignConfig, "handleAdminAssignConfig");
const ADMIN_HTML = `<!doctype html><html lang="fa" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>NEXORA Admin</title><style>
:root{color-scheme:dark}*{box-sizing:border-box}body{margin:0;background:#080d12;color:#edf3fa;font:15px system-ui;padding:20px}.wrap{max-width:1050px;margin:auto}.card{background:#141d25;border:1px solid #293744;border-radius:18px;padding:18px;margin:14px 0}.brand{color:#00e676;font-size:28px;font-weight:900}.muted{color:#9eabb5}.field,button,textarea{border-radius:10px;padding:12px;border:1px solid #40505f;background:#0c141b;color:#fff}.field,textarea{width:100%;margin:8px 0}textarea{min-height:90px;direction:ltr;text-align:left;font:12px monospace}button{cursor:pointer;background:#087f58;border:0;font-weight:700;margin:4px}.danger{background:#b92d49}.safe{background:#087f58}.tabs{display:flex;gap:8px;flex-wrap:wrap}.stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(125px,1fr));gap:10px;margin:10px 0 18px}.stat{background:#0b151c;border:1px solid #293744;border-radius:14px;padding:14px}.stat b{display:block;color:#00e676;font-size:25px}.stat span{color:#9eabb5;font-size:12px}.user,.request{border-top:1px solid #293744;padding:14px 0}.user{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}.hidden{display:none}.error{color:#ff6684}.ok{color:#00e676}.meta{font-size:12px;color:#aab7c2;line-height:1.9}.request strong{color:#00e676}.request-actions{display:grid;gap:6px;margin-top:10px}</style><div class="wrap"><div class="brand">NEXORA <span class="muted">ADMIN</span></div><p class="muted">مدیریت کاربران و صندوق درخواست کانفیگ</p><section class="card" id="login"><h3>ورود مدیر</h3><input class="field" id="key" type="password" autocomplete="off" placeholder="کلید مدیریت"><button onclick="connect()">ورود به پنل</button><p id="loginMsg" class="error"></p></section><section id="panel" class="hidden"><div class="card"><div id="stats" class="stats"><div class="stat"><b>...</b><span>کاربران</span></div></div><div class="tabs"><button onclick="loadStats()">به‌روزرسانی آمار</button><button onclick="loadUsers('active')">کاربران فعال</button><button class="danger" onclick="loadUsers('banned')">کاربران حذف‌شده</button><button onclick="loadRequests()">صندوق درخواست‌ها</button><button onclick="logout()">خروج مدیر</button></div><p id="status" class="muted"></p><div id="users"></div><div id="requests" class="hidden"></div></div></section></div><script>
let adminKey='';async function api(path,method='GET',body){let r=await fetch(path,{method,headers:{'Authorization':'Bearer '+adminKey,'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined,cache:'no-store'});let d=await r.json();if(!r.ok)throw Error(d.message||'خطا');return d}
async function connect(){adminKey=document.getElementById('key').value.trim();try{await api('/api/admin/users?status=active');document.getElementById('login').classList.add('hidden');document.getElementById('panel').classList.remove('hidden');await loadStats();await loadUsers('active')}catch(e){document.getElementById('loginMsg').textContent=e.message;adminKey=''}}
async function loadStats(){try{let d=await api('/api/admin/stats');let s=d.stats;let items=[['کاربران',s.users],['فعال',s.active],['مسدود',s.banned],['کل درخواست‌ها',s.requests],['در انتظار',s.pending],['تخصیص‌یافته',s.assigned],['در انتظار پرداخت',s.paid]];let root=document.getElementById('stats');root.replaceChildren();for(let item of items){let box=document.createElement('div');box.className='stat';let n=document.createElement('b');n.textContent=Number(item[1]).toLocaleString('fa-IR');let label=document.createElement('span');label.textContent=item[0];box.append(n,label);root.append(box)}}catch(e){document.getElementById('status').textContent='خطا در دریافت آمار: '+e.message}}
async function loadUsers(state){document.getElementById('requests').classList.add('hidden');document.getElementById('users').classList.remove('hidden');try{let d=await api('/api/admin/users?status='+state);document.getElementById('status').textContent=state==='banned'?'کاربران حذف‌شده':'کاربران فعال';let root=document.getElementById('users');root.replaceChildren();if(!d.users.length){root.textContent='موردی وجود ندارد.';return}for(let u of d.users){let row=document.createElement('div');row.className='user';let info=document.createElement('div');let name=document.createElement('strong');name.textContent=(u.first_name+' '+u.last_name);let meta=document.createElement('div');meta.className='meta';meta.textContent='شناسه: '+u.id+' | '+u.phone;info.append(name,meta);let btn=document.createElement('button');btn.className=state==='banned'?'safe':'danger';btn.textContent=state==='banned'?'بازیابی کاربر':'حذف کاربر';btn.onclick=async()=>{if(!confirm(state==='banned'?'این حساب بازیابی شود؟':'این کاربر مسدود شود؟'))return;try{await api('/api/admin/users/'+u.id+'/'+(state==='banned'?'restore':'ban'),'POST',{});await loadUsers(state)}catch(e){alert(e.message)}};row.append(info,btn);root.append(row)}}catch(e){document.getElementById('status').textContent=e.message}}
async function loadRequests(){document.getElementById('users').classList.add('hidden');let root=document.getElementById('requests');root.classList.remove('hidden');document.getElementById('status').textContent='درخواست‌های در انتظار بررسی یا پرداخت';try{let d=await api('/api/admin/config-requests');root.replaceChildren();if(!d.requests.length){root.textContent='درخواست جدیدی وجود ندارد.';return}for(let q of d.requests){let card=document.createElement('div');card.className='request';let title=document.createElement('strong');title.textContent='#'+q.id+' · '+(q.first_name||'')+' '+(q.last_name||'');let meta=document.createElement('div');meta.className='meta';meta.textContent='تلفن: '+q.phone+' | نوع: '+q.mode+' | حجم: '+q.volume+' | اعتبار: '+q.expiry+' | دستگاه: '+q.device_count+' | سرور: '+q.server_id+' | وضعیت: '+q.status+' | تاریخ: '+q.created_at+(q.note?' | توضیح: '+q.note:'');let area=document.createElement('textarea');area.placeholder='لینک کامل vless:// را وارد کنید';area.id='cfg-'+q.id;let btn=document.createElement('button');btn.textContent='تخصیص کانفیگ به کاربر';btn.onclick=()=>assignRequest(q.id);card.append(title,meta,area,btn);root.append(card)}}catch(e){document.getElementById('status').textContent=e.message}}
async function assignRequest(id){let value=document.getElementById('cfg-'+id).value.trim();if(!value){alert('ابتدا لینک VLESS را وارد کنید.');return}if(!confirm('این کانفیگ به حساب کاربر تخصیص داده شود؟'))return;try{let d=await api('/api/admin/config-requests/'+id+'/assign','POST',{config_text:value});alert(d.message);await loadRequests()}catch(e){alert(e.message)}}
function logout(){adminKey='';document.getElementById('key').value='';document.getElementById('panel').classList.add('hidden');document.getElementById('login').classList.remove('hidden')}
</script></html>`;
function adminAuthorized(request, env) {
  const expected = String(env.ADMIN_TOKEN || "");
  const authorization = request.headers.get("Authorization") || "";
  const separator = authorization.indexOf(" ");
  const scheme = separator >= 0 ? authorization.slice(0, separator).trim().toLowerCase() : "";
  const supplied = separator >= 0 ? authorization.slice(separator + 1).trim() : "";
  if (scheme !== "bearer") return false;
  if (!expected || !supplied || supplied.length !== expected.length) return false;
  let diff = 0; for (let i = 0; i < expected.length; i++) diff |= expected.charCodeAt(i) ^ supplied.charCodeAt(i);
  return diff === 0;
}
async function handleAdminStats(request, env) {
  if (!adminAuthorized(request, env)) return json({success:false,message:"دسترسی مدیر تأیید نشد."},401);
  const [users, active, banned, requests, pending, assigned, paid] = await Promise.all([
    env.DB.prepare(`SELECT COUNT(*) AS total FROM users`).first(),
    env.DB.prepare(`SELECT COUNT(*) AS total FROM users WHERE is_banned=0`).first(),
    env.DB.prepare(`SELECT COUNT(*) AS total FROM users WHERE is_banned=1`).first(),
    env.DB.prepare(`SELECT COUNT(*) AS total FROM config_requests`).first(),
    env.DB.prepare(`SELECT COUNT(*) AS total FROM config_requests WHERE status IN ('pending_review','pending_payment')`).first(),
    env.DB.prepare(`SELECT COUNT(*) AS total FROM config_requests WHERE status='assigned'`).first(),
    env.DB.prepare(`SELECT COUNT(*) AS total FROM config_requests WHERE status='pending_payment'`).first()
  ]);
  return json({success:true,stats:{users:users?.total||0,active:active?.total||0,banned:banned?.total||0,requests:requests?.total||0,pending:pending?.total||0,assigned:assigned?.total||0,paid:paid?.total||0}});
}
__name(handleAdminStats, "handleAdminStats");
async function handleAdminUsers(request, env) {
  if (!adminAuthorized(request, env)) return json({success:false,message:"دسترسی مدیر تأیید نشد."},401);
  const state = new URL(request.url).searchParams.get("status") === "banned" ? 1 : 0;
  const rows = await env.DB.prepare(`SELECT id,phone,first_name,last_name,created_at,is_banned,banned_at FROM users WHERE is_banned=? ORDER BY id DESC LIMIT 500`).bind(state).all();
  return json({success:true,users:rows.results || []});
}
async function handleAdminBan(request, env, userId) {
  if (!adminAuthorized(request, env)) return json({success:false,message:"دسترسی مدیر تأیید نشد."},401);
  const result = await env.DB.prepare(`UPDATE users SET is_banned=1,banned_at=? WHERE id=? AND is_banned=0`).bind(new Date().toISOString(),userId).run();
  if (!result.meta.changes) return json({success:false,message:"کاربر پیدا نشد یا قبلاً حذف شده است."},404);
  return json({success:true,message:"کاربر مسدود شد. نشست او هنگام خروج باطل می‌شود."});
}
async function handleAdminRestore(request, env, userId) {
  if (!adminAuthorized(request, env)) return json({success:false,message:"دسترسی مدیر تأیید نشد."},401);
  const result = await env.DB.prepare(`UPDATE users SET is_banned=0,banned_at=NULL,ban_reason=NULL WHERE id=? AND is_banned=1`).bind(userId).run();
  if (!result.meta.changes) return json({success:false,message:"کاربر حذف‌شده پیدا نشد."},404);
  await env.DB.prepare(`DELETE FROM sessions WHERE user_id=?`).bind(userId).run();
  return json({success:true,message:"حساب بازیابی شد؛ کاربر باید دوباره وارد شود."});
}

async function handleRequest(request, env) {
  if (request.method === "OPTIONS") {
    return new Response(null, {
      status: 204,
      headers: {
        "Access-Control-Allow-Origin": "*",
        "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
        "Access-Control-Allow-Headers": "Content-Type, Authorization",
        "Cache-Control": "no-store"
      }
    });
  }
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  const method = request.method.toUpperCase();
  if (method === "GET" && path === "/admin") return new Response(ADMIN_HTML, {headers:{"Content-Type":"text/html; charset=utf-8","Cache-Control":"no-store"}});
  if (method === "GET" && path === "/api/admin/users") return handleAdminUsers(request, env);
  if (method === "GET" && path === "/api/admin/stats") return handleAdminStats(request, env);
  if (method === "GET" && path === "/api/admin/config-requests") return handleAdminConfigRequests(request, env);
  if (method === "GET" && path === "/api/my-configs") return handleMyConfigs(request, env);
  const adminSegments = path.split("/");
  const adminUserId = adminSegments[4] || "";
  const adminAction = adminSegments[5] || "";
  const adminMatch = adminSegments.length === 6 && adminSegments[1] === "api" && adminSegments[2] === "admin" && adminSegments[3] === "users" && /^[0-9]+$/.test(adminUserId) && (adminAction === "ban" || adminAction === "restore");
  if (method === "POST" && adminMatch) return adminAction === "ban" ? handleAdminBan(request, env, Number(adminUserId)) : handleAdminRestore(request, env, Number(adminUserId));
  const requestAssignMatch = path.match(/^\/api\/admin\/config-requests\/(\d+)\/assign$/);
  if (method === "POST" && requestAssignMatch) return handleAdminAssignConfig(request, env, Number(requestAssignMatch[1]));
  if (method === "GET" && (path === "/" || path === "/health")) {
    return json({
      success: true,
      api: "online",
      vpn: "not_configured",
      version: VERSION
    });
  }
  if (method === "GET" && (path === "/api/servers" || path === "/servers")) {
    return json({
      success: true,
      servers: SERVERS
    });
  }
  if (method === "GET" && (path === "/api/modes" || path === "/modes")) {
    return json({
      success: true,
      modes: MODES
    });
  }
  if (method === "POST" && (path === "/api/register" || path === "/register")) {
    return handleRegister(request, env);
  }
  if (method === "POST" && (path === "/api/login" || path === "/login")) {
    return handleLogin(request, env);
  }
  if (method === "GET" && (path === "/api/me" || path === "/me")) {
    return handleMe(request, env);
  }
  if (method === "POST" && (path === "/api/logout" || path === "/logout")) {
    return handleLogout(request, env);
  }
  if (method === "POST" && (path === "/api/config-request" || path === "/config-request")) {
    return handleConfigRequest(request, env);
  }
  return json({
    success: false,
    message: "\u0645\u0633\u06CC\u0631 \u0645\u0648\u0631\u062F\u0646\u0638\u0631 \u067E\u06CC\u062F\u0627 \u0646\u0634\u062F."
  }, 404);
}
__name(handleRequest, "handleRequest");
var worker_default = {
  async fetch(request, env) {
    try {
      if (!env.DB) {
        return json({
          success: false,
          message: "\u0627\u062A\u0635\u0627\u0644 \u062F\u06CC\u062A\u0627\u0628\u06CC\u0633 DB \u062A\u0646\u0638\u06CC\u0645 \u0646\u0634\u062F\u0647 \u0627\u0633\u062A."
        }, 500);
      }
      return await handleRequest(request, env);
    } catch (error) {
      let path = "unknown";
      try {
        path = new URL(request.url).pathname;
      } catch {
      }
      console.error("unhandled error", {
        method: request.method,
        path,
        ...safeErrorInfo(error)
      });
      return json({
        success: false,
        message: "\u062E\u0637\u0627\u06CC \u062F\u0627\u062E\u0644\u06CC \u0633\u0631\u0648\u0631 \u0631\u062E \u062F\u0627\u062F\u0647 \u0627\u0633\u062A."
      }, 500);
    }
  }
};
export {
  worker_default as default
};
//# sourceMappingURL=worker.js.map
