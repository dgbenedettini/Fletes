/**
 * Latitud Sur — Fletes (servidor de la app del chofer y de la pestaña Fletes del dashboard)
 *
 * Guarda fleteros, viajes, paradas, eventos (inicio / descarga / fin) y el recorrido GPS
 * en una planilla de Google privada. Proyecto separado de los otros Apps Script.
 *
 * Instalación (una sola vez):
 *  1) Ejecutá la función "configurar". Crea la planilla y muestra la LLAVE para el dashboard.
 *  2) Implementar > Nueva implementación > Aplicación web
 *     (Ejecutar como: yo / Quién tiene acceso: cualquier usuario).
 *  3) Copiá la URL de la aplicación web.
 *
 * Actualizar el dashboard al momento (botón "Traer datos del Excel ahora"):
 *  - Propiedad del script GITHUB_TOKEN: token de GitHub (fine-grained) con permiso
 *    "Actions: Read and write" SOLO sobre el repositorio Dashboard.
 *
 * Seguridad:
 *  - El dashboard usa la LLAVE (administración: crear viajes, ver recorridos).
 *  - El celular del chofer solo conoce el CÓDIGO de su viaje: con eso puede leer ese viaje
 *    y subir su recorrido, nada más.
 */
const PROPS = PropertiesService.getScriptProperties();
const TZ = 'America/Asuncion';

const HOJAS = {
  Fleteros: ['id', 'nombre', 'telefono', 'camion', 'chapa', 'capacidad', 'activo', 'notas', 'creado'],
  Viajes: ['numero', 'codigo', 'fecha', 'fletero_id', 'fletero', 'tarifa', 'litros', 'estado', 'km_cobrados',
           'notas', 'creado_por', 'creado', 'inicio', 'fin', 'km_app', 'ult_contacto', 'pagado'],
  Paradas: ['numero', 'orden', 'remito', 'cliente', 'estancia', 'litros'],
  Eventos: ['numero', 'id_local', 'tipo', 'parada', 't', 'lat', 'lon', 'km', 'recibido'],
  Puntos: ['numero', 'desde', 'hasta', 'n', 'datos'],
  Descuentos: ['numero', 'id', 'desde', 'hasta', 'km_tramo', 'km_directo', 'km_desc', 'motivo', 'creado']
};
const NUMERICOS = ['km_tramo', 'km_directo', 'km_desc', 'id', 'capacidad', 'numero', 'fletero_id', 'tarifa', 'litros', 'km_cobrados', 'inicio', 'fin',
                   'km_app', 'orden', 'id_local', 'parada', 't', 'lat', 'lon', 'km', 'desde', 'hasta', 'n'];

// ─────────────────────────── Instalación ───────────────────────────

function configurar() {
  let llave = PROPS.getProperty('LLAVE');
  if (!llave) {
    llave = (Utilities.getUuid() + Utilities.getUuid()).replace(/-/g, '');
    PROPS.setProperty('LLAVE', llave);
  }
  let id = PROPS.getProperty('PLANILLA');
  let ss = null;
  if (id) { try { ss = SpreadsheetApp.openById(id); } catch (e) { ss = null; } }
  if (!ss) {
    ss = SpreadsheetApp.create('Latitud Sur - Fletes (no editar a mano)');
    PROPS.setProperty('PLANILLA', ss.getId());
  }
  Object.keys(HOJAS).forEach(function (n) {
    let h = ss.getSheetByName(n);
    if (!h) h = ss.insertSheet(n);
    h.getRange(1, 1, 1, HOJAS[n].length).setValues([HOJAS[n]]).setFontWeight('bold');
    h.setFrozenRows(1);
    h.getRange('A:Z').setNumberFormat('@'); // todo como texto: Sheets no convierte remitos ni códigos
  });
  const hoja1 = ss.getSheetByName('Hoja 1') || ss.getSheetByName('Sheet1');
  if (hoja1 && ss.getSheets().length > 1) ss.deleteSheet(hoja1);
  Logger.log('PLANILLA: ' + ss.getUrl());
  Logger.log('LLAVE PARA GITHUB (secreto FLETES_TOKEN): ' + llave);
}

// ─────────────────────────── Entrada ───────────────────────────

function doGet() {
  return responder({ ok: true, servicio: 'fletes Latitud Sur' });
}

