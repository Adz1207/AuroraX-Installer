// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
//
// Cloudflare Worker: AuroraX Subscription License Server + Telegram Admin Bot
// Zero external dependencies — uses native Web Crypto API (ECDSA P-256) and Cloudflare D1.

const GRACE_PERIOD_MS = 3 * 24 * 60 * 60 * 1000; // 3 days offline grace period
const DAY_MS = 24 * 60 * 60 * 1000;
const KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // Excludes confusing 0/O/1/I

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders() });
    }

    if (path === "/health" && request.method === "GET") {
      return jsonResponse({ ok: true, service: "aurorax-license-worker" });
    }

    if (path === "/v1/app/version" && request.method === "GET") {
      return handleGetOtaVersion(env);
    }

    // Telegram Admin Bot Webhook: POST /telegram/<TELEGRAM_WEBHOOK_SECRET>
    if (path.startsWith("/telegram/") && request.method === "POST") {
      const expectedSecret = (env.TELEGRAM_WEBHOOK_SECRET || "").trim();
      const providedPathSecret = path.slice("/telegram/".length);
      const headerSecret = request.headers.get("X-Telegram-Bot-Api-Secret-Token") || "";
      if (!expectedSecret || (providedPathSecret !== expectedSecret && headerSecret !== expectedSecret)) {
        return jsonResponse({ ok: false, error: "UNAUTHORIZED" }, 403);
      }
      try {
        const update = await request.json();
        await handleTelegramUpdate(update, env);
      } catch (err) {
        console.error("Telegram webhook error:", err);
      }
      return jsonResponse({ ok: true });
    }

    // Admin REST API (for integrating with an existing VPS Telegram Bot)
    // Authenticated via: Authorization: Bearer <ADMIN_API_SECRET>
    if (path.startsWith("/v1/admin/")) {
      return handleAdminApi(request, url, env);
    }

    // Client License Endpoints
    if (request.method === "POST") {
      if (path === "/v1/license/activate") {
        return handleActivate(request, env);
      }
      if (path === "/v1/license/verify") {
        return handleVerify(request, env);
      }
      if (path === "/v1/license/deactivate") {
        return handleDeactivate(request, env);
      }
    }

    return jsonResponse({ ok: false, error: "NOT_FOUND" }, 404);
  },
};

// ---------------------------------------------------------------------------
// Client License API
// ---------------------------------------------------------------------------

async function handleActivate(request, env) {
  const body = await readJsonBody(request);
  if (!body) return jsonResponse({ ok: false, error: "INVALID_REQUEST" }, 400);

  const keyCode = normalizeLicenseKey(body.licenseKey);
  const deviceId = String(body.deviceId || "").trim().slice(0, 128);
  const deviceName = String(body.deviceName || "Android Device").trim().slice(0, 80);

  if (!keyCode || !deviceId) {
    return jsonResponse({ ok: false, error: "MISSING_PARAMETERS" }, 400);
  }

  const row = await env.DB.prepare("SELECT * FROM licenses WHERE key_code = ?")
    .bind(keyCode)
    .first();

  if (!row) {
    return jsonResponse({ ok: false, error: "INVALID_KEY" }, 404);
  }
  if (row.status === "revoked") {
    return jsonResponse({ ok: false, error: "REVOKED" }, 403);
  }

  const now = Date.now();
  if (row.expires_at <= now) {
    return jsonResponse({
      ok: false,
      error: "EXPIRED",
      expiresAt: row.expires_at,
    }, 403);
  }

  const switchedFromOtherDevice = Boolean(row.active_device_id && row.active_device_id !== deviceId);
  const newSessionId = crypto.randomUUID();
  const nextSwitchCount = row.switch_count + (switchedFromOtherDevice ? 1 : 0);

  await env.DB.prepare(
    `UPDATE licenses
     SET active_device_id = ?,
         active_device_name = ?,
         session_id = ?,
         switch_count = ?,
         updated_at = ?,
         last_seen_at = ?
     WHERE key_code = ?`
  )
    .bind(deviceId, deviceName, newSessionId, nextSwitchCount, now, now, keyCode)
    .run();

  const tokenResult = await issueSignedToken(env, {
    keyCode,
    tier: row.tier || "paid",
    deviceId,
    sessionId: newSessionId,
    expiresAt: row.expires_at,
    now,
  });

  return jsonResponse({
    ok: true,
    transferredFromOtherDevice: switchedFromOtherDevice,
    token: tokenResult.token,
    license: tokenResult.payload,
  });
}

async function handleVerify(request, env) {
  const body = await readJsonBody(request);
  if (!body) return jsonResponse({ ok: false, error: "INVALID_REQUEST" }, 400);

  const keyCode = normalizeLicenseKey(body.licenseKey);
  const deviceId = String(body.deviceId || "").trim().slice(0, 128);
  const sessionId = String(body.sessionId || "").trim().slice(0, 128);
  const deviceName = String(body.deviceName || "").trim().slice(0, 80);

  if (!keyCode || !deviceId || !sessionId) {
    return jsonResponse({ ok: false, error: "MISSING_PARAMETERS" }, 400);
  }

  const row = await env.DB.prepare("SELECT * FROM licenses WHERE key_code = ?")
    .bind(keyCode)
    .first();

  if (!row) {
    return jsonResponse({ ok: false, error: "INVALID_KEY" }, 404);
  }
  if (row.status === "revoked") {
    return jsonResponse({ ok: false, error: "REVOKED" }, 403);
  }

  const now = Date.now();
  if (row.expires_at <= now) {
    return jsonResponse({
      ok: false,
      error: "EXPIRED",
      expiresAt: row.expires_at,
    }, 403);
  }

  // Single active device enforcement: if user activated this key on another device, kick the old device
  if (!row.active_device_id || row.active_device_id !== deviceId || row.session_id !== sessionId) {
    return jsonResponse({
      ok: false,
      error: "DEVICE_TRANSFERRED",
      activeDeviceName: row.active_device_name || "",
    }, 409);
  }

  await env.DB.prepare(
    `UPDATE licenses
     SET last_seen_at = ?,
         active_device_name = CASE WHEN ? != '' THEN ? ELSE active_device_name END
     WHERE key_code = ?`
  )
    .bind(now, deviceName, deviceName, keyCode)
    .run();

  const tokenResult = await issueSignedToken(env, {
    keyCode,
    tier: row.tier || "paid",
    deviceId,
    sessionId,
    expiresAt: row.expires_at,
    now,
  });

  return jsonResponse({
    ok: true,
    token: tokenResult.token,
    license: tokenResult.payload,
  });
}

