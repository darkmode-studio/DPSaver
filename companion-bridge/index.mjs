import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import makeWASocket, {
  DisconnectReason,
  downloadMediaMessage,
  fetchLatestBaileysVersion,
  useMultiFileAuthState
} from '@whiskeysockets/baileys';
import pino from 'pino';
import qrcode from 'qrcode-terminal';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const AUTH_DIR = path.join(__dirname, 'auth_info');
const CONTACTS_FILE = path.join(__dirname, 'contacts_cache.json');
const STATUSES_DIR = path.join(__dirname, 'statuses_cache');
const STATUSES_INDEX_FILE = path.join(__dirname, 'statuses_index.json');
const PORT = Number(process.env.PORT || 3847);
const HOST = process.env.HOST || '127.0.0.1';
const AUTH_TOKEN = (process.env.BRIDGE_TOKEN || '').trim();
const logger = pino({ level: 'silent' });

fs.mkdirSync(STATUSES_DIR, { recursive: true });

let sock = null;
let isConnected = false;
let currentQr = null;
let lastPairingCode = null;
let contactsMap = new Map();
let statusesMap = new Map();
const recentChanges = [];
const MAX_CHANGES = 100;
const MAX_STATUSES = 120;
const STATUS_TTL_MS = 48 * 60 * 60 * 1000;

function loadContactsCache() {
  try {
    if (fs.existsSync(CONTACTS_FILE)) {
      const raw = JSON.parse(fs.readFileSync(CONTACTS_FILE, 'utf8'));
      for (const [jid, info] of Object.entries(raw)) {
        contactsMap.set(jid, info);
      }
    }
  } catch {}
}

function saveContactsCache() {
  try {
    const obj = Object.fromEntries(contactsMap.entries());
    fs.writeFileSync(CONTACTS_FILE, JSON.stringify(obj, null, 2));
  } catch {}
}

function loadStatusesCache() {
  try {
    if (fs.existsSync(STATUSES_INDEX_FILE)) {
      const list = JSON.parse(fs.readFileSync(STATUSES_INDEX_FILE, 'utf8'));
      for (const item of list) {
        if (item?.id && item?.fileName && fs.existsSync(path.join(STATUSES_DIR, item.fileName))) {
          statusesMap.set(item.id, item);
        }
      }
      pruneOldStatuses();
    }
  } catch {}
}

function saveStatusesCache() {
  try {
    const list = Array.from(statusesMap.values())
      .sort((a, b) => (b.timestampMs || 0) - (a.timestampMs || 0));
    fs.writeFileSync(STATUSES_INDEX_FILE, JSON.stringify(list, null, 2));
  } catch {}
}

function pruneOldStatuses() {
  const cutoff = Date.now() - STATUS_TTL_MS;
  const sorted = Array.from(statusesMap.values())
    .sort((a, b) => (b.timestampMs || 0) - (a.timestampMs || 0));
  sorted.forEach((item, idx) => {
    if ((item.timestampMs || 0) < cutoff || idx >= MAX_STATUSES) {
      statusesMap.delete(item.id);
      try {
        const fp = path.join(STATUSES_DIR, item.fileName);
        if (fs.existsSync(fp)) fs.unlinkSync(fp);
      } catch {}
    }
  });
}

function sanitizePart(raw) {
  return String(raw || 'contact')
    .replace(/[^a-zA-Z0-9_-]/g, '_')
    .replace(/_+/g, '_')
    .slice(0, 32) || 'contact';
}

function upsertContact(jid, name) {
  if (!jid || (!jid.endsWith('@s.whatsapp.net') && !jid.endsWith('@g.us'))) return;
  const existing = contactsMap.get(jid) || {};
  const cleanName = (name || existing.name || '').trim();
  const phone = jid.endsWith('@s.whatsapp.net') ? jid.split('@')[0] : '';
  contactsMap.set(jid, { jid, name: cleanName || phone || jid, phone });
}

function recordDpChange(jid) {
  if (!jid || (!jid.endsWith('@s.whatsapp.net') && !jid.endsWith('@g.us'))) return;
  const info = contactsMap.get(jid);
  const name = info?.name || jid.split('@')[0];
  recentChanges.unshift({ jid, name, timestampMs: Date.now() });
  if (recentChanges.length > MAX_CHANGES) recentChanges.length = MAX_CHANGES;
}

