# App de kart 0.1: grabación y HUD básico — plan de implementación (plan 2 de 5)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Una app Android instalable (`:kart`) que, montada en el kart, graba todos los sensores, el GPS (fix y mediciones crudas) y el video de la cámara en una sesión local, corre el INS en modo vehículo en vivo y muestra el HUD con el estilo de las maquetas.

**Architecture:** Módulo de app `:kart` (Compose) que depende de `:ins`. La lógica pura (formato de sesión, escritor, lector, reproductor, estado del HUD) vive en el paquete `com.tisma.kart.session` / `com.tisma.kart.hud` sin imports de Android y se prueba en la JVM. Un servicio en primer plano (`RecordingService`, tipo `location`) dueño de sensores, GNSS e INS; la cámara (CameraX) está ligada a la actividad, con la pantalla siempre encendida. Las pantallas siguen las maquetas https://claude.ai/artifact/PpZcqVk6bqWEBvsNuYED2A (HUD = base del estilo).

**Tech Stack:** Kotlin 2.1.21, AGP 8.10.1, Compose BOM 2024.12.01 (como `:app`), CameraX 1.4.x (camera-core, camera2, lifecycle, video, view; Apache-2.0), JUnit 4.13.2, Robolectric 4.14.1 + Roborazzi 1.32.2 para capturas de pantalla en la JVM.

**Spec:** `docs/superpowers/specs/2026-11-30-kart-app-ins-compartido-design.md`

**Planes siguientes:** 3) vueltas, delta, sectores, medición 0-100/cada 10 km/h, resumen de sesión; 4) referencia de pista refinada por vuelta, corrección en vivo, suavizado; 5) coaching en vivo y en boxes, mapa real.

## Global Constraints

- `applicationId` `com.tisma.kart`, `namespace` `com.tisma.kart`, minSdk 30, targetSdk/compileSdk 35, JVM 17 (source/target/jvmTarget, sin toolchain), sólo `arm64-v8a`.
- El INS se usa con `StrapdownIns(vehicle = VehicleOptions())`; nada del INS se copia en `:kart`.
- Reloj común de todo lo grabado: `SystemClock.elapsedRealtimeNanos()` (los `SensorEvent.timestamp` y `Location.elapsedRealtimeNanos` ya lo están).
- Sensores esenciales (acelerómetro, giróscopo, magnetómetro) a la máxima frecuencia (`SENSOR_DELAY_FASTEST`, permiso `HIGH_SAMPLING_RATE_SENSORS`); barómetro y el resto a 50 Hz.
- La app no sube nada a internet en esta versión; la sesión se comparte a mano (zip).
- Estilo: fondo `#0B0D10`, superficie `#15191E`, borde `#252B33`, texto `#F2F4F5`, secundario `#9AA4AE`, gana `#34D27B`, pierde `#FF6B4A`, info `#4DA3FF`, estimado `#F5B83D`, REC `#FF4D4D`; números en Barlow Condensed (fuente empaquetada en `res/font`, licencia OFL anotada en `THIRD_PARTY.md`; si no se puede descargar aquí, `FontFamily.SansSerif` con `FontWeight.Bold` y se anota), texto en la fuente del sistema.
- HUD horizontal (landscape, `sensorLandscape`); grilla y lista de sesiones en vertical.
- Comentarios y commits en español; `PROGRESS.md` en inglés.
- Verificación global: `./gradlew --no-daemon :ins:test :kart:testDebugUnitTest :kart:assembleDebug :app:assembleDebug` (el SDK está en `/root/android-sdk`, `local.properties` ya apunta ahí).

## Review Focus

1. Sesión cortada a la mitad (la app muere, batería, Android mata el proceso): los CSV ya escritos deben quedar legibles y el lector debe tolerar la última línea incompleta → prueba en Task 2.
2. Sin permiso de ubicación o GPS apagado: la app graba sensores y video igual y el HUD muestra «SIN GPS» → prueba en Task 5 (estado del HUD) y manejo en Task 3.
3. Sensores que no existen en el teléfono (sin barómetro, sin magnetómetro): se graban los que haya; `meta.json` lista los que faltan → prueba en Task 2 (meta) y manejo en Task 3.
4. Pantalla bloqueada o app en segundo plano durante la grabación: sensores y GNSS siguen (servicio en primer plano); el video puede cortarse y se marca en `events.csv` → manejo en Task 3/4, verificación manual anotada.
5. Disco lleno: la grabación se detiene con un aviso, sin corromper lo ya escrito → prueba del escritor en Task 2.

---

### Task 1: Módulo `:kart` instalable

