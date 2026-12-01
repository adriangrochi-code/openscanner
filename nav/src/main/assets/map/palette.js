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
  building: '#34343B',
  label: '#E8E8EC',
  halo: '#1E1E22',
  bridgeEdge: '#9C9CA6',
  tunnel: '#66666F',
  boundary: '#55555E',
};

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
  var casing = id.indexOf('casing') >= 0;
  if (id.indexOf('bridge') === 0) return casing ? PALETTE.bridgeEdge : roadColor(layer);
  if (id.indexOf('tunnel') === 0) return casing ? PALETTE.casing : PALETTE.tunnel;
  if (id.indexOf('road') === 0 || id.indexOf('aeroway') === 0) return casing ? PALETTE.casing : roadColor(layer);
  if (id.indexOf('waterway') === 0) return PALETTE.water;
  if (id.indexOf('boundary') === 0) return PALETTE.boundary;
  return null;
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
        } else if (sl === 'landcover' || sl === 'landuse' || sl === 'park') {
          set('fill-color', PALETTE.park);
        } else if (sl === 'building') {
          set('fill-color', PALETTE.building);
        }
      } else if (l.type === 'line') {
        var c = lineColor(l);
        if (c) set('line-color', c);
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