async function captureStatusMessage(msg) {
  try {
    const id = msg?.key?.id;
    if (!id || statusesMap.has(id)) return;
    const inner =
      msg.message?.ephemeralMessage?.message ||
      msg.message?.viewOnceMessage?.message ||
      msg.message?.viewOnceMessageV2?.message ||
      msg.message;
    if (!inner) return;

    let type = null;
    let mediaObj = null;
    let ext = 'jpg';
    let defaultMime = 'image/jpeg';

    if (inner.imageMessage) {
      type = 'image';
      mediaObj = inner.imageMessage;
      ext = (mediaObj.mimetype || '').includes('png') ? 'png' : 'jpg';
      defaultMime = 'image/jpeg';
    } else if (inner.videoMessage) {
      type = 'video';
      mediaObj = inner.videoMessage;
      ext = 'mp4';
      defaultMime = 'video/mp4';
    } else {
      return;
    }

    const senderJid = msg.key?.participant || msg.participant || '';
    if (senderJid && msg.pushName) {
      upsertContact(senderJid, msg.pushName);
    }
    const senderName =
      contactsMap.get(senderJid)?.name ||
      msg.pushName ||
      (senderJid ? senderJid.split('@')[0] : 'WhatsApp');

    const buffer = await downloadMediaMessage(
      msg,
      'buffer',
      {},
      { logger, reuploadRequest: sock.updateMediaMessage }
    );
    if (!buffer || buffer.length < 256) return;

    const tsSec = Number(msg.messageTimestamp || Math.floor(Date.now() / 1000));
    const tsMs = tsSec > 1e12 ? tsSec : tsSec * 1000;
    const safeId = sanitizePart(id);
    const safeSender = sanitizePart(senderName);
    const fileName = `${safeSender}_${safeId}.${ext}`;
    fs.writeFileSync(path.join(STATUSES_DIR, fileName), buffer);

    statusesMap.set(id, {
      id,
      senderJid,
      senderName,
      type,
      caption: String(mediaObj.caption || '').trim(),
      mimeType: mediaObj.mimetype || defaultMime,
      fileName,
      timestampMs: tsMs,
      sizeBytes: buffer.length
    });
    pruneOldStatuses();
    saveStatusesCache();
    console.log(`Captured ${type} status from ${senderName} (${Math.round(buffer.length / 1024)} KB)`);
  } catch (err) {
    // Ignore expired/undecryptable status frames quietly
  }
}

async function syncGroups() {
  if (!sock || !isConnected) return;
  try {
    const groups = await sock.groupFetchAllParticipating();
    for (const [jid, meta] of Object.entries(groups || {})) {
      upsertContact(jid, meta?.subject || jid);
    }
    saveContactsCache();
  } catch {}
}

async function startSocket() {
  const { state, saveCreds } = await useMultiFileAuthState(AUTH_DIR);
  const { version } = await fetchLatestBaileysVersion();

  sock = makeWASocket({
    version,
    auth: state,
    logger,
    printQRInTerminal: false,
    browser: ['DPSaver', 'Chrome', '2.1.0'],
    syncFullHistory: false
  });

  sock.ev.on('creds.update', saveCreds);

  sock.ev.on('connection.update', (update) => {
    const { connection, lastDisconnect, qr } = update;
    if (qr) {
      currentQr = qr;
      console.log('\nScan QR in WhatsApp -> Linked Devices (or use Pairing Code in DPSaver app):');
      qrcode.generate(qr, { small: true });
    }
    if (connection === 'open') {
      isConnected = true;
      currentQr = null;
      lastPairingCode = null;
      console.log('Connected to WhatsApp as', sock.user?.id || 'Companion');
      syncGroups();
    } else if (connection === 'close') {
      isConnected = false;
      const statusCode = lastDisconnect?.error?.output?.statusCode;
      const shouldReconnect = statusCode !== DisconnectReason.loggedOut;
      console.log('Connection closed. Reconnecting:', shouldReconnect);
      if (shouldReconnect) {
        setTimeout(startSocket, 3000);
      }
    }
  });

  sock.ev.on('contacts.upsert', (contacts) => {
    for (const c of contacts) {
      upsertContact(c.id, c.name || c.notify || c.verifiedName);
    }
    saveContactsCache();
  });

  sock.ev.on('contacts.update', (updates) => {
    for (const c of updates) {
      upsertContact(c.id, c.name || c.notify || c.verifiedName);
      if (c.imgUrl) {
        recordDpChange(c.id);
      }
    }
    saveContactsCache();
  });

  sock.ev.on('groups.update', (updates) => {
    for (const g of updates) {
      if (g.id) {
        upsertContact(g.id, g.subject);
        recordDpChange(g.id);
      }
    }
    saveContactsCache();
  });

  sock.ev.on('messages.upsert', ({ messages }) => {
    for (const m of messages || []) {
      const jid = m.key?.remoteJid;
      if (jid === 'status@broadcast') {
        captureStatusMessage(m);
        continue;
      }
      if (jid && m.pushName) {
        upsertContact(jid, m.pushName);
      }
    }
    saveContactsCache();
  });
}