function doPost(e) {
  try {
    const req = JSON.parse((e && e.postData && e.postData.contents) || '{}');
    const acc = String(req.accion || '');
    const lock = LockService.getScriptLock();
    lock.waitLock(20000);
    try {
      // Celular del chofer (con el código de su viaje)
      if (acc === 'viaje') return responder(chViaje(req));
      if (acc === 'eventos') return responder(chEventos(req));
      if (acc === 'puntos') return responder(chPuntos(req));
      // Dashboard (con la llave)
      const llave = PROPS.getProperty('LLAVE');
      if (!llave || req.token !== llave) return responder({ ok: false, error: 'no autorizado' });
      if (acc === 'listar') return responder(adListar());
      if (acc === 'guardar_fletero') return responder(adGuardarFletero(req.fletero || {}));
      if (acc === 'eliminar_fletero') return responder(adEliminarFletero(Number(req.id)));
      if (acc === 'actualizar_dashboard') return responder(adActualizarDashboard());
      if (acc === 'crear_viaje') return responder(adCrearViaje(req.viaje || {}));
      if (acc === 'editar_viaje') return responder(adEditarViaje(req.viaje || {}));
      if (acc === 'puntos_viaje') return responder(adPuntos(Number(req.numero)));
      if (acc === 'guardar_descuento') return responder(adGuardarDescuento(req.descuento || {}));
      if (acc === 'borrar_descuento') return responder(adBorrarDescuento(Number(req.numero), Number(req.id)));
      return responder({ ok: false, error: 'acción desconocida' });
    } finally {
      lock.releaseLock();
    }
  } catch (err) {
    return responder({ ok: false, error: String(err && err.message || err) });
  }
}

// ─────────────────────────── Celular del chofer ───────────────────────────

function viajePorCodigo(codigo) {
  const c = String(codigo || '').trim().toUpperCase();
  if (!c) return null;
  const v = leer('Viajes').filter(function (x) { return String(x.codigo).toUpperCase() === c; })[0];
  return v && v.estado !== 'anulado' ? v : null;
}

function chViaje(req) {
  const v = viajePorCodigo(req.codigo);
  if (!v) return { ok: false, error: 'No existe un viaje con ese código (o fue anulado).' };
  const paradas = leer('Paradas').filter(function (p) { return p.numero === v.numero; })
    .sort(function (a, b) { return a.orden - b.orden; })
    .map(function (p) {
      return { n: p.orden, remito: p.remito, cliente: p.cliente, estancia: p.estancia, litros: p.litros || 0 };
    });
  actualizar('Viajes', 'numero', v.numero, { ult_contacto: ahora() });
  return { ok: true, viaje: {
    numero: pad(v.numero), codigo: v.codigo, fecha: v.fecha, fletero: v.fletero,
    litros: v.litros || 0, paradas: paradas
  } };
}

function chEventos(req) {
  const v = viajePorCodigo(req.codigo);
  if (!v) return { ok: false, error: 'viaje inexistente' };
  const clave = 'E:' + v.numero;
  let ultimo = Number(PROPS.getProperty(clave) || 0);
  const cambios = { ult_contacto: ahora() };
  (req.eventos || []).forEach(function (ev) {
    const id = Number(ev.id);
    if (!(id > ultimo)) return; // ya recibido (reintento del celular)
    agregar('Eventos', {
      numero: v.numero, id_local: id, tipo: String(ev.tipo || '').slice(0, 20), parada: Number(ev.parada) || 0,
      t: Number(ev.t) || 0, lat: num(ev.lat), lon: num(ev.lon), km: num(ev.km), recibido: ahora()
    });
    if (ev.tipo === 'inicio') { cambios.estado = 'en_curso'; cambios.inicio = Number(ev.t) || ''; }
    if (ev.tipo === 'fin' || ev.tipo === 'fin_auto') {
      cambios.estado = 'finalizado'; cambios.fin = Number(ev.t) || ''; cambios.km_app = num(ev.km);
    }
    ultimo = id;
  });
  PROPS.setProperty(clave, String(ultimo));
  actualizar('Viajes', 'numero', v.numero, cambios);
  return { ok: true, hasta: ultimo };
}

function chPuntos(req) {
  const v = viajePorCodigo(req.codigo);
  if (!v) return { ok: false, error: 'viaje inexistente' };
  const clave = 'P:' + v.numero;
  const ultimo = Number(PROPS.getProperty(clave) || 0);
  const nuevos = (req.p || []).filter(function (p) { return Array.isArray(p) && Number(p[0]) > ultimo; })
    .map(function (p) { return [Number(p[0]), Number(p[1]), num(p[2]), num(p[3]), Number(p[4]) || 0, Number(p[5]) || 0]; });
  const cambios = { ult_contacto: ahora() };
  if (nuevos.length) {
    const hasta = nuevos[nuevos.length - 1][0];
    agregar('Puntos', { numero: v.numero, desde: nuevos[0][0], hasta: hasta, n: nuevos.length, datos: JSON.stringify(nuevos) });
    PROPS.setProperty(clave, String(hasta));
    if (v.estado === 'pendiente') cambios.estado = 'en_curso';
  }
  actualizar('Viajes', 'numero', v.numero, cambios);
  return { ok: true, recibidos: nuevos.length };
}

