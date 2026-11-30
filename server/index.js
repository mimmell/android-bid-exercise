#!/usr/bin/env node
// Mock Purple Wave bid API. No dependencies; Node 20+.
// See docs/API.md for endpoints and README.md for network settings.

const http = require('node:http');
const crypto = require('node:crypto');

// ---------------------------------------------------------------------------
// Settings: flags (--fail-rate=0.2) or a profile (--profile=closing)
// ---------------------------------------------------------------------------

const PROFILES = {
  good: {
    latencyMs: 150, failRate: 0, dropResponseRate: 0,
    socketDropSec: 0, competitorEverySec: 20, tokenTtlSec: 600, closesInSec: 1800,
  },
  cellular: {
    latencyMs: 1200, failRate: 0.1, dropResponseRate: 0.2,
    socketDropSec: 40, competitorEverySec: 12, tokenTtlSec: 120, closesInSec: 900,
  },
  closing: {
    latencyMs: 2500, failRate: 0.15, dropResponseRate: 0.35,
    socketDropSec: 20, competitorEverySec: 6, tokenTtlSec: 45, closesInSec: 360,
  },
};

function parseArgs(argv) {
  const args = Object.fromEntries(
    argv
      .filter((a) => a.startsWith('--'))
      .map((a) => {
        const [k, v] = a.slice(2).split('=');
        return [k, v ?? 'true'];
      }),
  );
  const profileName = args.profile ?? 'good';
  const profile = PROFILES[profileName];
  if (!profile) {
    console.error(`Unknown profile "${profileName}". Options: ${Object.keys(PROFILES).join(', ')}`);
    process.exit(1);
  }
  const num = (flag, fallback) => Number(args[flag] ?? fallback);
  return {
    profileName,
    port: num('port', 4000),
    latencyMs: num('latency-ms', profile.latencyMs),
    failRate: num('fail-rate', profile.failRate),
    dropResponseRate: num('drop-response-rate', profile.dropResponseRate),
    socketDropSec: num('socket-drop-sec', profile.socketDropSec),
    competitorEverySec: num('competitor-every-sec', profile.competitorEverySec),
    tokenTtlSec: num('token-ttl-sec', profile.tokenTtlSec),
    closesInSec: num('closes-in-sec', profile.closesInSec),
  };
}

const settings = parseArgs(process.argv.slice(2));
const SOFT_CLOSE_MS = 120_000;
const COMPETITOR = 'bidder_2002';

// ---------------------------------------------------------------------------
// In-memory store (cleared on restart or POST /admin/reset)
// ---------------------------------------------------------------------------

let item;
/** @type {Array<any>} */
let bids;
/** @type {Map<string, {status: number, body: any}>} bidderId + idempotency key -> original response */
let idempotency;
let promoSentTo;

function reset() {
  item = {
    id: 'lot-4471',
    lot: '4471',
    title: '2016 John Deere 333G Compact Track Loader',
    location: 'Hays, KS',
    currentBid: 41250,
    increment: 250,
    highBidder: COMPETITOR,
    closesAt: Date.now() + settings.closesInSec * 1000,
    closed: false,
  };
  bids = [];
  idempotency = new Map();
  promoSentTo = new Set();
}
reset();

/** @type {Map<string, {bidderId: string, expiresAt: number}>} */
const accessTokens = new Map();
/** @type {Map<string, string>} refresh token -> bidderId */
const refreshTokens = new Map();

const minNextBid = () => item.currentBid + item.increment;

