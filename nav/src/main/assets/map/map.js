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
//   "longpress" "lat,lon" donde el usuario mantuvo apretado el mapa (elige el destino)
// Kotlin también llama a setRoute(coords, flecha, rumbo), clearRoute(), setDestination(punto) y
// setPuck(lat, lon, precisión, rumbo, visible) (punto de ubicación con el usuario quieto);
// el auto 3D, la burbuja de velocidad y el nombre de la vía están en car.js (setCar, setSpeed,
// eventos "road" y "carfail").
'use strict';

var map = null;
var loaded = false;
var failed = false;
var settings = null;
var fpsOn = false;
var moving = false;
var LOAD_TIMEOUT_MS = 25000;
// Ruta, flecha y destino pedidos por Kotlin; se dibujan al cargar si llegan antes.
var routeData = { coords: null, arrow: null, bearing: 0, dest: null };
var LONG_PRESS_MS = 600;
var lastLongPress = 0;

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
      // Tope de densidad según la calidad: a dpr 3.25 el lienzo era 1199x2652 y ALTA iba a 21 fps.
      pixelRatio: pixelRatioFor(cfg.pixelRatio),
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
    addRouteLayers();
    carInstall(map, settings.car3d); // arriba de todo: el auto tapa calles, ruta y textos
    // Si llega tarde (tras "timeout"), igual se avisa: la pantalla vuelve al mapa.
    loaded = true;
    map.resize();
    post('loaded', '');
  });
  // originalEvent existe sólo si el gesto lo hizo el usuario; jumpTo/easeTo de Kotlin no lo tienen.
  ['dragstart', 'rotatestart', 'pitchstart'].forEach(function (name) {
    map.on(name, function (e) { if (e.originalEvent) post('userdrag', name); });
  });
  installLongPress();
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
  if (s.pixelRatio) map.setPixelRatio(pixelRatioFor(s.pixelRatio));
  if (loaded) {
    map.setTerrain({ source: 'nav-relieve', exaggeration: s.exaggeration });
    setBuildings(s.buildings3d);
    carSetEnabled(s.car3d);
  }
  setFps(s.showFps);
}

// Densidad del lienzo: la del teléfono, pero nunca más que el tope de la calidad.
function pixelRatioFor(cap) {
  var dpr = window.devicePixelRatio || 1;
  return cap > 0 ? Math.min(dpr, cap) : dpr;
}

// ---- Destino y ruta -------------------------------------------------------------------------

// Mantener apretado el mapa elige el destino. MapLibre emite "contextmenu" (en el teléfono, con el
// toque largo); por si el WebView no lo manda, también se mide el toque de un dedo quieto 600 ms.
// Los dos caminos no avisan dos veces el mismo toque.
function installLongPress() {
  var emit = function (lngLat) {
    var now = Date.now();
    if (now - lastLongPress < 1000) return;
    lastLongPress = now;
    post('longpress', lngLat.lat + ',' + lngLat.lng);
  };
  map.on('contextmenu', function (e) { emit(e.lngLat); });
  var timer = null;
  var start = null;
  var cancel = function () { if (timer) clearTimeout(timer); timer = null; };
  map.on('touchstart', function (e) {
    cancel();
    if (!e.originalEvent || e.originalEvent.touches.length !== 1) return;
    start = e.point;
    var lngLat = e.lngLat;
    timer = setTimeout(function () { timer = null; emit(lngLat); }, LONG_PRESS_MS);
  });
  map.on('touchmove', function (e) {
    if (timer && start && (Math.abs(e.point.x - start.x) > 10 || Math.abs(e.point.y - start.y) > 10)) cancel();
  });
  map.on('touchend', cancel);
  map.on('touchcancel', cancel);
}

var ROUTE_CORE = '#8B2FE0';
var ROUTE_GLOW = '#B36BFF';
var EMPTY = { type: 'FeatureCollection', features: [] };

