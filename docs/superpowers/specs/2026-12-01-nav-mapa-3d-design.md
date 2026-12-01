# App de navegación con mapa 3D y avisos (prueba autónoma) — diseño

Fecha: 2026-12-01.

## Intención y por qué

Una app de navegación para el día a día, de uso fácil, «como Google Maps» pero con las alturas
bien visibles (relieve 3D, puentes y túneles claros en los cruces y distribuidores) y con las
funciones prácticas de Waze: avisos de radares, pozos y lomos de burro. Es una **prueba
autónoma**: cada teléfono pide por su cuenta los datos públicos de la zona donde está; **no hay
servidor propio**. El usuario puede descargar zonas para usarlas sin señal.

## Objetivos

1. Mapa 3D interactivo (arrastrar, zoom, girar, inclinar) con relieve real del terreno, edificios
   en 3D, nombres de calles, y modo seguimiento con la vista inclinada detrás del auto.
2. Alturas legibles en cruces: puentes dibujados por encima (con borde y sombra), túneles
   punteados/semitransparentes, ordenados por el nivel (`layer`) de OpenStreetMap.
3. Avisos en el mapa y por voz/sonido al acercarse: radares (`highway=speed_camera`,
   `enforcement=maxspeed`), lomos de burro y reductores (`traffic_calming=*`), pozos
   (`hazard=pothole` / `surface` dañada si existe el dato).
4. Búsqueda de destino y ruta en auto con indicaciones giro a giro (texto + voz), recálculo al
   salirse de la ruta, velocidad actual y velocidad máxima de la calle (`maxspeed`).
5. Descargar una zona para usarla sin señal (mapa base, relieve y avisos), dentro de los límites
   de uso de cada servicio.

## No objetivos (esta prueba)

- Servidor propio, cuentas, reportes de usuarios, tráfico en vivo.
- Detección de pozos por sensores (se deja preparada para después; el módulo `:ins` ya existe).
- Navegación en túneles con el INS (después; ver hoja de ruta).
- iPhone.

## Anti-objetivos

- Usar datos de Google o Waze para generar mapas o avisos (sus condiciones lo prohíben).
- Superar los límites de uso de los servicios públicos (cada uno se respeta y se cachea).
- Una interfaz complicada: lo principal (buscar, ir, ver avisos) a uno o dos toques.

## Fuentes de datos (públicas, sin clave)

| Qué | Servicio | Condiciones relevantes |
|---|---|---|
| Mapa base (calles, nombres, edificios) | OpenFreeMap, estilo «liberty» (vector, OpenStreetMap) | Gratis, sin clave; atribución; descargas offline ≤ 3000 teselas y ≤ 50 MB cada una, ≤ 4 pedidos en paralelo, User-Agent propio; puede discontinuarse |
| Relieve | AWS Terrain Tiles (`elevation-tiles-prod`, codificación terrarium) | Público, sin cuenta |
| Avisos (radares, lomos, pozos) y `maxspeed` | Overpass API (`overpass-api.de`) | Uso justo: pocas consultas por usuario, caché obligatoria, pausa 30 s ante 429, User-Agent identificable |
| Rutas (en el teléfono) | GraphHopper en el teléfono con el extracto del país de Geofabrik (`download.geofabrik.de`, .osm.pbf) | Descarga pública y gratuita; se baja una vez por país y se actualiza cuando el usuario lo pide |
| Rutas (respaldo, sin país descargado) | OSRM de FOSSGIS (`routing.openstreetmap.de`, perfil auto) | ≤ 1 pedido/s, poco tráfico, URL configurable (no fija en el código) |
| Búsqueda de direcciones | Nominatim (`nominatim.openstreetmap.org`) | ≤ 1 pedido/s, User-Agent identificable, sin autocompletar por tecla |

Todas las URL viven en un archivo de configuración de la app, para poder cambiar de proveedor
(o apuntar a un servidor propio más adelante) sin tocar el código. Atribución visible:
«© OpenStreetMap, OpenFreeMap, Mapzen/AWS Terrain Tiles».

## Enfoques considerados

1. **MapLibre + servicios públicos gratuitos (elegido por el dueño).** Experiencia tipo Google
   Maps, relieve 3D, sin servidor propio; depende de servicios públicos reemplazables.
2. Mapa de Google con avisos encima: sin relieve propio, sin offline, rutas pagas. Descartado.
3. Motor 3D propio: meses de trabajo. Descartado (se puede sumar una capa 3D propia después).

### Dentro del enfoque 1 (decisión del diseñador)

