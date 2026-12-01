// Mapa 3D de Ruta 3D. Kotlin llama a init(cfg), setCamera(...) y applySettings(s);
// este archivo avisa a Kotlin con NavBridge.post(evento, detalle):
//   "ready"   la página y MapLibre están cargados (Kotlin responde con init)
//   "loaded"  el mapa terminó de cargar
//   "error"   no se pudo cargar o se perdió el mapa: "style[:mensaje]" falló el estilo;
//             "timeout" no cargó a tiempo; "maplibre" no está la biblioteca; "webgl:mensaje" el
//             teléfono no pudo crear el mapa; "contextlost" se perdió el contexto WebGL
//   "fps"     cuadros por segundo de 1 s de mapa en movimiento (nunca con el mapa quieto)
//   "camera"  "lat,lon,bearing,pitch,zoom" al terminar cada movimiento
//   "userdrag" el usuario arrastró o giró el mapa con el dedo (no un movimiento del programa)
'use strict';

var map = null;
var loaded = false;
var failed = false;
var settings = null;
var fpsOn = false;
var moving = false;
var LOAD_TIMEOUT_MS = 25000;

function post(event, detail) {
  if (window.NavBridge) window.NavBridge.post(event, String(detail === undefined ? '' : detail));
}

function fail(reason) {
  if (loaded || failed) return;
  failed = true;
  post('error', reason);
}

function init(cfg) {
  settings = cfg;
  // El plazo va primero: pase lo que pase después, la pantalla nunca queda cargando para siempre.
  setTimeout(function () { fail('timeout'); }, LOAD_TIMEOUT_MS);
  if (typeof maplibregl === 'undefined') {
    fail('maplibre');
    return;
  }
  try {
    map = new maplibregl.Map({
      container: 'map',
      style: cfg.styleUrl,
      center: cfg.center, // [lon, lat]: la cámara inicial la decide Kotlin.
      zoom: 14,
      pitch: 60,
      maxPitch: cfg.maxPitch,
      // La atribución la dibuja la app (siempre visible), no MapLibre.
      attributionControl: false,
    });
  } catch (e) {
    // Sin WebGL (o sin memoria para el contexto) MapLibre lanza al crear el mapa.
    map = null;
    fail('webgl:' + ((e && e.message) || e));
    return;
  }
  diagInstall();
  map.on('error', function (e) {
    // Sin sourceId es el estilo: sin él no hay mapa. Una tesela que falla no tumba el mapa.
    var msg = e.error && e.error.message;
    if (!e.sourceId) fail(msg ? 'style:' + msg : 'style');
    else console.warn('tesela', e.sourceId, msg);
  });
  // El contexto WebGL se puede perder (memoria, otra app); MapLibre lo recupera solo. Se avisa para
  // que se vea, y al recuperarse se vuelve a avisar "loaded" para quitar el error.
  map.on('webglcontextlost', function () { post('error', 'contextlost'); });
  map.on('webglcontextrestored', function () { if (loaded) post('loaded', ''); });
  map.on('movestart', function () { moving = true; });
  // Si el contenedor cambia de tamaño (el WebView se mide tarde, rotación), se ajusta el lienzo.
  var fit = function () { if (map) map.resize(); };
  window.addEventListener('resize', fit);
  if (window.ResizeObserver) new ResizeObserver(fit).observe(document.getElementById('map'));
  map.on('load', function () {
    applyPalette(map);
    addTerrain(settings.terrain);
    addBridgesAndTunnels();
    setBuildings(settings.buildings3d);
    // Si llega tarde (tras "timeout"), igual se avisa: la pantalla vuelve al mapa.
    loaded = true;
    map.resize();
    post('loaded', '');
  });
  // originalEvent existe sólo si el gesto lo hizo el usuario; jumpTo/easeTo de Kotlin no lo tienen.
  ['dragstart', 'rotatestart', 'pitchstart'].forEach(function (name) {
    map.on(name, function (e) { if (e.originalEvent) post('userdrag', name); });
  });
  map.on('moveend', function () {
    moving = false;
    var c = map.getCenter();
    post('camera', [c.lat, c.lng, map.getBearing(), map.getPitch(), map.getZoom()].join(','));
  });
  setFps(cfg.showFps);
}

