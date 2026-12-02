package com.example.vpn

/**
 * Generates a self-contained Hybrid Cloudflare Worker + Durable Object (`AmirRelaySession`)
 * script supporting BOTH:
 * 1. Standard low-latency AMIR / AMIR2 WebSocket (`wss://`)
 * 2. Stateless `POST /amir-relay` (HTTP-Relay / Packet-Up) compatible with
 *    MasterHttpRelayVPN (`main.py` + Google Apps Script `Code.gs` `UrlFetchApp`).
 *
 * Uses Cloudflare Durable Objects (`new_sqlite_classes` — supported on Cloudflare Free Plan).
 */
object AmirHttpRelayWorker {

    const val DEFAULT_PLACEHOLDER_UUID = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd"

    fun generateScript(secretOrUuid: String = DEFAULT_PLACEHOLDER_UUID): String {
        val safeSecret = secretOrUuid
            .trim()
            .replace("\\", "")
            .replace("\"", "")
            .replace("'", "")
            .replace("\n", "")
            .replace("\r", "")
            .ifEmpty { DEFAULT_PLACEHOLDER_UUID }

        return WORKER_TEMPLATE.replace("__PALANG_SECRET__", safeSecret)
    }

    private val WORKER_TEMPLATE = """
import { connect } from "cloudflare:sockets";

const UUID = "__PALANG_SECRET__";
const RELAY_IDLE_MS = 60000;
const SYNC_WAIT_MS = 1200;
const MAX_RX_BATCH = 262144;

const te = new TextEncoder();
const td = new TextDecoder();

function deriveKey(secret, nonce) {
  const sb = te.encode(secret);
  const key = new Uint8Array(16);
  for (let i = 0; i < 16; i++) {
    key[i] = sb[i % sb.length] ^ nonce[i];
  }
  return key;
}

function xorBytes(data, key) {
  const out = new Uint8Array(data.length);
  for (let i = 0; i < data.length; i++) {
    out[i] = data[i] ^ key[i & 15];
  }
  return out;
}

async function hmacSha256(keyBytes, msgBytes) {
  const cryptoKey = await crypto.subtle.importKey(
    "raw",
    keyBytes,
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const sig = await crypto.subtle.sign("HMAC", cryptoKey, msgBytes);
  return new Uint8Array(sig);
}

function constantTimeEq(a, b, len) {
  if (a.length < len || b.length < len) return false;
  let diff = 0;
  for (let i = 0; i < len; i++) diff |= (a[i] ^ b[i]);
  return diff === 0;
}

async function buildWireAck(key) {
  const mac = await hmacSha256(key, te.encode("OK"));
  return xorBytes(mac.subarray(0, 16), key);
}

async function parseInitPayload(raw, isAmir2) {
  if (raw.length < 24) throw new Error("Init frame too short");
  const nonce = raw.subarray(0, 16);
  const key = deriveKey(UUID, nonce);
  let body;
  if (isAmir2) {
    body = xorBytes(raw.subarray(16), key);
  } else {
    if (raw.length < 16 + 8 + 6) throw new Error("AMIR1 frame too short");
    const encBody = raw.subarray(16, raw.length - 8);
    const wireTag = raw.subarray(raw.length - 8);
    const expectedTag = await hmacSha256(key, encBody);
    if (!constantTimeEq(wireTag, expectedTag, 8)) {
      throw new Error("Invalid AMIR1 HMAC");
    }
    body = xorBytes(encBody, key);
  }

  let off = 0;
  const cmd = body[off++];
  if (cmd !== 1) throw new Error("Only TCP cmd=1 supported");
  const port = (body[off] << 8) | body[off + 1];
  off += 2;
  const atyp = body[off++];
  let host = "";
  if (atyp === 1) {
    host = `${'$'}{body[off]}.${'$'}{body[off + 1]}.${'$'}{body[off + 2]}.${'$'}{body[off + 3]}`;
    off += 4;
  } else if (atyp === 2) {
    const len = body[off++];
    host = td.decode(body.subarray(off, off + len));
    off += len;
  } else if (atyp === 3) {
    const parts = [];
    for (let i = 0; i < 8; i++) {
      const seg = (body[off] << 8) | body[off + 1];
      off += 2;
      parts.push(seg.toString(16));
    }
    host = parts.join(":");
  } else {
    throw new Error("Unsupported ATYP: " + atyp);
  }

  let proxyIp = "";
  let initialPayload = new Uint8Array(0);
  if (isAmir2 && off + 2 <= body.length) {
    const pLen = (body[off] << 8) | body[off + 1];
    off += 2;
    if (pLen > 0 && off + pLen <= body.length) {
      proxyIp = td.decode(body.subarray(off, off + pLen));
      off += pLen;
    }
    if (off < body.length) {
      initialPayload = body.subarray(off);
    }
  }
  return { key, host, port, proxyIp, initialPayload };
}

async function dialRemoteTcp(host, port, proxyIp) {
  try {
    const sock = connect({ hostname: host, port });
    await sock.opened;
    return sock;
  } catch (err) {
    if (proxyIp && proxyIp.trim()) {
      const cleaned = proxyIp.trim();
      let pHost = cleaned;
      let pPort = port;
      const idx = cleaned.lastIndexOf(":");
      if (idx > 0 && !cleaned.includes("]")) {
        const maybePort = parseInt(cleaned.slice(idx + 1), 10);
        if (!isNaN(maybePort) && maybePort > 0 && maybePort <= 65535) {
          pHost = cleaned.slice(0, idx);
          pPort = maybePort;
        }
      }
      const fallback = connect({ hostname: pHost, port: pPort });
      await fallback.opened;
      return fallback;
    }
    throw err;
  }
}

function concatChunks(chunks, maxBytes) {
  let total = 0;
  const taken = [];
  while (chunks.length > 0 && total < maxBytes) {
    const head = chunks[0];
    if (total + head.length <= maxBytes) {
      taken.push(chunks.shift());
      total += head.length;
    } else {
      const need = maxBytes - total;
      taken.push(head.subarray(0, need));
      chunks[0] = head.subarray(need);
      total += need;
    }
  }
  const out = new Uint8Array(total);
  let off = 0;
  for (const c of taken) {
    out.set(c, off);
    off += c.length;
  }
  return out;
}

export class AmirRelaySession {
  constructor(state, env) {
    this.state = state;
    this.env = env;
    this.socket = null;
    this.writer = null;
    this.key = null;
    this.rxChunks = [];
    this.eof = false;
    this.waiters = [];
    this.lastTouch = Date.now();
  }

  notifyWaiters() {
    const list = this.waiters;
    this.waiters = [];
    for (const fn of list) {
      try { fn(); } catch (_) {}
    }
  }

  waitForData(ms) {
    if (this.rxChunks.length > 0 || this.eof) return Promise.resolve();
    return new Promise((resolve) => {
      const timer = setTimeout(() => {
        this.waiters = this.waiters.filter((w) => w !== done);
        resolve();
      }, ms);
      const done = () => {
        clearTimeout(timer);
        resolve();
      };
      this.waiters.push(done);
    });
  }

  async cleanup() {
    this.eof = true;
    this.notifyWaiters();
    try { if (this.writer) await this.writer.close(); } catch (_) {}
    try { if (this.socket) await this.socket.close(); } catch (_) {}
    this.writer = null;
    this.socket = null;
  }

  startPump(reader) {
    (async () => {
      try {
        while (true) {
          const { value, done } = await reader.read();
          if (done) break;
          if (value && value.length > 0) {
            this.rxChunks.push(value);
            this.notifyWaiters();
          }
          if (Date.now() - this.lastTouch > RELAY_IDLE_MS) break;
        }
      } catch (_) {
      } finally {
        this.eof = true;
        this.notifyWaiters();
      }
    })();
  }

  async fetch(request) {
    this.lastTouch = Date.now();
    const op = (request.headers.get("X-Amir-Op") || "").toLowerCase();
    const proto = (request.headers.get("X-Amir-Proto") || "amir").toLowerCase();
    const raw = new Uint8Array(await request.arrayBuffer());

    if (op === "open") {
      try {
        await this.cleanup();
        this.eof = false;
        this.rxChunks = [];
        const init = await parseInitPayload(raw, proto === "amir2");
        this.key = init.key;
        const sock = await dialRemoteTcp(init.host, init.port, init.proxyIp);
        this.socket = sock;
        this.writer = sock.writable.getWriter();
        const reader = sock.readable.getReader();
        this.startPump(reader);
        if (init.initialPayload.length > 0) {
          await this.writer.write(init.initialPayload);
        }
        const ack = await buildWireAck(this.key);
        return new Response(ack, {
          status: 200,
          headers: {
            "Content-Type": "application/octet-stream",
            "Cache-Control": "no-store",
            "X-Amir-Eof": this.eof ? "1" : "0"
          }
        });
      } catch (e) {
        await this.cleanup();
        return new Response(String(e && e.message ? e.message : e), { status: 403 });
      }
    }

    if (op === "sync") {
      if (!this.key || (!this.socket && this.rxChunks.length === 0)) {
        return new Response("", { status: 410, headers: { "X-Amir-Eof": "1" } });
      }
      if (raw.length > 0 && this.writer && !this.eof) {
        try {
          await this.writer.write(xorBytes(raw, this.key));
        } catch (_) {
          this.eof = true;
        }
      }
      if (this.rxChunks.length === 0 && !this.eof) {
        await this.waitForData(SYNC_WAIT_MS);
      }
      const plainDown = concatChunks(this.rxChunks, MAX_RX_BATCH);
      const encDown = plainDown.length > 0 ? xorBytes(plainDown, this.key) : new Uint8Array(0);
      const doneNow = this.eof && this.rxChunks.length === 0;
      if (doneNow) {
        await this.cleanup();
      }
      return new Response(encDown, {
        status: 200,
        headers: {
          "Content-Type": "application/octet-stream",
          "Cache-Control": "no-store",
          "X-Amir-Eof": doneNow ? "1" : "0"
        }
      });
    }

    if (op === "close") {
      await this.cleanup();
      return new Response("OK", { status: 200, headers: { "X-Amir-Eof": "1" } });
    }

    return new Response("Bad Request", { status: 400 });
  }
}

async function handleWebSocket(request) {
  const pair = new WebSocketPair();
  const [client, server] = Object.values(pair);
  const subproto = (request.headers.get("Sec-WebSocket-Protocol") || "chat.v2").split(",")[0].trim();
  server.accept();

  let key = null;
  let writer = null;
  let remoteSocket = null;
  let initialized = false;

  server.addEventListener("message", async (ev) => {
    try {
      const raw = ev.data instanceof ArrayBuffer ? new Uint8Array(ev.data) : te.encode(String(ev.data));
      if (!initialized) {
        initialized = true;
        const init = await parseInitPayload(raw, false);
        key = init.key;
        remoteSocket = await dialRemoteTcp(init.host, init.port, init.proxyIp);
        writer = remoteSocket.writable.getWriter();
        const ack = await buildWireAck(key);
        server.send(ack);
        (async () => {
          const reader = remoteSocket.readable.getReader();
          try {
            while (true) {
              const { value, done } = await reader.read();
              if (done) break;
              if (value && value.length > 0) {
                server.send(xorBytes(value, key));
              }
            }
          } catch (_) {
          } finally {
            try { server.close(); } catch (_) {}
          }
        })();
      } else if (writer && key) {
        await writer.write(xorBytes(raw, key));
      }
    } catch (_) {
      try { server.close(); } catch (_) {}
    }
  });

  server.addEventListener("close", () => {
    try { if (remoteSocket) remoteSocket.close(); } catch (_) {}
  });

  return new Response(null, {
    status: 101,
    webSocket: client,
    headers: subproto ? { "Sec-WebSocket-Protocol": subproto } : {}
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "POST" && url.pathname.endsWith("/amir-relay")) {
      const sid = (request.headers.get("X-Amir-Sid") || "").trim();
      if (!sid || sid.length > 64 || !env.AMIR_RELAY) {
        return new Response("Missing AMIR_RELAY Durable Object binding or X-Amir-Sid", { status: 400 });
      }
      const id = env.AMIR_RELAY.idFromName(sid);
      const stub = env.AMIR_RELAY.get(id);
      return stub.fetch(request);
    }
    if ((request.headers.get("Upgrade") || "").toLowerCase() === "websocket") {
      return handleWebSocket(request);
    }
    return new Response("PalaNG Hybrid AMIR + HTTP-Relay Worker OK", { status: 200 });
  }
};
""".trimIndent()
}
