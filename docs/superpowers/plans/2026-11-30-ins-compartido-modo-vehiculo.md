# INS compartido y modo vehículo — plan de implementación (plan 1 de 4)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Sacar el INS del escáner a un módulo `:ins` compartido y darle un modo vehículo (kart) opcional que no cambia nada del escáner.

**Architecture:** `:ins` es una librería Kotlin/JVM pura con los archivos de `app/.../ins/` (salvo `DriftLog.kt`). El modo vehículo se activa pasando `VehicleOptions` a `StrapdownIns`; con `null` (por defecto) el comportamiento es el de hoy, byte a byte. Todo se prueba en la JVM con un simulador de kart.

**Tech Stack:** Kotlin 2.1.21, Gradle 8.14.3, AGP 8.10.1, JDK 17, JUnit 4.13.2.

**Spec:** `docs/superpowers/specs/2026-11-30-kart-app-ins-compartido-design.md`

**Planes siguientes (fuera de este):** 2) módulo `:kart` y grabación (servicio, sensores, GNSS crudo, video, archivo de sesión, reproductor); 3) HUD, vueltas y medición 0-100 / cada 10 km/h; 4) calibración, referencia de pista, corrección en vivo y suavizado.

## Global Constraints

- Paquete `com.tisma.scanner.ins` sin cambios; `git mv` para conservar el historial.
- `:ins` sin dependencias de Android ni de `org.json`.
- Con `vehicle = null`, `StrapdownIns` se comporta exactamente como hoy: todas las pruebas actuales pasan sin tocarlas.
- Rango del modo vehículo: medir al menos hasta 150 km/h (41,7 m/s); `maxSpeed` del modo vehículo = 60 m/s.
- Comentarios y mensajes de commit en español, como el resto del repo.
- Comando de verificación global: `./gradlew --no-daemon :ins:test :app:testDebugUnitTest :app:assembleDebug`.

## Review Focus

1. Velocidad constante en asfalto liso (poca vibración): el ZUPT no debe declarar reposo a 25 m/s → prueba en Task 2.
2. Hueco de sensores (> 0,15 s) a 25 m/s: la velocidad no debe caer a 0 → prueba en Task 2.
3. Primer empuje del kart hacia atrás (en boxes) o primera aceleración en curva: el eje «adelante» no debe quedar al revés → prueba en Task 3.
4. Rumbo GPS con el kart parado o lento (rumbo basura): el rumbo del INS no cambia → prueba en Task 5.
5. Escáner con `vehicle = null`: brújula, ZUPT, tope de 2 m/s y hueco iguales que antes → pruebas existentes en Task 1 y una explícita en Task 2.

---

### Task 1: Módulo `:ins`

**Files:**
- Create: `ins/build.gradle.kts`
- Modify: `settings.gradle.kts`, `build.gradle.kts` (raíz), `app/build.gradle.kts`, `.github/workflows/app-android.yml`
- Move (`git mv`): de `app/src/main/java/com/tisma/scanner/ins/` a `ins/src/main/kotlin/com/tisma/scanner/ins/`: `Math3.kt`, `MahonyFilter.kt`, `TranslationKalman.kt`, `StrapdownIns.kt`, `GeoReference.kt`, `AccelCalibration.kt`, `ImuStillTest.kt`, `KeyframeSelector.kt`, `OpticalFlow.kt`, `VisualOdometry.kt`. `DriftLog.kt` se queda.
- Move (`git mv`): de `app/src/test/java/com/tisma/scanner/ins/` a `ins/src/test/kotlin/com/tisma/scanner/ins/`: todas las pruebas salvo `DriftLogTest.kt`.

**Interfaces:**
- Produces: proyecto Gradle `:ins` (jar JVM), del que dependen `:app` (y luego `:kart`) con `implementation(project(":ins"))`.