// Relieve: una fuente raster-dem para el terreno y otra igual para el sombreado
// (MapLibre recomienda no compartirlas).
function addTerrain(t) {
  var dem = { type: 'raster-dem', tiles: [t.url], encoding: t.encoding, tileSize: t.tileSize, maxzoom: t.maxzoom };
  map.addSource('nav-relieve', dem);
  map.addSource('nav-sombreado', Object.assign({}, dem));
  map.addLayer({
    id: 'nav-sombreado', type: 'hillshade', source: 'nav-sombreado',
    paint: { 'hillshade-exaggeration': 0.35, 'hillshade-shadow-color': '#0e0e10' },
  }, hillshadeBefore());
  map.setTerrain({ source: 'nav-relieve', exaggeration: t.exaggeration });
  map.setSky({
    'sky-color': '#1E1E22', 'horizon-color': '#3A3A40', 'fog-color': '#26262B',
    'sky-horizon-blend': 0.6, 'horizon-fog-blend': 0.5, 'fog-ground-blend': 0.6, 'atmosphere-blend': 0.6,
  });
}

// Puentes y túneles sobre la capa "transportation" (esquema OpenMapTiles): brunnel dice si es
// puente o túnel y layer su nivel; los niveles altos se dibujan encima y con más sombra.
// Sólo clases de calle que el estilo liberty dibuja a ese zoom (sin senderos, huellas ni vías férreas).
var ROAD_GROUPS = [
  { name: 'principales', classes: ['motorway', 'trunk', 'primary', 'secondary', 'tertiary'], minzoom: 12 },
  { name: 'calles', classes: ['minor'], minzoom: 13.5 },
  { name: 'servicio', classes: ['service'], minzoom: 15.5 },
];

function addBridgesAndTunnels() {
  var src = sourceOfLayer('transportation');
  if (!src) return;
  var level = ['number', ['get', 'layer'], 1];
  var beforeBridges = firstLayerWithPrefix('bridge_') || firstSymbolLayer();

  // Primero todas las sombras y después todos los bordes: una sombra nunca tapa un borde.
  ROAD_GROUPS.forEach(function (g) {
    map.addLayer(Object.assign({}, roadLayer(src, g, 'bridge', level), {
      id: 'nav-puentes-sombra-' + g.name,
      paint: {
        'line-color': 'rgba(0,0,0,0.45)', 'line-blur': 3, 'line-translate': [3, 4],
        'line-width': ['interpolate', ['exponential', 1.2], ['zoom'], 12, ['+', 2, level], 20, ['+', 24, ['*', 4, level]]],
      },
    }), beforeBridges);
  });
  ROAD_GROUPS.forEach(function (g) {
    map.addLayer(Object.assign({}, roadLayer(src, g, 'bridge', level), {
      id: 'nav-puentes-borde-' + g.name,
      paint: {
        'line-color': '#9C9CA6', 'line-opacity': 0.9,
        'line-width': ['interpolate', ['exponential', 1.2], ['zoom'], 12, 2, 20, 26],
      },
    }), beforeBridges);
  });

  // Túneles: las capas tunnel_* del estilo a media opacidad (respetando su aparición por zoom) y,
  // justo encima de la última, una línea punteada; quedan bajo las calles de superficie.
  var tunnels = map.getStyle().layers.filter(function (l) { return l.type === 'line' && l.id.indexOf('tunnel_') === 0; });
  tunnels.forEach(function (l) {
    var o = halfOpacity(map.getPaintProperty(l.id, 'line-opacity'));
    if (o !== null) map.setPaintProperty(l.id, 'line-opacity', o);
  });
  var afterTunnels = tunnels.length ? layerAfter(tunnels[tunnels.length - 1].id) : firstSymbolLayer();
  ROAD_GROUPS.forEach(function (g) {
    map.addLayer(Object.assign({}, roadLayer(src, g, 'tunnel', level), {
      id: 'nav-tuneles-' + g.name,
      paint: {
        'line-color': '#66666F', 'line-opacity': 0.5, 'line-dasharray': [2, 2],
        'line-width': ['interpolate', ['exponential', 1.2], ['zoom'], 12, 1, 20, 8],
      },
    }), afterTunnels);
  });
}

function roadLayer(src, group, brunnel, level) {
  return {
    type: 'line', source: src, 'source-layer': 'transportation', minzoom: group.minzoom,
    filter: ['all', ['==', ['get', 'brunnel'], brunnel], ['match', ['get', 'class'], group.classes, true, false]],
    layout: { 'line-cap': 'round', 'line-join': 'round', 'line-sort-key': level },
  };
}