async function handleDeactivate(request, env) {
  const body = await readJsonBody(request);
  if (!body) return jsonResponse({ ok: false, error: "INVALID_REQUEST" }, 400);

  const keyCode = normalizeLicenseKey(body.licenseKey);
  const deviceId = String(body.deviceId || "").trim().slice(0, 128);
  const sessionId = String(body.sessionId || "").trim().slice(0, 128);

  if (!keyCode || !deviceId || !sessionId) {
    return jsonResponse({ ok: false, error: "MISSING_PARAMETERS" }, 400);
  }

  const now = Date.now();
  await env.DB.prepare(
    `UPDATE licenses
     SET active_device_id = NULL,
         active_device_name = NULL,
         session_id = NULL,
         updated_at = ?
     WHERE key_code = ? AND active_device_id = ? AND session_id = ?`
  )
    .bind(now, keyCode, deviceId, sessionId)
    .run();

  return jsonResponse({ ok: true });
}

// ---------------------------------------------------------------------------
// Telegram Admin Bot
// ---------------------------------------------------------------------------

async function handleTelegramUpdate(update, env) {
  const message = update?.message;
  if (!message || !message.text) return;

  const chatId = message.chat?.id;
  const userId = String(message.from?.id || "");
  if (!chatId || !userId) return;

  const allowedAdmins = String(env.ADMIN_TELEGRAM_IDS || "")
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean);

  if (!allowedAdmins.includes(userId)) {
    await sendTelegramMessage(
      env,
      chatId,
      `Akses ditolak. ID Telegram Anda: <code>${escapeHtml(userId)}</code>`
    );
    return;
  }

  const text = message.text.trim();
  const parts = text.split(/\s+/);
  const command = parts[0].split("@")[0].toLowerCase();

  switch (command) {
    case "/start":
    case "/help":
      await sendTelegramMessage(env, chatId, buildHelpText());
      return;

    case "/gen": {
      const days = parseInt(parts[1], 10);
      if (!Number.isFinite(days) || days <= 0 || days > 3650) {
        await sendTelegramMessage(env, chatId, "Format: <code>/gen &lt;hari&gt; [catatan]</code>\nContoh: <code>/gen 30 Budi</code>");
        return;
      }
      const note = parts.slice(2).join(" ").trim().slice(0, 120);
      const created = await createLicense(env, days, note);
      await sendTelegramMessage(
        env,
        chatId,
        [
          "<b>Lisensi Baru Dibuat</b>",
          `Kode: <code>${created.keyCode}</code>`,
          `Durasi: <b>${days} hari</b>`,
          `Berlaku s/d: <b>${formatWib(created.expiresAt)}</b>`,
          note ? `Catatan: ${escapeHtml(note)}` : null,
          "",
          "<i>Tap kode di atas untuk menyalin.</i>",
        ]
          .filter((l) => l !== null)
          .join("\n")
      );
      return;
    }

    case "/genbulk": {
      const count = parseInt(parts[1], 10);
      const days = parseInt(parts[2], 10);
      if (!Number.isFinite(count) || count < 1 || count > 20 || !Number.isFinite(days) || days <= 0 || days > 3650) {
        await sendTelegramMessage(env, chatId, "Format: <code>/genbulk &lt;jumlah 1-20&gt; &lt;hari&gt; [catatan]</code>\nContoh: <code>/genbulk 5 30 BatchA</code>");
        return;
      }
      const note = parts.slice(3).join(" ").trim().slice(0, 120);
      const keys = [];
      let expiresAt = 0;
      for (let i = 0; i < count; i++) {
        const created = await createLicense(env, days, note);
        keys.push(`<code>${created.keyCode}</code>`);
        expiresAt = created.expiresAt;
      }
      await sendTelegramMessage(
        env,
        chatId,
        [
          `<b>${count} Lisensi Dibuat (${days} hari)</b>`,
          `Berlaku s/d: <b>${formatWib(expiresAt)}</b>`,
          note ? `Catatan: ${escapeHtml(note)}` : null,
          "",
          ...keys,
        ]
          .filter((l) => l !== null)
          .join("\n")
      );
      return;
    }

    case "/extend": {
      const keyCode = normalizeLicenseKey(parts[1]);
      const days = parseInt(parts[2], 10);
      if (!keyCode || !Number.isFinite(days) || days <= 0 || days > 3650) {
        await sendTelegramMessage(env, chatId, "Format: <code>/extend &lt;kode&gt; &lt;hari&gt;</code>");
        return;
      }
      const row = await env.DB.prepare("SELECT * FROM licenses WHERE key_code = ?").bind(keyCode).first();
      if (!row) {
        await sendTelegramMessage(env, chatId, `Kode tidak ditemukan: <code>${escapeHtml(keyCode)}</code>`);
        return;
      }
      const now = Date.now();
      const baseTime = Math.max(now, row.expires_at);
      const newExpiresAt = baseTime + days * DAY_MS;
      await env.DB.prepare(
        "UPDATE licenses SET expires_at = ?, status = 'active', updated_at = ? WHERE key_code = ?"
      )
        .bind(newExpiresAt, now, keyCode)
        .run();
      await sendTelegramMessage(
        env,
        chatId,
        `<b>Lisensi Diperpanjang (+${days} hari)</b>\nKode: <code>${keyCode}</code>\nBerlaku s/d: <b>${formatWib(newExpiresAt)}</b>`
      );
      return;
    }

    case "/revoke": {
      const keyCode = normalizeLicenseKey(parts[1]);
      if (!keyCode) {
        await sendTelegramMessage(env, chatId, "Format: <code>/revoke &lt;kode&gt;</code>");
        return;
      }
      const now = Date.now();
      const res = await env.DB.prepare(
        "UPDATE licenses SET status = 'revoked', active_device_id = NULL, session_id = NULL, updated_at = ? WHERE key_code = ?"
      )
        .bind(now, keyCode)
        .run();
      if (!res.meta?.changes) {
        await sendTelegramMessage(env, chatId, `Kode tidak ditemukan: <code>${escapeHtml(keyCode)}</code>`);
        return;
      }
      await sendTelegramMessage(env, chatId, `Lisensi dicabut: <code>${keyCode}</code>`);
      return;
    }

    case "/unrevoke": {
      const keyCode = normalizeLicenseKey(parts[1]);
      if (!keyCode) {
        await sendTelegramMessage(env, chatId, "Format: <code>/unrevoke &lt;kode&gt;</code>");
        return;
      }
      const now = Date.now();
      const res = await env.DB.prepare(
        "UPDATE licenses SET status = 'active', updated_at = ? WHERE key_code = ?"
      )
        .bind(now, keyCode)
        .run();
      if (!res.meta?.changes) {
        await sendTelegramMessage(env, chatId, `Kode tidak ditemukan: <code>${escapeHtml(keyCode)}</code>`);
        return;
      }
      await sendTelegramMessage(env, chatId, `Lisensi diaktifkan kembali: <code>${keyCode}</code>`);
      return;
    }

    case "/reset": {
      const keyCode = normalizeLicenseKey(parts[1]);
      if (!keyCode) {
        await sendTelegramMessage(env, chatId, "Format: <code>/reset &lt;kode&gt;</code>");
        return;
      }
      const now = Date.now();
      const res = await env.DB.prepare(
        "UPDATE licenses SET active_device_id = NULL, active_device_name = NULL, session_id = NULL, updated_at = ? WHERE key_code = ?"
      )
        .bind(now, keyCode)
        .run();
      if (!res.meta?.changes) {
        await sendTelegramMessage(env, chatId, `Kode tidak ditemukan: <code>${escapeHtml(keyCode)}</code>`);
        return;
      }
      await sendTelegramMessage(env, chatId, `Perangkat terikat berhasil dilepas untuk: <code>${keyCode}</code>`);
      return;
    }

    case "/info": {
      const keyCode = normalizeLicenseKey(parts[1]);
      if (!keyCode) {
        await sendTelegramMessage(env, chatId, "Format: <code>/info &lt;kode&gt;</code>");
        return;
      }
      const row = await env.DB.prepare("SELECT * FROM licenses WHERE key_code = ?").bind(keyCode).first();
      if (!row) {
        await sendTelegramMessage(env, chatId, `Kode tidak ditemukan: <code>${escapeHtml(keyCode)}</code>`);
        return;
      }
      const now = Date.now();
      const effectiveStatus = row.status === "revoked" ? "REVOKED" : row.expires_at <= now ? "EXPIRED" : "ACTIVE";
      const remainingDays = Math.max(0, Math.ceil((row.expires_at - now) / DAY_MS));
      await sendTelegramMessage(
        env,
        chatId,
        [
          `<b>Detail Lisensi</b>`,
          `Kode: <code>${row.key_code}</code>`,
          `Status: <b>${effectiveStatus}</b>`,
          `Berlaku s/d: <b>${formatWib(row.expires_at)}</b> (${remainingDays} hari lagi)`,
          `Device aktif: ${row.active_device_name ? escapeHtml(row.active_device_name) : "<i>Belum terikat</i>"}`,
          `Total pindah HP: <b>${row.switch_count}x</b>`,
          `Terakhir aktif: ${row.last_seen_at ? formatWib(row.last_seen_at) : "-"}`,
          `Catatan: ${row.note ? escapeHtml(row.note) : "-"}`,
        ].join("\n")
      );
      return;
    }

    case "/list": {
      const filter = (parts[1] || "active").toLowerCase();
      const now = Date.now();
      let stmt;
      if (filter === "expired") {
        stmt = env.DB.prepare(
          "SELECT key_code, status, expires_at, active_device_name, note FROM licenses WHERE status = 'active' AND expires_at <= ? ORDER BY created_at DESC LIMIT 20"
        ).bind(now);
      } else if (filter === "revoked") {
        stmt = env.DB.prepare(
          "SELECT key_code, status, expires_at, active_device_name, note FROM licenses WHERE status = 'revoked' ORDER BY created_at DESC LIMIT 20"
        );
      } else if (filter === "all") {
        stmt = env.DB.prepare(
          "SELECT key_code, status, expires_at, active_device_name, note FROM licenses ORDER BY created_at DESC LIMIT 20"
        );
      } else {
        stmt = env.DB.prepare(
          "SELECT key_code, status, expires_at, active_device_name, note FROM licenses WHERE status = 'active' AND expires_at > ? ORDER BY created_at DESC LIMIT 20"
        ).bind(now);
      }
      const { results } = await stmt.all();
      if (!results || results.length === 0) {
        await sendTelegramMessage(env, chatId, `Tidak ada lisensi untuk filter <b>${escapeHtml(filter)}</b>.`);
        return;
      }
      const lines = results.map((r, idx) => {
        const daysLeft = Math.max(0, Math.ceil((r.expires_at - now) / DAY_MS));
        const tag = r.status === "revoked" ? "REVOKED" : r.expires_at <= now ? "EXPIRED" : `${daysLeft}h`;
        const noteSuffix = r.note ? ` · ${escapeHtml(r.note)}` : "";
        return `${idx + 1}. <code>${r.key_code}</code> [${tag}]${noteSuffix}`;
      });
      await sendTelegramMessage(env, chatId, `<b>Daftar Lisensi (${escapeHtml(filter)})</b>\n` + lines.join("\n"));
      return;
    }

    case "/stats": {
      const now = Date.now();
      const row = await env.DB.prepare(
        `SELECT
          COUNT(*) AS total,
          SUM(CASE WHEN status = 'active' AND expires_at > ? THEN 1 ELSE 0 END) AS active_count,
          SUM(CASE WHEN status = 'active' AND expires_at <= ? THEN 1 ELSE 0 END) AS expired_count,
          SUM(CASE WHEN status = 'revoked' THEN 1 ELSE 0 END) AS revoked_count,
          SUM(CASE WHEN status = 'active' AND expires_at > ? AND active_device_id IS NOT NULL THEN 1 ELSE 0 END) AS bound_count
         FROM licenses`
      )
        .bind(now, now, now)
        .first();
      await sendTelegramMessage(
        env,
        chatId,
        [
          "<b>Statistik Lisensi AuroraX</b>",
          `Total: <b>${row?.total || 0}</b>`,
          `Aktif: <b>${row?.active_count || 0}</b> (terikat HP: <b>${row?.bound_count || 0}</b>)`,
          `Expired: <b>${row?.expired_count || 0}</b>`,
          `Revoked: <b>${row?.revoked_count || 0}</b>`,
        ].join("\n")
      );
      return;
    }

    default:
      await sendTelegramMessage(env, chatId, "Perintah tidak dikenali. Ketik /help untuk melihat daftar perintah.");
  }
}

