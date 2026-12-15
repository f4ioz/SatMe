// The CW skimmer's interface pieces shared by TellusMe and SatMe-PC (one source, two pages): each word of the decoded
// text coloured by how sure it was read, the click that mends a word (and, if the operator wants, remembers it ON THIS
// COMPUTER ONLY: nothing is sent anywhere), the statistics page (24 h, 30 days, total) and the map of the locator
// squares. Plain functions on SkC; the page gives its language, its fetch and its easy-mode flag.
const SkC = (function () {
  const T = {
    fr: { lis0: 'lu sûr', lis1: 'lu probable', lis2: 'douteux', main: 'corrigé par vous', lu: 'lu « {0} », corrigé par le contexte', clic: 'Clic : corriger ce mot',
      leg: 'Mots : sûr · probable · douteux · corrigé', edit: 'Corriger ce mot', lu_: 'lu comme', ok: 'Corriger', annule: 'Annuler', retiens: 'Retenir pour la suite (sur ce PC seulement, rien n’est envoyé)',
      h24: '24 heures', j30: '30 jours', total: 'Total', stations: 'stations', pays: 'pays', carres: 'carrés', cq: 'CQ',
      actifs: 'Plus actifs', forts: 'Plus forts', paysT: 'Pays', rien: 'Rien de compté pour l’instant : le skimmer doit entendre des stations validées.',
      aucun: 'Aucun carré pour l’instant. Les carrés viennent des décodages FT8/FT4 de la même station, des fiches déjà obtenues ou de ce que la station envoie dans son QSO.',
      sans: '{0} sans carré connu', depuis: 'depuis le {0}', facile: 'Chaque case colorée est un carré locator (4 caractères) d’où une station a été entendue ; plus elle est vive, plus il y en a.',
      heures: 'stations par heure (24 h)', jours: 'stations par jour (30 j)', locl: 'carré {0} : {1} station(s)', mon: 'mon carré', local: 'Données gardées sur ce PC seulement, jamais envoyées.',
      src: 'carré tiré de : {0}', monde: 'Monde', zoom: 'Ajusté', hors: '{0} hors de la vue', vide: 'Remettre à zéro', videq: 'Effacer toutes les statistiques de ce PC ?' },
    en: { lis0: 'read sure', lis1: 'read likely', lis2: 'doubtful', main: 'corrected by you', lu: 'read « {0} », mended by the context', clic: 'Click: correct this word',
      leg: 'Words: sure · likely · doubtful · corrected', edit: 'Correct this word', lu_: 'read as', ok: 'Correct', annule: 'Cancel', retiens: 'Remember it (on this PC only, nothing is sent)',
      h24: '24 hours', j30: '30 days', total: 'Total', stations: 'stations', pays: 'countries', carres: 'squares', cq: 'CQ',
      actifs: 'Most active', forts: 'Strongest', paysT: 'Countries', rien: 'Nothing counted yet: the skimmer has to hear validated stations.',
      aucun: 'No square yet. Squares come from the same station’s FT8/FT4 decodes, from cards already obtained, or from what the station sends in its QSO.',
      sans: '{0} with no known square', depuis: 'since {0}', facile: 'Each coloured cell is a locator square (4 characters) a station was heard from; the brighter, the more stations.',
      heures: 'stations per hour (24 h)', jours: 'stations per day (30 d)', locl: 'square {0}: {1} station(s)', mon: 'my square', local: 'Kept on this PC only, never sent.',
      src: 'square taken from: {0}', monde: 'World', zoom: 'Fitted', hors: '{0} out of view', vide: 'Reset', videq: 'Erase all the statistics on this PC?' },
  };
  let langue = () => ((navigator.language || 'fr').slice(0, 2) === 'en' ? 'en' : 'fr');
  const L = () => T[langue() === 'en' ? 'en' : 'fr'];
  const f = (s, ...a) => s.replace(/\{(\d+)\}/g, (_, i) => a[+i]);
  const esc = s => String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

  // ------------------------------------------------------------------ the words
  /** 0 = read sure, 1 = likely, 2 = doubtful: from the letters' confidence (a digit 0–9 each). */
  function lisibilite(conf) {
    if (!conf) return 0;
    let mn = 9, s = 0;
    for (const ch of conf) { const k = +ch; mn = Math.min(mn, k); s += k; }
    const moy = s / conf.length;
    return mn >= 7 ? 0 : moy >= 5 ? 1 : 2;
  }
  /** One word as HTML: [m] its text, [conf] its confidence, [lu] what it was read as before being mended, [main] mended by the operator. */
  function mot(m, conf, lu, main, extra) {
    extra = extra || {};
    let s = '';
    for (let i = 0; i < m.length; i++) { const k = +(conf[i] || '9'); s += k >= 7 || main ? esc(m[i]) : '<span style="opacity:' + (0.35 + k * 0.07).toFixed(2) + '">' + esc(m[i]) + '</span>'; }
    const n = main ? 'main' : 'l' + lisibilite(conf);
    const titre = [extra.titre || '', main ? L().main + (lu ? ' (' + f(L().lu_ + ' « {0} »', lu) + ')' : '') : L()['lis' + lisibilite(conf)], lu && !main ? f(L().lu, lu) : '', extra.clic ? L().clic : ''].filter(Boolean).join('\n');
    return '<span class="skc-w skc-' + n + (extra.cl ? ' ' + extra.cl : '') + (extra.clic ? ' skc-clic' : '') + '"' + (extra.data || '') + ' title="' + esc(titre) + '">' + s + '</span>';
  }
  /** The legend of the word colours. */
  function legende() {
    return '<span class="skc-leg"><span class="skc-w skc-l0">' + esc(L().lis0) + '</span><span class="skc-w skc-l1">' + esc(L().lis1) + '</span><span class="skc-w skc-l2">' + esc(L().lis2) +
      '</span><span class="skc-w skc-main">' + esc(L().main) + '</span></span>';
  }
  /** The little editor over a word: [el] the word's element, [mot] its text, [lu] what it was read as; [ok](bon, retiens) is called on validation. */
  function edite(el, mot, lu, ok) {
    fermeEditeur();
    const d = document.createElement('div');
    d.className = 'skc-edit'; d.id = 'skc-edit';
    d.innerHTML = '<div class="skc-edit-t">' + esc(L().edit) + (lu ? ' <small>' + esc(L().lu_) + ' ' + esc(lu) + '</small>' : '') + '</div>' +
      '<input class="skc-edit-i" spellcheck="false" autocomplete="off" maxlength="24" value="' + esc(mot) + '">' +
      '<label class="skc-edit-r"><input type="checkbox" class="skc-edit-c" ' + (pref('skc.retiens', '1') === '1' ? 'checked' : '') + '> ' + esc(L().retiens) + '</label>' +
      '<div class="skc-edit-b"><button class="skc-edit-ok">' + esc(L().ok) + '</button><button class="skc-edit-x">' + esc(L().annule) + '</button></div>';
    document.body.appendChild(d);
    const r = el.getBoundingClientRect(), w = d.offsetWidth, h = d.offsetHeight;
    d.style.left = Math.max(4, Math.min(innerWidth - w - 4, r.left + r.width / 2 - w / 2)) + 'px';
    d.style.top = (r.bottom + h + 8 < innerHeight ? r.bottom + 6 : Math.max(4, r.top - h - 6)) + 'px';
    const i = d.querySelector('.skc-edit-i'), c = d.querySelector('.skc-edit-c');
    i.focus(); i.select();
    const va = () => { const v = i.value.trim().toUpperCase(); try { localStorage.setItem('skc.retiens', c.checked ? '1' : '0'); } catch (e) { } fermeEditeur(); if (v && v !== mot) ok(v, c.checked); };
    d.querySelector('.skc-edit-ok').onclick = va;
    d.querySelector('.skc-edit-x').onclick = fermeEditeur;
    i.onkeydown = ev => { if (ev.key === 'Enter') { ev.preventDefault(); va(); } else if (ev.key === 'Escape') fermeEditeur(); ev.stopPropagation(); };
    setTimeout(() => document.addEventListener('pointerdown', surDehors, true), 0);
  }
  function surDehors(ev) { const d = document.getElementById('skc-edit'); if (d && !d.contains(ev.target)) fermeEditeur(); }
  function fermeEditeur() { const d = document.getElementById('skc-edit'); if (d) d.remove(); document.removeEventListener('pointerdown', surDehors, true); }
  function pref(k, d) { try { const v = localStorage.getItem(k); return v === null ? d : v; } catch (e) { return d; } }

  // ------------------------------------------------------------------ the statistics page and the squares' map
  const FIELD_COL = 20, FIELD_ROW = 10;
  /** Centre of a 4-character square: [lon, lat]. */
  const sqLonLat = s => [(s.charCodeAt(0) - 65) * 20 + (+s[2]) * 2 - 180, (s.charCodeAt(1) - 65) * 10 + (+s[3]) - 90];
  const sqValide = s => /^[A-R]{2}[0-9]{2}$/.test(s);

  /**
   * Builds the page in [el] (which has a height: nothing here scrolls but the lists). [o]: get(url) a promise of JSON, url
   * the statistics' address, traits the coastlines' (rings of flat lon,lat), facile() the easy mode, mon the station's own
   * square, langue(), peutVider whether the reset button shows, vide() its POST. Returns { rafraichis, visible }.
   */
  function stats(el, o) {
    if (o.langue) langue = o.langue;
    const mon = () => String((typeof o.mon === 'function' ? o.mon() : o.mon) || '').slice(0, 4).toUpperCase();
    let periode = pref('skc.periode', 'h24'), d = null, terres = null, vue = null, pin = '', chaud = '', attend = false, coulChaud = null;
    el.classList.add('skc-st');
    el.innerHTML = '<div class="skc-tete"><span class="skc-per" role="tablist"></span><span class="skc-tuiles"></span><span class="skc-esp"></span><span class="skc-note skc-loc"></span></div>' +
      '<div class="skc-corps"><div class="skc-carte"><canvas></canvas><div class="skc-bulle"></div><div class="skc-carte-o"><span class="skc-hors skc-note"></span><button class="skc-zoom"></button></div></div>' +
      '<div class="skc-cote"><div class="skc-histo"></div><span class="skc-onglets"></span><div class="skc-liste"></div></div></div><div class="skc-pied skc-note"></div>';
    const q = s => el.querySelector(s), cv = q('canvas'), bulle = q('.skc-bulle');
    let liste = pref('skc.liste', 'actifs'), monde = false, hors = 0;
    if (o.traits && !terres) o.get(o.traits).then(t => { terres = t; dessine(); }).catch(() => { terres = []; });

    function rend() {
      const Lx = L(), facile = !!(o.facile && o.facile());
      el.classList.toggle('skc-facile', facile);
      q('.skc-per').innerHTML = ['h24', 'j30', 'total'].map(p => '<button data-p="' + p + '" class="' + (p === periode ? 'actif' : '') + '">' + esc(Lx[p]) + '</button>').join('');
      for (const b of el.querySelectorAll('.skc-per [data-p]')) b.onclick = () => { periode = b.dataset.p; try { localStorage.setItem('skc.periode', periode); } catch (e) { } vue = null; pin = ''; rafraichis(); };
      if (!d) { q('.skc-pied').textContent = Lx.local; return; }
      const b = d[periode] || d.total;
      const tuile = (n, t) => '<span class="skc-tuile"><b>' + n + '</b><i>' + esc(t) + '</i></span>';
      q('.skc-tuiles').innerHTML = tuile(b.stations, Lx.stations) + tuile(b.pays, Lx.pays) + tuile(b.carres, Lx.carres) + (facile ? '' : tuile(b.cq, Lx.cq));
      q('.skc-loc').textContent = d.depuis ? f(Lx.depuis, new Date(d.depuis).toISOString().slice(0, 10)) : '';
      q('.skc-zoom').textContent = monde ? Lx.zoom : Lx.monde;
      q('.skc-hors').textContent = hors && !monde ? f(Lx.hors, hors) : '';
      q('.skc-zoom').onclick = () => { monde = !monde; vue = null; dessine(); rend(); };
      // The bars: the last 24 hours, or the last 30 days.
      const barres = periode === 'h24' ? d.parHeure : d.parJour, max = Math.max(1, ...barres);
      q('.skc-histo').innerHTML = '<div class="skc-barres" title="' + esc(periode === 'h24' ? Lx.heures : Lx.jours) + '">' +
        barres.map((v, i) => '<i style="height:' + Math.round(v / max * 100) + '%" title="' + v + '"></i>').join('') + '</div><div class="skc-note">' + esc(periode === 'h24' ? Lx.heures : Lx.jours) + '</div>';
      q('.skc-onglets').innerHTML = ['actifs', 'forts', 'paysT'].map(k => '<button data-l="' + k + '" class="' + (k === liste ? 'actif' : '') + '">' + esc(Lx[k]) + '</button>').join('');
      for (const x of el.querySelectorAll('.skc-onglets [data-l]')) x.onclick = () => { liste = x.dataset.l; try { localStorage.setItem('skc.liste', liste); } catch (e) { } rend(); };
      const lignes = liste === 'paysT' ? d.pays.map(p => '<div class="skc-l"><span>' + esc(p[0]) + '</span><b>' + p[1] + '</b></div>')
        : d[liste].map(s => '<div class="skc-l" data-c="' + esc(s.call) + '" data-sq="' + esc(s.loc) + '"><b>' + esc(s.call) + '</b><span>' + esc(s.pays) + '</span><span class="skc-v">' +
          (liste === 'actifs' ? s.n + '×' : s.db + ' dB') + '</span><span class="skc-sq">' + esc(s.loc) + '</span></div>');
      q('.skc-liste').innerHTML = lignes.join('') || '<div class="skc-note skc-vide">' + esc(Lx.rien) + '</div>';
      for (const x of el.querySelectorAll('.skc-l[data-c]')) x.onclick = () => { if (x.dataset.sq) { pin = x.dataset.sq; dessine(); infoCarre(pin); } };
      q('.skc-pied').innerHTML = esc(facile ? Lx.facile : f(Lx.sans, d.sansLocator)) + ' · ' + esc(Lx.local) +
        ((typeof o.peutVider === 'function' ? o.peutVider() : o.peutVider) ? ' <button class="skc-vide-b">' + esc(Lx.vide) + '</button>' : '');
      const vb = q('.skc-vide-b'); if (vb) vb.onclick = () => {
        // The page's own dialog where there is one (SatMe-PC); the browser's elsewhere.
        (typeof msgDemande === 'function' ? msgDemande(Lx.videq) : Promise.resolve(confirm(Lx.videq))).then(oui => { if (oui) o.vide().then(rafraichis); });
      };
      dessine();
    }

    // The map: an equirectangular view fitted to the squares (or the world), 2° × 1° cells coloured by how many stations.
    function ajuste(w, h) {
      const cs = (d && d.carres) || [];
      let x0 = -180, x1 = 180, y0 = -90, y1 = 90;
      hors = 0;
      if (!monde && cs.length) {
        x0 = 999; x1 = -999; y0 = 999; y1 = -999;
        // The view fits the bulk of the squares (a few far ones, the DX, are left out of view: « World » shows them).
        let ls = cs.map(c => sqLonLat(c.sq)), du = ls;
        if (cs.length > 12) {
          // The 80 % nearest to the middle of the squares (their median): the far ones, the DX, are left out of the view.
          const med = a => { const v = a.slice().sort((p, q) => p - q); return v[Math.floor(v.length / 2)]; };
          const mlo = med(ls.map(p => p[0])), mla = med(ls.map(p => p[1]));
          const dist = p => Math.hypot((p[0] - mlo) * Math.cos(mla * Math.PI / 180), p[1] - mla);
          du = ls.slice().sort((p, q) => dist(p) - dist(q)).slice(0, Math.max(12, Math.ceil(ls.length * 0.8)));
          hors = ls.length - du.length;
        }
        for (const [lo, la] of du) { x0 = Math.min(x0, lo); x1 = Math.max(x1, lo + 2); y0 = Math.min(y0, la); y1 = Math.max(y1, la + 1); }
        if (sqValide(mon())) { const [lo, la] = sqLonLat(mon()); x0 = Math.min(x0, lo); x1 = Math.max(x1, lo + 2); y0 = Math.min(y0, la); y1 = Math.max(y1, la + 1); }
        const mx = Math.max(6, (x1 - x0) * 0.12), my = Math.max(4, (y1 - y0) * 0.12);
        x0 -= mx; x1 += mx; y0 -= my; y1 += my;
        // At least a window of 50° × 25°, centred.
        if (x1 - x0 < 50) { const c = (x0 + x1) / 2; x0 = c - 25; x1 = c + 25; }
        if (y1 - y0 < 25) { const c = (y0 + y1) / 2; y0 = c - 12.5; y1 = c + 12.5; }
      }
      const k = Math.min(w / (x1 - x0), h / (y1 - y0));
      const cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
      return { k, ox: w / 2 - cx * k, oy: h / 2 + cy * k };
    }
    const px = (v, lo) => v.ox + lo * v.k, py = (v, la) => v.oy - la * v.k;
    function dessine() {
      const r = cv.getBoundingClientRect(), dpr = Math.min(2, window.devicePixelRatio || 1);
      const w = Math.max(10, Math.round(r.width)), h = Math.max(10, Math.round(r.height));
      if (cv.width !== w * dpr || cv.height !== h * dpr) { cv.width = w * dpr; cv.height = h * dpr; }
      const g = cv.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0);
      const st = getComputedStyle(el), col = n => st.getPropertyValue(n).trim();
      g.fillStyle = col('--skc-mer') || '#0b1620'; g.fillRect(0, 0, w, h);
      vue = vue || ajuste(w, h);
      const v = vue;
      q('.skc-hors').textContent = hors && !monde ? f(L().hors, hors) : '';
      // Land.
      g.fillStyle = col('--skc-terre') || '#1c2b38'; g.strokeStyle = col('--skc-cote') || '#2e4457'; g.lineWidth = 1;
      if (terres) for (const ring of terres) {
        g.beginPath();
        for (let i = 0; i + 1 < ring.length; i += 2) { const X = px(v, ring[i]), Y = py(v, ring[i + 1]); if (i === 0) g.moveTo(X, Y); else g.lineTo(X, Y); }
        g.closePath(); g.fill(); g.stroke();
      }
      // The grid: fields (20° × 10°) always, squares (2° × 1°) when they are big enough to read.
      g.strokeStyle = col('--skc-grille') || 'rgba(150,180,210,.16)'; g.fillStyle = col('--skc-texte') || '#9fb3c6'; g.font = '10px ui-monospace,monospace'; g.lineWidth = 1;
      for (let lo = -180; lo <= 180; lo += FIELD_COL) { g.beginPath(); g.moveTo(px(v, lo), 0); g.lineTo(px(v, lo), h); g.stroke(); }
      for (let la = -90; la <= 90; la += FIELD_ROW) { g.beginPath(); g.moveTo(0, py(v, la)); g.lineTo(w, py(v, la)); g.stroke(); }
      if (v.k * 2 >= 14) {
        g.globalAlpha = .5;
        for (let lo = -180; lo < 180; lo += 2) { const X = px(v, lo); if (X < 0 || X > w) continue; g.beginPath(); g.moveTo(X, 0); g.lineTo(X, h); g.stroke(); }
        for (let la = -90; la < 90; la += 1) { const Y = py(v, la); if (Y < 0 || Y > h) continue; g.beginPath(); g.moveTo(0, Y); g.lineTo(w, Y); g.stroke(); }
        g.globalAlpha = 1;
      }
      if (v.k * FIELD_COL >= 60) for (let a = 0; a < 18; a++) for (let b = 0; b < 18; b++) {
        const X = px(v, -180 + a * 20) + 3, Y = py(v, -90 + b * 10 + 10) + 11;
        if (X > -20 && X < w && Y > 0 && Y < h + 12) { g.globalAlpha = .5; g.fillText(String.fromCharCode(65 + a) + String.fromCharCode(65 + b), X, Y); g.globalAlpha = 1; }
      }
      // The squares: a ramp of one hue, brighter with more stations (plus the count when the cell is big).
      const acc = col('--skc-acc') || '#36C5F0', cs = (d && d.carres) || [];
      const max = Math.max(1, ...cs.map(c => c.n));
      for (const c of cs) {
        const [lo, la] = sqLonLat(c.sq), X = px(v, lo), Y = py(v, la + 1), W = Math.max(5, v.k * 2), H = Math.max(4, v.k);
        const t = Math.log(1 + c.n) / Math.log(1 + max);
        g.globalAlpha = .28 + .62 * t; g.fillStyle = acc; g.fillRect(X, Y, W, H); g.globalAlpha = 1;
        g.strokeStyle = c.sq === pin || c.sq === chaud ? '#fff' : acc; g.lineWidth = c.sq === pin || c.sq === chaud ? 2 : 1; g.strokeRect(X + .5, Y + .5, W - 1, H - 1);
        if (W > 22 && H > 12) { g.fillStyle = '#04080C'; g.font = 'bold 11px ui-monospace,monospace'; g.fillText(c.n, X + 3, Y + 12); }
      }
      // The station's own square.
      if (sqValide(mon())) {
        const [lo, la] = sqLonLat(mon()), X = px(v, lo), Y = py(v, la + 1), W = Math.max(5, v.k * 2), H = Math.max(5, v.k);
        g.strokeStyle = col('--skc-moi') || '#FFD166'; g.lineWidth = 2; g.setLineDash([4, 3]); g.strokeRect(X - 1, Y - 1, W + 2, H + 2); g.setLineDash([]);
      }
      if (!cs.length) {
        g.fillStyle = col('--skc-texte') || '#9fb3c6'; g.font = '12px system-ui,sans-serif';
        const t = L().aucun; const mots = t.split(' '); let ligne = '', y = h / 2 - 12;
        for (const m of mots) { if (g.measureText(ligne + m).width > w - 40) { g.fillText(ligne, 20, y); y += 16; ligne = ''; } ligne += m + ' '; }
        g.fillText(ligne, 20, y);
      }
    }
    function carreSous(ev) {
      const r = cv.getBoundingClientRect(), v = vue; if (!v || !d) return null;
      const lo = (ev.clientX - r.left - v.ox) / v.k, la = (v.oy - (ev.clientY - r.top)) / v.k;
      const c = String.fromCharCode(65 + Math.floor((lo + 180) / 20)) + String.fromCharCode(65 + Math.floor((la + 90) / 10)) + Math.floor(((lo + 180) % 20) / 2) + Math.floor((la + 90) % 10);
      return d.carres.find(x => x.sq === c) || null;
    }
    function infoCarre(sq) {
      const c = d && d.carres.find(x => x.sq === sq);
      bulle.textContent = c ? f(L().locl, c.sq, c.n) + ' — ' + c.calls.join(' ') + (c.src && c.src.length ? ' · ' + f(L().src, c.src.join(', ')) : '') : '';
      bulle.classList.toggle('on', !!c);
    }
    cv.onmousemove = ev => { const c = carreSous(ev); const n = c ? c.sq : ''; if (n !== chaud) { chaud = n; dessine(); } if (!pin) infoCarre(n); };
    cv.onmouseleave = () => { chaud = ''; if (!pin) infoCarre(''); dessine(); };
    cv.onclick = ev => { const c = carreSous(ev); pin = c && c.sq !== pin ? c.sq : ''; infoCarre(pin || (c ? c.sq : '')); dessine(); };
    if (window.ResizeObserver) new ResizeObserver(() => { vue = null; if (d) dessine(); }).observe(cv);
    // A narrow page (SatMe-PC's column): the map above, the lists below.
    if (window.ResizeObserver) new ResizeObserver(() => el.classList.toggle('skc-etroit', el.clientWidth > 0 && el.clientWidth < 620)).observe(el);

    function rafraichis() {
      if (attend) return Promise.resolve();
      attend = true;
      return o.get(o.url + '?periode=' + periode).then(j => { d = j; vue = null; rend(); }).catch(() => { }).finally(() => { attend = false; });
    }
    rend(); rafraichis();
    return { rafraichis, rend, dessine };
  }

  return { lisibilite, mot, legende, edite, fermeEditeur, stats, esc, L, reglage: o => { if (o.langue) langue = o.langue; } };
})();
