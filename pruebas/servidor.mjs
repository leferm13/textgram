// Comprueba el servidor de las licencias con un Google inventado:   node --test pruebas/servidor.mjs
import assert from 'node:assert/strict';
import { createHash, createVerify, generateKeyPairSync } from 'node:crypto';
import { test } from 'node:test';
import { createServer } from '../servidor/licencias.mjs';

const DAY = 24 * 60 * 60_000;
const NOW = Date.parse('2027-03-10T12:00:00Z');
const PACKAGE = 'mx.feraga.app';

const google = generateKeyPairSync('rsa', { modulusLength: 2048 });
const own = generateKeyPairSync('rsa', { modulusLength: 2048 });
const pem = (key) => key.export({ type: 'pkcs8', format: 'pem' });
const SETTINGS = {
  PAQUETE: PACKAGE,
  PLANES: 'uno=P1M, uno:anual=P1Y, otro=P1Y',
  CUENTA_GOOGLE: JSON.stringify({ client_email: 'cuenta@inventada', private_key: pem(google.privateKey) }),
  LLAVE_LICENCIAS: pem(own.privateKey),
};

/** Lo que contestaría Google por una compra. */
function purchase(state, days, { product = 'uno', plan = 'mensual', pending = false } = {}) {
  return {
    kind: 'androidpublisher#subscriptionPurchaseV2',
    subscriptionState: 'SUBSCRIPTION_STATE_' + state,
    acknowledgementState: 'ACKNOWLEDGEMENT_STATE_' + (pending ? 'PENDING' : 'ACKNOWLEDGED'),
    lineItems: [{ productId: product, expiryTime: new Date(NOW + days * DAY).toISOString(), offerDetails: { basePlanId: plan } }],
  };
}

function start(purchases, extra = {}) {
  const calls = { access: 0, acknowledged: [], asked: [] };
  let time = NOW;
  const fetch = async (url, options) => {
    if (url === 'https://oauth2.googleapis.com/token') {
      const assertion = new URLSearchParams(options.body).get('assertion').split('.');
      const claim = JSON.parse(Buffer.from(assertion[1], 'base64url'));
      assert.ok(createVerify('RSA-SHA256').update(assertion[0] + '.' + assertion[1]).verify(google.publicKey, assertion[2], 'base64url'));
      assert.deepEqual([claim.iss, claim.scope, claim.aud, claim.exp - claim.iat], ['cuenta@inventada', 'https://www.googleapis.com/auth/androidpublisher', url, 3600]);
      calls.access++;
      return extra.noAccess ? new Response('{}', { status: 400 }) : Response.json({ access_token: 'permiso-' + calls.access, expires_in: 3600 });
    }
    const start = 'https://androidpublisher.googleapis.com/androidpublisher/v3/applications/' + PACKAGE + '/purchases/';
    assert.ok(url.startsWith(start), url);
    if (extra.expired && options.headers.Authorization === 'Bearer permiso-1') {
      return new Response('{}', { status: 401 });
    }
    assert.equal(options.headers.Authorization, 'Bearer permiso-' + calls.access);
    const path = url.substring(start.length);
    if (path.endsWith(':acknowledge')) {
      assert.equal(options.method, 'POST');
      calls.acknowledged.push(path);
      return new Response('', { status: extra.cannotAcknowledge ? 500 : 200 });
    }
    const token = decodeURIComponent(path.replace('subscriptionsv2/tokens/', ''));
    calls.asked.push(token);
    const found = purchases[token] ?? 404;
    return typeof found === 'number' ? new Response('{}', { status: found }) : Response.json(found);
  };
  const server = createServer(SETTINGS, { fetch, now: () => time });
  const ask = async (token, options = {}) => {
    const response = await server(new Request('https://servidor/', { method: 'POST', body: JSON.stringify({ package: PACKAGE, token }), ...options }));
    const body = await response.json();
    return { status: response.status, body, license: body.license && read(body.license, token) };
  };
  return { ask, calls, wait: (passed) => { time += passed; } };
}

/** Lo mismo que hace la app: ver PurchaseValidator.read. */
function read(signed, token) {
  const [content, signature] = signed.split('.');
  const bytes = Buffer.from(content, 'base64url');
  assert.ok(createVerify('RSA-SHA256').update(bytes).verify(own.publicKey, signature, 'base64url'));
  const license = JSON.parse(bytes);
  assert.equal(license.token, createHash('sha256').update(token).digest('hex'));
  assert.equal(license.package, PACKAGE);
  return license;
}

