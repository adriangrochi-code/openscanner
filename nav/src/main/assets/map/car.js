// Auto 3D de Ruta 3D, la burbuja de velocidad y el nombre de la vía bajo el auto.
// Kotlin llama a setCar(lat, lon, rumbo, visible) con cada fijo bueno y a setSpeed(kmh|null);
// map.js llama a carInstall(map, car3d) al cargar el mapa y a carSetEnabled(car3d) con cada
// cambio de calidad. Avisa a Kotlin con post (de map.js):
//   "road"     nombre de la vía bajo el auto ("" si no hay), cada 1 s y sólo si cambió
//   "carfail"  no se pudo cargar o dibujar el auto 3D
//   "bubble"   "1" si la burbuja de velocidad está a la vista, "0" si no (cambia sólo al cambiar):
//              mientras no se ve, Kotlin muestra la velocidad abajo a la izquierda
// El auto es una capa personalizada de MapLibre dibujada con three.js (assets/three, MIT), que se
// carga sólo la primera vez que el auto tiene que verse (BAJA no lo carga nunca).
// Este archivo va antes que map.js en index.html: sólo define funciones y usa las de map.js
// (post, loaded, firstSymbolLayer) cuando ya corre el mapa.
'use strict';

var CAR_LENGTH_M = 4.5;
// Largo mínimo del auto en pantalla (px CSS): a escala real, con zoom 17, mide unos 9 px.
var CAR_MIN_PX = 48;
var CAR_ANIM_MS = 1000;
// Más lejos que esto (o el primer fijo) salta sin animar: no cruza la ciudad deslizándose.
var CAR_JUMP_M = 500;
var CAR_COLORS = { body: 0xE8E8EC, glass: 0x26262B, tail: 0xFF4D6A, halo: 0xB36BFF };
var ROAD_EVERY_MS = 1000;
var ROAD_BOX_PX = 8;

var car = {
  map: null,
  enabled: true, // MapSettings.car3d
  visible: false, // Kotlin tiene un fijo bueno
  from: null, // { lon, lat, bearing } al empezar la animación
  to: null, // último fijo pedido por Kotlin
  t0: 0,
  three: null, // módulo three.js ya cargado
  loading: false,
  failed: false,
  layerAdded: false,
  lastRoad: null,
  elev: 0, // última altura buena del terreno bajo el auto (m, con exageración)
  bubbleOn: false, // lo último que se avisó a Kotlin con "bubble"
  bubbleW: 0, // ancho de la burbuja (px CSS); 0 = medir de nuevo
  roadTimer: null,
  roadIds: null,
};

// ---- Kotlin → JS ------------------------------------------------------------------------

function setCar(lat, lon, bearing, visible) {
  var now = performance.now();
  var cur = carPose(now);
  var next = { lon: lon, lat: lat, bearing: bearing, elev: carElevation(lon, lat) };
  if (!cur || distanceM(cur, next) > CAR_JUMP_M) {
    car.from = next;
  } else {
    car.from = cur;
  }
  car.to = next;
  car.t0 = now;
  car.visible = !!visible;
  carRefresh();
}

// Altura del terreno en el fijo (una vez por fijo, no por cuadro). Si la tesela del relieve
// todavía no está (MapLibre da null o 0) se queda la última buena: el auto no se hunde de golpe.
function carElevation(lon, lat) {
  var map = car.map;
  if (!map || !map.getTerrain || !map.getTerrain()) return 0; // sin relieve el piso está en 0
  var v = map.queryTerrainElevation([lon, lat]);
  // 0 vale si la tesela del relieve ya está cargada (la Rambla está casi a nivel del mar);
  // si no, 0 es «aún no hay dato» y queda la última altura buena.
  if (typeof v === 'number' && isFinite(v) && (v !== 0 || map.isSourceLoaded('nav-relieve'))) car.elev = v;
  return car.elev;
}

function carSetEnabled(on) {
  car.enabled = on !== false;
  carRefresh();
}

function carShown() {
  return car.enabled && car.visible && !car.failed;
}

function carRefresh() {
  if (carShown()) carLoadThree();
  carUpdateLayer();
  if (!carShown()) speedBubble(null);
  if (car.map) car.map.triggerRepaint();
}

function carFail(what, e) {
  car.failed = true;
  speedBubble(null);
  var msg = what + ': ' + ((e && e.message) || e);
  console.error(msg);
  post('carfail', msg);
}

function setSpeed(kmh) {
  var el = document.getElementById('speed-n');
  var text = kmh === null || kmh === undefined ? '—' : String(kmh);
  if (!el || el.textContent === text) return;
  el.textContent = text;
  car.bubbleW = 0; // otro ancho: se mide en el próximo cuadro (no en cada uno)
}

