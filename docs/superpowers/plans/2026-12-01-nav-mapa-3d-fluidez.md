# Ruta 3D, parte 1: mapa 3D, seguimiento y prueba de fluidez — plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Una app instalable `:nav` que muestra el mapa 3D (relieve, edificios, puentes y túneles por nivel) con MapLibre GL JS en un WebView, sigue al auto con la vista inclinada y mide su propia fluidez, para probarla en el Honor Magic 6 Lite antes de construir avisos, rutas y descargas.

**Architecture:** Módulo de app `:nav` (Kotlin, Compose). El mapa es un `WebView` con un HTML local y MapLibre GL JS empaquetado en `assets/` (sin CDN). Un puente tipado Kotlin↔JS (`MapBridge`) manda posición, rumbo, modo de cámara y ajustes, y recibe los cuadros por segundo. La lógica pura (configuración del estilo, cálculo de cámara, User-Agent, estadísticas de fluidez) vive sin Android y se prueba en la JVM.

**Tech Stack:** Kotlin 2.1.21, AGP 8.10.1, Compose BOM 2024.12.01 (como `:kart`), MapLibre GL JS (versión fija, la última 4.x o 5.x estable con `setTerrain`, archivos `maplibre-gl.js` y `maplibre-gl.css` en `assets/maplibre/`), `androidx.webkit` (WebViewAssetLoader), JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-01-nav-mapa-3d-design.md`

**Partes siguientes (otros planes):** 2) avisos (Overpass, caché por celdas, voz, servicio en segundo plano); 3) búsqueda y rutas locales (Nominatim, GraphHopper con extracto de Geofabrik, giro a giro); 4) descargar zonas.

## Global Constraints

- `applicationId` y `namespace` `com.tisma.nav`, nombre visible «Ruta 3D», minSdk 30, compile/targetSdk 35, JVM 17 (source/target/jvmTarget, sin toolchain), sólo `arm64-v8a`; firma de depuración con la misma keystore fija que `:kart` (`kart/debug.keystore`, referenciada desde `nav/build.gradle.kts`).
- Sin servidor propio. URLs en `nav/src/main/assets/config/sources.json`: estilo `https://tiles.openfreemap.org/styles/liberty`; relieve `https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png` (encoding `terrarium`, tileSize 256, maxzoom 15).
- User-Agent de todas las peticiones de red (WebView y nativas): `Ruta3D-prueba/0.1 (Android; <email>)`, con el email leído al compilar de `local.properties` `nav.contactEmail` o de la variable de entorno `NAV_CONTACT_EMAIL` (secreto de CI) hacia `BuildConfig.CONTACT_EMAIL`; vacío → `Ruta3D-prueba/0.1 (Android)`. **El email nunca se escribe en archivos versionados.**
- Atribución siempre visible: «© OpenStreetMap · OpenFreeMap · Mapzen/AWS Terrain Tiles».
- Estilo de la app: el tema oscuro y Barlow Condensed de `:kart` copiados a `:nav` (no se modifica `:kart`).
- Comentarios y commits en español; `PROGRESS.md` en inglés.
- Verificación global: `./gradlew --no-daemon :ins:test :kart:testDebugUnitTest :kart:assembleDebug :nav:testDebugUnitTest :nav:assembleDebug :app:assembleDebug` (SDK en `/root/android-sdk`; Maven Central puede devolver 429: reintentar espaciado, nunca espejos ni init scripts).

## Review Focus

1. Sin internet al abrir la app: el mapa muestra un aviso «Sin conexión» y la app no se cierra → manejo en Task 1 (error de carga del estilo en JS → evento al puente → estado en Compose), prueba del estado puro en Task 1.
2. Sin permiso de ubicación: el mapa funciona en modo libre y un botón pide el permiso; no hay seguimiento → Task 2, prueba de `CameraMode` en Task 2.
3. GPS con saltos o rumbo nulo parado: la cámara no gira de golpe (rumbo sólo con > 2 m/s, suavizado) → prueba en Task 2.
4. Teléfono lento (menos de 30 cuadros/s): el ajuste «calidad» baja exageración/inclinación/edificios sin reiniciar → Task 3.
5. WebView que se recrea al girar la pantalla o volver de segundo plano: no se pierde la posición de cámara ni los ajustes → Task 1 (configChanges + estado guardado).

---

### Task 1: Módulo `:nav` con el mapa 3D en un WebView