// ─────────────────────────── Dashboard ───────────────────────────

function adListar() {
  const paradas = leer('Paradas'), eventos = leer('Eventos'), descuentos = leer('Descuentos');
  const puntosN = {};
  leer('Puntos').forEach(function (p) { puntosN[p.numero] = (puntosN[p.numero] || 0) + (p.n || 0); });
  const viajes = leer('Viajes').map(function (v) {
    v.paradas = paradas.filter(function (p) { return p.numero === v.numero; })
      .sort(function (a, b) { return a.orden - b.orden; });
    v.eventos = eventos.filter(function (e) { return e.numero === v.numero; })
      .sort(function (a, b) { return a.id_local - b.id_local; });
    v.puntos = puntosN[v.numero] || 0;
    v.descuentos = descuentos.filter(function (d) { return d.numero === v.numero; })
      .sort(function (a, b) { return a.desde - b.desde; });
    return v;
  });
  return { ok: true, fleteros: leer('Fleteros'), viajes: viajes };
}

function adGuardarFletero(f) {
  const datos = {
    nombre: texto(f.nombre, 80), telefono: texto(f.telefono, 30), camion: texto(f.camion, 60),
    chapa: texto(f.chapa, 20), capacidad: num(f.capacidad), activo: f.activo === false ? 'no' : 'si',
    notas: texto(f.notas, 200)
  };
  if (!datos.nombre) return { ok: false, error: 'Falta el nombre del fletero' };
  const id = Number(f.id) || 0;
  if (id && leer('Fleteros').some(function (x) { return x.id === id; })) {
    actualizar('Fleteros', 'id', id, datos);
    return { ok: true, id: id };
  }
  const nuevo = maximo('Fleteros', 'id') + 1;
  datos.id = nuevo;
  datos.creado = ahora();
  agregar('Fleteros', datos);
  return { ok: true, id: nuevo };
}

/** Sin viajes: se borra. Con viajes: queda oculto (los viajes conservan su nombre e historial). */
function adEliminarFletero(id) {
  if (!leer('Fleteros').some(function (x) { return x.id === id; })) return { ok: false, error: 'fletero inexistente' };
  const usado = leer('Viajes').some(function (v) { return v.fletero_id === id; });
  if (usado) actualizar('Fleteros', 'id', id, { activo: 'eliminado' });
  else borrarFilas('Fleteros', 'id', id);
  return { ok: true, borrado: !usado };
}

/** Dispara la actualización del dashboard en GitHub (la misma de las 7, 12 y 18 h). */
function adActualizarDashboard() {
  const tk = PROPS.getProperty('GITHUB_TOKEN');
  if (!tk) return { ok: false, error: 'Falta configurar GITHUB_TOKEN en el Apps Script de Fletes' };
  const ult = Number(PROPS.getProperty('ULT_DISPARO') || 0);
  if (Date.now() - ult < 3 * 60 * 1000) return { ok: true, yaEnCurso: true };
  const r = UrlFetchApp.fetch('https://api.github.com/repos/dgbenedettini/Dashboard/actions/workflows/actualizar_dashboard.yml/dispatches', {
    method: 'post', contentType: 'application/json', muteHttpExceptions: true,
    headers: { Authorization: 'Bearer ' + tk, Accept: 'application/vnd.github+json', 'X-GitHub-Api-Version': '2022-11-28' },
    payload: JSON.stringify({ ref: 'main' })
  });
  if (r.getResponseCode() !== 204) return { ok: false, error: 'GitHub respondió ' + r.getResponseCode() };
  PROPS.setProperty('ULT_DISPARO', String(Date.now()));
  return { ok: true };
}