// ---- Instalación ------------------------------------------------------------------------

function carInstall(map, enabled) {
  car.map = map;
  car.enabled = enabled !== false;
  addRoadNameLayer(map);
  car.roadIds = null;
  map.on('styledata', function () { car.roadIds = null; });
  carUpdateLayer();
  carRefresh();
  // El nombre de la vía no depende de three.js: también corre en BAJA.
  if (car.roadTimer === null) car.roadTimer = setInterval(roadTick, ROAD_EVERY_MS);
}

function carLoadThree() {
  if (car.three || car.loading || car.failed) return;
  car.loading = true;
  import('../three/three.module.min.js').then(function (THREE) {
    car.three = THREE;
    car.loading = false;
    carUpdateLayer();
  }).catch(function (e) {
    car.loading = false;
    carFail('three.js', e);
  });
}

// Agrega la capa del auto cuando ya están el mapa y three.js; la muestra u oculta según visible.
function carUpdateLayer() {
  var map = car.map;
  if (!map || !car.three) return;
  if (!car.layerAdded) {
    try {
      map.addLayer(carLayer(car.three)); // arriba de todo: el auto tapa calles, ruta y textos
      car.layerAdded = true;
    } catch (e) {
      carFail('auto 3D', e);
      return;
    }
  }
  map.setLayoutProperty('nav-auto', 'visibility', carShown() ? 'visible' : 'none');
}

// ---- Posición interpolada ---------------------------------------------------------------

// Pose del auto en el instante `now`: va de `from` a `to` en 1 s (lineal, como la cámara).
function carPose(now) {
  if (!car.to) return null;
  var t = Math.min(1, Math.max(0, (now - car.t0) / CAR_ANIM_MS));
  var a = car.from, b = car.to;
  return {
    lon: a.lon + (b.lon - a.lon) * t,
    lat: a.lat + (b.lat - a.lat) * t,
    bearing: a.bearing + shortestTurn(a.bearing, b.bearing) * t,
    elev: a.elev + (b.elev - a.elev) * t,
    t: t,
  };
}

function shortestTurn(from, to) {
  return ((to - from) % 360 + 540) % 360 - 180;
}

function distanceM(a, b) {
  var k = Math.PI / 180;
  var x = (b.lon - a.lon) * k * Math.cos((a.lat + b.lat) / 2 * k);
  var y = (b.lat - a.lat) * k;
  return Math.sqrt(x * x + y * y) * 6371000;
}

// ---- Modelo -----------------------------------------------------------------------------

// Auto estilizado con cajas y cilindros, en metros: x al este, y al norte (el frente), z arriba;
// el origen es el centro del auto a nivel del piso. Unos 330 triángulos. Devuelve el auto y el
// halo por separado: el halo (transparente, sin profundidad) se dibuja en una pasada previa, porque
// three.js dibuja lo transparente después de lo opaco y sin profundidad taparía el auto.
function buildCar(THREE) {
  var root = new THREE.Group();
  var halo = new THREE.Group();
  var body = new THREE.MeshLambertMaterial({ color: CAR_COLORS.body });
  var glass = new THREE.MeshLambertMaterial({ color: CAR_COLORS.glass });
  var tail = new THREE.MeshBasicMaterial({ color: CAR_COLORS.tail });

  function box(w, l, h, x, y, z, mat) {
    var m = new THREE.Mesh(new THREE.BoxGeometry(w, l, h), mat);
    m.position.set(x, y, z);
    root.add(m);
    return m;
  }
  // Halo violeta en el piso: disco translúcido con un anillo más marcado. Sin prueba de
  // profundidad, para que no se hunda en el relieve.
  var haloFill = new THREE.MeshBasicMaterial({
    color: CAR_COLORS.halo, transparent: true, opacity: 0.28, depthTest: false, depthWrite: false,
  });
  var haloRing = new THREE.MeshBasicMaterial({
    color: CAR_COLORS.halo, transparent: true, opacity: 0.7, depthTest: false, depthWrite: false,
  });
  var disc = new THREE.Mesh(new THREE.CircleGeometry(3.4, 32), haloFill);
  var ring = new THREE.Mesh(new THREE.RingGeometry(3.0, 3.4, 32), haloRing);
  disc.position.z = ring.position.z = 0.05;
  halo.add(disc, ring);

  // Carrocería baja, cabina de vidrio corrida hacia atrás y techo.
  box(1.8, 4.5, 0.7, 0, 0, 0.6, body);
  box(1.56, 2.3, 0.55, 0, -0.25, 1.22, glass);
  box(1.5, 1.95, 0.08, 0, -0.3, 1.53, body);
  // Capó un poco más alto que el frente, para que se lea el sentido de la marcha.
  box(1.7, 1.2, 0.08, 0, 1.45, 0.98, body);
  // Luces traseras (sin luz de escena: siempre brillan).
  box(0.5, 0.06, 0.16, 0.6, -2.26, 0.78, tail);
  box(0.5, 0.06, 0.16, -0.6, -2.26, 0.78, tail);
  // Ruedas: cilindros con el eje este-oeste (el de CylinderGeometry es y; se gira sobre z).
  var wheelGeo = new THREE.CylinderGeometry(0.34, 0.34, 0.26, 12);
  [[0.82, 1.45], [-0.82, 1.45], [0.82, -1.45], [-0.82, -1.45]].forEach(function (p) {
    var w = new THREE.Mesh(wheelGeo, glass);
    w.rotation.z = Math.PI / 2;
    w.position.set(p[0], p[1], 0.34);
    root.add(w);
  });
  return { car: root, halo: halo };
}

