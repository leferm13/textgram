// FERAGA: app no oficial basada en el código de Telegram para Android.
// Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).

/*
 * El servidor que confirma las compras de FERAGA Premium. La app le manda la clave de una compra; él le pregunta a Google si es de verdad y
 * cómo va, y contesta con una licencia firmada que la app comprueba (ver PurchaseValidator.java). No guarda nada ni anota las claves.
 *
 * Está en JavaScript sin bibliotecas, para que funcione igual en Cloudflare Workers, en Firebase y en cualquier Node. Necesita:
 *
 *   PAQUETE           el identificador de la app
 *   PLANES            qué se vende y cada cuándo se cobra: «producto=P1M,producto:plan=P1Y»
 *   CUENTA_GOOGLE     el archivo .json de una cuenta de servicio con permiso de ver los pedidos en Play Console (secreto)
 *   LLAVE_LICENCIAS   la llave privada con la que firma, en PEM (secreto; ver llaves.mjs)
 */

const TOKEN_URL = 'https://oauth2.googleapis.com/token';
const PLAY_URL = 'https://androidpublisher.googleapis.com/androidpublisher/v3/applications/';
const SCOPE = 'https://www.googleapis.com/auth/androidpublisher';

/** Cómo le llama la app (License.State) a cada estado de Google. */
const STATES = {
  SUBSCRIPTION_STATE_ACTIVE: 'ACTIVE',
  SUBSCRIPTION_STATE_CANCELED: 'CANCELED',
  SUBSCRIPTION_STATE_IN_GRACE_PERIOD: 'LATE',
  SUBSCRIPTION_STATE_ON_HOLD: 'LATE', // no se pudo cobrar y ya se venció: la app la cierra y pide arreglar el pago
  SUBSCRIPTION_STATE_PAUSED: 'ENDED',
  SUBSCRIPTION_STATE_EXPIRED: 'ENDED', // también si se devolvió el dinero
};

const MAX_BODY = 8 * 1024;

class Unavailable extends Error {}

