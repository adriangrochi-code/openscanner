# Ruta 3D, parte 2: estilo inmersivo con la paleta del escáner — plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Que Ruta 3D se vea como la referencia de navegación inmersiva: mapa e interfaz en la paleta del escáner (grafito y violeta), ruta violeta brillante con flecha de maniobra, auto 3D, nombre de la vía y burbuja de velocidad.

**Architecture:** El estilo base de OpenFreeMap se recolorea al cargar con una tabla de colores por tipo de capa en `map.js` (sin alojar estilos propios). La ruta llega del OSRM público (respaldo previsto en el diseño hasta que exista la ruta local) y se dibuja con dos capas de línea, el brillo y el núcleo. El auto es una capa personalizada de MapLibre con three.js empaquetado, armado con formas simples (sin modelos de terceros). La lógica de maniobras, el texto de las indicaciones y la paleta viven en Kotlin puro con pruebas JUnit.

**Tech Stack:** el de la parte 1; three.js (versión fija, MIT, empaquetado en `assets/three/`).

**Spec:** `docs/superpowers/specs/2026-12-01-nav-mapa-3d-design.md` (sección «Estilo visual»).

## Global Constraints

- Paleta (copiada de `app/.../ui/Theme.kt`): Bar `#1E1E22`, Bg `#26262B`, Panel `#2C2C31`, Field `#3A3A40`, Divider `#3F3F46`, Purple `#8B2FE0`, PurpleDim `#4E2577`, PurpleText `#B36BFF`, Ok `#5BD47A`, Warn `#F2B84B`, Text `#E8E8EC`, TextDim `#9C9CA6`, TextOff `#66666F`. Reemplaza la paleta del kart en toda la interfaz de `:nav`.
- Mapa:
  - **Fondo y suelo:** `#26262B`.
  - **Agua:** `#1E1E22` con borde `#3A3A40`.
  - **Parques:** `#2C2C31`.
  - **Calles:** secundarias `#3A3A40`, principales `#4A4A52` y autopistas `#55555E`, con bordes en `#1E1E22`.
  - **Edificios 3D:** `#34343B` con altura real y `fill-extrusion-vertical-gradient`.
  - **Textos:** `#E8E8EC` con halo `#1E1E22`.
  - **Puentes:** borde `#9C9CA6`.
  - **Túneles:** `#66666F` punteado.
- Ruta: núcleo `#8B2FE0` de 6-10 px según zoom, y brillo `#B36BFF` de 18-26 px con opacidad 0,35 y `line-blur` 6.
- Rutas por OSRM público (`https://routing.openstreetmap.de/routed-car/route/v1/driving/`), como máximo 1 pedido/s. La URL va en `sources.json`, con el User-Agent de la parte 1. Sin servidor propio.
- El email de contacto nunca en archivos versionados. Comentarios y commits en español; `PROGRESS.md` en inglés.
- Verificación global: `./gradlew --no-daemon :ins:test :kart:testDebugUnitTest :kart:assembleDebug :nav:testDebugUnitTest :nav:assembleDebug :app:assembleDebug` (SDK `/root/android-sdk`; Maven Central puede dar 429: reintentar espaciado, nunca espejos ni init scripts).
- El contenedor del mapa sigue con posición fija (arreglo 0.1.1); no se toca.

## Review Focus

1. Sin red al pedir la ruta, o OSRM con 429: el mensaje «No se pudo calcular la ruta» y el mapa siguen funcionando → Task 2.
2. GPS fuera de la ruta: recálculo a > 40 m durante 5 s, sin pedir más de 1 por segundo → prueba en Task 2.
3. El estilo base cambia de nombres de capa: el recoloreado se basa en `type` y `source-layer`/`class`, no en ids exactos, así que no se rompe → Task 1.
4. Teléfono lento: el auto 3D se puede apagar desde «Calidad» (BAJA lo apaga) → Task 3.
5. Calle sin nombre bajo el auto: la píldora se oculta y no muestra «null» → Task 3.

---

### Task 1: Paleta del escáner en la interfaz y el mapa

**Files:**
- Modify: `nav/src/main/java/com/tisma/nav/ui/Theme.kt` (paleta del escáner), todas las pantallas que usan colores del kart, `nav/src/main/assets/map/map.js`
- Create: `nav/src/main/assets/map/palette.js` (tabla de colores por tipo de capa)
- Test: `nav/src/test/java/com/tisma/nav/ui/PaletteTest.kt`

**Interfaces:**
- Produces: `object NavColors` con los nombres de la paleta del escáner (Bar, Bg, Panel, Field, Divider, Purple, PurpleDim, PurpleText, Ok, Warn, Text, TextDim, TextOff) y `Surface`/`Background` como alias; `palette.js` exporta `applyPalette(map)`, que se llama en `load` antes de añadir las capas propias.
- Reglas de `applyPalette`:
  - Recorre `map.getStyle().layers` y cambia la propiedad de color según el tipo de capa:
    - `background`
    - `fill`, por `source-layer`: water, landcover, landuse, park
    - `line`, según la `class` del filtro, o si no por prefijo de id: road, tunnel, bridge, waterway, boundary
    - `fill-extrusion`
    - `symbol`: `text-color` y `text-halo`
  - Con los valores de Global Constraints.
  - Si una capa no se reconoce, la deja igual.

- [ ] **Step 1: Prueba que falla** (`PaletteTest`): los 13 colores de `NavColors` coinciden con los hex del escáner.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implementar. Botones principales en Purple; chips y paneles en Panel/Field; textos en Text/TextDim.
- [ ] **Step 4:** Run la verificación global → PASS.
- [ ] **Step 5:** Commit `Nav: paleta del escáner en la interfaz y el mapa`.