// La mitad de la opacidad actual: un número, o las salidas de un interpolate por zoom (así se
// conserva la aparición gradual del estilo). null si es otra expresión: se deja como está.
function halfOpacity(o) {
  if (o === undefined || o === null) return 0.5;
  if (typeof o === 'number') return o * 0.5;
  if (Array.isArray(o) && o[0] === 'interpolate' && Array.isArray(o[2]) && o[2][0] === 'zoom') {
    var out = o.slice();
    for (var i = 4; i < out.length; i += 2) {
      if (typeof out[i] !== 'number') return null;
      out[i] = out[i] * 0.5;
    }
    return out;
  }
  return null;
}

function setBuildings(on) {
  map.getStyle().layers.forEach(function (l) {
    if (l.type === 'fill-extrusion') map.setLayoutProperty(l.id, 'visibility', on ? 'visible' : 'none');
  });
}

function sourceOfLayer(sourceLayer) {
  var l = map.getStyle().layers.find(function (x) { return x['source-layer'] === sourceLayer; });
  return l ? l.source : null;
}
// El sombreado va bajo el agua, los aeropuertos y todas las calles: no oscurece puentes ni caminos.
function hillshadeBefore() {
  var l = map.getStyle().layers.find(function (x) {
    return x['source-layer'] === 'waterway' || x['source-layer'] === 'transportation' ||
      x.id.indexOf('waterway') === 0 || x.id === 'aeroway_fill';
  });
  return l ? l.id : firstSymbolLayer();
}
function layerAfter(id) {
  var layers = map.getStyle().layers;
  var i = layers.findIndex(function (x) { return x.id === id; });
  return i >= 0 && i + 1 < layers.length ? layers[i + 1].id : undefined;
}
function firstLayerWithPrefix(prefix) {
  var l = map.getStyle().layers.find(function (x) { return x.id.indexOf(prefix) === 0; });
  return l ? l.id : undefined;
}
function firstSymbolLayer() {
  var l = map.getStyle().layers.find(function (x) { return x.type === 'symbol'; });
  return l ? l.id : undefined;
}

function setCamera(lat, lon, bearing, pitch, zoom, durationMs) {
  if (!map) return;
  var opts = { center: [lon, lat], bearing: bearing, pitch: pitch, zoom: zoom };
  if (durationMs > 0) map.easeTo(Object.assign(opts, { duration: durationMs, easing: function (t) { return t; } }));
  else map.jumpTo(opts);
}

function applySettings(s) {
  settings = Object.assign(settings || {}, s);
  if (settings.terrain) settings.terrain.exaggeration = s.exaggeration;
  if (!map) return;
  map.setMaxPitch(s.maxPitch);
  if (loaded) {
    map.setTerrain({ source: 'nav-relieve', exaggeration: s.exaggeration });
    setBuildings(s.buildings3d);
  }
  setFps(s.showFps);
}

// Cuadros por segundo con requestAnimationFrame mientras showFps esté activo. Sólo cuenta con el
// mapa cargado y en movimiento (movestart→moveend): quieto no dibuja y daría números sin sentido.
// Se informa cada 1 s acumulado de movimiento.
function setFps(on) {
  if (on === fpsOn) return;
  fpsOn = on;
  if (!on) return;
  var frames = 0;
  var elapsed = 0;
  var last = null; // instante del cuadro anterior en movimiento; null si el anterior no lo era
  function tick(now) {
    if (!fpsOn) return;
    if (loaded && moving) {
      if (last !== null) {
        frames++;
        elapsed += now - last;
      }
      last = now;
      if (elapsed >= 1000) {
        post('fps', (frames * 1000 / elapsed).toFixed(1));
        frames = 0;
        elapsed = 0;
      }
    } else {
      last = null;
    }
    requestAnimationFrame(tick);
  }
  requestAnimationFrame(tick);
}

// ---- DIAGNÓSTICO (temporal, quitar junto con DiagnosticPanel.kt) ----------------------------
var diag = { frames: 0, tiles: {}, errors: {}, lastErrors: [], skyOn: true, terrainOn: true };
var SKY = {
  'sky-color': '#1E1E22', 'horizon-color': '#3A3A40', 'fog-color': '#26262B',
  'sky-horizon-blend': 0.6, 'horizon-fog-blend': 0.5, 'fog-ground-blend': 0.6, 'atmosphere-blend': 0.6,
};

