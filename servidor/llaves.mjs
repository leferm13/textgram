// Hace las dos llaves de las licencias. Se usa una sola vez:   node servidor/llaves.mjs
//
// llave-privada.pem   es el secreto LLAVE_LICENCIAS del servidor. Quien la tenga puede hacer licencias: no se comparte ni se sube a GitHub
// llave-publica.txt   se da al compilar la app, como TEXTGRAM_LICENSES_KEY. Sirve para comprobar licencias, no para hacerlas
import { generateKeyPairSync } from 'node:crypto';
import { existsSync, writeFileSync } from 'node:fs';

if (existsSync('llave-privada.pem')) {
  console.error('Ya hay una llave-privada.pem en esta carpeta. Con otra, las licencias de quienes ya pagaron dejarían de valer.');
  process.exit(1);
}
const { publicKey, privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
writeFileSync('llave-privada.pem', privateKey.export({ type: 'pkcs8', format: 'pem' }), { mode: 0o600 });
writeFileSync('llave-publica.txt', publicKey.export({ type: 'spki', format: 'der' }).toString('base64') + '\n');
console.log('Listo: llave-privada.pem (secreta) y llave-publica.txt');
