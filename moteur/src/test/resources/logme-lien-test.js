// LogMeJs under node: the « Noter dans LogMe » link (argv[2]: the page's JS with module.exports added).
'use strict';
const assert = require('assert');
const chemin = process.argv[2];
const charge = (etat, tq) => {
  delete require.cache[require.resolve(chemin)];
  global.E = etat; global.TQ = tq;
  return require(chemin);
};

// Not a LogMe: no link at all.
let m = charge({ suivi: { nom: 'SO-50' } }, null);
assert.strictEqual(m.lmLien('EA0XYZ', {}), '');
assert.strictEqual(m.lmLienFt({ de: 'EA0XYZ', loc: 'IN80', db: -12, hz: 1200 }, 'FT8'), '');
assert.strictEqual(m.lmLienSstv({ idFin: 'F0AAA', sat: 'SO-50' }), '');
m = charge(null, null);
assert.strictEqual(m.lmLien('EA0XYZ', {}), '');

// A LogMe: the context, then the decoder's fields; empty and null ones left out; escaped.
const ctx = { SAT_NAME: 'SO-50', PROP_MODE: 'SAT', SAT_MODE: 'V/U', FREQ: '145.850000', BAND: '2m', FREQ_RX: '436.795000', BAND_RX: '70cm', MY_GRIDSQUARE: 'JN18FS' };
m = charge({ suivi: { nom: 'SAUDISAT 1C (SO-50)' }, logme: { base: 'http://127.0.0.1:8097', champs: ctx } }, null);
const href = h => { const x = /(?:href|data-u)="([^"]*)"/.exec(h); assert.ok(x, h); return x[1].replace(/&amp;/g, '&'); };
const q = u => { const s = new URL(u).searchParams; return s; };
let u = href(m.lmLienFt({ de: 'ea0xyz', loc: 'IN80', db: -12, hz: 1200 }, 'FT8'));
assert.ok(u.startsWith('http://127.0.0.1:8097/?qso&'), u);
let p = q(u);
assert.strictEqual(p.get('CALL'), 'EA0XYZ');
assert.strictEqual(p.get('GRIDSQUARE'), 'IN80');
assert.strictEqual(p.get('RST_RCVD'), '-12');
assert.strictEqual(p.get('MODE'), 'FT8');
assert.strictEqual(p.get('SUBMODE'), null);
assert.strictEqual(p.get('FREQ_RX'), '436.795000');
assert.strictEqual(p.get('FREQ'), '145.850000');
assert.strictEqual(p.get('PROP_MODE'), 'SAT');
assert.strictEqual(p.get('MY_GRIDSQUARE'), 'JN18FS');
// FT4 is MFSK / FT4; a positive report signed; no square: no GRIDSQUARE.
p = q(href(m.lmLienFt({ de: 'DL0ABC', loc: '', db: 3, hz: 900, mode: 'FT4' }, 'FT8')));
assert.strictEqual(p.get('MODE'), 'MFSK'); assert.strictEqual(p.get('SUBMODE'), 'FT4'); assert.strictEqual(p.get('RST_RCVD'), '+3');
assert.ok(!p.has('GRIDSQUARE'));
// Escaping: a slash, quotes and an ampersand never break the address or the attribute.
const l = m.lmLien('F0AAA/P', { COMMENT: 'a&b "c" <d>' });
assert.ok(!/<d>/.test(l) && !/"c"/.test(l), l);
p = q(href(l));
assert.strictEqual(p.get('CALL'), 'F0AAA/P'); assert.strictEqual(p.get('COMMENT'), 'a&b "c" <d>');
// Something that is not a callsign: no link.
assert.strictEqual(m.lmLien('CQ', {}), ''); assert.strictEqual(m.lmLien('', {}), '');
// In a new tab, never a POST or anything that keys: an <a target=_blank>, or a span that opens it (inside another link).
assert.ok(/target="_blank"/.test(m.lmLien('F0AAA', {})));
assert.ok(/^<span[^>]*role="link"/.test(m.lmLien('F0AAA', {}, true)));

// CW: mode CW, no report invented.
p = q(href(m.lmLienCw('G0XYZ', 700)));
assert.strictEqual(p.get('MODE'), 'CW'); assert.ok(!p.has('RST_RCVD')); assert.strictEqual(p.get('FREQ_RX'), '436.795000');

// SSTV: the same satellite keeps the sky's frequencies; another one only its name (ISS → ARISS), no frequency.
p = q(href(m.lmLienSstv({ idFin: 'R0ABC', sat: 'SAUDISAT 1C (SO-50)' })));
assert.strictEqual(p.get('MODE'), 'SSTV'); assert.strictEqual(p.get('FREQ_RX'), '436.795000'); assert.strictEqual(p.get('APP_LOGME_SOURCE'), 'satme-sstv');
p = q(href(m.lmLienSstv({ idFin: 'R0ABC', sat: 'ISS (ZARYA)' })));
assert.strictEqual(p.get('SAT_NAME'), 'ARISS'); assert.ok(!p.has('FREQ_RX') && !p.has('FREQ') && !p.has('SAT_MODE') && !p.has('BAND'));
assert.strictEqual(m.lmLienSstv({ sat: 'SO-50' }), '');

// QO-100 (the cockpit's receiver at 10 489,540 USB): the sky's downlink plus the tone, the uplink 8 089,5 MHz lower — never the IF.
m = charge({ suivi: { nom: 'SO-50' }, logme: { base: 'http://lm', champs: ctx } }, { contexte: { qo100: true }, descente: 10489540000 });
p = q(href(m.lmLienFt({ de: 'EA0XYZ', loc: 'IM98', db: -5, hz: 1500 }, 'FT8')));
assert.strictEqual(p.get('SAT_NAME'), 'QO-100'); assert.strictEqual(p.get('SAT_MODE'), 'S/X');
assert.strictEqual(p.get('FREQ_RX'), '10489.541500'); assert.strictEqual(p.get('FREQ'), '2400.041500');
assert.strictEqual(p.get('BAND_RX'), '3cm'); assert.strictEqual(p.get('BAND'), '13cm');
// A CW spot: its own sky frequency.
p = q(href(m.lmLienCw('OH0TST', 0, 10489525000)));
assert.strictEqual(p.get('FREQ_RX'), '10489.525000'); assert.strictEqual(p.get('FREQ'), '2400.025000'); assert.strictEqual(p.get('MODE'), 'CW');

// The cache key follows the log.
assert.ok(m.lmCle().startsWith('http://lm'));
console.log('ok');
