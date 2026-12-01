// Mapa 3D de Ruta 3D. Kotlin llama a init(cfg), setCamera(...) y applySettings(s);
// este archivo avisa a Kotlin con NavBridge.post(evento, detalle):
//   "ready"   la página y MapLibre están cargados (Kotlin responde con init)
//   "loaded"  el mapa terminó de cargar
//   "error"   no se pudo cargar ("style": falló el estilo; "timeout": no cargó a tiempo)
//   "fps"     cuadros por segundo del último segundo
//   "camera"  "lat,lon,bearing,pitch,zoom" al terminar cada movimiento
'use strict';

var map = null;
var loaded = false;
var failed = false;
var settings = null;
var fpsOn = false;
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
  map = new maplibregl.Map({
    container: 'map',
    style: cfg.styleUrl,
    center: [-70.6505, -33.4378],
    zoom: 14,
    pitch: 60,
    maxPitch: cfg.maxPitch,
    // La atribución la dibuja la app (siempre visible), no MapLibre.
    attributionControl: false,
  });
  map.on('error', function (e) {
    // Sin sourceId es el estilo: sin él no hay mapa. Una tesela que falla no tumba el mapa.
    if (!e.sourceId) fail('style');
    else console.warn('tesela', e.sourceId, e.error && e.error.message);
  });
  map.on('load', function () {
    addTerrain(settings.terrain);
    addBridgesAndTunnels();
    setBuildings(settings.buildings3d);
    // Si llega tarde (tras "timeout"), igual se avisa: la pantalla vuelve al mapa.
    loaded = true;
    post('loaded', '');
  });
  map.on('moveend', function () {
    var c = map.getCenter();
    post('camera', [c.lat, c.lng, map.getBearing(), map.getPitch(), map.getZoom()].join(','));
  });
  setTimeout(function () { fail('timeout'); }, LOAD_TIMEOUT_MS);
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
    paint: { 'hillshade-exaggeration': 0.35, 'hillshade-shadow-color': '#5a5040' },
  }, firstLayerOf('building') || firstSymbolLayer());
  map.setTerrain({ source: 'nav-relieve', exaggeration: t.exaggeration });
  map.setSky({
    'sky-color': '#5d8fc9', 'horizon-color': '#cfe0f2', 'fog-color': '#e6eef6',
    'sky-horizon-blend': 0.6, 'horizon-fog-blend': 0.5, 'fog-ground-blend': 0.6, 'atmosphere-blend': 0.6,
  });
}

// Puentes y túneles sobre la capa "transportation" (esquema OpenMapTiles): brunnel dice si es
// puente o túnel y layer su nivel; los niveles altos se dibujan encima y con más sombra.
function addBridgesAndTunnels() {
  var src = sourceOfLayer('transportation');
  if (!src) return;
  var level = ['coalesce', ['to-number', ['get', 'layer']], 1];
  var isBridge = ['==', ['get', 'brunnel'], 'bridge'];
  var isTunnel = ['==', ['get', 'brunnel'], 'tunnel'];
  var beforeBridges = firstLayerWithPrefix('bridge_') || firstSymbolLayer();
  var base = { source: src, 'source-layer': 'transportation', minzoom: 12, layout: { 'line-cap': 'round', 'line-join': 'round', 'line-sort-key': level } };

  map.addLayer(Object.assign({}, base, {
    id: 'nav-puentes-sombra', type: 'line', filter: isBridge,
    paint: {
      'line-color': 'rgba(0,0,0,0.35)', 'line-blur': 3, 'line-translate': [3, 4],
      'line-width': ['interpolate', ['exponential', 1.2], ['zoom'], 12, ['+', 2, level], 20, ['+', 24, ['*', 4, level]]],
    },
  }), beforeBridges);
  map.addLayer(Object.assign({}, base, {
    id: 'nav-puentes-borde', type: 'line', filter: isBridge,
    paint: {
      'line-color': '#ffffff', 'line-opacity': 0.9,
      'line-width': ['interpolate', ['exponential', 1.2], ['zoom'], 12, 2, 20, 26],
    },
  }), beforeBridges);

  // Túneles: los de estilo a media opacidad y encima una línea punteada.
  map.getStyle().layers.forEach(function (l) {
    if (l.type === 'line' && l.id.indexOf('tunnel_') === 0) map.setPaintProperty(l.id, 'line-opacity', 0.5);
  });
  map.addLayer(Object.assign({}, base, {
    id: 'nav-tuneles', type: 'line', filter: isTunnel,
    paint: {
      'line-color': '#5c6670', 'line-opacity': 0.5, 'line-dasharray': [2, 2],
      'line-width': ['interpolate', ['exponential', 1.2], ['zoom'], 12, 1, 20, 8],
    },
  }), firstSymbolLayer());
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
function firstLayerOf(sourceLayer) {
  var l = map.getStyle().layers.find(function (x) { return x['source-layer'] === sourceLayer; });
  return l ? l.id : undefined;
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

// Cuadros por segundo con requestAnimationFrame, informados cada 1 s mientras showFps esté activo.
function setFps(on) {
  if (on === fpsOn) return;
  fpsOn = on;
  if (!on) return;
  var frames = 0;
  var start = performance.now();
  function tick(now) {
    if (!fpsOn) return;
    frames++;
    if (now - start >= 1000) {
      post('fps', (frames * 1000 / (now - start)).toFixed(1));
      frames = 0;
      start = now;
    }
    requestAnimationFrame(tick);
  }
  requestAnimationFrame(tick);
}

post('ready', '');