- [ ] **Step 1:** Raíz: añadir `id("org.jetbrains.kotlin.jvm") version "2.1.21" apply false`. `settings.gradle.kts`: `include(":app", ":ins")`.
- [ ] **Step 2:** `ins/build.gradle.kts`: plugin `org.jetbrains.kotlin.jvm`, `kotlin { jvmToolchain(17) }`, `testImplementation("junit:junit:4.13.2")`.
- [ ] **Step 3:** Hacer los `git mv` listados. `app/build.gradle.kts`: `implementation(project(":ins"))`.
- [ ] **Step 4:** Run `./gradlew --no-daemon :ins:test` → BUILD SUCCESSFUL, 12 clases de prueba ejecutadas. Si alguna prueba movida usa algo de `:app`, se queda en `:app` y se anota en el commit.
- [ ] **Step 5:** Run la verificación global → BUILD SUCCESSFUL (incluye `DriftLogTest` en `:app`).
- [ ] **Step 6:** CI: añadir `"ins/**"` a `paths` y `:ins:test` al comando de compilación.
- [ ] **Step 7:** Commit `INS en un módulo compartido :ins (sin cambios de comportamiento)`.

### Task 2: `VehicleOptions`, simulador de kart, tope de velocidad, brújula, ZUPT y huecos

**Files:**
- Create: `ins/src/main/kotlin/com/tisma/scanner/ins/VehicleOptions.kt`
- Modify: `ins/src/main/kotlin/com/tisma/scanner/ins/StrapdownIns.kt`, `TranslationKalman.kt`
- Create (prueba): `ins/src/test/kotlin/com/tisma/scanner/ins/KartSim.kt`, `VehicleModeTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class VehicleOptions(
      val maxSpeed: Double = 60.0,          // m/s, > 150 km/h
      val useMagnetometer: Boolean = false,
      val zuptMaxSpeed: Double = 1.0,       // m/s: por encima no hay ZUPT
      val gapSpeedStd: Double = 2.0,        // m/s que se suman a la incertidumbre tras un hueco
      val lateralSigma: Double = 0.5,       // m/s, restricción lateral (Task 4)
      val verticalSigma: Double = 0.3,      // m/s, restricción vertical (Task 4)
      val gnssHeading: Boolean = true,      // Task 5
      val gnssHeadingMinSpeed: Double = 5.0,// m/s
  )
  class StrapdownIns(..., val vehicle: VehicleOptions? = null)   // nuevo último parámetro
  fun TranslationKalman.velocityUncertain(extraStd: Double)       // conserva v, suma extraStd² a la varianza de v y borra sus correlaciones
  ```
- `KartSim` (sólo pruebas): `class KartSim(seed: Int, mount: Quat, vibrationStd: Double, accelBias: Vec3)` con `fun launch(toSpeed: Double, accel: Double): Sequence<SimSample>`, `fun oval(laps: Int, speed: Double): Sequence<SimSample>`, `fun straight(speed: Double, seconds: Double)`; `data class SimSample(tNs: Long, accel: Vec3, gyro: Vec3, truePos: Vec3, trueVel: Vec3, gnss: GnssFix?)` y `data class GnssFix(lat, lon, alt, horizAcc, speed, bearingDeg, speedAcc)`. Sensores a 400 Hz en el marco del teléfono (rotado por `mount`), GNSS a 10 Hz con ±2 m y ±0,2 m/s. Óvalo: dos rectas de 100 m y dos semicírculos de 30 m de radio. Un helper `fun StrapdownIns.feed(s: SimSample)` llama `onAccel`, `onGyro` y `onGnss`.

- [ ] **Step 1: Pruebas que fallan** en `VehicleModeTest`:
  - `speedNotClippedUpTo150kmh`: `launch(toSpeed = 45.0, accel = 4.0)` con `vehicle = VehicleOptions()` → `|‖latest().velocity‖ − 45| < 1.0`.
  - `scannerStillClipsAt2mps`: mismo lanzamiento sin GNSS y `vehicle = null` → `‖velocity‖ ≤ 2.0 + 1e-9`.
  - `magnetometerIgnoredInVehicleMode`: `onMag` con un campo que gira 90° no cambia el rumbo del filtro (`filter.q` igual con y sin llamadas a `onMag`, error < 1e-9).
  - `noZuptAtConstantSpeedOnSmoothRoad`: `straight(speed = 25.0, seconds = 20.0)` con `vibrationStd = 0.01` → `isStationary()` falso en todas las muestras tras los primeros 2 s.
  - `sensorGapKeepsSpeed`: a 25 m/s constante, saltar 0,3 s de muestras → 1 s después `|‖velocity‖ − 25| < 2.0`.