**Files:**
- Create: `kart/build.gradle.kts`, `kart/src/main/AndroidManifest.xml`, `kart/src/main/java/com/tisma/kart/MainActivity.kt`, `kart/src/main/java/com/tisma/kart/ui/Theme.kt`, `kart/src/main/res/values/strings.xml`, `kart/src/main/res/font/barlow_condensed_*.ttf`
- Modify: `settings.gradle.kts`, `.github/workflows/app-android.yml`, `THIRD_PARTY.md`

**Interfaces:**
- Produces: `object KartColors` (los colores de Global Constraints como `Color`), `val BarlowCondensed: FontFamily`, `@Composable fun KartTheme(content: @Composable () -> Unit)`.

- [ ] **Step 1:** `settings.gradle.kts` incluye `:kart`. `kart/build.gradle.kts` copia la forma de `app/build.gradle.kts` (Compose, mismo BOM, `implementation(project(":ins"))`, CameraX, Robolectric/Roborazzi en test).
- [ ] **Step 2:** Manifest: permisos CAMERA (sin RECORD_AUDIO: el video va sin audio en 0.1), ACCESS_FINE_LOCATION, FOREGROUND_SERVICE, FOREGROUND_SERVICE_LOCATION, POST_NOTIFICATIONS, WAKE_LOCK, HIGH_SAMPLING_RATE_SENSORS; `MainActivity` launcher, nombre visible «Kart».
- [ ] **Step 3:** `MainActivity` muestra una pantalla vacía con `KartTheme`. Run `./gradlew --no-daemon :kart:assembleDebug` → BUILD SUCCESSFUL y `kart/build/outputs/apk/debug/kart-debug.apk` existe.
- [ ] **Step 4:** CI: `paths` incluye `kart/**`; el comando añade `:kart:assembleDebug :kart:testDebugUnitTest`; nuevo `upload-artifact` `kart-debug-apk` con `kart/build/outputs/apk/debug/*.apk`.
- [ ] **Step 5:** Commit `Kart: módulo de app instalable con el tema de las maquetas`.

### Task 2: Formato de sesión, escritor, lector y reproductor (JVM puro)

**Files:**
- Create: `kart/src/main/java/com/tisma/kart/session/SessionFormat.kt`, `SessionWriter.kt`, `SessionReader.kt`, `SessionReplay.kt`
- Test: `kart/src/test/java/com/tisma/kart/session/SessionRoundTripTest.kt`, `SessionReplayTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  // Una sesión = una carpeta `sessions/<yyyyMMdd-HHmmss>/` con:
  //  imu.csv        t_ns,type,x,y,z          (type: accel|gyro|mag|accel_unc|gyro_unc|pressure|game_rv|rv; pressure usa x)
  //  gnss_fix.csv   t_ns,provider,lat,lon,alt_m,h_acc_m,v_acc_m,speed_mps,speed_acc_mps,bearing_deg
  //  gnss_raw.csv   t_ns,svid,constellation,cn0_dbhz,pseudorange_rate_mps,pseudorange_rate_unc_mps,accumulated_delta_range_m,adr_state,carrier_hz,time_offset_ns,state,received_sv_time_ns,received_sv_time_unc_ns,full_bias_ns,bias_ns,drift_nsps
  //  events.csv     t_ns,event,detail       (start, stop, video_start, video_stop, gps_lost, gps_back, disk_full, …)
  //  video.mp4      (Task 4)
  //  meta.json      {"format":1,"app_version","device","sensors":[...],"missing":[...],"started_ns","wall_clock_iso"}
  object SessionFormat { const val VERSION = 1; val IMU_HEADER: String; val FIX_HEADER: String; val RAW_HEADER: String; val EVENTS_HEADER: String }
  class SessionWriter(dir: File, flushEveryMs: Long = 500) : Closeable {
      fun imu(tNs: Long, type: String, x: Double, y: Double, z: Double)
      fun fix(f: FixRow); fun raw(r: RawRow); fun event(tNs: Long, event: String, detail: String = "")
      fun meta(m: SessionMeta)
      val failed: Boolean   // true tras un IOException (p. ej. disco lleno): deja de escribir, no lanza
  }
  data class FixRow(tNs: Long, provider: String, lat: Double, lon: Double, altM: Double?, hAccM: Double?, vAccM: Double?, speedMps: Double?, speedAccMps: Double?, bearingDeg: Double?)
  data class RawRow(/* las columnas de gnss_raw.csv, nulos como campo vacío */)
  data class SessionMeta(appVersion: String, device: String, sensors: List<String>, missing: List<String>, startedNs: Long, wallClockIso: String)
  class SessionReader(dir: File) { fun imu(): Sequence<ImuRow>; fun fixes(): Sequence<FixRow>; fun events(): Sequence<EventRow>; fun meta(): SessionMeta? }
  data class ImuRow(tNs: Long, type: String, x: Double, y: Double, z: Double)
  object SessionReplay { fun run(reader: SessionReader, ins: StrapdownIns, onState: (InsState) -> Unit = {}) }  // mezcla imu y fixes por t_ns
  ```