function resolveJid({ jid, phone, query }) {
  if (jid && jid.includes('@')) return jid;
  if (phone) {
    const digits = phone.replace(/[^0-9]/g, '');
    if (digits.length >= 6) return `${digits}@s.whatsapp.net`;
  }
  if (query) {
    const q = query.trim().toLowerCase();
    const digits = q.replace(/[^0-9]/g, '');
    for (const c of contactsMap.values()) {
      if ((c.name || '').toLowerCase() === q) return c.jid;
    }
    for (const c of contactsMap.values()) {
      if ((c.name || '').toLowerCase().includes(q)) return c.jid;
      if (digits.length >= 6 && (c.phone || '').includes(digits)) return c.jid;
    }
    if (digits.length >= 7) return `${digits}@s.whatsapp.net`;
  }
  return null;
}

function isAuthorized(req, url) {
  if (!AUTH_TOKEN) return true;
  const header = req.headers['authorization'] || '';
  if (header === `Bearer ${AUTH_TOKEN}`) return true;
  if (url.searchParams.get('token') === AUTH_TOKEN) return true;
  return false;
}

function sendJson(res, status, data) {
  res.writeHead(status, { 'Content-Type': 'application/json' });
  res.end(JSON.stringify(data));
}

function readBody(req) {
  return new Promise((resolve) => {
    let body = '';
    req.on('data', (chunk) => { body += chunk; });
    req.on('end', () => {
      try { resolve(JSON.parse(body || '{}')); } catch { resolve({}); }
    });
  });
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, `http://127.0.0.1:${PORT}`);

  if (!isAuthorized(req, url)) {
    return sendJson(res, 401, { error: 'Unauthorized: invalid or missing bridge token' });
  }

  if (req.method === 'GET' && url.pathname === '/status') {
    pruneOldStatuses();
    return sendJson(res, 200, {
      connected: isConnected,
      user: sock?.user?.id || null,
      contactsCount: contactsMap.size,
      pairingCode: lastPairingCode,
      hasQr: Boolean(currentQr),
      recentChangesCount: recentChanges.length,
      statusesCount: statusesMap.size,
      authProtected: Boolean(AUTH_TOKEN)
    });
  }

  if (req.method === 'GET' && url.pathname === '/statuses') {
    pruneOldStatuses();
    const list = Array.from(statusesMap.values())
      .sort((a, b) => (b.timestampMs || 0) - (a.timestampMs || 0));
    return sendJson(res, 200, { statuses: list });
  }

  if (req.method === 'GET' && url.pathname === '/status-media') {
    const id = url.searchParams.get('id') || '';
    const item = statusesMap.get(id);
    if (!item) return sendJson(res, 404, { error: 'Status not found' });
    const filePath = path.join(STATUSES_DIR, item.fileName);
    if (!fs.existsSync(filePath)) {
      statusesMap.delete(id);
      return sendJson(res, 404, { error: 'Status file expired' });
    }
    res.writeHead(200, {
      'Content-Type': item.mimeType || (item.type === 'video' ? 'video/mp4' : 'image/jpeg'),
      'X-Status-Name': encodeURIComponent(item.fileName),
      'X-Status-Sender': encodeURIComponent(item.senderName),
      'X-Status-Type': item.type
    });
    return fs.createReadStream(filePath).pipe(res);
  }

  if (req.method === 'POST' && url.pathname === '/pair') {
    if (!sock) return sendJson(res, 503, { error: 'Socket initializing' });
    if (isConnected) return sendJson(res, 200, { connected: true, message: 'Already connected' });
    const body = await readBody(req);
    const digits = String(body.phone || '').replace(/[^0-9]/g, '');
    if (digits.length < 8) {
      return sendJson(res, 400, { error: 'Enter phone number with country code, e.g. 9198XXXXXXXX' });
    }
    try {
      const code = await sock.requestPairingCode(digits);
      lastPairingCode = code;
      return sendJson(res, 200, { code });
    } catch (err) {
      return sendJson(res, 500, { error: err?.message || 'Failed to request pairing code' });
    }
  }

  if (req.method === 'POST' && url.pathname === '/logout') {
    try {
      await sock?.logout();
    } catch {}
    fs.rmSync(AUTH_DIR, { recursive: true, force: true });
    isConnected = false;
    setTimeout(startSocket, 1000);
    return sendJson(res, 200, { ok: true });
  }

  if (req.method === 'GET' && url.pathname === '/contacts') {
    const q = (url.searchParams.get('q') || '').trim().toLowerCase();
    const list = Array.from(contactsMap.values())
      .filter((c) => !q || (c.name || '').toLowerCase().includes(q) || (c.phone || '').includes(q))
      .slice(0, 300);
    return sendJson(res, 200, { contacts: list });
  }

  if (req.method === 'GET' && url.pathname === '/changes') {
    const since = Number(url.searchParams.get('since') || 0);
    const filtered = recentChanges.filter((c) => c.timestampMs > since);
    return sendJson(res, 200, { changes: filtered });
  }

  if (req.method === 'GET' && url.pathname === '/about') {
    if (!sock || !isConnected) {
      return sendJson(res, 503, { error: 'WhatsApp Companion not connected yet' });
    }
    const targetJid = resolveJid({
      jid: url.searchParams.get('jid'),
      phone: url.searchParams.get('phone'),
      query: url.searchParams.get('query') || url.searchParams.get('name')
    });
    if (!targetJid) return sendJson(res, 404, { error: 'Contact not found' });
    try {
      const status = await sock.fetchStatus(targetJid);
      return sendJson(res, 200, {
        jid: targetJid,
        name: contactsMap.get(targetJid)?.name || targetJid.split('@')[0],
        about: status?.status || '',
        setAt: status?.setAt || null
      });
    } catch (err) {
      return sendJson(res, 404, { error: err?.message || 'About info unavailable' });
    }
  }

  if (req.method === 'POST' && url.pathname === '/sync-batch') {
    if (!sock || !isConnected) {
      return sendJson(res, 503, { error: 'WhatsApp Companion not connected yet' });
    }
    const body = await readBody(req);
    const limit = Math.min(Math.max(Number(body.limit || 15), 1), 30);
    const jids = Array.isArray(body.jids) && body.jids.length > 0
      ? body.jids.slice(0, limit)
      : Array.from(contactsMap.keys()).slice(0, limit);

    const results = [];
    for (let i = 0; i < jids.length; i++) {
      const jid = jids[i];
      const name = contactsMap.get(jid)?.name || jid.split('@')[0];
      try {
        const ppUrl = await sock.profilePictureUrl(jid, 'image');
        results.push({ jid, name, hasDp: Boolean(ppUrl), url: ppUrl || null });
      } catch {
        results.push({ jid, name, hasDp: false, url: null });
      }
      if (i < jids.length - 1) await sleep(1200);
    }
    return sendJson(res, 200, { results });
  }

  if (req.method === 'GET' && url.pathname === '/dp') {
    if (!sock || !isConnected) {
      return sendJson(res, 503, { error: 'WhatsApp Companion not connected yet' });
    }
    const targetJid = resolveJid({
      jid: url.searchParams.get('jid'),
      phone: url.searchParams.get('phone'),
      query: url.searchParams.get('query') || url.searchParams.get('name')
    });
    if (!targetJid) {
      return sendJson(res, 404, { error: 'Contact not found. Try entering their phone number with country code.' });
    }
    try {
      let ppUrl;
      try {
        ppUrl = await sock.profilePictureUrl(targetJid, 'image');
      } catch {
        ppUrl = await sock.profilePictureUrl(targetJid, 'preview');
      }
      if (!ppUrl) {
        return sendJson(res, 404, { error: 'No profile picture available (hidden by privacy settings)' });
      }
      const contactName = contactsMap.get(targetJid)?.name || targetJid.split('@')[0];
      if (url.searchParams.get('download') === '1') {
        const imgResp = await fetch(ppUrl);
        if (!imgResp.ok) return sendJson(res, 502, { error: 'Failed to download DP image' });
        const buf = Buffer.from(await imgResp.arrayBuffer());
        res.writeHead(200, {
          'Content-Type': imgResp.headers.get('content-type') || 'image/jpeg',
          'X-Contact-Name': encodeURIComponent(contactName),
          'X-Contact-Jid': targetJid
        });
        return res.end(buf);
      }
      return sendJson(res, 200, { jid: targetJid, name: contactName, url: ppUrl });
    } catch (err) {
      return sendJson(res, 404, { error: err?.message || 'Profile picture unavailable' });
    }
  }

  sendJson(res, 404, { error: 'Not found' });
});

loadContactsCache();
loadStatusesCache();
startSocket();
server.listen(PORT, HOST, () => {
  console.log(`DPSaver Companion Bridge v2.1 listening on http://${HOST}:${PORT} (auth: ${AUTH_TOKEN ? 'enabled' : 'none'}, statuses: ${statusesMap.size})`);
});