// Dos capas bajo los textos: el brillo (ancho, difuso, translúcido) y encima el núcleo. La flecha y
// el pin van arriba de todo para que se lean sobre calles y edificios.
function addRouteLayers() {
  var before = firstSymbolLayer();
  drawnKeys = {}; // fuentes nuevas, vacías
  map.addSource('nav-ruta', { type: 'geojson', data: EMPTY, maxzoom: 16 });
  map.addSource('nav-flecha', { type: 'geojson', data: EMPTY, maxzoom: 16 });
  map.addSource('nav-destino', { type: 'geojson', data: EMPTY, maxzoom: 16 });
  map.addLayer({
    id: 'nav-ruta-brillo', type: 'line', source: 'nav-ruta',
    layout: { 'line-cap': 'round', 'line-join': 'round' },
    paint: {
      'line-color': ROUTE_GLOW, 'line-opacity': 0.35, 'line-blur': 6,
      'line-width': ['interpolate', ['linear'], ['zoom'], 12, 18, 18, 26],
    },
  }, before);
  map.addLayer({
    id: 'nav-ruta-nucleo', type: 'line', source: 'nav-ruta',
    layout: { 'line-cap': 'round', 'line-join': 'round' },
    paint: {
      'line-color': ROUTE_CORE,
      'line-width': ['interpolate', ['linear'], ['zoom'], 12, 6, 18, 10],
    },
  }, before);
  map.addImage('nav-flecha', arrowImage(), { pixelRatio: 2 });
  map.addImage('nav-pin', pinImage(), { pixelRatio: 2 });
  map.addLayer({
    id: 'nav-flecha', type: 'symbol', source: 'nav-flecha',
    layout: {
      'icon-image': 'nav-flecha', 'icon-rotate': ['get', 'bearing'],
      'icon-rotation-alignment': 'map', 'icon-pitch-alignment': 'map',
      'icon-allow-overlap': true, 'icon-ignore-placement': true,
      'icon-size': ['interpolate', ['linear'], ['zoom'], 12, 0.6, 18, 1.2],
    },
  });
  map.addLayer({
    id: 'nav-destino', type: 'symbol', source: 'nav-destino',
    layout: {
      'icon-image': 'nav-pin', 'icon-anchor': 'bottom',
      'icon-allow-overlap': true, 'icon-ignore-placement': true,
    },
  });
  drawRoute();
}

// Flecha blanca con borde violeta, apuntando hacia arriba (rumbo 0 = norte).
function arrowImage() {
  var size = 96;
  var c = document.createElement('canvas');
  c.width = size; c.height = size;
  var g = c.getContext('2d');
  g.beginPath();
  g.moveTo(48, 8); g.lineTo(84, 50); g.lineTo(60, 50); g.lineTo(60, 88);
  g.lineTo(36, 88); g.lineTo(36, 50); g.lineTo(12, 50); g.closePath();
  g.lineJoin = 'round';
  g.lineWidth = 8; g.strokeStyle = ROUTE_CORE; g.stroke();
  g.fillStyle = '#FFFFFF'; g.fill();
  return g.getImageData(0, 0, size, size);
}

// Pin violeta (gota con punto blanco); su punta es el destino.
function pinImage() {
  var w = 64, h = 88;
  var c = document.createElement('canvas');
  c.width = w; c.height = h;
  var g = c.getContext('2d');
  g.beginPath();
  g.arc(32, 32, 26, Math.PI * 0.8, Math.PI * 2.2);
  g.lineTo(32, 84);
  g.closePath();
  g.fillStyle = ROUTE_CORE; g.fill();
  g.lineWidth = 4; g.strokeStyle = '#FFFFFF'; g.stroke();
  g.beginPath(); g.arc(32, 32, 9, 0, Math.PI * 2); g.fillStyle = '#FFFFFF'; g.fill();
  return g.getImageData(0, 0, w, h);
}

function point(lonLat, props) {
  return { type: 'Feature', properties: props || {}, geometry: { type: 'Point', coordinates: lonLat } };
}

// Cada setData hace que el worker vuelva a cortar la GeoJSON en teselas y rehaga el dibujo: sólo se
// llama a la fuente cuya clave cambió (Kotlin ya filtra con RouteDrawGate; esto es la red de abajo).
var drawnKeys = {};
function setSourceData(id, key, data) {
  if (drawnKeys[id] === key) return;
  drawnKeys[id] = key;
  diag.setData[id] = (diag.setData[id] || 0) + 1;
  map.getSource(id).setData(data);
}

function routeKey(c) {
  return c && c.length > 1 ? c.length + ':' + c[0].join(',') + ':' + c[c.length - 1].join(',') : '';
}

function drawRoute() {
  if (!map || !map.getSource('nav-ruta')) return; // las capas se crean en "load"
  var d = routeData;
  setSourceData('nav-ruta', routeKey(d.coords), d.coords && d.coords.length > 1
    ? { type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: d.coords } } : EMPTY);
  var arrow = d.coords && d.arrow ? d.arrow : null;
  setSourceData('nav-flecha', arrow ? arrow.join(',') + '@' + (d.bearing || 0) : '',
    arrow ? { type: 'FeatureCollection', features: [point(arrow, { bearing: d.bearing || 0 })] } : EMPTY);
  setSourceData('nav-destino', d.dest ? d.dest.join(',') : '',
    d.dest ? { type: 'FeatureCollection', features: [point(d.dest)] } : EMPTY);
}