### Task 2: Destino, ruta violeta brillante y flecha de maniobra

**Files:**
- Create: `nav/src/main/java/com/tisma/nav/route/RouteClient.kt`, `Route.kt`, `Instructions.kt`, `Reroute.kt`
- Modify: `MainActivity.kt`, `map.js`, `MapBridge.kt`, `nav/src/main/assets/config/sources.json`
- Test: `nav/src/test/java/com/tisma/nav/route/RouteParseTest.kt`, `InstructionsTest.kt`, `RerouteTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class Step(val maneuverType: String, val modifier: String?, val name: String, val distanceM: Double, val location: LatLon)
  data class Route(val coords: List<LatLon>, val distanceM: Double, val durationS: Double, val steps: List<Step>)
  object RouteParse { fun fromOsrm(json: String): Route? }            // geometries=geojson, steps=true
  object Instructions { fun text(step: Step): String }                // español: "Girá a la derecha en Av. Italia", "Seguí derecho", "En la rotonda, tomá la 2.ª salida", "Llegaste a destino"
  class Reroute { fun onFix(tNs: Long, pos: LatLon, route: Route): Boolean }  // true = pedir ruta nueva: > 40 m de la ruta durante ≥ 5 s, ≥ 1 s desde el último pedido
  class RouteClient(baseUrl: String, userAgent: String) { suspend fun route(from: LatLon, to: LatLon): Result<Route> }
  ```
  `MapBridge.setRoute(coords, nextManeuver: LatLon?, bearingDeg: Double?)` y `clearRoute()`.
- Pantalla y mapa:
  - **Elegir destino:** mantener apretado el mapa pone el destino (con un pin violeta), y la app pide la ruta desde la posición actual.
  - **Ruta:** se dibuja en dos capas debajo de los textos, el brillo y encima el núcleo.
  - **Flecha:** blanca con borde violeta en el próximo giro, orientada según la maniobra.
  - **Indicación:** arriba, una tarjeta Panel con el texto de la próxima indicación y la distancia («300 m»).
  - **Cancelar:** el botón «✕» borra la ruta.

- [ ] **Step 1: Pruebas que fallan:**
  - `RouteParseTest`: un JSON real de OSRM, guardado como recurso de prueba en `src/test/resources/osrm-ejemplo.json`, da las coordenadas, la distancia y los pasos.
  - `InstructionsTest`: turn/right → «Girá a la derecha en X»; sin nombre → «Girá a la derecha»; roundabout con exit 2 → «En la rotonda, tomá la 2.ª salida»; arrive → «Llegaste a destino».
  - `RerouteTest`: a 50 m durante 4 s → false; a 50 m durante 5 s → true; otra vez enseguida → false (< 1 s); en la ruta → false.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implementar (pedidos fuera del hilo principal; errores → «No se pudo calcular la ruta», con el mapa intacto).
- [ ] **Step 4:** Run la verificación global → PASS.
- [ ] **Step 5:** Commit `Nav: destino, ruta violeta brillante e indicaciones`.

### Task 3: Auto 3D, nombre de la vía y burbuja de velocidad

**Files:**
- Create: `nav/src/main/assets/three/three.module.min.js` (versión fija; licencia MIT en `THIRD_PARTY.md`), `nav/src/main/assets/map/car.js`
- Modify: `map.js`, `MapBridge.kt`, `MainActivity.kt`, `perf/FpsStats.kt` (BAJA apaga el auto)
- Test: `nav/src/test/java/com/tisma/nav/map/RoadNameTest.kt`

**Interfaces:**
- Produces:
  - `MapBridge.setCar(lat, lon, bearingDeg, visible)`.
  - El evento JS `road` con el nombre de la vía bajo el auto, sacado de `queryRenderedFeatures` en el punto del auto sobre las capas de `transportation_name` / `transportation`. Se manda cada 1 s y solo si cambió.
  - `fun roadLabel(raw: String?): String?` (puro): devuelve null si viene vacío, "null" o solo espacios; recorta a 40 caracteres con «…».
  - `MapSettings.car3d: Boolean`: ALTA y MEDIA → true, BAJA → false.
- Auto:
  - **Construcción:** capa personalizada de MapLibre con three.js; un auto estilizado armado con cajas y cilindros. Carrocería `#E8E8EC`, vidrios `#26262B`, luces traseras `#FF4D6A`, y un halo violeta `#B36BFF` en el piso.
  - **Tamaño:** unos 4,5 m de largo a escala real, con un mínimo en pantalla para que se vea con zoom bajo.
  - **Movimiento:** se ubica en la posición del GPS con el rumbo de la cámara y se mueve suave, interpolando 1 s entre fijos.
- Pantalla:
  - **Nombre de la vía:** una píldora Panel abajo al centro con el texto («Av. 18 de Julio»), oculta si no hay nombre.
  - **Burbuja de velocidad:** a la derecha del auto, con borde PurpleText, la velocidad actual en km/h, en Barlow Condensed. La velocidad máxima de la calle llega con la parte de avisos.

- [ ] **Step 1: Pruebas que fallan** (`RoadNameTest`): null → null; «null» → null; «  » → null; un nombre de 50 caracteres → 40 con «…»; «Av. Italia» → igual.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run la verificación global → PASS. Subir `versionName` a `0.2.0` y `versionCode` a 2. Entrada en `PROGRESS.md` (inglés): el estilo nuevo y qué mirar en el teléfono (legibilidad de noche y de día, auto, ruta, fluidez con el auto 3D).
- [ ] **Step 5:** Commit `Nav: auto 3D, nombre de la vía y burbuja de velocidad`.
