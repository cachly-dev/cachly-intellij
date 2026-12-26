'use strict';
// Netzprotokoll fuer EigenerServerTest, geladen mit NODE_OPTIONS=--require (gilt damit auch in Kindprozessen).
//
// Schreibt jedes Verbindungsziel in die Datei CACHLY_NETZPROTOKOLL und laesst nur den eigenen Rechner zu. Geprueft
// wird vor der Namensaufloesung: Es verlaesst nichts den Rechner, auch nicht der erfundene Schluessel. Ueber
// net.Socket.prototype.connect laufen http, https, fetch und net.connect (wie sdk/vscode netzsperre.cjs).

const fs = require('node:fs');
const net = require('node:net');

const LOKAL = new Set(['localhost', '127.0.0.1', '::1', '[::1]']);
const schreibe = (zeile) => fs.appendFileSync(process.env.CACHLY_NETZPROTOKOLL, `${zeile}\n`);

// Anfang und Ende jedes Prozesses: Daran sieht der Test, wann auch die abgekoppelten fertig sind.
schreibe(`start ${process.pid}`);
process.on('exit', () => schreibe(`ende ${process.pid}`));

const echt = net.Socket.prototype.connect;
net.Socket.prototype.connect = function protokolliert(...args) {
  // net reicht intern [optionen, rueckruf] als ein Feld durch.
  const o = Array.isArray(args[0]) ? args[0][0] : args[0];
  const ziel = o && typeof o === 'object' ? o : { port: args[0], host: typeof args[1] === 'string' ? args[1] : undefined };
  if (ziel.path || (typeof ziel.port === 'string' && !/^\d+$/.test(ziel.port))) return echt.apply(this, args); // Pipe
  const host = ziel.host || 'localhost';
  schreibe(`ziel ${host}:${ziel.port}`);
  if (LOKAL.has(host)) return echt.apply(this, args);
  // Wie eine gescheiterte Verbindung: erst "verbindet", dann Fehler.
  this.connecting = true;
  setImmediate(() => this.destroy(new Error(`Netzprotokoll: ${host}:${ziel.port} gesperrt`)));
  return this;
};