/** @param net para las pruebas: con qué se conecta y qué hora es */
export function createServer(settings, net = {}) {
  const connect = net.fetch ?? ((url, options) => fetch(url, options));
  const now = net.now ?? (() => Date.now());
  const plans = readPlans(settings.PLANES);
  let access = null;
  let signer = null;

  /** El permiso de Google dura una hora: se pide otro un poco antes. */
  async function getAccess(renew) {
    if (access === null || renew || now() > access.until) {
      const account = JSON.parse(settings.CUENTA_GOOGLE);
      const seconds = Math.floor(now() / 1000);
      const claim = { iss: account.client_email, scope: SCOPE, aud: TOKEN_URL, iat: seconds, exp: seconds + 3600 };
      const text = encodeJson({ alg: 'RS256', typ: 'JWT' }) + '.' + encodeJson(claim);
      const assertion = text + '.' + (await sign(await readKey(account.private_key), text));
      const response = await connect(TOKEN_URL, {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion }).toString(),
      });
      if (!response.ok) {
        throw new Unavailable('Google no dio permiso: ' + response.status);
      }
      const json = await response.json();
      access = { token: json.access_token, until: now() + (json.expires_in - 300) * 1000 };
    }
    return access.token;
  }

  async function ask(path, method = 'GET', renew = false) {
    const response = await connect(PLAY_URL + encodeURIComponent(settings.PAQUETE) + '/purchases/' + path, {
      method,
      headers: { Authorization: 'Bearer ' + (await getAccess(renew)) },
    });
    return response.status === 401 && !renew ? ask(path, method, true) : response;
  }

  /** null si esa compra no existe, no es de lo que se vende o nunca se pagó. */
  async function getPurchase(token) {
    const response = await ask('subscriptionsv2/tokens/' + encodeURIComponent(token));
    if (response.status === 400 || response.status === 404 || response.status === 410) {
      return null;
    }
    if (!response.ok) {
      throw new Unavailable('Google contestó ' + response.status);
    }
    const purchase = await response.json();
    const state = STATES[purchase.subscriptionState];
    const item = (purchase.lineItems ?? []).find((line) => getPeriod(line) !== undefined);
    if (state === undefined || item === undefined) {
      return null;
    }
    if (purchase.acknowledgementState === 'ACKNOWLEDGEMENT_STATE_PENDING' && state !== 'ENDED') {
      await acknowledge(item.productId, token);
    }
    const expiry = Date.parse(item.expiryTime);
    const until = purchase.subscriptionState === 'SUBSCRIPTION_STATE_ON_HOLD' ? Math.min(expiry, now()) : expiry;
    return { period: getPeriod(item), state, until };
  }

  function getPeriod(item) {
    return plans.get(item.productId + ':' + item.offerDetails?.basePlanId) ?? plans.get(item.productId);
  }

  /** Google devuelve el dinero de lo que nadie reconoce en tres días. Si esto falla, la app también lo hace. */
  async function acknowledge(product, token) {
    try {
      const response = await ask('subscriptions/' + encodeURIComponent(product) + '/tokens/' + encodeURIComponent(token) + ':acknowledge', 'POST');
      if (!response.ok) {
        console.warn('No se pudo reconocer una compra: ' + response.status);
      }
    } catch (e) {
      console.warn('No se pudo reconocer una compra: ' + e.message);
    }
  }

  async function createLicense(purchase, token) {
    signer ??= await readKey(settings.LLAVE_LICENCIAS);
    const content = encodeJson({ v: 1, package: settings.PAQUETE, ...purchase, issued: now(), token: await hash(token) });
    return content + '.' + (await sign(signer, decode(content)));
  }

  /** @return {Promise<Response>} 200 con la licencia, 404 si no hay tal compra, 503 si no se pudo saber */
  return async function handle(request) {
    if (request.method !== 'POST') {
      return answer(405, { error: 'method' });
    }
    let question;
    try {
      const text = await request.text();
      question = text.length > MAX_BODY ? null : JSON.parse(text);
    } catch (e) {
      question = null;
    }
    if (typeof question?.token !== 'string' || question.token === '' || question.package !== settings.PAQUETE) {
      return answer(400, { error: 'request' });
    }
    try {
      const purchase = await getPurchase(question.token);
      return purchase === null ? answer(404, { error: 'unknown' }) : answer(200, { license: await createLicense(purchase, question.token) });
    } catch (e) {
      console.error(e instanceof Unavailable ? e.message : e);
      return answer(503, { error: 'unavailable' });
    }
  };
}

function readPlans(text) {
  const plans = new Map();
  for (const line of text.split(',')) {
    const [name, period] = line.split('=').map((part) => part.trim());
    if (!name || (period !== 'P1M' && period !== 'P1Y')) {
      throw new Error('PLANES no se entiende: ' + line);
    }
    plans.set(name, period);
  }
  return plans;
}

function answer(status, body) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' } });
}

/* Firmas */

function readKey(pem) {
  const bytes = Uint8Array.from(atob(pem.replace(/-----[^-]+-----|\s/g, '')), (letter) => letter.charCodeAt(0));
  return crypto.subtle.importKey('pkcs8', bytes, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign']);
}

async function sign(key, content) {
  const bytes = typeof content === 'string' ? new TextEncoder().encode(content) : content;
  return encode(new Uint8Array(await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, bytes)));
}

async function hash(text) {
  const bytes = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text)));
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

function encodeJson(value) {
  return encode(new TextEncoder().encode(JSON.stringify(value)));
}

function encode(bytes) {
  return btoa(String.fromCharCode(...bytes)).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '');
}

function decode(text) {
  return Uint8Array.from(atob(text.replaceAll('-', '+').replaceAll('_', '/')), (letter) => letter.charCodeAt(0));
}

/* Cloudflare Workers: el servidor se conserva entre una pregunta y otra, para no pedir permiso a Google cada vez */

let server = null;

export default {
  fetch(request, settings) {
    server ??= createServer(settings);
    return server(request);
  },
};