MapLibre Native para Android todavía **no dibuja relieve 3D** (sólo sombreado; issue
maplibre-native#252, sin versión). MapLibre GL JS sí (`setTerrain`). Por eso el mapa se dibuja
con **MapLibre GL JS dentro de un WebView** (archivos de la librería empaquetados en la app, sin
CDN), y el resto de la app es nativo (Kotlin + Compose): GPS, búsqueda, rutas, avisos, voz,
descargas. La comunicación entre ambos es un puente JavaScript pequeño y tipado (posición, rumbo,
ruta, avisos, cámara). Cuando MapLibre Native soporte terreno, se cambia el WebView por el mapa
nativo sin tocar lo demás.

## Cómo se construye (decidido)

- **Proyecto:** nuevo módulo de app `:nav` en este repositorio (Kotlin, Compose, minSdk 30),
  `applicationId` provisional `com.tisma.nav`, nombre visible provisional «Ruta 3D». Reutiliza el
  tema oscuro y las tipografías de la app de kart.
- **Mapa:** WebView a pantalla completa con un HTML local + MapLibre GL JS (versión fija,
  empaquetada en `assets/`). Estilo «liberty» de OpenFreeMap; fuente `raster-dem` terrarium con
  `setTerrain({exaggeration: 1.3})` y capa de sombreado; cielo; inclinación hasta 70°.
- **Puentes y túneles:** capas extra sobre el estilo base usando los atributos `brunnel`/`layer`
  de las teselas: puentes con borde claro y sombra desplazada, túneles punteados y atenuados,
  ordenados por nivel.
- **Avisos:** al moverse, la app pide a Overpass los avisos de la celda de ~5 × 5 km donde está
  (y las vecinas en la dirección de marcha), los guarda en una base local (SQLite) con fecha, y
  no vuelve a pedir una celda en 7 días. Íconos en el mapa; aviso sonoro + voz a 300 m (radar) y
  150 m (lomo/pozo) cuando están en la ruta o adelante en la calle actual.
- **Búsqueda y rutas:** Nominatim para buscar (al confirmar, no por tecla). Rutas calculadas en el
  teléfono con GraphHopper (pedido del dueño): la primera vez se baja el extracto del país de
  Geofabrik y el teléfono arma su red de calles (perfil auto, una vez, en segundo plano, con
  progreso); OSRM público sólo como respaldo mientras no está. Sin modificar MapLibre: las
  funciones propias son capas y complementos sobre MapLibre GL JS (decisión ante la pregunta del
  dueño, por costo y mantenimiento de un fork); indicaciones con la voz del sistema (TextToSpeech); recálculo si el GPS se aleja
  > 40 m de la ruta durante 5 s, con ≤ 1 pedido/s.
- **Velocidad:** velocidad del GPS grande en pantalla; `maxspeed` de la calle actual (de Overpass,
  en caché); se pone en rojo si se supera.
- **Descargar zona:** el usuario elige el área visible; la app descarga y guarda en el teléfono
  las teselas base y de relieve (respetando ≤ 3000 teselas por descarga de OpenFreeMap) y los
  avisos de esa zona. Se sirven al WebView desde el almacenamiento local (interceptando las
  peticiones). Con el país descargado, la ruta funciona sin señal.

## Decisiones del diseñador (tras la revisión de un constructor)

- **Primero una prueba de rendimiento:** antes de todo lo demás, una pantalla con el mapa 3D
  (terreno + edificios + capa de puentes + seguimiento a 1 Hz) medida en el teléfono del dueño.
  Pasa si se mueve fluido (≥ 30 cuadros/s al seguir el auto). Si no pasa: bajar exageración,
  edificios sólo con zoom alto, o inclinación máxima 60°.
- **Puentes y túneles:** sólo estilo (orden por `layer`, borde, sombra, punteado), con los
  atributos `brunnel`/`layer` de las teselas OpenMapTiles. Levantar puentes en 3D queda para la
  capa propia de la hoja de ruta.
- **«Adelante en la calle actual»:** regla simple, sin «map matching»: la calle actual es la vía
  de OpenStreetMap más cercana (≤ 20 m) cuyo rumbo coincide con el del auto (±30°). Un aviso
  cuenta si está a ≤ 20 m de esa vía o de la ruta, adelante y dentro de ±30° del rumbo. La misma
  vía da la `maxspeed`. Se aceptan algunos falsos avisos en calles paralelas y cruces a distinto
  nivel; se miden en la prueba.
- **Overpass:** dos consultas por celda: avisos puntuales (radares, lomos, pozos) y vías con
  `maxspeed` y su geometría. Los errores (429, tiempo agotado) se reintentan en silencio con la
  pausa que pide el servicio; un ícono discreto indica «avisos sin actualizar». Sólo avisos
  puntuales; `surface` dañada no se muestra en esta prueba.
- **Idioma y unidades:** español (es-UY) y km/h; el texto de las indicaciones lo genera la app a
  partir de las maniobras de OSRM.
- **Descargas:** se encadenan varias descargas de ≤ 3000 teselas cada una (respetando ≤ 4 pedidos
  en paralelo) hasta cubrir el área elegida, con zoom 5-14 para el mapa base y 5-12 para el
  relieve, y un tope de área de unos 60 × 60 km; la app muestra el tamaño estimado antes. Se
  guardan también estilo, glifos y sprites, y el WebView los recibe interceptando las peticiones.
- **Proyecto:** `:nav` copia el tema y las fuentes de `:kart` (no se toca `:kart`); SQLite de
  Android sin librerías extra; sin repositorios Gradle nuevos (MapLibre GL JS va en `assets/`).
- **Pruebas:** unitarias en la JVM para la caché por celdas, la regla de avisos, el recálculo de
  ruta, el texto de las indicaciones y el plan de descarga; el mapa se prueba en el teléfono.

## Decisiones del dueño (2026-12-01)

- **Voz y avisos «estándar»**, como Google Maps o Waze: siguen funcionando con la pantalla
  apagada o con otra app abierta (servicio en primer plano de ubicación con notificación fija), y
  bajan el volumen de la música mientras hablan (foco de audio transitorio).
- **Teléfono de prueba:** Honor Magic 6 Lite (gama media, Snapdragon 6 Gen 1). La prueba de
  fluidez se mide ahí. Honor cierra apps en segundo plano de forma agresiva: la app pide quedar
  fuera del ahorro de batería y lo explica en pantalla.
- **Identificación ante los servicios públicos:** User-Agent `Ruta3D-prueba/0.1 (Android; <email>)`
  con el email de contacto que dio el dueño. Como el repositorio es público, el email **no se
  escribe en el código ni en este documento**: se lee al compilar de `local.properties`
  (`nav.contactEmail`, no versionado) o de una variable/secreto del CI, y llega a la app por
  `BuildConfig`. Sin el valor, el User-Agent va sin email.

## Estilo visual (decisión del dueño, 2026-12-01)

Objetivo de referencia: la navegación «inmersiva» estilizada (vista 3D detrás del auto, ruta
brillante con flecha de maniobra, auto 3D, burbuja de velocidad máxima, nombre de la vía abajo,
puentes con volumen), como idea, no como copia de ningún producto. **Paleta: la del escáner**
(`app/.../ui/Theme.kt`): fondo grafito `#26262B`, barra `#1E1E22`, paneles `#2C2C31`, campos
`#3A3A40`, divisores `#3F3F46`; acento violeta `#8B2FE0` (ruta, botón principal), violeta claro
`#B36BFF` (brillo de la ruta, títulos), `#4E2577` (selección); OK `#5BD47A`, aviso `#F2B84B`;
texto `#E8E8EC` / `#9C9CA6` / `#66666F`. El estilo del mapa (tierra, calles, edificios, agua) se
arma en esos grises con la ruta en violeta brillante, y la interfaz de la app usa la misma
paleta (reemplaza la del kart en `:nav`).

Orden: parte 2 = «que se vea así» (estilo de mapa propio en la paleta del escáner, ruta con
brillo y flecha, auto 3D, burbuja de velocidad, nombre de la vía); parte 3 = capa 3D propia
(calles con volumen, puentes levantados con columnas, carriles); después semáforos, árboles,
avisos, rutas locales y descargas.

## Lo que queda al constructor

- Diseño visual exacto de las pantallas (tomar el estilo de la app de kart: fondo oscuro,
  números grandes en Barlow Condensed).
- Formato de la caché local y de las zonas descargadas.
- Versión exacta de MapLibre GL JS (fija y empaquetada).

## Preguntas abiertas

- Nombre definitivo de la app.
- País de prueba (se asume Uruguay; los datos son mundiales).

## Hoja de ruta (después de la prueba)

Detección de pozos y lomos con los sensores, navegación en túneles
con el INS, reportes compartidos (relays tipo Nostr o servidor propio), capa 3D propia que levanta
puentes sobre otras calles.