**Files:**
- Create: `nav/build.gradle.kts`, `nav/src/main/AndroidManifest.xml`, `nav/src/main/java/com/tisma/nav/MainActivity.kt`, `nav/src/main/java/com/tisma/nav/ui/Theme.kt` (copia de `:kart`), `nav/src/main/res/font/*` (copia), `nav/src/main/res/values/strings.xml`
- Create: `nav/src/main/assets/maplibre/maplibre-gl.js`, `maplibre-gl.css` (versión fija; licencia BSD-3 en `THIRD_PARTY.md`), `nav/src/main/assets/map/index.html`, `nav/src/main/assets/map/map.js`, `nav/src/main/assets/config/sources.json`
- Create: `nav/src/main/java/com/tisma/nav/map/MapBridge.kt`, `MapStyle.kt`, `UserAgent.kt`
- Modify: `settings.gradle.kts`, `.github/workflows/app-android.yml`, `THIRD_PARTY.md`
- Test: `nav/src/test/java/com/tisma/nav/map/MapStyleTest.kt`, `UserAgentTest.kt`, `MapLoadStateTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class MapSettings(val exaggeration: Double = 1.3, val maxPitch: Double = 70.0, val buildings3d: Boolean = true, val showFps: Boolean = true)
  object MapStyle { fun initJson(sources: Sources, settings: MapSettings): String }   // objeto que map.js recibe en init()
  data class Sources(val styleUrl: String, val terrainUrl: String)                  // de sources.json
  object UserAgent { fun of(contactEmail: String): String }
  sealed interface MapLoadState { object Loading; object Ready; data class Error(val reason: String) }
  fun mapLoadStateOf(event: String, detail: String): MapLoadState                   // puro: eventos JS → estado
  class MapBridge(webView: WebView) {
      fun init(json: String); fun setCamera(lat: Double, lon: Double, bearing: Double, pitch: Double, zoom: Double, durationMs: Int)
      fun applySettings(s: MapSettings)
      val events: Flow<Pair<String, String>>   // "loaded", "error", "fps" con detalle
  }
  ```
- `map.js`:
  - `init(cfg)` crea el mapa con el estilo, añade la fuente `raster-dem` (terrarium) y llama a `setTerrain({source, exaggeration})`.
  - Añade `hillshade`, `sky` y edificios `fill-extrusion` (si `buildings3d`).
  - Añade capas de puentes y túneles sobre `transportation` según `brunnel` y `layer`: puentes con borde claro y una sombra desplazada; túneles punteados con opacidad 0,5.
  - Reporta `loaded` / `error` / `fps`; los fps los mide con `requestAnimationFrame` cada 1 s.
  - Funciones `setCamera(...)` y `applySettings(...)`.
- WebView:
  - Carga `https://appassets.androidplatform.net/assets/map/index.html` con `WebViewAssetLoader`.
  - JS activado, sin acceso a archivos; User-Agent de `UserAgent.of(BuildConfig.CONTACT_EMAIL)`.
  - `configChanges` para orientación y tamaño; la cámara se guarda en `rememberSaveable`.

- [ ] **Step 1: Pruebas que fallan:**
  - `UserAgentTest`: email vacío → `"Ruta3D-prueba/0.1 (Android)"`; `"a@b.c"` → `"Ruta3D-prueba/0.1 (Android; a@b.c)"`.
  - `MapStyleTest`: el JSON tiene `terrain.exaggeration = 1.3`, la URL terrarium exacta, `maxPitch = 70`, `buildings3d = true`; con ajustes cambiados se refleja cada uno.
  - `MapLoadStateTest`: `("loaded","")` → Ready; `("error","style")` → Error("style"); evento desconocido → Loading.
- [ ] **Step 2:** Run `./gradlew --no-daemon :nav:testDebugUnitTest` → FAIL (no compila).
- [ ] **Step 3:** Implementar el módulo (forma de `kart/build.gradle.kts`, `buildConfigField("String","CONTACT_EMAIL", …)` desde `local.properties`/entorno), los assets y el puente. En pantalla: el mapa a pantalla completa y la atribución; con `Error` se muestra «Sin conexión: el mapa necesita internet» y un botón «Reintentar».
- [ ] **Step 4:** Run la verificación global → BUILD SUCCESSFUL. CI: `paths` + `nav/**`, tareas `:nav:testDebugUnitTest :nav:assembleDebug`, artefacto `nav-debug-apk`, `env: NAV_CONTACT_EMAIL: ${{ secrets.NAV_CONTACT_EMAIL }}`.
- [ ] **Step 5:** Commit `Nav: mapa 3D con MapLibre GL JS, relieve, puentes y túneles`.

### Task 2: Seguimiento del auto con GPS

