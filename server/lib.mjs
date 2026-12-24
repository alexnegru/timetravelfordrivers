// Pure helpers for the proxy. No network code here, so tests can import it.

const NUM = String.raw`(-?\d{1,3}(?:\.\d+)?)`;
const PIN = new RegExp(`!3d${NUM}!4d${NUM}`);
const PARAM = new RegExp(`[?&](?:ll|q|query|destination|daddr)=(?:loc:)?${NUM}(?:,|%2C)\\+?${NUM}`, 'i');
const AT = new RegExp(`@${NUM},${NUM}`);

// Hosts the resolver may fetch. A shared map link is user input, and the
// server must not fetch other addresses for a caller.
export const LINK_HOSTS = new Set([
  'maps.app.goo.gl', 'goo.gl', 'g.co',
  'google.com', 'www.google.com', 'maps.google.com',
  'waze.com', 'www.waze.com', 'ul.waze.com',
]);

export function validPoint(lat, lon) {
  return Number.isFinite(lat) && Number.isFinite(lon) &&
    lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180;
}

export function parsePoint(s) {
  if (typeof s !== 'string') return null;
  const m = /^\s*(-?\d{1,3}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)\s*$/.exec(s);
  if (!m) return null;
  const lat = Number(m[1]), lon = Number(m[2]);
  return validPoint(lat, lon) ? { lat, lon } : null;
}

export function pointFromUrl(url) {
  for (const re of [PIN, PARAM, AT]) {
    const m = re.exec(url);
    if (m) {
      const lat = Number(m[1]), lon = Number(m[2]);
      if (validPoint(lat, lon)) return { lat, lon };
    }
  }
  return null;
}

export function nameFromUrl(url) {
  const m = /\/maps\/place\/([^/@?]+)/.exec(url);
  if (!m) return null;
  try {
    const name = decodeURIComponent(m[1].replace(/\+/g, ' ')).trim();
    return name || null;
  } catch {
    return null;
  }
}

export function firstLink(text) {
  const m = /https?:\/\/[^\s]+/i.exec(text || '');
  return m ? m[0] : null;
}

// The place name in shared text is the first line that is not a link.
export function firstLine(text) {
  for (const line of (text || '').split(/\r?\n/)) {
    const t = line.replace(/https?:\/\/\S+/gi, '').trim();
    if (t) return t.slice(0, 200);
  }
  return null;
}

export function allowedLink(url) {
  try {
    const u = new URL(url);
    return u.protocol === 'https:' && !u.username && !u.port && LINK_HOSTS.has(u.hostname.toLowerCase());
  } catch {
    return false;
  }
}

// Fixed-window counter: at most `limit` hits for each key in `windowMs`.
export class RateLimiter {
  constructor(limit, windowMs) {
    this.limit = limit;
    this.windowMs = windowMs;
    this.hits = new Map();
  }
  allow(key, now = Date.now()) {
    const e = this.hits.get(key);
    if (!e || now - e.start >= this.windowMs) {
      this.hits.set(key, { start: now, n: 1 });
      if (this.hits.size > 50000) this.sweep(now);
      return true;
    }
    e.n += 1;
    return e.n <= this.limit;
  }
  sweep(now) {
    for (const [k, e] of this.hits) if (now - e.start >= this.windowMs) this.hits.delete(k);
  }
}

// Hard limit on Google calls for each UTC day. This protects the bill.
export class DailyCap {
  constructor(limit) {
    this.limit = limit;
    this.day = '';
    this.n = 0;
  }
  take(now = new Date()) {
    const day = now.toISOString().slice(0, 10);
    if (day !== this.day) { this.day = day; this.n = 0; }
    if (this.n >= this.limit) return false;
    this.n += 1;
    return true;
  }
}