function itemView() {
  return {
    id: item.id,
    lot: item.lot,
    title: item.title,
    location: item.location,
    currentBid: item.currentBid,
    minNextBid: minNextBid(),
    highBidder: item.highBidder,
    closesAt: item.closesAt,
    status: item.closed ? 'closed' : 'open',
  };
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const jitter = (ms) => Math.round(ms * (0.6 + Math.random() * 0.8));
const newId = (prefix) => `${prefix}_${crypto.randomBytes(5).toString('hex')}`;

function log(method, url, outcome, extra = '') {
  const time = new Date().toISOString().slice(11, 19);
  console.log(`${time}  ${method.padEnd(5)} ${url.padEnd(34)} ${outcome}${extra ? `  ${extra}` : ''}`);
}

function send(res, status, body) {
  const payload = body === undefined ? '' : JSON.stringify(body);
  res.writeHead(status, {
    'Content-Type': 'application/json',
    'Content-Length': Buffer.byteLength(payload),
  });
  res.end(payload);
}

async function readJson(req) {
  const chunks = [];
  for await (const chunk of req) chunks.push(chunk);
  if (chunks.length === 0) return {};
  try {
    return JSON.parse(Buffer.concat(chunks).toString('utf8'));
  } catch {
    return null;
  }
}

function issueTokens(bidderId) {
  const accessToken = newId('at');
  const refreshToken = newId('rt');
  accessTokens.set(accessToken, { bidderId, expiresAt: Date.now() + settings.tokenTtlSec * 1000 });
  refreshTokens.set(refreshToken, bidderId);
  return { accessToken, refreshToken, expiresIn: settings.tokenTtlSec, bidderId };
}

/** Returns the bidder id for a valid bearer token, or null. */
function authenticate(tokenOrHeader) {
  const token = (tokenOrHeader ?? '').replace(/^Bearer\s+/i, '');
  const session = accessTokens.get(token);
  if (!session || session.expiresAt < Date.now()) return null;
  return session.bidderId;
}

// ---------------------------------------------------------------------------
// Auction logic
// ---------------------------------------------------------------------------

function closeIfDue() {
  if (!item.closed && Date.now() >= item.closesAt) {
    item.closed = true;
    console.log(`          auction closed, winner ${item.highBidder} at $${item.currentBid}`);
    broadcast({ type: 'closed', winner: item.highBidder, finalBid: item.currentBid });
  }
}

/** Applies a bid. Returns { status, body }. */
function applyBid(bidderId, amount, idempotencyKey) {
  closeIfDue();
  if (item.closed) {
    return { status: 409, body: { code: 'AUCTION_CLOSED', message: 'Bidding has ended for this item.' } };
  }
  if (typeof amount !== 'number' || !Number.isFinite(amount) || amount <= 0) {
    return { status: 400, body: { code: 'INVALID_AMOUNT', message: 'amount must be a positive number.' } };
  }
  if (amount < minNextBid()) {
    return {
      status: 409,
      body: { code: 'OUTBID', message: 'Another bidder is already at or above this amount.', minNextBid: minNextBid() },
    };
  }

  const wasAlreadyHighBidder = item.highBidder === bidderId;
  const previousHighBidder = item.highBidder;
  const bid = {
    bidId: newId('bid'),
    itemId: item.id,
    bidderId,
    amount,
    idempotencyKey: idempotencyKey ?? null,
    receivedAt: new Date().toISOString(),
    againstSelf: wasAlreadyHighBidder,
  };
  bids.push(bid);
  item.currentBid = amount;
  item.highBidder = bidderId;

  // Soft close: a bid in the last two minutes pushes the close out.
  let extended = false;
  if (item.closesAt - Date.now() < SOFT_CLOSE_MS) {
    item.closesAt = Date.now() + SOFT_CLOSE_MS;
    extended = true;
  }

  broadcast({ type: 'price', currentBid: item.currentBid, minNextBid: minNextBid(), highBidder: item.highBidder });
  if (previousHighBidder !== bidderId) {
    broadcast({ type: 'outbid', amount: item.currentBid }, (c) => c.bidderId === previousHighBidder);
  }
  if (extended) broadcast({ type: 'extended', closesAt: item.closesAt });

  return {
    status: 201,
    body: { bidId: bid.bidId, itemId: item.id, amount, status: 'accepted', highBidder: true },
  };
}

function competitorTick() {
  closeIfDue();
  if (item.closed || item.highBidder === COMPETITOR) return;
  if (Math.random() < 0.6) {
    applyBid(COMPETITOR, minNextBid(), null);
    log('BID', `/items/${item.id}/bids`, `competitor bid $${item.currentBid}`);
  }
}

// ---------------------------------------------------------------------------
// HTTP routes
// ---------------------------------------------------------------------------

async function handleBid(req, res, url) {
  const bidderId = authenticate(req.headers.authorization);
  await sleep(jitter(settings.latencyMs));

  if (!bidderId) {
    log(req.method, url, '401 token expired or missing');
    return send(res, 401, { code: 'TOKEN_EXPIRED', message: 'Access token is missing or expired.' });
  }

  if (Math.random() < settings.failRate) {
    log(req.method, url, '503 simulated outage (nothing saved)');
    return send(res, 503, { code: 'UNAVAILABLE', message: 'Try again.' });
  }

  const body = await readJson(req);
  if (body === null) return send(res, 400, { code: 'INVALID_JSON' });

  const key = req.headers['idempotency-key'];
  const scopedKey = key ? `${bidderId}:${key}` : null;
  let result;
  if (scopedKey && idempotency.has(scopedKey)) {
    const original = idempotency.get(scopedKey);
    result = { status: original.status === 201 ? 200 : original.status, body: { ...original.body, replayed: true } };
    log(req.method, url, `${result.status} replayed`, `key=${key}`);
  } else {
    result = applyBid(bidderId, body.amount, key);
    if (scopedKey) idempotency.set(scopedKey, result);
    log(req.method, url, `${result.status} ${result.body.code ?? result.body.status}`, `$${body.amount} by ${bidderId}${key ? ` key=${key}` : ''}`);
  }

  if (Math.random() < settings.dropResponseRate) {
    if (Math.random() < 0.5) {
      log(req.method, url, '... saved, response will time out');
      await sleep(15_000);
    } else {
      log(req.method, url, '... saved, connection reset before response');
    }
    req.socket.destroy();
    return;
  }
  send(res, result.status, result.body);
}

async function route(req, res) {
  const url = new URL(req.url, 'http://localhost');
  const path = url.pathname;
  const method = req.method;

  if (method === 'GET' && path === '/health') {
    return send(res, 200, { ok: true, settings });
  }

  if (method === 'POST' && path === '/auth/login') {
    await sleep(jitter(Math.min(settings.latencyMs, 400)));
    const body = (await readJson(req)) ?? {};
    const tokens = issueTokens(body.username === 'competitor' ? COMPETITOR : 'bidder_1001');
    log(method, path, '200', tokens.bidderId);
    return send(res, 200, tokens);
  }

  if (method === 'POST' && path === '/auth/refresh') {
    await sleep(jitter(Math.min(settings.latencyMs, 400)));
    const body = (await readJson(req)) ?? {};
    const bidderId = refreshTokens.get(body.refreshToken);
    if (!bidderId) {
      log(method, path, '401 unknown refresh token');
      return send(res, 401, { code: 'INVALID_REFRESH_TOKEN' });
    }
    refreshTokens.delete(body.refreshToken); // refresh tokens are single use
    const tokens = issueTokens(bidderId);
    log(method, path, '200', bidderId);
    return send(res, 200, tokens);
  }

  let m = path.match(/^\/items\/([^/]+)$/);
  if (method === 'GET' && m) {
    if (m[1] !== item.id) return send(res, 404, { code: 'NOT_FOUND' });
    closeIfDue();
    return send(res, 200, itemView());
  }

  m = path.match(/^\/items\/([^/]+)\/bids$/);
  if (method === 'POST' && m) {
    if (m[1] !== item.id) return send(res, 404, { code: 'NOT_FOUND' });
    return handleBid(req, res, path);
  }

  m = path.match(/^\/items\/([^/]+)\/my-bids$/);
  if (method === 'GET' && m) {
    const bidderId = authenticate(req.headers.authorization);
    if (!bidderId) return send(res, 401, { code: 'TOKEN_EXPIRED' });
    const mine = bids
      .filter((b) => b.itemId === m[1] && b.bidderId === bidderId)
      .map(({ bidId, amount, idempotencyKey, receivedAt }) => ({ bidId, amount, idempotencyKey, receivedAt }));
    return send(res, 200, mine);
  }

  if (method === 'GET' && path === '/bids') {
    closeIfDue();
    const againstSelf = bids.filter((b) => b.againstSelf);
    return send(res, 200, {
      item: itemView(),
      count: bids.length,
      bidsAgainstSelf: againstSelf.length,
      bidsAgainstSelfDetail: againstSelf.map(({ bidId, bidderId, amount, receivedAt }) => ({ bidId, bidderId, amount, receivedAt })),
      idempotencyKeysSeen: idempotency.size,
      bids,
    });
  }

  if (method === 'POST' && path === '/admin/reset') {
    reset();
    broadcast({ type: 'price', currentBid: item.currentBid, minNextBid: minNextBid(), highBidder: item.highBidder });
    log(method, path, '200 auction reset');
    return send(res, 200, itemView());
  }

  return send(res, 404, { code: 'NOT_FOUND' });
}

const server = http.createServer((req, res) => {
  route(req, res).catch((err) => {
    if (err.code === 'ECONNRESET' || req.destroyed) {
      log(req.method, new URL(req.url, 'http://localhost').pathname, '... client disconnected before the response');
      return;
    }
    console.error(err);
    if (!res.headersSent) send(res, 500, { code: 'INTERNAL' });
  });
});

// ---------------------------------------------------------------------------
// WebSocket: /items/:id/live?token=<accessToken>
// Minimal RFC 6455 server: text frames out, close/ping handled in.
// ---------------------------------------------------------------------------

/** @type {Set<{socket: import('node:net').Socket, bidderId: string}>} */
const live = new Set();

function encodeFrame(payload, opcode = 0x1) {
  const data = Buffer.isBuffer(payload) ? payload : Buffer.from(payload);
  let header;
  if (data.length < 126) {
    header = Buffer.from([0x80 | opcode, data.length]);
  } else if (data.length < 65536) {
    header = Buffer.alloc(4);
    header[0] = 0x80 | opcode;
    header[1] = 126;
    header.writeUInt16BE(data.length, 2);
  } else {
    throw new Error('frame too large');
  }
  return Buffer.concat([header, data]);
}

function sendWs(client, message) {
  if (!client.socket.destroyed) client.socket.write(encodeFrame(JSON.stringify(message)));
}

function broadcast(message, filter = () => true) {
  for (const client of live) if (filter(client)) sendWs(client, message);
}

function handleFrames(client, buf) {
  let offset = 0;
  while (offset + 2 <= buf.length) {
    const opcode = buf[offset] & 0x0f;
    const masked = (buf[offset + 1] & 0x80) !== 0;
    let len = buf[offset + 1] & 0x7f;
    let pos = offset + 2;
    if (len === 126) {
      len = buf.readUInt16BE(pos);
      pos += 2;
    } else if (len === 127) {
      len = Number(buf.readBigUInt64BE(pos));
      pos += 8;
    }
    const mask = masked ? buf.subarray(pos, pos + 4) : null;
    if (masked) pos += 4;
    const payload = Buffer.from(buf.subarray(pos, pos + len));
    if (mask) for (let i = 0; i < payload.length; i++) payload[i] ^= mask[i % 4];
    offset = pos + len;

    if (opcode === 0x8) {
      client.socket.end(encodeFrame(payload.subarray(0, 2), 0x8));
      live.delete(client);
      return;
    }
    if (opcode === 0x9) client.socket.write(encodeFrame(payload, 0xa));
  }
}

server.on('upgrade', (req, socket) => {
  const url = new URL(req.url, 'http://localhost');
  const m = url.pathname.match(/^\/items\/([^/]+)\/live$/);
  if (!m || m[1] !== item.id) {
    socket.end('HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n');
    return;
  }
  const bidderId = authenticate(url.searchParams.get('token'));
  if (!bidderId) {
    log('WS', url.pathname, '401 token expired or missing');
    socket.end('HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n');
    return;
  }

  const accept = crypto
    .createHash('sha1')
    .update(`${req.headers['sec-websocket-key']}258EAFA5-E914-47DA-95CA-C5AB0DC85B11`)
    .digest('base64');
  socket.write(
    ['HTTP/1.1 101 Switching Protocols', 'Upgrade: websocket', 'Connection: Upgrade', `Sec-WebSocket-Accept: ${accept}`, '', ''].join('\r\n'),
  );
  socket.setNoDelay(true);

  const client = { socket, bidderId };
  live.add(client);
  log('WS', url.pathname, 'connected', `${bidderId}, ${live.size} open`);
  socket.on('data', (buf) => handleFrames(client, buf));
  const remove = () => live.delete(client);
  socket.on('close', remove);
  socket.on('error', remove);

  closeIfDue();
  sendWs(client, { type: 'price', currentBid: item.currentBid, minNextBid: minNextBid(), highBidder: item.highBidder });

  if (!promoSentTo.has(bidderId)) {
    promoSentTo.add(bidderId);
    setTimeout(() => {
      sendWs(client, {
        type: 'promo',
        title: 'Year-end equipment auction',
        body: '1,200+ items close Dec 17. Browse the catalog now.',
      });
    }, 4000);
  }
});

// Heartbeat so idle connections stay open and the app can see the server clock.
setInterval(() => {
  closeIfDue();
  broadcast({ type: 'tick', serverTime: Date.now() });
}, 2000);

if (settings.competitorEverySec > 0) setInterval(competitorTick, settings.competitorEverySec * 1000);

if (settings.socketDropSec > 0) {
  setInterval(() => {
    if (live.size === 0) return;
    log('WS', `/items/${item.id}/live`, `simulated drop of ${live.size} connection(s)`);
    for (const client of live) client.socket.destroy();
    live.clear();
  }, settings.socketDropSec * 1000);
}

server.listen(settings.port, () => {
  const s = settings;
  console.log(`Mock bid API on http://localhost:${s.port}  (profile: ${s.profileName})`);
  console.log(
    `latency ~${s.latencyMs}ms, outage ${s.failRate * 100}%, response lost after save ${s.dropResponseRate * 100}%, ` +
      `socket drop ${s.socketDropSec ? `every ${s.socketDropSec}s` : 'never'}, competitor every ${s.competitorEverySec}s, ` +
      `token TTL ${s.tokenTtlSec}s, closes in ${s.closesInSec}s`,
  );
});