- Escritura con `BufferedWriter` por archivo, `flush()` cada `flushEveryMs` y al cerrar; números con `Locale.ROOT`.

- [ ] **Step 1: Pruebas que fallan:**
  - `roundTripKeepsEveryRow`: escribir 1000 filas imu, 10 fixes (algunos campos nulos), 3 eventos y meta → el lector devuelve lo mismo (doubles exactos vía `toString`).
  - `truncatedLastLineIsIgnored`: cortar `imu.csv` a la mitad de la última línea → el lector devuelve todas menos esa, sin excepción.
  - `writerStopsCleanlyOnIoError`: un directorio sin permiso de escritura (o un `Writer` que lanza en la fila N) → `failed == true`, las llamadas siguientes no lanzan, lo escrito antes sigue legible.
  - `metaListsMissingSensors`: meta con `missing = ["pressure"]` sobrevive el round trip.
  - `SessionReplayTest.replayMatchesLiveIns`: generar una sesión con `KartSim` (copiar a `kart/src/test` sólo lo necesario o depender de las fuentes de prueba de `:ins` con `testImplementation(project(path = ":ins", configuration = …))`, a elección; anotar en el commit), escribirla con `SessionWriter`, reproducirla con `SessionReplay` en un `StrapdownIns(vehicle = VehicleOptions())` nuevo → la posición final coincide con la de alimentar el INS directamente con las mismas muestras (< 1e-6 m).
- [ ] **Step 2:** Run `./gradlew --no-daemon :kart:testDebugUnitTest` → FAIL (no compila).
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit `Kart: formato de sesión, escritor, lector y reproductor`.

### Task 3: Servicio de grabación (sensores, GNSS, INS)

**Files:**
- Create: `kart/src/main/java/com/tisma/kart/record/RecordingService.kt`, `SensorSource.kt`, `GnssSource.kt`, `LiveState.kt`
- Modify: `kart/src/main/AndroidManifest.xml`
- Test: `kart/src/test/java/com/tisma/kart/record/LiveStateTest.kt`

**Interfaces:**
- Consumes: `SessionWriter`, `StrapdownIns`, `VehicleOptions`.
- Produces:
  ```kotlin
  data class LiveState(
      val recording: Boolean, val sessionDir: String?, val elapsedMs: Long,
      val speedKmh: Double?,           // del INS; null hasta nivelar
      val gpsStatus: GpsStatus,        // OFF, SEARCHING, OK(hz, accM), LOST
      val estimated: Boolean,          // true si no hay fix GNSS en los últimos 2 s
      val lateralG: Double, val longitudinalG: Double,
      val stillReady: Boolean,         // INS nivelado y montaje listo (mount.isReady)
      val headingAligned: Boolean,
      val missingSensors: List<String>, val diskFull: Boolean,
  )
  sealed interface GpsStatus { object Off; object Searching; data class Ok(val hz: Double, val accM: Double); object Lost }
  object LiveStateBus { val state: StateFlow<LiveState> }   // el servicio publica a ~10 Hz
  fun liveStateOf(/* entradas puras */): LiveState   // lógica pura, probada
  ```
- `RecordingService`: `foregroundServiceType="location"`, notificación «Grabando sesión»; `ACTION_START` crea la carpeta de sesión, arranca `SensorSource` (todos los tipos de Global Constraints, alimenta INS: `onAccel`, `onGyro`, `onMag`; escribe imu.csv) y `GnssSource` (`requestLocationUpdates(GPS_PROVIDER, 0 ms)` + `registerGnssMeasurementsCallback`; alimenta `onGnss` con speed/bearing/accuracies; escribe gnss_fix.csv y gnss_raw.csv; eventos `gps_lost`/`gps_back`); `ACTION_STOP` cierra todo y escribe `stop`. Un `PARTIAL_WAKE_LOCK` mientras graba. G lateral/longitudinal = aceleración lineal del INS proyectada en `mount.leftBody`/`forwardBody` (0 hasta `isReady`).