test('cada estado de Google', async () => {
  const server = start({
    activa: purchase('ACTIVE', 20),
    anual: purchase('ACTIVE', 300, { plan: 'anual' }),
    otro: purchase('ACTIVE', 300, { product: 'otro' }),
    cancelada: purchase('CANCELED', 9),
    gracia: purchase('IN_GRACE_PERIOD', 3),
    detenida: purchase('ON_HOLD', 25),
    pausada: purchase('PAUSED', 30),
    vencida: purchase('EXPIRED', -2),
  });
  const expected = {
    activa: ['P1M', 'ACTIVE', 20], anual: ['P1Y', 'ACTIVE', 300], otro: ['P1Y', 'ACTIVE', 300], cancelada: ['P1M', 'CANCELED', 9],
    gracia: ['P1M', 'LATE', 3], detenida: ['P1M', 'LATE', null], pausada: ['P1M', 'ENDED', 30], vencida: ['P1M', 'ENDED', -2],
  };
  for (const [token, [period, state, days]] of Object.entries(expected)) {
    const { status, license } = await server.ask(token);
    assert.equal(status, 200, token);
    assert.deepEqual([license.period, license.state, license.until, license.issued], [period, state, days === null ? 0 : NOW + days * DAY, NOW], token);
  }
  assert.equal(server.calls.access, 1); // el permiso se vuelve a usar
  assert.deepEqual(server.calls.acknowledged, []);
});

test('lo que no es una compra', async () => {
  const server = start({ pendiente: purchase('PENDING', 1), arrepentida: purchase('PENDING_PURCHASE_CANCELED', 1), ajena: purchase('ACTIVE', 1, { product: 'x' }), mala: 400, vieja: 410 });
  for (const token of ['pendiente', 'arrepentida', 'ajena', 'mala', 'vieja', 'nunca/existió']) {
    assert.deepEqual(await server.ask(token), { status: 404, body: { error: 'unknown' }, license: undefined }, token);
  }
  assert.ok(server.calls.asked.includes('nunca/existió')); // la clave llega entera aunque tenga signos
});

test('las compras nuevas se reconocen', async () => {
  const server = start({ nueva: purchase('ACTIVE', 30, { pending: true }) });
  assert.equal((await server.ask('nueva')).status, 200);
  assert.deepEqual(server.calls.acknowledged, ['subscriptions/uno/tokens/nueva:acknowledge']);
  assert.equal((await start({ nueva: purchase('ACTIVE', 30, { pending: true }) }, { cannotAcknowledge: true }).ask('nueva')).status, 200); // lo hará la app
});

test('cuando Google no contesta no se niega nada', async () => {
  assert.equal((await start({ x: 500 }).ask('x')).status, 503);
  assert.equal((await start({ x: 403 }).ask('x')).status, 503); // falta un permiso en Play Console: no es culpa de quien pagó
  assert.equal((await start({ x: purchase('ACTIVE', 1) }, { noAccess: true }).ask('x')).status, 503);
});

test('el permiso se renueva', async () => {
  const early = start({ x: purchase('ACTIVE', 1) }, { expired: true });
  assert.equal((await early.ask('x')).status, 200);
  assert.equal(early.calls.access, 2);
  const server = start({ x: purchase('ACTIVE', 1) });
  await server.ask('x');
  server.wait(50 * 60_000);
  await server.ask('x');
  assert.equal(server.calls.access, 1);
  server.wait(10 * 60_000);
  await server.ask('x');
  assert.equal(server.calls.access, 2);
});

test('preguntas mal hechas', async () => {
  const server = start({ x: purchase('ACTIVE', 1) });
  const bad = [
    { body: 'hola' }, { body: 'null' }, { body: '[]' }, { body: JSON.stringify({ package: PACKAGE }) }, { body: JSON.stringify({ package: PACKAGE, token: '' }) },
    { body: JSON.stringify({ package: PACKAGE, token: 5 }) }, { body: JSON.stringify({ package: 'otra.app', token: 'x' }) }, { body: JSON.stringify({ package: PACKAGE, token: 'x'.repeat(9000) }) },
  ];
  for (const options of bad) {
    assert.equal((await server.ask('x', options)).status, 400, options.body.substring(0, 60));
  }
  assert.equal((await server.ask('x', { method: 'PUT' })).status, 405);
  assert.deepEqual(server.calls.asked, []);
  assert.throws(() => createServer({ ...SETTINGS, PLANES: 'uno=mes' }));
});