- [ ] **Step 2:** Run `./gradlew --no-daemon :ins:test --tests '*VehicleModeTest*'` → FAIL (no compila: no existe `VehicleOptions`).
- [ ] **Step 3: Implementar.** En `StrapdownIns`, con `vehicle != null`: tope `vehicle.maxSpeed` en `kf.predict`; `onMag` no guarda el campo si `!useMagnetometer`; el reposo exige además `‖kf.v‖ < zuptMaxSpeed`; en un hueco se llama `kf.velocityUncertain(gapSpeedStd)` en vez de `velocityUnknown`. Con `vehicle == null`, el código hace lo mismo que hoy.
- [ ] **Step 4:** Run `./gradlew --no-daemon :ins:test` → todas pasan (las nuevas y las existentes).
- [ ] **Step 5:** Commit `INS: modo vehículo (tope 60 m/s, sin brújula, ZUPT sólo parado, huecos sin perder la velocidad)`.

### Task 3: Montaje del teléfono en el vehículo

**Files:**
- Create: `ins/src/main/kotlin/com/tisma/scanner/ins/VehicleMount.kt`
- Test: `ins/src/test/kotlin/com/tisma/scanner/ins/VehicleMountTest.kt`

**Interfaces:**
- Consumes: `KartSim`, `Vec3`, `Quat`.
- Produces:
  ```kotlin
  class VehicleMount {
      val isReady: Boolean
      val upBody: Vec3        // unitarios, marco del teléfono
      val forwardBody: Vec3
      val leftBody: Vec3      // up × forward
      fun onSample(accelBody: Vec3, gyroBody: Vec3, stationary: Boolean, dt: Double)
      fun onGnssForwardCheck(forwardSpeedIns: Double, gnssSpeed: Double)  // invierte forward/left si el signo no coincide
  }
  ```
- Reglas: `upBody` = media normalizada de la aceleración en reposo (≥ 0,5 s). `forwardBody` = media de la componente horizontal (⊥ `upBody`) de la aceleración mientras supera 1,5 m/s², con giro sobre `upBody` < 0,1 rad/s, durante ≥ 0,5 s seguidos; signo positivo (acelerar desde parado). `onGnssForwardCheck`: si `gnssSpeed > 3` y `forwardSpeedIns < −1`, invertir `forwardBody` y `leftBody`.

- [ ] **Step 1: Pruebas que fallan:**
  - `findsMountFromRestThenLaunch`: `mount` = rotación de 70° en cabeceo y 90° en balanceo (teléfono horizontal); `launch(20.0, 3.0)` → ángulo entre `forwardBody` y el verdadero < 3°, y entre `upBody` y el verdadero < 2°.
  - `ignoresAccelerationInACurve`: la primera aceleración ocurre girando a 0,5 rad/s → `isReady` falso hasta la primera recta.
  - `flipsWhenFirstPushIsBackwards`: primer empuje hacia atrás a 2 m/s² en boxes, luego `onGnssForwardCheck(forwardSpeedIns = −10.0, gnssSpeed = 10.0)` → `forwardBody` a < 3° del verdadero.
- [ ] **Step 2:** Run `./gradlew --no-daemon :ins:test --tests '*VehicleMountTest*'` → FAIL (no existe `VehicleMount`).
- [ ] **Step 3:** Implementar `VehicleMount` con las reglas de arriba.
- [ ] **Step 4:** Run las pruebas → PASS.
- [ ] **Step 5:** Commit `INS: estimación del montaje del teléfono en el vehículo`.

### Task 4: Restricción de vehículo (sin velocidad lateral ni vertical)

**Files:**
- Modify: `ins/src/main/kotlin/com/tisma/scanner/ins/StrapdownIns.kt`
- Test: `ins/src/test/kotlin/com/tisma/scanner/ins/VehicleConstraintTest.kt`

