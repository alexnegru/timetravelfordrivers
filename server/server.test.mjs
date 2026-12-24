import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { createApp } from './server.mjs';
import { RateLimiter, DailyCap, pointFromUrl, nameFromUrl, allowedLink, firstLine, parsePoint } from './lib.mjs';

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), { status, headers: { 'Content-Type': 'application/json' } });
}

async function withServer(opts, fn) {
  const server = http.createServer(createApp(opts));
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const base = `http://127.0.0.1:${server.address().port}`;
  try {
    await fn(async (path, init) => {
      const res = await fetch(base + path, init);
      return { status: res.status, body: await res.json() };
    });
  } finally {
    server.close();
  }
}

test('lib: points and names from map links', () => {
  assert.deepEqual(pointFromUrl('https://www.google.com/maps/place/X/@45.7,25.6,15z/data=!3d45.6427!4d25.5887'), { lat: 45.6427, lon: 25.5887 });
  assert.deepEqual(pointFromUrl('https://waze.com/ul?ll=45.1%2C25.2&navigate=yes'), { lat: 45.1, lon: 25.2 });
  assert.deepEqual(pointFromUrl('https://maps.google.com/?q=-33.86,151.2'), { lat: -33.86, lon: 151.2 });
  assert.equal(pointFromUrl('https://maps.app.goo.gl/abc'), null);
  assert.equal(pointFromUrl('https://x/?q=95.0,10.0'), null);
  assert.equal(nameFromUrl('https://www.google.com/maps/place/Black+Church/@45.6,25.5'), 'Black Church');
  assert.equal(firstLine('Black Church\nhttps://maps.app.goo.gl/abc'), 'Black Church');
  assert.equal(firstLine('https://maps.app.goo.gl/abc'), null);
  assert.deepEqual(parsePoint('45.5, 25.5'), { lat: 45.5, lon: 25.5 });
  assert.equal(parsePoint('null,null'), null);
});

test('lib: only map hosts over https may be fetched', () => {
  assert.equal(allowedLink('https://maps.app.goo.gl/abc'), true);
  assert.equal(allowedLink('http://maps.app.goo.gl/abc'), false);
  assert.equal(allowedLink('https://169.254.169.254/latest'), false);
  assert.equal(allowedLink('https://localhost/'), false);
  assert.equal(allowedLink('https://google.com.evil.example/'), false);
  assert.equal(allowedLink('https://user@google.com/'), false);
  assert.equal(allowedLink('https://google.com:8443/'), false);
});

test('lib: rate limiter and daily cap', () => {
  const r = new RateLimiter(2, 1000);
  assert.equal(r.allow('a', 0), true);
  assert.equal(r.allow('a', 1), true);
  assert.equal(r.allow('a', 2), false);
  assert.equal(r.allow('b', 2), true);
  assert.equal(r.allow('a', 1001), true);
  const c = new DailyCap(1);
  assert.equal(c.take(new Date('2026-01-01T10:00:00Z')), true);
  assert.equal(c.take(new Date('2026-01-01T23:00:00Z')), false);
  assert.equal(c.take(new Date('2026-01-02T00:00:01Z')), true);
});

test('search: sends the key and the bias, returns clean results', async () => {
  const calls = [];
  const fetchImpl = async (url, init) => {
    calls.push({ url, init });
    return json({ places: [
      { displayName: { text: 'Black Church' }, formattedAddress: 'Brasov', location: { latitude: 45.64, longitude: 25.58 } },
      { displayName: { text: 'No location' } },
    ] });
  };
  await withServer({ key: 'K', fetchImpl }, async (get) => {
    const r = await get('/v1/search?q=black%20church&lat=45.6&lon=25.5');
    assert.equal(r.status, 200);
    assert.deepEqual(r.body.results, [{ name: 'Black Church', address: 'Brasov', lat: 45.64, lon: 25.58 }]);
    assert.equal(calls[0].init.headers['X-Goog-Api-Key'], 'K');
    const sent = JSON.parse(calls[0].init.body);
    assert.equal(sent.textQuery, 'black church');
    assert.deepEqual(sent.locationBias.circle.center, { latitude: 45.6, longitude: 25.5 });
    assert.equal((await get('/v1/search?q=a')).status, 400);
  });
});

test('route: returns distance, duration and line of the first route', async () => {
  const fetchImpl = async (url, init) => {
    const b = JSON.parse(init.body);
    assert.equal(b.travelMode, 'DRIVE');
    assert.deepEqual(b.origin.location.latLng, { latitude: 44.4, longitude: 26.1 });
    return json({ routes: [{ distanceMeters: 166000, duration: '9000s', polyline: { encodedPolyline: 'abc' } }] });
  };
  await withServer({ key: 'K', fetchImpl }, async (get) => {
    const r = await get('/v1/route?from=44.4,26.1&to=45.6,25.5');
    assert.deepEqual(r.body, { distanceMeters: 166000, durationSeconds: 9000, polyline: 'abc' });
    assert.equal((await get('/v1/route?from=x&to=45.6,25.5')).status, 400);
  });
});

