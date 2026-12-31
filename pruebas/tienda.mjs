// Un Google Play de mentira para probar Premium sin cobrar nada, con el servidor de licencias verdadero (servidor/licencias.mjs).
//
//    node pruebas/tienda.mjs <archivo donde deja la llave pública> [puerto]        (por omisión: 8098)
//
// La versión de prueba de la app le pregunta aquí lo que le preguntaría a Google Play (ver PlayBilling.java en pruebas/app), y el servidor,
// lo que le preguntaría a Google. Lo que se compra está en la memoria: se pierde al cerrarlo.
//
//    POST /                                              el servidor de licencias
//    GET  /prueba/pon?estado=CANCELED&dias=3             cómo va la compra que hay: el estado de Google y cuántos días le quedan
//    GET  /prueba/pon?pagada=si | reconocida=no | oculta=si        oculta: la tienda se abrió con otra cuenta y ya no la enseña
//    GET  /prueba/pon?alcomprar=cancelar                 qué pasa al comprar: ok, cancelar, falla, yala o pendiente
//    GET  /prueba/pon?servidor=caido | tienda=caida      no contestan; con «bien», otra vez sí
//    GET  /prueba/olvida                                 nadie ha comprado nada
//    GET  /prueba/nada                                   cómo está todo
import { generateKeyPairSync } from 'node:crypto';
import { writeFileSync } from 'node:fs';
import { createServer as listen } from 'node:http';
import { createServer } from '../servidor/licencias.mjs';

const [archivo, puerto = '8098'] = process.argv.slice(2);
const DIA = 24 * 60 * 60_000;
const llaves = generateKeyPairSync('rsa', { modulusLength: 2048 });
const cuenta = generateKeyPairSync('rsa', { modulusLength: 2048 });
const pem = (llave) => llave.export({ type: 'pkcs8', format: 'pem' });
writeFileSync(archivo, llaves.publicKey.export({ type: 'spki', format: 'der' }).toString('base64'));

const OFERTAS = [{ periodo: 'P1M', precio: '$1.00', millonesimas: 1_000_000 }, { periodo: 'P1Y', precio: '$10.00', millonesimas: 10_000_000 }];
const nueva = () => ({ compra: null, alcomprar: 'ok', servidor: 'bien', tienda: 'bien', preguntas: 0, reconocidas: 0, numero: 0 });
let todo = nueva();

/** El Google al que le pregunta el servidor. */
async function google(url) {
  if (url.startsWith('https://oauth2')) {
    return Response.json({ access_token: 'permiso', expires_in: 3600 });
  }
  const compra = todo.compra;
  if (compra === null || !url.includes('/tokens/' + compra.clave)) {
    return new Response('{}', { status: 404 });
  }
  if (url.endsWith(':acknowledge')) {
    todo.reconocidas++;
    compra.reconocida = true;
    return new Response('');
  }
  return Response.json({
    subscriptionState: 'SUBSCRIPTION_STATE_' + (compra.pagada ? compra.estado : 'PENDING'),
    acknowledgementState: 'ACKNOWLEDGEMENT_STATE_' + (compra.reconocida ? 'ACKNOWLEDGED' : 'PENDING'),
    lineItems: [{ productId: 'feraga', expiryTime: new Date(compra.hasta).toISOString(), offerDetails: { basePlanId: compra.periodo } }],
  });
}

const servidor = createServer({
  PAQUETE: 'mx.feraga.app',
  PLANES: 'feraga:P1M=P1M,feraga:P1Y=P1Y',
  CUENTA_GOOGLE: JSON.stringify({ client_email: 'cuenta@inventada', private_key: pem(cuenta.privateKey) }),
  LLAVE_LICENCIAS: pem(llaves.privateKey),
}, { fetch: google });

function comprar(periodo) {
  const como = todo.alcomprar;
  if (como === 'ok' || como === 'pendiente') {
    todo.numero++;
    todo.compra = { clave: 'compra-' + Date.now() + '-' + todo.numero, periodo, estado: 'ACTIVE', hasta: Date.now() + (periodo === 'P1Y' ? 365 : 30) * DIA, cuando: Date.now(), pagada: como === 'ok', reconocida: false, oculta: false };
  }
  return { resultado: { ok: 'OK', pendiente: 'OK', cancelar: 'CANCELED', yala: 'OWNED' }[como] ?? 'FAILED', compras: compras() };
}

/** Las que enseña Google Play: las que ya se terminaron, no. */
function compras() {
  const compra = todo.compra;
  return compra === null || compra.oculta || compra.estado === 'EXPIRED' || compra.estado === 'ON_HOLD' ? [] : [compra];
}

function atender(que, datos) {
  if (que === 'pon') {
    for (const [nombre, valor] of datos) {
      if (nombre in { alcomprar: 1, servidor: 1, tienda: 1 }) {
        todo[nombre] = valor;
      } else if (nombre === 'dias') {
        todo.compra.hasta = Date.now() + Number(valor) * DIA;
      } else {
        todo.compra[nombre] = nombre === 'estado' ? valor : valor === 'si';
      }
    }
  } else if (que === 'olvida') {
    todo = nueva();
  } else if (que === 'ofertas') {
    return OFERTAS;
  } else if (que === 'compras') {
    return compras();
  } else if (que === 'comprar') {
    return comprar(datos.get('periodo'));
  } else if (que === 'reconocer') {
    todo.reconocidas++;
    todo.compra.reconocida = true;
  }
  return todo;
}

listen(async (pregunta, respuesta) => {
  const url = new URL(pregunta.url, 'http://localhost');
  const partes = [];
  for await (const parte of pregunta) {
    partes.push(parte);
  }
  let estado = 200;
  let cuerpo;
  if (url.pathname.startsWith('/prueba/')) {
    const que = url.pathname.substring('/prueba/'.length);
    const deLaApp = ['ofertas', 'compras', 'comprar', 'reconocer'].includes(que);
    estado = deLaApp && todo.tienda === 'caida' ? 503 : 200;
    cuerpo = estado === 200 ? JSON.stringify(atender(que, url.searchParams)) : '{}';
  } else {
    todo.preguntas++;
    const r = todo.servidor === 'caido' ? new Response('{}', { status: 503 }) : await servidor(new Request(url, { method: pregunta.method, body: pregunta.method === 'GET' ? undefined : Buffer.concat(partes) }));
    estado = r.status;
    cuerpo = await r.text();
  }
  respuesta.writeHead(estado, { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(cuerpo) });
  respuesta.end(cuerpo);
}).listen(Number(puerto), '127.0.0.1', () => console.log('listo'));