async function createLicense(env, days, note) {
  const now = Date.now();
  const expiresAt = now + days * DAY_MS;

  for (let attempt = 0; attempt < 5; attempt++) {
    const keyCode = generateLicenseKey();
    try {
      await env.DB.prepare(
        `INSERT INTO licenses (key_code, status, duration_days, expires_at, switch_count, note, created_at, updated_at)
         VALUES (?, 'active', ?, ?, 0, ?, ?, ?)`
      )
        .bind(keyCode, days, expiresAt, note, now, now)
        .run();
      return { keyCode, expiresAt };
    } catch (err) {
      if (attempt === 4) throw err;
    }
  }
  throw new Error("Failed to generate unique license key");
}

function generateLicenseKey() {
  const bytes = new Uint8Array(12);
  crypto.getRandomValues(bytes);
  let raw = "";
  for (let i = 0; i < 12; i++) {
    raw += KEY_ALPHABET[bytes[i] % KEY_ALPHABET.length];
  }
  return `AURORA-${raw.slice(0, 4)}-${raw.slice(4, 8)}-${raw.slice(8, 12)}`;
}

function buildHelpText() {
  return [
    "<b>AuroraX License Admin Bot</b>",
    "",
    "<code>/gen &lt;hari&gt; [catatan]</code> — Buat 1 lisensi baru",
    "<code>/genbulk &lt;jml&gt; &lt;hari&gt; [catatan]</code> — Buat 1–20 lisensi",
    "<code>/extend &lt;kode&gt; &lt;hari&gt;</code> — Perpanjang masa aktif",
    "<code>/info &lt;kode&gt;</code> — Detail lisensi &amp; HP aktif",
    "<code>/reset &lt;kode&gt;</code> — Lepas HP terikat",
    "<code>/revoke &lt;kode&gt;</code> — Cabut / blokir lisensi",
    "<code>/unrevoke &lt;kode&gt;</code> — Aktifkan kembali lisensi",
    "<code>/list [active|expired|revoked|all]</code> — Lihat daftar",
    "<code>/stats</code> — Ringkasan statistik",
  ].join("\n");
}