// coords: [[lon, lat], ...]; arrow: [lon, lat] o null; bearing: grados desde el norte.
function setRoute(coords, arrow, bearing) {
  routeData.coords = coords;
  routeData.arrow = arrow;
  routeData.bearing = bearing;
  drawRoute();
}

function clearRoute() {
  routeData = { coords: null, arrow: null, bearing: 0, dest: null };
  drawRoute();
}

function setDestination(lonLat) {
  routeData.dest = lonLat;
  drawRoute();
}

// ---- Punto de ubicación («¿dónde estoy?») -------------------------------------------------
// Con el usuario quieto Kotlin muestra este punto en vez del auto 3D: un marcador DOM (no una
// fuente GeoJSON, que con cada fijo volvería a cortar teselas). Punto #8B2FE0 con borde blanco,
// círculo de precisión (radio = precisión del GPS en metros) y cono de rumbo si se conoce.
var puck = { marker: null, el: null, acc: null, cone: null, lat: 0, accM: 0, zoomHooked: false };

function puckEnsure() {
  if (puck.marker || !map) return;
  var el = document.createElement('div');
  el.className = 'puck';
  el.innerHTML = '<div class="puck-acc"></div><div class="puck-cone"></div><div class="puck-dot"></div>';
  puck.el = el;
  puck.acc = el.querySelector('.puck-acc');
  puck.cone = el.querySelector('.puck-cone');
  puck.marker = new maplibregl.Marker({ element: el, pitchAlignment: 'map', rotationAlignment: 'map' })
    .setLngLat([0, 0]);
  map.on('zoom', puckSize);
}

// Diámetro del círculo de precisión en px CSS; sólo cambia con el zoom o con un fijo.
function puckSize() {
  if (!puck.acc || !puck.el.parentNode) return;
  var px = 2 * puck.accM / metersPerPixel(puck.lat, map.getZoom());
  px = Math.min(Math.max(px, 0), 2000);
  puck.acc.style.width = px + 'px';
  puck.acc.style.height = px + 'px';
}

// heading: grados desde el norte o null (sin cono).
function setPuck(lat, lon, accM, heading, visible) {
  if (!map) return;
  if (!visible) { if (puck.marker) puck.marker.remove(); return; }
  puckEnsure();
  puck.lat = lat;
  puck.accM = accM > 0 ? accM : 0;
  puck.marker.setLngLat([lon, lat]);
  if (!puck.el.parentNode) puck.marker.addTo(map);
  if (heading === null || heading === undefined) puck.cone.style.display = 'none';
  else {
    puck.cone.style.display = 'block';
    puck.marker.setRotation(heading);
  }
  puckSize();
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
var diag = { frames: 0, setData: {}, frameMs: [], lastFrame: 0, secFrames: 0, secMs: 0, secStart: 0, tiles: {}, errors: {}, lastErrors: [], skyOn: true, terrainOn: true };
var SKY = {
  'sky-color': '#1E1E22', 'horizon-color': '#3A3A40', 'fog-color': '#26262B',
  'sky-horizon-blend': 0.6, 'horizon-fog-blend': 0.5, 'fog-ground-blend': 0.6, 'atmosphere-blend': 0.6,
};

function diagInstall() {
  // Tiempo entre cuadros promediado por segundo (últimos 5 s): barato, una suma por cuadro.
  map.on('render', function () {
    diag.frames++;
    var now = performance.now();
    if (diag.lastFrame && now - diag.lastFrame < 500) { diag.secFrames++; diag.secMs += now - diag.lastFrame; }
    diag.lastFrame = now;
    if (!diag.secStart) diag.secStart = now;
    if (now - diag.secStart >= 1000) {
      if (diag.secFrames) diag.frameMs.push((diag.secMs / diag.secFrames).toFixed(1));
      if (diag.frameMs.length > 5) diag.frameMs.shift();
      diag.secFrames = 0; diag.secMs = 0; diag.secStart = now;
    }
  });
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
    L.push('setData por fuente: ' + diagCounts(diag.setData));
    L.push('ms por cuadro (prom. por s, últimos 5): ' + (diag.frameMs.join(' ') || '-'));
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
