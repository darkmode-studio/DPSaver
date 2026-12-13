import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import makeWASocket, {
  DisconnectReason,
  fetchLatestBaileysVersion,
  useMultiFileAuthState
} from '@whiskeysockets/baileys';
import pino from 'pino';
import qrcode from 'qrcode-terminal';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const AUTH_DIR = path.join(__dirname, 'auth_info');
const CONTACTS_FILE = path.join(__dirname, 'contacts_cache.json');
const PORT = Number(process.env.PORT || 3847);

let sock = null;
let isConnected = false;
let currentQr = null;
let lastPairingCode = null;
let contactsMap = new Map();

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

function upsertContact(jid, name) {
  if (!jid || (!jid.endsWith('@s.whatsapp.net') && !jid.endsWith('@g.us'))) return;
  const existing = contactsMap.get(jid) || {};
  const cleanName = (name || existing.name || '').trim();
  const phone = jid.endsWith('@s.whatsapp.net') ? jid.split('@')[0] : '';
  contactsMap.set(jid, { jid, name: cleanName || phone || jid, phone });
}

async function startSocket() {
  const { state, saveCreds } = await useMultiFileAuthState(AUTH_DIR);
  const { version } = await fetchLatestBaileysVersion();

  sock = makeWASocket({
    version,
    auth: state,
    logger: pino({ level: 'silent' }),
    printQRInTerminal: false,
    browser: ['DPSaver', 'Chrome', '1.0.0'],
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
    }
    saveContactsCache();
  });

  sock.ev.on('messages.upsert', ({ messages }) => {
    for (const m of messages || []) {
      const jid = m.key?.remoteJid;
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

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, `http://127.0.0.1:${PORT}`);

  if (req.method === 'GET' && url.pathname === '/status') {
    return sendJson(res, 200, {
      connected: isConnected,
      user: sock?.user?.id || null,
      contactsCount: contactsMap.size,
      pairingCode: lastPairingCode,
      hasQr: Boolean(currentQr)
    });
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
      .slice(0, 200);
    return sendJson(res, 200, { contacts: list });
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
startSocket();
server.listen(PORT, '0.0.0.0', () => {
  console.log(`DPSaver Companion Bridge listening on http://127.0.0.1:${PORT}`);
});