async function sendTelegramMessage(env, chatId, htmlText) {
  const token = (env.TELEGRAM_BOT_TOKEN || "").trim();
  if (!token) return;
  await fetch(`https://api.telegram.org/bot${token}/sendMessage`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      chat_id: chatId,
      text: htmlText,
      parse_mode: "HTML",
      disable_web_page_preview: true,
    }),
  });
}

// ---------------------------------------------------------------------------
// ECDSA P-256 Token Signing (ASN.1 DER output for Java/Android JCA compatibility)
// ---------------------------------------------------------------------------

async function issueSignedToken(env, { keyCode, tier = "paid", deviceId, sessionId, expiresAt, now }) {
  const graceUntil = Math.min(expiresAt, now + GRACE_PERIOD_MS);
  const payload = {
    v: 1,
    key: keyCode,
    maskedKey: maskLicenseKey(keyCode),
    tier: tier === "member" ? "member" : "paid",
    deviceId,
    sessionId,
    issuedAt: now,
    expiresAt,
    graceUntil,
  };

  const payloadJson = JSON.stringify(payload);
  const payloadB64Url = base64UrlEncode(new TextEncoder().encode(payloadJson));

  const privateKey = await importPrivateKey(env.LICENSE_SIGNING_PRIVATE_KEY);
  const rawSig = new Uint8Array(
    await crypto.subtle.sign(
      { name: "ECDSA", hash: "SHA-256" },
      privateKey,
      new TextEncoder().encode(payloadB64Url)
    )
  );
  const derSig = p1363ToDer(rawSig);
  const sigB64Url = base64UrlEncode(derSig);

  return {
    token: `${payloadB64Url}.${sigB64Url}`,
    payload,
  };
}