// ---- Capa personalizada (según el ejemplo oficial de three.js para MapLibre GL JS v5) ---

function carLayer(THREE) {
  var camera, scene, haloScene, renderer;
  var proj = new THREE.Matrix4();
  var local = new THREE.Matrix4();
  var rot = new THREE.Matrix4();
  var scaleV = new THREE.Vector3();
  return {
    id: 'nav-auto',
    type: 'custom',
    renderingMode: '3d',
    onAdd: function (map, gl) {
      camera = new THREE.Camera();
      scene = new THREE.Scene();
      // Luz barata: ambiente + una direccional fija desde el sudoeste, arriba (sin sombras).
      scene.add(new THREE.AmbientLight(0xffffff, 1.6));
      var sun = new THREE.DirectionalLight(0xffffff, 1.6);
      sun.position.set(-0.4, -0.6, 1);
      scene.add(sun);
      var parts = buildCar(THREE);
      scene.add(parts.car);
      haloScene = new THREE.Scene();
      haloScene.add(parts.halo);
      renderer = new THREE.WebGLRenderer({ canvas: map.getCanvas(), context: gl });
      renderer.autoClear = false;
    },
    render: function (gl, args) {
      // Un error del auto no debe cortar el dibujo del mapa: se apaga el auto y se avisa.
      try {
        drawCar(args);
      } catch (e) {
        carFail('auto 3D', e);
        setTimeout(carUpdateLayer, 0); // oculta la capa fuera del cuadro en curso
      }
    },
  };

  function drawCar(args) {
    var map = car.map;
    var now = performance.now();
    var pose = carShown() ? carPose(now) : null;
    if (!pose) { speedBubble(null); return; }
    var lngLat = [pose.lon, pose.lat];
    // Con relieve, el auto va a la altura del terreno (ya multiplicada por la exageración), medida
    // en cada fijo (carElevation) e interpolada como la posición.
    var mc = maplibregl.MercatorCoordinate.fromLngLat(lngLat, pose.elev);
    var unitsPerM = mc.meterInMercatorCoordinateUnits();
    // Escala real (4,5 m) salvo que en pantalla quede más chico que CAR_MIN_PX.
    var mPerPx = metersPerPixel(pose.lat, map.getZoom());
    var k = Math.max(1, CAR_MIN_PX * mPerPx / CAR_LENGTH_M);
    var s = unitsPerM * k;
    // y de Mercator crece hacia el sur: la escala negativa en y deja y del modelo al norte.
    local.makeTranslation(mc.x, mc.y, mc.z)
      .scale(scaleV.set(s, -s, s))
      .multiply(rot.makeRotationZ(-pose.bearing * Math.PI / 180));
    proj.fromArray(args.defaultProjectionData.mainMatrix);
    camera.projectionMatrix = proj.multiply(local);
    renderer.resetState();
    renderer.render(haloScene, camera);
    // El auto es la capa de arriba: se borra la profundidad del mapa (relieve y edificios, que con
    // renderingMode '3d' lo tapaban entero) y sus piezas sólo se tapan entre ellas.
    renderer.clearDepth();
    renderer.render(scene, camera);
    // Largo del auto en pantalla (px CSS): CAR_MIN_PX o más.
    speedBubble(map.project(lngLat), CAR_LENGTH_M * k / mPerPx);
    // Sólo se pide otro cuadro mientras el auto se está moviendo.
    if (pose.t < 1) map.triggerRepaint();
  }
}

