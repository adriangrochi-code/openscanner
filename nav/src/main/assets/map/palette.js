// Paleta del escáner (grafito + violeta) para el estilo liberty de OpenFreeMap (esquema OpenMapTiles).
// applyPalette(map) recorre las capas del estilo y cambia sólo el color según su tipo; lo que no
// reconoce lo deja igual. Se llama en "load", antes de añadir las capas propias (nav-*).
'use strict';

var PALETTE = {
  ground: '#26262B',
  water: '#1E1E22',
  waterEdge: '#3A3A40',
  park: '#2C2C31',
  roadMinor: '#3A3A40',
  roadMain: '#4A4A52',
  roadMotorway: '#55555E',
  casing: '#1E1E22',
  building: '#3E3E46',
  label: '#E8E8EC',
  halo: '#1E1E22',
  bridgeEdge: '#9C9CA6',
  tunnel: '#66666F',
  boundary: '#55555E',
  roadArea: '#3A3A40',
  rail: '#55555E',
};

// Sólo estas clases de landuse/landcover se pintan de verde-grafito (park); el resto (barrios,
// hospitales, escuelas, arena, hielo, humedales...) queda del color del fondo: sin manchas claras.
var GREEN_CLASSES = ['park', 'forest', 'wood', 'grass'];

var MAIN_CLASSES = ['trunk', 'primary', 'secondary', 'tertiary'];

// Clase de calle de una capa: la que aparece en su filtro (por ejemplo ["==", "class", "motorway"])
// o, si no, la que sugiere su id (road_motorway_casing, bridge_trunk_primary, ...).
function layerRoadClass(layer) {
  var text = (layer.filter ? JSON.stringify(layer.filter) : '') + ' ' + layer.id;
  if (/motorway/.test(text)) return 'motorway';
  for (var i = 0; i < MAIN_CLASSES.length; i++) if (text.indexOf(MAIN_CLASSES[i]) >= 0) return 'main';
  return 'minor';
}

function roadColor(layer) {
  var c = layerRoadClass(layer);
  return c === 'motorway' ? PALETTE.roadMotorway : c === 'main' ? PALETTE.roadMain : PALETTE.roadMinor;
}

// Color de una capa de línea por prefijo de id; null si no es de las conocidas.
function lineColor(layer) {
  var id = layer.id;
  if (isRail(layer)) return PALETTE.rail;
  if (id === 'park_outline') return PALETTE.roadArea;
  var casing = id.indexOf('casing') >= 0;
  if (id.indexOf('bridge') === 0) return casing ? PALETTE.bridgeEdge : roadColor(layer);
  if (id.indexOf('tunnel') === 0) return casing ? PALETTE.casing : PALETTE.tunnel;
  if (id.indexOf('road') === 0 || id.indexOf('aeroway') === 0) return casing ? PALETTE.casing : roadColor(layer);
  if (id.indexOf('waterway') === 0) return PALETTE.water;
  if (id.indexOf('boundary') === 0) return PALETTE.boundary;
  return null;
}

// Vías de tren (road_/bridge_/tunnel_ major_rail y transit_rail, con sus durmientes "hatching").
function isRail(layer) {
  return /_rail/.test(layer.id);
}

// Vías finas: la línea a 0.4–1.5 px y los durmientes cortos y translúcidos.
function thinRail(map, layer) {
  if (layer.id.indexOf('hatching') >= 0) {
    map.setPaintProperty(layer.id, 'line-opacity', 0.5);
    map.setPaintProperty(layer.id, 'line-width', ['interpolate', ['linear'], ['zoom'], 14.5, 0, 15, 2, 20, 4]);
  } else {
    map.setPaintProperty(layer.id, 'line-width', ['interpolate', ['linear'], ['zoom'], 14, 0.4, 20, 1.5]);
  }
}

function applyPalette(map) {
  map.getStyle().layers.forEach(function (l) {
    var set = function (prop, value) { map.setPaintProperty(l.id, prop, value); };
    var sl = l['source-layer'];
    try {
      if (l.type === 'background') {
        set('background-color', PALETTE.ground);
      } else if (l.type === 'fill') {
        if (sl === 'water') {
          set('fill-color', PALETTE.water);
          set('fill-outline-color', PALETTE.waterEdge);
        } else if (sl === 'park') {
          set('fill-color', PALETTE.park);
        } else if (sl === 'landcover' || sl === 'landuse') {
          set('fill-color', ['match', ['get', 'class'], GREEN_CLASSES, PALETTE.park, PALETTE.ground]);
        } else if (sl === 'building') {
          set('fill-color', PALETTE.building);
          set('fill-outline-color', PALETTE.building);
        } else if (l.id.indexOf('road_area') === 0 || l.id === 'aeroway_fill' || sl === 'aeroway') {
          // road_area_pattern trae un patrón claro: se quita para que valga el color.
          if (l.paint && l.paint['fill-pattern'] !== undefined) set('fill-pattern', undefined);
          set('fill-color', PALETTE.roadArea);
          set('fill-outline-color', PALETTE.roadArea);
        }
      } else if (l.type === 'line') {
        var c = lineColor(l);
        if (c) set('line-color', c);
        if (isRail(l)) thinRail(map, l);
      } else if (l.type === 'fill-extrusion') {
        set('fill-extrusion-color', PALETTE.building);
        set('fill-extrusion-vertical-gradient', true);
      } else if (l.type === 'symbol') {
        set('text-color', PALETTE.label);
        set('text-halo-color', PALETTE.halo);
      }
    } catch (e) {
      console.warn('paleta', l.id, e && e.message);
    }
  });
}