async function importPrivateKey(base64Pkcs8) {
  const cleaned = String(base64Pkcs8 || "")
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  if (!cleaned) {
    throw new Error("LICENSE_SIGNING_PRIVATE_KEY secret is not configured");
  }
  const binary = Uint8Array.from(atob(cleaned), (c) => c.charCodeAt(0));
  return crypto.subtle.importKey(
    "pkcs8",
    binary,
    { name: "ECDSA", namedCurve: "P-256" },
    false,
    ["sign"]
  );
}

/**
 * Converts a 64-byte IEEE P1363 ECDSA P-256 signature (r || s) into ASN.1 DER format
 * expected by Android/Java Signature.getInstance("SHA256withECDSA").
 */
function p1363ToDer(raw) {
  if (raw.length !== 64) {
    throw new Error(`Unexpected ECDSA P-256 signature length: ${raw.length}`);
  }
  const r = encodeDerInteger(raw.slice(0, 32));
  const s = encodeDerInteger(raw.slice(32, 64));
  const totalLen = r.length + s.length;
  const der = new Uint8Array(2 + totalLen);
  der[0] = 0x30; // SEQUENCE
  der[1] = totalLen;
  der.set(r, 2);
  der.set(s, 2 + r.length);
  return der;
}

function encodeDerInteger(bytes) {
  let offset = 0;
  while (offset < bytes.length - 1 && bytes[offset] === 0x00) {
    offset++;
  }
  const trimmed = bytes.slice(offset);
  const needsZeroPad = (trimmed[0] & 0x80) !== 0;
  const len = trimmed.length + (needsZeroPad ? 1 : 0);
  const out = new Uint8Array(2 + len);
  out[0] = 0x02; // INTEGER
  out[1] = len;
  if (needsZeroPad) {
    out[2] = 0x00;
    out.set(trimmed, 3);
  } else {
    out.set(trimmed, 2);
  }
  return out;
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

function normalizeLicenseKey(raw) {
  return String(raw || "")
    .trim()
    .toUpperCase()
    .replace(/\s+/g, "");
}

function maskLicenseKey(key) {
  if (!key || key.length < 10) return "****";
  return `${key.slice(0, 7)}****-****-${key.slice(-4)}`;
}

function base64UrlEncode(bytes) {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function formatWib(epochMs) {
  const date = new Date(epochMs + 7 * 60 * 60 * 1000);
  const yyyy = date.getUTCFullYear();
  const mm = String(date.getUTCMonth() + 1).padStart(2, "0");
  const dd = String(date.getUTCDate()).padStart(2, "0");
  const hh = String(date.getUTCHours()).padStart(2, "0");
  const min = String(date.getUTCMinutes()).padStart(2, "0");
  return `${dd}/${mm}/${yyyy} ${hh}:${min} WIB`;
}

function escapeHtml(text) {
  return String(text || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;");
}

async function readJsonBody(request) {
  try {
    return await request.json();
  } catch {
    return null;
  }
}

// ---------------------------------------------------------------------------
// Admin REST API (for existing VPS Telegram Bot integration)
// ---------------------------------------------------------------------------

async function handleAdminApi(request, url, env) {
  const expectedSecret = String(env.ADMIN_API_SECRET || "").trim();
  if (!expectedSecret) {
    return jsonResponse({ ok: false, error: "ADMIN_API_NOT_CONFIGURED" }, 503);
  }
  const authHeader = String(request.headers.get("Authorization") || "").trim();
  const token = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
  if (!token || !constantTimeEqual(token, expectedSecret)) {
    return jsonResponse({ ok: false, error: "UNAUTHORIZED" }, 401);
  }

  const path = url.pathname;
  const now = Date.now();

  if (path === "/v1/admin/licenses/generate" && request.method === "POST") {
    const body = await readJsonBody(request);
    const days = parseInt(body?.days, 10);
    const count = body?.count !== undefined ? parseInt(body.count, 10) : 1;
    const note = String(body?.note || "").trim().slice(0, 120);
    if (!Number.isFinite(days) || days <= 0 || days > 3650 || !Number.isFinite(count) || count < 1 || count > 20) {
      return jsonResponse({ ok: false, error: "INVALID_PARAMETERS" }, 400);
    }
    const created = [];
    for (let i = 0; i < count; i++) {
      const item = await createLicense(env, days, note);
      created.push({
        keyCode: item.keyCode,
        expiresAt: item.expiresAt,
        expiresAtWib: formatWib(item.expiresAt),
      });
    }
    return jsonResponse({
      ok: true,
      count: created.length,
      durationDays: days,
      note,
      licenses: created,
    });
  }

  if (path === "/v1/admin/licenses/extend" && request.method === "POST") {
    const body = await readJsonBody(request);
    const keyCode = normalizeLicenseKey(body?.licenseKey);
    const days = parseInt(body?.days, 10);
    if (!keyCode || !Number.isFinite(days) || days <= 0 || days > 3650) {
      return jsonResponse({ ok: false, error: "INVALID_PARAMETERS" }, 400);
    }
    const row = await env.DB.prepare("SELECT * FROM licenses WHERE key_code = ?").bind(keyCode).first();
    if (!row) return jsonResponse({ ok: false, error: "NOT_FOUND" }, 404);
    const newExpiresAt = Math.max(now, row.expires_at) + days * DAY_MS;
    await env.DB.prepare(
      "UPDATE licenses SET expires_at = ?, status = 'active', updated_at = ? WHERE key_code = ?"
    )
      .bind(newExpiresAt, now, keyCode)
      .run();
    return jsonResponse({
      ok: true,
      keyCode,
      addedDays: days,
      expiresAt: newExpiresAt,
      expiresAtWib: formatWib(newExpiresAt),
    });
  }

  if (path === "/v1/admin/licenses/revoke" && request.method === "POST") {
    const body = await readJsonBody(request);
    const keyCode = normalizeLicenseKey(body?.licenseKey);
    if (!keyCode) return jsonResponse({ ok: false, error: "INVALID_PARAMETERS" }, 400);
    const res = await env.DB.prepare(
      "UPDATE licenses SET status = 'revoked', active_device_id = NULL, session_id = NULL, updated_at = ? WHERE key_code = ?"
    )
      .bind(now, keyCode)
      .run();
    if (!res.meta?.changes) return jsonResponse({ ok: false, error: "NOT_FOUND" }, 404);
    return jsonResponse({ ok: true, keyCode, status: "revoked" });
  }

  if (path === "/v1/admin/licenses/unrevoke" && request.method === "POST") {
    const body = await readJsonBody(request);
    const keyCode = normalizeLicenseKey(body?.licenseKey);
    if (!keyCode) return jsonResponse({ ok: false, error: "INVALID_PARAMETERS" }, 400);
    const res = await env.DB.prepare(
      "UPDATE licenses SET status = 'active', updated_at = ? WHERE key_code = ?"
    )
      .bind(now, keyCode)
      .run();
    if (!res.meta?.changes) return jsonResponse({ ok: false, error: "NOT_FOUND" }, 404);
    return jsonResponse({ ok: true, keyCode, status: "active" });
  }

  if (path === "/v1/admin/licenses/reset" && request.method === "POST") {
    const body = await readJsonBody(request);
    const keyCode = normalizeLicenseKey(body?.licenseKey);
    if (!keyCode) return jsonResponse({ ok: false, error: "INVALID_PARAMETERS" }, 400);
    const res = await env.DB.prepare(
      "UPDATE licenses SET active_device_id = NULL, active_device_name = NULL, session_id = NULL, updated_at = ? WHERE key_code = ?"
    )
      .bind(now, keyCode)
      .run();
    if (!res.meta?.changes) return jsonResponse({ ok: false, error: "NOT_FOUND" }, 404);
    return jsonResponse({ ok: true, keyCode, unbound: true });
  }

  if (path === "/v1/admin/licenses/member-claim" && request.method === "POST") {
    await ensureMemberColumns(env);
    const body = await readJsonBody(request);
    const tgUserId = String(body?.telegramUserId || "").trim();
    const tgUsername = String(body?.telegramUsername || "").trim().replace(/^@+/, "").slice(0, 64);
    const durationDays = body?.durationDays !== undefined ? parseInt(body.durationDays, 10) : 30;
    if (!tgUserId || !/^\d+$/.test(tgUserId) || !Number.isFinite(durationDays) || durationDays < 1 || durationDays > 365) {
      return jsonResponse({ ok: false, error: "INVALID_PARAMETERS" }, 400);
    }

    const note = tgUsername ? `Member @${tgUsername}` : `Member #${tgUserId}`;
    const existing = await env.DB.prepare("SELECT * FROM licenses WHERE telegram_user_id = ?")
      .bind(tgUserId)
      .first();

    if (existing) {
      const remainingMs = existing.expires_at - now;
      const shouldRenew = existing.status === "revoked" || remainingMs <= 3 * DAY_MS;
      const newExpiresAt = shouldRenew ? now + durationDays * DAY_MS : existing.expires_at;

      if (shouldRenew || existing.note !== note) {
        await env.DB.prepare(
          `UPDATE licenses
           SET status = 'active',
               tier = 'member',
               duration_days = ?,
               expires_at = ?,
               note = ?,
               updated_at = ?
           WHERE key_code = ?`
        )
          .bind(durationDays, newExpiresAt, note, now, existing.key_code)
          .run();
      }

      return jsonResponse({
        ok: true,
        action: shouldRenew ? "renewed" : "existing",
        license: {
          keyCode: existing.key_code,
          tier: "member",
          status: "ACTIVE",
          expiresAt: newExpiresAt,
          expiresAtWib: formatWib(newExpiresAt),
          remainingDays: Math.max(0, Math.ceil((newExpiresAt - now) / DAY_MS)),
          activeDeviceName: existing.active_device_name || null,
        },
      });
    }

    const expiresAt = now + durationDays * DAY_MS;
    for (let attempt = 0; attempt < 5; attempt++) {
      const keyCode = generateLicenseKey();
      try {
        await env.DB.prepare(
          `INSERT INTO licenses (key_code, status, tier, telegram_user_id, duration_days, expires_at, switch_count, note, created_at, updated_at)
           VALUES (?, 'active', 'member', ?, ?, ?, 0, ?, ?, ?)`
        )
          .bind(keyCode, tgUserId, durationDays, expiresAt, note, now, now)
          .run();
        return jsonResponse({
          ok: true,
          action: "created",
          license: {
            keyCode,
            tier: "member",
            status: "ACTIVE",
            expiresAt,
            expiresAtWib: formatWib(expiresAt),
            remainingDays: durationDays,
            activeDeviceName: null,
          },
        });
      } catch (err) {
        if (attempt === 4) throw err;
      }
    }
    return jsonResponse({ ok: false, error: "CREATE_FAILED" }, 500);
  }

  if (path === "/v1/admin/licenses/members" && request.method === "GET") {
    await ensureMemberColumns(env);
    const { results } = await env.DB.prepare(
      `SELECT key_code, telegram_user_id, expires_at, active_device_name, note
       FROM licenses
       WHERE tier = 'member' AND status = 'active' AND telegram_user_id IS NOT NULL AND expires_at > ?
       ORDER BY created_at DESC`
    )
      .bind(now)
      .all();
    const members = (results || []).map((r) => ({
      keyCode: r.key_code,
      telegramUserId: r.telegram_user_id,
      expiresAt: r.expires_at,
      activeDeviceName: r.active_device_name || null,
      note: r.note || "",
    }));
    return jsonResponse({ ok: true, count: members.length, members });
  }

  if (path === "/v1/admin/licenses/info" && (request.method === "GET" || request.method === "POST")) {
    let rawKey = url.searchParams.get("key") || "";
    if (!rawKey && request.method === "POST") {
      const body = await readJsonBody(request);
      rawKey = body?.licenseKey || "";
    }
    const keyCode = normalizeLicenseKey(rawKey);
    if (!keyCode) return jsonResponse({ ok: false, error: "INVALID_PARAMETERS" }, 400);
    const row = await env.DB.prepare("SELECT * FROM licenses WHERE key_code = ?").bind(keyCode).first();
    if (!row) return jsonResponse({ ok: false, error: "NOT_FOUND" }, 404);
    const effectiveStatus = row.status === "revoked" ? "REVOKED" : row.expires_at <= now ? "EXPIRED" : "ACTIVE";
    const remainingDays = Math.max(0, Math.ceil((row.expires_at - now) / DAY_MS));
    return jsonResponse({
      ok: true,
      license: {
        keyCode: row.key_code,
        tier: row.tier || "paid",
        telegramUserId: row.telegram_user_id || null,
        status: effectiveStatus,
        durationDays: row.duration_days,
        expiresAt: row.expires_at,
        expiresAtWib: formatWib(row.expires_at),
        remainingDays,
        activeDeviceName: row.active_device_name || null,
        switchCount: row.switch_count,
        lastSeenAt: row.last_seen_at || null,
        lastSeenAtWib: row.last_seen_at ? formatWib(row.last_seen_at) : null,
        note: row.note || "",
      },
    });
  }

  if (path === "/v1/admin/licenses/list" && request.method === "GET") {
    const filter = (url.searchParams.get("filter") || "active").toLowerCase();
    const limit = Math.min(50, Math.max(1, parseInt(url.searchParams.get("limit") || "20", 10) || 20));
    let stmt;
    if (filter === "expired") {
      stmt = env.DB.prepare(
        "SELECT * FROM licenses WHERE status = 'active' AND expires_at <= ? ORDER BY created_at DESC LIMIT ?"
      ).bind(now, limit);
    } else if (filter === "revoked") {
      stmt = env.DB.prepare(
        "SELECT * FROM licenses WHERE status = 'revoked' ORDER BY created_at DESC LIMIT ?"
      ).bind(limit);
    } else if (filter === "all") {
      stmt = env.DB.prepare(
        "SELECT * FROM licenses ORDER BY created_at DESC LIMIT ?"
      ).bind(limit);
    } else {
      stmt = env.DB.prepare(
        "SELECT * FROM licenses WHERE status = 'active' AND expires_at > ? ORDER BY created_at DESC LIMIT ?"
      ).bind(now, limit);
    }
    const { results } = await stmt.all();
    const items = (results || []).map((r) => ({
      keyCode: r.key_code,
      tier: r.tier || "paid",
      telegramUserId: r.telegram_user_id || null,
      status: r.status === "revoked" ? "REVOKED" : r.expires_at <= now ? "EXPIRED" : "ACTIVE",
      expiresAt: r.expires_at,
      expiresAtWib: formatWib(r.expires_at),
      remainingDays: Math.max(0, Math.ceil((r.expires_at - now) / DAY_MS)),
      activeDeviceName: r.active_device_name || null,
      switchCount: r.switch_count,
      note: r.note || "",
    }));
    return jsonResponse({ ok: true, filter, count: items.length, licenses: items });
  }

  if (path === "/v1/admin/licenses/stats" && request.method === "GET") {
    const row = await env.DB.prepare(
      `SELECT
        COUNT(*) AS total,
        SUM(CASE WHEN status = 'active' AND expires_at > ? THEN 1 ELSE 0 END) AS active_count,
        SUM(CASE WHEN status = 'active' AND expires_at <= ? THEN 1 ELSE 0 END) AS expired_count,
        SUM(CASE WHEN status = 'revoked' THEN 1 ELSE 0 END) AS revoked_count,
        SUM(CASE WHEN status = 'active' AND expires_at > ? AND active_device_id IS NOT NULL THEN 1 ELSE 0 END) AS bound_count
       FROM licenses`
    )
      .bind(now, now, now)
      .first();
    return jsonResponse({
      ok: true,
      stats: {
        total: row?.total || 0,
        active: row?.active_count || 0,
        bound: row?.bound_count || 0,
        expired: row?.expired_count || 0,
        revoked: row?.revoked_count || 0,
      },
    });
  }

  if (path === "/v1/admin/ota" && request.method === "GET") {
    const ota = await readOtaConfig(env);
    return jsonResponse({ ok: true, ota });
  }

  if (path === "/v1/admin/ota" && request.method === "POST") {
    await ensureOtaTable(env);
    const body = await readJsonBody(request);
    if (!body) return jsonResponse({ ok: false, error: "INVALID_REQUEST" }, 400);
    const current = await readOtaConfig(env);

    const minVersionCode =
      body.minVersionCode !== undefined
        ? Math.max(0, parseInt(body.minVersionCode, 10) || 0)
        : current.minVersionCode;
    const latestVersionCode =
      body.latestVersionCode !== undefined
        ? Math.max(0, parseInt(body.latestVersionCode, 10) || 0)
        : current.latestVersionCode;
    const latestVersionName =
      body.latestVersionName !== undefined
        ? String(body.latestVersionName || "").trim().slice(0, 64)
        : current.latestVersionName;
    const downloadUrl =
      body.downloadUrl !== undefined
        ? String(body.downloadUrl || "").trim().slice(0, 1024)
        : current.downloadUrl;
    const sha256 =
      body.sha256 !== undefined
        ? String(body.sha256 || "").trim().toLowerCase().replace(/[^a-f0-9]/g, "").slice(0, 64)
        : current.sha256;
    const changelog =
      body.changelog !== undefined
        ? String(body.changelog || "").trim().slice(0, 2000)
        : current.changelog;

    if (downloadUrl && !downloadUrl.startsWith("https://")) {
      return jsonResponse({ ok: false, error: "DOWNLOAD_URL_MUST_BE_HTTPS" }, 400);
    }

    await env.DB.prepare(
      `INSERT INTO app_ota_config (id, min_version_code, latest_version_code, latest_version_name, download_url, sha256, changelog, updated_at)
       VALUES (1, ?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(id) DO UPDATE SET
         min_version_code = excluded.min_version_code,
         latest_version_code = excluded.latest_version_code,
         latest_version_name = excluded.latest_version_name,
         download_url = excluded.download_url,
         sha256 = excluded.sha256,
         changelog = excluded.changelog,
         updated_at = excluded.updated_at`
    )
      .bind(minVersionCode, latestVersionCode, latestVersionName, downloadUrl, sha256, changelog, now)
      .run();

    const updated = await readOtaConfig(env);
    return jsonResponse({ ok: true, ota: updated });
  }

  return jsonResponse({ ok: false, error: "NOT_FOUND" }, 404);
}

let otaSchemaMigrated = false;

async function ensureOtaTable(env) {
  if (otaSchemaMigrated) return;
  await env.DB.prepare(
    `CREATE TABLE IF NOT EXISTS app_ota_config (
      id INTEGER PRIMARY KEY CHECK (id = 1),
      min_version_code INTEGER NOT NULL DEFAULT 0,
      latest_version_code INTEGER NOT NULL DEFAULT 0,
      latest_version_name TEXT NOT NULL DEFAULT '',
      download_url TEXT NOT NULL DEFAULT '',
      sha256 TEXT NOT NULL DEFAULT '',
      changelog TEXT NOT NULL DEFAULT '',
      updated_at INTEGER NOT NULL DEFAULT 0
    )`
  ).run();
  otaSchemaMigrated = true;
}

async function readOtaConfig(env) {
  await ensureOtaTable(env);
  const row = await env.DB.prepare("SELECT * FROM app_ota_config WHERE id = 1").first();
  if (!row) {
    return {
      minVersionCode: 0,
      latestVersionCode: 0,
      latestVersionName: "",
      downloadUrl: "",
      sha256: "",
      changelog: "",
      updatedAt: 0,
    };
  }
  return {
    minVersionCode: Number(row.min_version_code || 0),
    latestVersionCode: Number(row.latest_version_code || 0),
    latestVersionName: String(row.latest_version_name || ""),
    downloadUrl: String(row.download_url || ""),
    sha256: String(row.sha256 || ""),
    changelog: String(row.changelog || ""),
    updatedAt: Number(row.updated_at || 0),
  };
}

async function handleGetOtaVersion(env) {
  const ota = await readOtaConfig(env);
  return jsonResponse({
    ok: true,
    ...ota,
  });
}

let memberSchemaMigrated = false;

async function ensureMemberColumns(env) {
  if (memberSchemaMigrated) return;
  try {
    await env.DB.prepare("ALTER TABLE licenses ADD COLUMN tier TEXT NOT NULL DEFAULT 'paid'").run();
  } catch {
    // Column already exists
  }
  try {
    await env.DB.prepare("ALTER TABLE licenses ADD COLUMN telegram_user_id TEXT").run();
  } catch {
    // Column already exists
  }
  try {
    await env.DB.prepare(
      "CREATE UNIQUE INDEX IF NOT EXISTS idx_licenses_tg_member ON licenses(telegram_user_id) WHERE telegram_user_id IS NOT NULL"
    ).run();
  } catch {
    // Index already exists
  }
  memberSchemaMigrated = true;
}

function constantTimeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Authorization",
  };
}

function jsonResponse(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...corsHeaders(),
    },
  });
}