function adCrearViaje(v) {
  const fl = leer('Fleteros').filter(function (x) { return x.id === Number(v.fletero_id) && x.activo !== 'eliminado'; })[0];
  if (!fl) return { ok: false, error: 'Elegí un fletero' };
  const paradas = (v.paradas || []).filter(function (p) { return p && (p.remito || p.estancia); });
  if (!paradas.length) return { ok: false, error: 'El viaje no tiene remitos' };
  const numero = maximo('Viajes', 'numero') + 1;
  const codigo = pad(numero) + '-' + aleatorio(4);
  let litros = 0;
  paradas.forEach(function (p, i) {
    const l = num(p.litros) || 0;
    litros += l;
    agregar('Paradas', { numero: numero, orden: i + 1, remito: texto(p.remito, 30), cliente: texto(p.cliente, 80),
                         estancia: texto(p.estancia, 80), litros: l });
  });
  agregar('Viajes', {
    numero: numero, codigo: codigo, fecha: texto(v.fecha, 10), fletero_id: fl.id, fletero: fl.nombre,
    tarifa: num(v.tarifa), litros: litros, estado: 'pendiente', km_cobrados: '', notas: texto(v.notas, 300),
    creado_por: texto(v.creado_por, 40), creado: ahora(), inicio: '', fin: '', km_app: '', ult_contacto: ''
  });
  return { ok: true, numero: numero, codigo: codigo };
}

function adEditarViaje(v) {
  const numero = Number(v.numero);
  const actual = leer('Viajes').filter(function (x) { return x.numero === numero; })[0];
  if (!actual) return { ok: false, error: 'viaje inexistente' };
  const cambios = {};
  if ('km_cobrados' in v) cambios.km_cobrados = num(v.km_cobrados);
  if ('tarifa' in v) cambios.tarifa = num(v.tarifa);
  if ('notas' in v) cambios.notas = texto(v.notas, 300);
  if ('fecha' in v) cambios.fecha = texto(v.fecha, 10);
  if ('pagado' in v) cambios.pagado = texto(v.pagado, 10); // fecha de pago; vacio = no pagado
  if (v.estado === 'anulado' || (v.estado === 'pendiente' && actual.estado === 'anulado')) cambios.estado = v.estado;
  if (v.fletero_id) {
    const fl = leer('Fleteros').filter(function (x) { return x.id === Number(v.fletero_id); })[0];
    if (fl) { cambios.fletero_id = fl.id; cambios.fletero = fl.nombre; }
  }
  // Las paradas se pueden cambiar solo si el viaje todavía no empezó
  if (Array.isArray(v.paradas) && actual.estado === 'pendiente') {
    borrarFilas('Paradas', 'numero', numero);
    let litros = 0;
    v.paradas.filter(function (p) { return p && (p.remito || p.estancia); }).forEach(function (p, i) {
      const l = num(p.litros) || 0;
      litros += l;
      agregar('Paradas', { numero: numero, orden: i + 1, remito: texto(p.remito, 30), cliente: texto(p.cliente, 80),
                           estancia: texto(p.estancia, 80), litros: l });
    });
    cambios.litros = litros;
  }
  actualizar('Viajes', 'numero', numero, cambios);
  return { ok: true };
}

/** Desvío a descontar: tramo del recorrido (ids de puntos desde..hasta) y km a restar. */
function adGuardarDescuento(d) {
  const numero = Number(d.numero);
  if (!leer('Viajes').some(function (v) { return v.numero === numero; })) return { ok: false, error: 'viaje inexistente' };
  const kmDesc = num(d.km_desc);
  if (!(kmDesc > 0)) return { ok: false, error: 'Los km a descontar tienen que ser mayores a cero' };
  const id = leer('Descuentos').reduce(function (m, x) { return Math.max(m, x.id || 0); }, 0) + 1;
  agregar('Descuentos', { numero: numero, id: id, desde: Number(d.desde) || 0, hasta: Number(d.hasta) || 0,
    km_tramo: num(d.km_tramo), km_directo: num(d.km_directo), km_desc: kmDesc, motivo: texto(d.motivo, 200), creado: ahora() });
  return { ok: true, id: id };
}

function adBorrarDescuento(numero, id) {
  const h = hoja('Descuentos'), cols = HOJAS.Descuentos;
  const n = h.getLastRow() - 1;
  if (n <= 0) return { ok: false, error: 'descuento inexistente' };
  const filas = h.getRange(2, 1, n, cols.length).getValues();
  for (let i = n - 1; i >= 0; i--) {
    if (Number(filas[i][0]) === numero && Number(filas[i][1]) === id) { h.deleteRow(i + 2); return { ok: true }; }
  }
  return { ok: false, error: 'descuento inexistente' };
}

/** Recorrido completo de un viaje: [[id, t, lat, lon, precision, km/h], ...] */
function adPuntos(numero) {
  const filas = leer('Puntos').filter(function (p) { return p.numero === numero; })
    .sort(function (a, b) { return a.desde - b.desde; });
  let out = [];
  filas.forEach(function (f) { try { out = out.concat(JSON.parse(f.datos)); } catch (e) {} });
  return { ok: true, numero: numero, puntos: out };
}