// Metros por píxel CSS en MapLibre (teselas de 512 px), como CameraFollow.metersPerPixel.
function metersPerPixel(lat, zoom) {
  return 2 * Math.PI * 6378137 * Math.cos(lat * Math.PI / 180) / (512 * Math.pow(2, zoom));
}

// ---- Burbuja de velocidad ---------------------------------------------------------------

// La burbuja va a la derecha del auto, en el mismo cuadro que se dibuja (no se atrasa al mover
// el mapa). `pt` es el punto del auto en pantalla; `lenPx` su largo en pantalla; null la oculta.
// Avisa a Kotlin sólo cuando la burbuja aparece o desaparece.
function bubbleState(on) {
  if (on === car.bubbleOn) return;
  car.bubbleOn = on;
  post('bubble', on ? '1' : '0');
}

function speedBubble(pt, lenPx) {
  var el = document.getElementById('speed');
  if (!el) return;
  var w = window.innerWidth, h = window.innerHeight;
  if (!pt || pt.x < 0 || pt.y < 0 || pt.x > w || pt.y > h) {
    if (!el.hidden) el.hidden = true;
    bubbleState(false);
    return;
  }
  if (el.hidden) el.hidden = false; // antes de medir su ancho
  bubbleState(true);
  if (!car.bubbleW) car.bubbleW = el.offsetWidth; // se vuelve a medir cuando cambia el texto
  // A la derecha del auto y su halo (radio 3,4 m de 4,5 m de largo), centrada en su altura; sin
  // salirse por la derecha de la pantalla.
  var x = Math.round(Math.min(pt.x + lenPx * 0.76 + 6, w - car.bubbleW - 8));
  var y = Math.round(pt.y);
  el.style.transform = 'translate(' + x + 'px,' + y + 'px) translateY(-50%)';
}

// ---- Nombre de la vía -------------------------------------------------------------------

// Una capa de líneas invisible (opacidad 0) sobre transportation_name: las líneas con nombre sí
// se pueden consultar en cualquier punto, los rótulos sólo donde quedaron dibujados. Va debajo
// de los textos y no se ve.
function addRoadNameLayer(map) {
  var l = map.getStyle().layers.find(function (x) { return x['source-layer'] === 'transportation_name'; }) ||
    map.getStyle().layers.find(function (x) { return x['source-layer'] === 'transportation'; });
  if (!l || map.getLayer('nav-nombres')) return;
  map.addLayer({
    id: 'nav-nombres', type: 'line', source: l.source, 'source-layer': l['source-layer'], minzoom: 12,
    paint: { 'line-opacity': 0, 'line-width': 14 },
  }, firstSymbolLayer());
}

// Se calcula una vez (y de nuevo sólo si cambia el estilo), no con getStyle() cada segundo.
function roadLayerIds(map) {
  if (car.roadIds) return car.roadIds;
  return car.roadIds = map.getStyle().layers.filter(function (x) {
    return x.id === 'nav-nombres' || x['source-layer'] === 'transportation_name' || x['source-layer'] === 'transportation';
  }).map(function (x) { return x.id; });
}

function featureName(f) {
  var p = f.properties || {};
  return p['name:es'] || p.name || p.name_int || p['name:latin'] || p.ref || '';
}

// El nombre de la vía bajo el auto; null si no se puede saber todavía.
function roadNameAt(map, lngLat) {
  var pt = map.project(lngLat);
  var w = map.getCanvas().clientWidth, h = map.getCanvas().clientHeight;
  if (pt.x < 0 || pt.y < 0 || pt.x > w || pt.y > h) return '';
  var box = [[pt.x - ROAD_BOX_PX, pt.y - ROAD_BOX_PX], [pt.x + ROAD_BOX_PX, pt.y + ROAD_BOX_PX]];
  var feats = map.queryRenderedFeatures(box, { layers: roadLayerIds(map) });
  for (var i = 0; i < feats.length; i++) {
    var n = featureName(feats[i]);
    if (n) return String(n);
  }
  return '';
}

function roadTick() {
  var map = car.map;
  if (!map || !car.to || !loaded) return;
  var name;
  // Con el auto oculto no se consulta: la píldora se esconde.
  if (!carShown()) {
    if (car.lastRoad !== '') { car.lastRoad = ''; post('road', ''); }
    return;
  }
  try {
    name = roadNameAt(map, [car.to.lon, car.to.lat]);
  } catch (e) {
    return;
  }
  if (name === car.lastRoad) return;
  car.lastRoad = name;
  post('road', name);
}