**Interfaces:**
- Consumes: `VehicleOptions.lateralSigma`, `verticalSigma`; `VehicleMount`.
- Produces: `StrapdownIns.mount: VehicleMount?` (no nulo con `vehicle != null`), alimentado desde `propagate`. Con `mount.isReady`, sin reposo y `‖kf.v‖ > 1 m/s`, cada 10.ª muestra (~40 Hz): `kf.velocityAlong(q.rotate(leftBody), 0.0, lateralSigma)` y `kf.velocityAlong(q.rotate(upBody), 0.0, verticalSigma)`. `onGnss` llama `mount.onGnssForwardCheck` con la velocidad del Kalman a lo largo de `q.rotate(forwardBody)`.

- [ ] **Step 1: Prueba que falla** `outageDriftSmallerWithConstraint`: `oval(laps = 4, speed = 20.0)`, vibración 1,5 m/s², sesgo (0,05, −0,04, 0,03) m/s², GNSS cortado los últimos 20 s. Se corre dos veces, con `lateralSigma = 0.5` y con la restricción desactivada (`lateralSigma = verticalSigma = Double.POSITIVE_INFINITY`, que la salta). Afirmar: error final de posición con restricción < 20 m y < 1/3 del error sin ella.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implementar (sigma infinita = no se aplica).
- [ ] **Step 4:** Run `./gradlew --no-daemon :ins:test` → todo PASS.
- [ ] **Step 5:** Commit `INS: restricción de vehículo en el Kalman`.

### Task 5: Rumbo con el GPS

**Files:**
- Modify: `ins/src/main/kotlin/com/tisma/scanner/ins/MahonyFilter.kt`, `TranslationKalman.kt`, `StrapdownIns.kt`
- Test: `ins/src/test/kotlin/com/tisma/scanner/ins/GnssHeadingTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  fun MahonyFilter.rotateYaw(angleRad: Double)      // q ← Rz(angle)·q (gira el mundo alrededor de la vertical)
  fun TranslationKalman.rotateYaw(angleRad: Double) // gira p y v alrededor de Z; la covarianza no se toca
  val StrapdownIns.headingAligned: Boolean
  ```
- Regla en `onGnss`, con `vehicle.gnssHeading`, `mount.isReady`, `speedMps > gnssHeadingMinSpeed`, `horizAccM ≤ GNSS_MAX_ACC_FOR_VELOCITY` y `bearingDeg != null`: `err` = ángulo (−π, π] entre la dirección GNSS en marco INS (`enuToIns` de la velocidad) y la horizontal de `q.rotate(forwardBody)`. Primera vez: `filter.rotateYaw(err)`, `kf.rotateYaw(err)`, `headingAligned = true`. Después: `filter.rotateYaw(0.1 * err)` (el derrape se promedia).

- [ ] **Step 1: Pruebas que fallan:**
  - `alignsHeadingWithoutCompass`: rumbo inicial del INS errado en 40°, `oval(laps = 3, speed = 20.0)` → tras 30 s, error de rumbo < 3°.
  - `ignoresBearingWhenSlow`: parado con `bearingDeg` aleatorio y `speedMps = 0.3` durante 10 s → rumbo del filtro cambia < 0,1°, `headingAligned` falso.
  - `scannerUnaffected`: `vehicle = null` → `rotateYaw` nunca se llama (rumbo igual al de una corrida sin GNSS con velocidad, error < 1e-9).
- [ ] **Step 2:** Run `./gradlew --no-daemon :ins:test --tests '*GnssHeadingTest*'` → FAIL.
- [ ] **Step 3:** Implementar.
- [ ] **Step 4:** Run la verificación global → BUILD SUCCESSFUL, todo PASS. Repetir `outageDriftSmallerWithConstraint` ahora sin brújula y con rumbo inicial errado: debe seguir pasando.
- [ ] **Step 5:** Commit `INS: rumbo con el GPS en modo vehículo`.
- [ ] **Step 6:** `PROGRESS.md`: una línea con el estado del modo vehículo y los errores medidos en simulación. Commit.