test('route: no route gives 404, Google error text is not forwarded', async () => {
  let mode = 'empty';
  const fetchImpl = async () => (mode === 'empty' ? json({}) : json({ error: { message: 'API key K is bad' } }, 403));
  await withServer({ key: 'K', fetchImpl }, async (get) => {
    assert.equal((await get('/v1/route?from=1,1&to=2,2')).status, 404);
    mode = 'error';
    const r = await get('/v1/route?from=1,1&to=2,2');
    assert.equal(r.status, 502);
    assert.ok(!JSON.stringify(r.body).includes('K is bad'));
  });
});

test('resolve: follows a short link to the coordinates with no Google API call', async () => {
  const seen = [];
  const fetchImpl = async (url, init) => {
    seen.push(url);
    assert.equal(init.redirect, 'manual');
    if (url.startsWith('https://maps.app.goo.gl/')) {
      return new Response(null, { status: 302, headers: { location: 'https://www.google.com/maps/place/Black+Church/@45.7,25.6,17z/data=!3d45.6410!4d25.5880' } });
    }
    throw new Error('unexpected fetch ' + url);
  };
  await withServer({ key: 'K', fetchImpl }, async (get) => {
    const r = await get('/v1/resolve?text=' + encodeURIComponent('Black Church\nhttps://maps.app.goo.gl/abc'));
    assert.deepEqual(r.body, { name: 'Black Church', address: '', lat: 45.641, lon: 25.588 });
    assert.equal(seen.length, 1);
  });
});

test('resolve: never fetches a host that is not a map host', async () => {
  const seen = [];
  const fetchImpl = async (url) => {
    seen.push(url);
    if (url.startsWith('https://maps.app.goo.gl/')) {
      return new Response(null, { status: 302, headers: { location: 'https://169.254.169.254/latest/meta-data' } });
    }
    if (url.startsWith('https://places.googleapis.com/')) return json({ places: [] });
    throw new Error('fetched forbidden host ' + url);
  };
  await withServer({ key: 'K', fetchImpl }, async (get) => {
    const a = await get('/v1/resolve?text=' + encodeURIComponent('https://evil.example/x'));
    assert.equal(a.status, 404);
    const b = await get('/v1/resolve?text=' + encodeURIComponent('Thing https://maps.app.goo.gl/abc'));
    assert.equal(b.status, 404);
    assert.ok(seen.every((u) => !u.includes('169.254') && !u.includes('evil')));
  });
});

test('resolve: text with no coordinates falls back to a place search', async () => {
  const fetchImpl = async (url, init) => {
    assert.ok(url.startsWith('https://places.googleapis.com/'));
    assert.equal(JSON.parse(init.body).textQuery, 'Black Church Brasov');
    return json({ places: [{ displayName: { text: 'Black Church' }, formattedAddress: 'Brasov', location: { latitude: 1, longitude: 2 } }] });
  };
  await withServer({ key: 'K', fetchImpl }, async (get) => {
    const r = await get('/v1/resolve?text=Black%20Church%20Brasov');
    assert.deepEqual(r.body, { name: 'Black Church', address: 'Brasov', lat: 1, lon: 2 });
  });
});

test('limits: per-address rate limit, daily cap, missing key', async () => {
  const fetchImpl = async () => json({ places: [] });
  await withServer({ key: 'K', fetchImpl, perMinute: 2 }, async (get) => {
    const h = { headers: { 'X-Forwarded-For': '1.2.3.4' } };
    assert.equal((await get('/v1/search?q=aa', h)).status, 200);
    assert.equal((await get('/v1/search?q=aa', h)).status, 200);
    assert.equal((await get('/v1/search?q=aa', h)).status, 429);
    assert.equal((await get('/v1/search?q=aa', { headers: { 'X-Forwarded-For': '5.6.7.8' } })).status, 200);
    assert.equal((await get('/health')).status, 200);
  });
  await withServer({ key: 'K', fetchImpl, dailyCap: 1 }, async (get) => {
    assert.equal((await get('/v1/search?q=aa')).status, 200);
    assert.equal((await get('/v1/search?q=aa')).status, 503);
  });
  await withServer({ key: '', fetchImpl }, async (get) => {
    assert.equal((await get('/v1/search?q=aa')).status, 503);
    assert.equal((await get('/nope')).status, 404);
  });
});