**Files:**
- Create: `nav/src/main/java/com/tisma/nav/follow/CameraFollow.kt`, `LocationSource.kt`
- Modify: `MainActivity.kt`, `AndroidManifest.xml` (ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
- Test: `nav/src/test/java/com/tisma/nav/follow/CameraFollowTest.kt`

**Interfaces:**
- Consumes: `MapBridge.setCamera`, `MapSettings`.
- Produces:
  ```kotlin
  enum class CameraMode { FREE, FOLLOW }
  data class Fix(val tNs: Long, val lat: Double, val lon: Double, val speedMps: Double?, val bearingDeg: Double?, val accM: Double?)
  data class CameraTarget(val lat: Double, val lon: Double, val bearing: Double, val pitch: Double, val zoom: Double)
  class CameraFollow(settings: MapSettings) { fun onFix(f: Fix): CameraTarget? ; var mode: CameraMode }   // null en FREE
  ```
- Reglas de `CameraFollow`:
  - Rumbo: sólo se actualiza con velocidad > 2 m/s. Se suaviza con exponencial (τ 0,8 s), tomando el camino más corto entre ángulos (de 359° a 1° gira 2°, no 358°).
  - Inclinación: `min(60, settings.maxPitch)`.
  - Zoom: 17 a menos de 30 km/h y 15 a más de 90 km/h, con interpolación lineal entre medio.
  - La cámara se coloca un poco adelante de la posición: 30 % de la pantalla hacia el rumbo.
  - Si se arrastra el mapa, el modo pasa a FREE; el botón «centrar» vuelve a FOLLOW.
- `LocationSource`: `FusedLocation` no está disponible sin Play Services en algunos Honor, así que usa `LocationManager.GPS_PROVIDER` a 1 Hz y emite `Fix`.

- [ ] **Step 1: Pruebas que fallan** (`CameraFollowTest`):
  - Parado con rumbo aleatorio → el rumbo de la cámara no cambia.
  - Rumbo de 359° → 1° → gira por el camino corto.
  - 20 km/h → zoom 17; 120 km/h → zoom 15; 60 km/h → zoom ≈ 16.
  - En FREE → `null`.
  - Salto de GPS de 50 m con precisión de 40 m → se ignora (precisión > 30 m).
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implementar. Sin permiso de ubicación: modo FREE y botón «Activar ubicación». En pantalla: la velocidad del GPS grande abajo a la izquierda (km/h, Barlow Condensed) y el botón centrar.
- [ ] **Step 4:** Run la verificación global → PASS.
- [ ] **Step 5:** Commit `Nav: seguimiento del auto con la vista inclinada`.

### Task 3: Ajustes de calidad y medidor de fluidez

**Files:**
- Create: `nav/src/main/java/com/tisma/nav/perf/FpsStats.kt`, `nav/src/main/java/com/tisma/nav/ui/QualitySheet.kt`
- Modify: `MainActivity.kt`, `PROGRESS.md`
- Test: `nav/src/test/java/com/tisma/nav/perf/FpsStatsTest.kt`

**Interfaces:**
- Consumes: `MapBridge.events` ("fps"), `MapBridge.applySettings`, `MapSettings`.
- Produces:
  ```kotlin
  class FpsStats(windowS: Int = 30) { fun add(fps: Double); val p50: Double; val p10: Double; val verdict: String }  // "Fluido" si p10 ≥ 30, "Aceptable" si p10 ≥ 20, si no "Lento"
  enum class Quality(val settings: MapSettings) { ALTA(MapSettings()), MEDIA(MapSettings(exaggeration = 1.2, maxPitch = 60.0)), BAJA(MapSettings(exaggeration = 1.0, maxPitch = 50.0, buildings3d = false)) }
  ```
- Pantalla:
  - Un chip con los fps y el veredicto, solo si `showFps` está activo.
  - Una hoja de ajustes con la calidad (ALTA/MEDIA/BAJA) y el medidor encendido o apagado. Se aplica sin recargar el mapa.
  - El ajuste se guarda en SharedPreferences.

- [ ] **Step 1: Pruebas que fallan** (`FpsStatsTest`): 30 muestras de 45 → «Fluido»; con el 15 % en 18 → p10 < 20 → «Lento»; la ventana de 30 s descarta lo viejo.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run la verificación global → PASS. Subir `versionName` `0.1.0`, `versionCode` 1. Entrada en `PROGRESS.md` (inglés): qué hace la prueba y qué medir en el Honor Magic 6 Lite (veredicto en ciudad con edificios, en ruta siguiendo, con calidad ALTA y MEDIA).
- [ ] **Step 5:** Commit `Nav: ajustes de calidad y medidor de fluidez`.