// ─────────────────────────── Planilla ───────────────────────────

function planilla() {
  const id = PROPS.getProperty('PLANILLA');
  if (!id) throw new Error('Falta ejecutar "configurar"');
  return SpreadsheetApp.openById(id);
}

function hoja(nombre) {
  const ss = planilla();
  let h = ss.getSheetByName(nombre);
  if (h && h.getLastColumn() < HOJAS[nombre].length) { // columna nueva de una version posterior
    const antes = h.getLastColumn();
    h.getRange(1, antes + 1, h.getMaxRows(), HOJAS[nombre].length - antes).setNumberFormat('@');
    h.getRange(1, 1, 1, HOJAS[nombre].length).setValues([HOJAS[nombre]]).setFontWeight('bold');
  }
  if (!h) { // hoja nueva de una version posterior: se crea sola
    h = ss.insertSheet(nombre);
    h.getRange(1, 1, 1, HOJAS[nombre].length).setValues([HOJAS[nombre]]).setFontWeight('bold');
    h.setFrozenRows(1);
    h.getRange('A:Z').setNumberFormat('@');
  }
  return h;
}

function leer(nombre) {
  const h = hoja(nombre), cols = HOJAS[nombre];
  const n = h.getLastRow() - 1;
  if (n <= 0) return [];
  return h.getRange(2, 1, n, cols.length).getValues().map(function (fila) {
    const o = {};
    cols.forEach(function (c, i) {
      let val = fila[i];
      // La planilla a veces convierte "15/12/2026" en fecha: se vuelve a texto
      if (val instanceof Date) val = Utilities.formatDate(val, TZ, c === 'fecha' ? 'dd/MM/yyyy' : 'yyyy-MM-dd HH:mm:ss');
      o[c] = NUMERICOS.indexOf(c) >= 0 ? (val === '' || val === null ? '' : Number(val)) : String(val);
    });
    return o;
  });
}

function agregar(nombre, obj) {
  const cols = HOJAS[nombre];
  const h = hoja(nombre);
  const fila = h.getLastRow() + 1;
  const rango = h.getRange(fila, 1, 1, cols.length);
  rango.setNumberFormat('@'); // texto: que la planilla no convierta fechas ni remitos
  rango.setValues([cols.map(function (c) {
    const v = obj[c];
    return v === undefined || v === null ? '' : String(v);
  })]);
}

function actualizar(nombre, clave, valor, cambios) {
  const ks = Object.keys(cambios);
  if (!ks.length) return;
  const h = hoja(nombre), cols = HOJAS[nombre];
  const n = h.getLastRow() - 1;
  if (n <= 0) return;
  const ci = cols.indexOf(clave);
  const claves = h.getRange(2, ci + 1, n, 1).getValues();
  for (let i = 0; i < n; i++) {
    if (String(claves[i][0]) === String(valor)) {
      ks.forEach(function (k) {
        const j = cols.indexOf(k);
        if (j >= 0) h.getRange(i + 2, j + 1).setValue(cambios[k] === null || cambios[k] === undefined ? '' : String(cambios[k]));
      });
      return;
    }
  }
}

function borrarFilas(nombre, clave, valor) {
  const h = hoja(nombre), cols = HOJAS[nombre];
  const n = h.getLastRow() - 1;
  if (n <= 0) return;
  const ci = cols.indexOf(clave);
  const claves = h.getRange(2, ci + 1, n, 1).getValues();
  for (let i = n - 1; i >= 0; i--) if (String(claves[i][0]) === String(valor)) h.deleteRow(i + 2);
}

function maximo(nombre, col) {
  return leer(nombre).reduce(function (m, x) { return Math.max(m, Number(x[col]) || 0); }, 0);
}

// ─────────────────────────── Utilidades ───────────────────────────

function responder(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}
function ahora() { return Utilities.formatDate(new Date(), TZ, 'yyyy-MM-dd HH:mm:ss'); }
function pad(n) { return ('0000' + n).slice(-4); }
function num(v) { const x = Number(v); return v === '' || v === null || v === undefined || isNaN(x) ? '' : x; }
function texto(v, max) { return String(v === undefined || v === null ? '' : v).trim().slice(0, max || 100); }
function aleatorio(n) {
  const letras = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; // sin 0/O ni 1/I para no confundir
  let s = '';
  for (let i = 0; i < n; i++) s += letras.charAt(Math.floor(Math.random() * letras.length));
  return s;
}