- [ ] **Step 1: Pruebas que fallan** (`LiveStateTest`, lógica pura): sin fix en 2 s → `estimated = true` y `gpsStatus = Lost`; sin permiso → `Off`; fixes a 10 Hz con 2,5 m → `Ok(10.0, 2.5)` (Hz medido en ventana de 2 s, ±0,5); `stillReady` sólo con INS nivelado y montaje listo; velocidad `null` antes de nivelar.
- [ ] **Step 2:** Run `:kart:testDebugUnitTest` → FAIL.
- [ ] **Step 3:** Implementar `liveStateOf`, luego el servicio y las fuentes (sin pruebas de JVM; deben compilar).
- [ ] **Step 4:** Run la verificación global → BUILD SUCCESSFUL, pruebas PASS.
- [ ] **Step 5:** Commit `Kart: servicio de grabación con sensores, GNSS crudo e INS en vivo`.

### Task 4: Cámara: vista previa y video

**Files:**
- Create: `kart/src/main/java/com/tisma/kart/camera/VideoRecorder.kt`, `kart/src/main/java/com/tisma/kart/ui/CameraPreview.kt`

**Interfaces:**
- Produces: `class VideoRecorder(context, lifecycleOwner)` con `fun bind(previewView: PreviewView)`, `fun start(file: File, onEvent: (tNs: Long, event: String, detail: String) -> Unit)`, `fun stop()`, `val quality: StateFlow<String>` (p. ej. «1080p 60»); `@Composable fun CameraPreview(recorder: VideoRecorder, modifier)`.
- CameraX: cámara trasera, `Recorder` con `QualitySelector` FHD (fallback HD), 60 fps si el dispositivo lo permite (si no 30; el texto lo refleja), sin audio. `video_start` en `events.csv` con `elapsedRealtimeNanos` al recibir `VideoRecordEvent.Start`, `video_stop` al `Finalize` (detalle = error si lo hay).

- [ ] **Step 1:** Implementar; compilar con `:kart:assembleDebug` → BUILD SUCCESSFUL.
- [ ] **Step 2:** Commit `Kart: vista previa de la cámara y grabación de video`.

### Task 5: Pantallas: grilla, HUD en vivo y sesiones

**Files:**
- Create: `kart/src/main/java/com/tisma/kart/ui/GridScreen.kt`, `HudScreen.kt`, `SessionsScreen.kt`, `kart/src/main/java/com/tisma/kart/hud/HudModel.kt`
- Modify: `MainActivity.kt` (navegación simple por estado: Grilla → HUD → Grilla; Sesiones desde la grilla; orientación por pantalla)
- Test: `kart/src/test/java/com/tisma/kart/hud/HudModelTest.kt`, `kart/src/test/java/com/tisma/kart/ui/KartScreenshotTest.kt`

**Interfaces:**
- Consumes: `LiveStateBus`, `VideoRecorder`, `CameraPreview`, `KartTheme`, `KartColors`, `BarlowCondensed`.
- Produces: `data class HudModel(speedText: String, elapsedText: String, gText: String, gpsChip: GpsChip, recDot: Boolean)`; `fun hudModelOf(s: LiveState): HudModel` (pura); `enum class GpsChip { OK, SEARCHING, ESTIMATED, OFF }`.
- **Grilla** (vertical, como la maqueta): nombre «Sesión nueva», vista de la cámara compacta (170 dp de alto, cuadrícula de tercios, chip REC con tiempo y calidad, chip de cámara), checklist con estado real (teléfono montado = confirmación con toque; GPS = `gpsStatus`; «Quieto en la grilla» = `stillReady` con barra de progreso), botón «EMPEZAR A GRABAR» (arranca servicio + video y pasa al HUD), botón «Sesiones».
- **HUD** (horizontal, como la maqueta `Main`): barra superior con «REC» + tiempo de sesión y chip GPS / «SIN GPS · ESTIMADO»; centro: velocidad grande (km/h) y g; tiempo de sesión; el delta, los sectores y el aviso de curva quedan para el plan 3 (no se muestran valores falsos). Botón «PARAR» con mantener pulsado 1 s (evita toques accidentales). Pantalla siempre encendida.
- **Sesiones** (vertical): lista de carpetas con fecha, duración, tamaño; «Compartir» arma un `.zip` y abre el selector de Android (FileProvider).

- [ ] **Step 1: Pruebas que fallan:** `HudModelTest`: 87,4 km/h → «87»; `estimated` → `GpsChip.ESTIMATED`; sin permiso → `OFF`; tiempo 125 300 ms → «2:05.3». `KartScreenshotTest` (Robolectric + Roborazzi, como `ScanScreenshotTest` en `:app`): captura `GridScreen` y `HudScreen` (landscape, 844×390 dp) con un `LiveState` fijo, en `kart/build/screenshots/`.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run la verificación global → PASS; las capturas existen.
- [ ] **Step 5:** `PROGRESS.md` (inglés): entrada de la app de kart 0.1, qué se probó y qué no (en el teléfono, nada aún). Commit `Kart 0.1: grilla, HUD en vivo y sesiones`.
