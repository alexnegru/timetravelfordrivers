// Time Travel for Drivers: proxy between the app and the Google Maps Platform.
// The Google key stays on this server. The app is open source and must not
// contain it. Node 20+, no dependencies.
//
//   GET /v1/search?q=TEXT[&lat=..&lon=..]   -> { results: [{name,address,lat,lon}] }
//   GET /v1/route?from=LAT,LON&to=LAT,LON   -> { distanceMeters, durationSeconds, polyline }
//   GET /v1/resolve?text=SHARED_TEXT        -> { name, address, lat, lon }
//   GET /health                             -> { ok: true }

import http from 'node:http';
import { pathToFileURL } from 'node:url';
import {
  RateLimiter, DailyCap, parsePoint, pointFromUrl, nameFromUrl,
  firstLink, firstLine, allowedLink,
} from './lib.mjs';

class HttpError extends Error {
  constructor(status, message) { super(message); this.status = status; }
}

export function createApp({
  key,
  fetchImpl = fetch,
  perMinute = 30,
  dailyCap = 2000,
  trustProxy = true,
} = {}) {
  const limiter = new RateLimiter(perMinute, 60_000);
  const cap = new DailyCap(dailyCap);

  async function google(url, fieldMask, body) {
    if (!key) throw new HttpError(503, 'Server has no Google key');
    if (!cap.take()) throw new HttpError(503, 'Daily limit reached. Try again tomorrow.');
    let res;
    try {
      res = await fetchImpl(url, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'X-Goog-Api-Key': key,
          'X-Goog-FieldMask': fieldMask,
        },
        body: JSON.stringify(body),
        signal: AbortSignal.timeout(8000),
      });
    } catch (e) {
      throw new HttpError(502, 'Map service did not answer');
    }
    if (!res.ok) {
      // The Google error text can name the key or the project. Log it, do not forward it.
      console.error('google', res.status, (await res.text()).slice(0, 300));
      throw new HttpError(502, 'Map service refused the request');
    }
    return res.json();
  }

  async function textSearch(q, near, max = 6) {
    const body = { textQuery: q, maxResultCount: max };
    if (near) {
      body.locationBias = {
        circle: { center: { latitude: near.lat, longitude: near.lon }, radius: 50000 },
      };
    }
    const data = await google(
      'https://places.googleapis.com/v1/places:searchText',
      'places.displayName,places.formattedAddress,places.location',
      body,
    );
    return (data.places || [])
      .filter((p) => p.location)
      .map((p) => ({
        name: p.displayName?.text || p.formattedAddress || q,
        address: p.formattedAddress || '',
        lat: p.location.latitude,
        lon: p.location.longitude,
      }));
  }

  async function search(params) {
    const q = (params.get('q') || '').trim();
    if (q.length < 2 || q.length > 200) throw new HttpError(400, 'Bad query');
    const near = parsePoint(`${params.get('lat')},${params.get('lon')}`);
    return { results: await textSearch(q, near) };
  }

  async function route(params) {
    const from = parsePoint(params.get('from'));
    const to = parsePoint(params.get('to'));
    if (!from || !to) throw new HttpError(400, 'Bad coordinates');
    const wp = (p) => ({ location: { latLng: { latitude: p.lat, longitude: p.lon } } });
    const data = await google(
      'https://routes.googleapis.com/directions/v2:computeRoutes',
      'routes.distanceMeters,routes.duration,routes.polyline.encodedPolyline',
      {
        origin: wp(from),
        destination: wp(to),
        travelMode: 'DRIVE',
        routingPreference: 'TRAFFIC_AWARE',
        polylineQuality: 'OVERVIEW',
      },
    );
    // Google puts the route it recommends first. With traffic on, that is the fastest one.
    const r = (data.routes || [])[0];
    if (!r || !r.polyline?.encodedPolyline) throw new HttpError(404, 'No route found');
    return {
      distanceMeters: r.distanceMeters || 0,
      durationSeconds: parseInt(r.duration || '0', 10) || 0,
      polyline: r.polyline.encodedPolyline,
    };
  }

  // Follows the redirects of a short map link, one hop at a time, and checks
  // each hop against the host list.
  async function expand(link) {
    let url = link;
    for (let hop = 0; hop < 5; hop++) {
      if (!allowedLink(url)) return url === link ? null : url;
      let res;
      try {
        res = await fetchImpl(url, {
          method: 'GET',
          redirect: 'manual',
          headers: { 'User-Agent': 'Mozilla/5.0 (Linux; Android 14) Mobile' },
          signal: AbortSignal.timeout(6000),
        });
      } catch {
        return url;
      }
      try { await res.body?.cancel(); } catch { /* nothing to release */ }
      const next = res.status >= 300 && res.status < 400 ? res.headers.get('location') : null;
      if (!next) return url;
      url = new URL(next, url).toString();
      // Stop at the first address that has the coordinates in it.
      if (pointFromUrl(url)) return url;
    }
    return url;
  }

  async function resolve(params) {
    const text = (params.get('text') || '').trim();
    if (!text || text.length > 2000) throw new HttpError(400, 'Bad text');
    const link = firstLink(text);
    let name = firstLine(text);
    if (link) {
      const direct = pointFromUrl(link);
      const finalUrl = direct ? link : await expand(link);
      if (finalUrl) {
        const point = direct || pointFromUrl(finalUrl);
        name = name || nameFromUrl(finalUrl);
        if (point) return { name: name || 'Shared place', address: '', ...point };
        name = nameFromUrl(finalUrl) || name;
      }
    }
    if (!name) throw new HttpError(404, 'No place in this text');
    const found = await textSearch(name, null, 1);
    if (!found.length) throw new HttpError(404, 'Place not found');
    return found[0];
  }

  const routes = { '/v1/search': search, '/v1/route': route, '/v1/resolve': resolve };

  return async function handle(req, res) {
    const send = (status, obj) => {
      const body = JSON.stringify(obj);
      res.writeHead(status, {
        'Content-Type': 'application/json; charset=utf-8',
        'Content-Length': Buffer.byteLength(body),
        'Cache-Control': 'no-store',
      });
      res.end(body);
    };
    try {
      const url = new URL(req.url, 'http://x');
      if (url.pathname === '/health') return send(200, { ok: true });
      const fn = routes[url.pathname];
      if (!fn) return send(404, { error: 'Not found' });
      if (req.method !== 'GET') return send(405, { error: 'Use GET' });
      // Behind the reverse proxy the socket address is always local, so the
      // client address comes from the header the proxy sets.
      const fwd = trustProxy ? (req.headers['x-forwarded-for'] || '').split(',').pop().trim() : '';
      const ip = fwd || req.socket.remoteAddress || 'unknown';
      if (!limiter.allow(ip)) return send(429, { error: 'Too many requests. Wait a minute.' });
      return send(200, await fn(url.searchParams));
    } catch (e) {
      if (e instanceof HttpError) return send(e.status, { error: e.message });
      console.error(e);
      return send(500, { error: 'Server error' });
    }
  };
}

if (import.meta.url === pathToFileURL(process.argv[1] || '').href) {
  const port = Number(process.env.PORT || 8787);
  const host = process.env.HOST || '127.0.0.1';
  const key = process.env.GOOGLE_MAPS_KEY || '';
  if (!key) console.error('Warning: GOOGLE_MAPS_KEY is not set. Requests will get status 503.');
  const app = createApp({
    key,
    perMinute: Number(process.env.RATE_PER_MINUTE || 30),
    dailyCap: Number(process.env.DAILY_CAP || 2000),
    trustProxy: process.env.TRUST_PROXY !== '0',
  });
  http.createServer(app).listen(port, host, () => {
    console.log(`timetravel proxy on http://${host}:${port}`);
  });
}