function diagInstall() {
  map.on('render', function () { diag.frames++; });
  map.on('sourcedata', function (e) {
    if (e.tile && e.sourceId) diag.tiles[e.sourceId] = (diag.tiles[e.sourceId] || 0) + 1;
  });
  map.on('error', function (e) {
    var id = e.sourceId || '(estilo)';
    diag.errors[id] = (diag.errors[id] || 0) + 1;
    var er = e.error || {};
    var host = '?';
    try { host = new URL(er.url || '').host || '?'; } catch (x) { /* sin URL */ }
    diag.lastErrors.push(id + ' host=' + host + ' http=' + (er.status === undefined ? '-' : er.status) +
      ' tile=' + (e.tile ? 'sí' : 'no') + ' ' + String(er.message || '').slice(0, 80));
    if (diag.lastErrors.length > 5) diag.lastErrors.shift();
  });
}

function diagGl() {
  var out = [];
  try {
    var c = document.createElement('canvas');
    var gl = c.getContext('webgl2'); var v = 2;
    if (!gl) { gl = c.getContext('webgl'); v = 1; }
    if (!gl) return ['WebGL: no disponible'];
    var ext = gl.getExtension('WEBGL_debug_renderer_info');
    out.push('WebGL versión: ' + v + ' (' + gl.getParameter(gl.VERSION) + ')');
    out.push('GL vendor: ' + (ext ? gl.getParameter(ext.UNMASKED_VENDOR_WEBGL) : gl.getParameter(gl.VENDOR) + ' (enmascarado)'));
    out.push('GL renderer: ' + (ext ? gl.getParameter(ext.UNMASKED_RENDERER_WEBGL) : gl.getParameter(gl.RENDERER) + ' (enmascarado)'));
    out.push('GL maxTextureSize: ' + gl.getParameter(gl.MAX_TEXTURE_SIZE));
  } catch (e) { out.push('WebGL error: ' + e); }
  return out;
}

function diagCounts(o) {
  var k = Object.keys(o);
  return k.length ? k.map(function (n) { return n + '=' + o[n]; }).join(' ') : '0';
}

function diagReport() {
  var L = ['== JS =='];
  try {
    L = L.concat(diagGl());
    if (!map) { L.push('map: null'); post('diag', L.join('\n')); return; }
    var cv = map.getCanvas(); var c = map.getCenter();
    L.push('isStyleLoaded: ' + map.isStyleLoaded() + ' · loaded(load): ' + loaded);
    L.push('canvas buffer: ' + cv.width + 'x' + cv.height);
    L.push('canvas client: ' + cv.clientWidth + 'x' + cv.clientHeight);
    var ct = document.getElementById('map');
    L.push('contenedor: ' + ct.clientWidth + 'x' + ct.clientHeight + ' · body ' + document.body.clientHeight + ' · html ' + document.documentElement.clientHeight);
    L.push('window inner: ' + window.innerWidth + 'x' + window.innerHeight + ' · dpr ' + window.devicePixelRatio);
    L.push('zoom ' + map.getZoom().toFixed(2) + ' · pitch ' + map.getPitch().toFixed(1) +
      ' · centro ' + c.lat.toFixed(5) + ',' + c.lng.toFixed(5));
    L.push('terreno: ' + (map.getTerrain() ? 'ON' : 'OFF') + ' · cielo: ' + (diag.skyOn ? 'ON' : 'OFF'));
    L.push('frames (render): ' + diag.frames);
    L.push('teselas por fuente: ' + diagCounts(diag.tiles));
    L.push('errores por fuente: ' + diagCounts(diag.errors));
    diag.lastErrors.forEach(function (x) { L.push('  err ' + x); });
    var hs = map.getLayer('nav-sombreado');
    L.push('sombreado: ' + (hs ? map.getLayoutProperty('nav-sombreado', 'visibility') || 'visible' : 'sin capa'));
  } catch (e) { L.push('diag error: ' + e); }
  post('diag', L.join('\n'));
}

function diagSet(name, on) {
  if (!map) return;
  try {
    if (name === 'terrain') {
      diag.terrainOn = on;
      var ex = settings && settings.terrain ? settings.terrain.exaggeration : 1;
      map.setTerrain(on ? { source: 'nav-relieve', exaggeration: ex } : null);
    } else if (name === 'sky') {
      diag.skyOn = on;
      map.setSky(on ? SKY : null);
    } else if (name === 'buildings') {
      setBuildings(on);
    } else if (name === 'hillshade') {
      if (map.getLayer('nav-sombreado')) map.setLayoutProperty('nav-sombreado', 'visibility', on ? 'visible' : 'none');
    }
  } catch (e) { console.error('diagSet ' + name + ': ' + e); }
}

function diagRepaint() {
  if (!map) return;
  map.resize();
  map.triggerRepaint();
}

post('ready', '');
