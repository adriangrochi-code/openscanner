# App de kart con el INS del escáner — diseño técnico

Fecha: 2026-11-30. Diseño de producto: doc «App de grabación de carreras de kart – Diseño v1»
(https://claude.ai/artifact/6inzCgAA538R2CvrY325SF). Este documento resume lo necesario de ese doc
y decide cómo se construye dentro de este repositorio.

## Intención y por qué

App Android para grabar carreras de kart con un HUD en vivo (velocidad, tiempo de vuelta, mapa),
al estilo de HP Performance. Lo que la distingue es un INS propio con todos los sensores del
teléfono, para seguir trazando la pista cuando un techo de chapa corta el GPS (cortes de menos de
1 minuto). Importa la precisión relativa entre vueltas, no la absoluta. El INS ya existe y está
probado en Tisma Scanner (`app/.../ins/`): se reutiliza en vez de escribirlo de nuevo.

Éxito de la v1: grabar en una pista real y ver el HUD funcionando.

## Objetivos

- Una sola implementación del INS que usen las dos apps: una mejora sirve a ambas.
- Segunda app (`:kart`) en este mismo repo que cubra el alcance de la v1 del doc de producto:
  1. Registro en crudo de todos los sensores (acelerómetro, giróscopo, magnetómetro, barómetro,
     GPS `Location` **y** mediciones GNSS crudas `GnssMeasurement`) a la máxima frecuencia, con un
     reloj común (`elapsedRealtimeNanos`), en un archivo local por sesión.
  2. Video con la cámara del teléfono con marcas de tiempo en el mismo reloj.
  3. Servicio en primer plano: la grabación sigue con la pantalla apagada o la app en segundo plano.
  4. Fusión simple GPS + IMU en vivo para el HUD.
  5. Detección de vueltas y cronómetro (línea de meta).
  6. Flujo de 2 vueltas de calibración que arma la referencia de la pista; avisa si son muy
     distintas. La referencia se guarda por pista.
  7. Reconstrucción del tramo sin GPS con suavizado adelante y atrás, **sobre las vueltas de
     calibración**, para completar la referencia de la pista (es un paso tras la calibración, no
     en vivo).
  8. **Durante la carrera, en vivo**, el INS se corrige contra la referencia (como dice el doc de
     producto): la posición se proyecta sobre la polilínea de referencia y entra al filtro como
     medida; el progreso a lo largo de la pista es un estado. El error lateral queda pegado a la
     pista; lo que se acumula es el error a lo largo de ella.
  9. HUD que marca el dato como «estimado» mientras no hay GPS.
  10. **Medición de aceleración (pedido del dueño):** tiempo de 0 a 100 km/h y, además, cada
      10 km/h (0-10, 0-20, 0-30 … 0-150) para tener referencia en vehículos que no llegan a
      100 km/h. Se muestra el tramo más alto alcanzado.
  11. **Rango de velocidad (pedido del dueño):** el sistema mide como mínimo hasta 150 km/h
      (41,7 m/s): HUD, filtro y medición de aceleración.
  12. Un reproductor mínimo en la JVM (prueba o línea de comandos) que pasa un archivo de sesión
      por el INS, para afinarlo en casa con los datos reales.

## Ampliaciones pedidas por el dueño (2026-11-30)

- **Dinámica real del kart:** hasta ~2 g en curva, también en curvas lentas y cerradas
  (45 km/h con 1,96 g ≈ radio 8 m, ~88°/s de giro). El simulador y las pruebas del INS deben
  cubrir estos casos.
- **Referencia de pista refinada con cada vuelta** (plan 4): no sólo las 2 vueltas de
  calibración; cada vuelta parecida a la referencia se suma al promedio (el ruido del GPS baja
  ~√N). Las vueltas anómalas (salida de pista, trompo) no entran. Un error constante del GPS no se
  elimina promediando.
- **Huella magnética bajo el techo (experimento):** el magnetómetro no sirve para el rumbo en el
  kart (motor, chasis, techo de chapa), pero la deformación del campo por el techo se repite en
  el mismo lugar; se prueba en casa con los datos crudos (que el plan 2 ya graba) si sirve para
  ubicar al kart a lo largo del tramo techado comparando con vueltas anteriores.
- **App de coaching (plan 5):** la pista sobre un mapa real (el GPS da las coordenadas de
  partida; corrección fina por la línea de meta o a mano) y dónde mejorar, por curva, contra la
  mejor vuelta. Dos modos:
  - *En vivo:* delta contra la mejor vuelta (número grande + barra de color) y un aviso corto por
    curva (color o pitido); nada de texto largo ni menús mientras se maneja.
  - *En boxes:* mejor vuelta y última superpuestas en el mapa; por curva, tiempo ganado/perdido,
    punto de frenada, velocidad mínima, vuelta al acelerador, línea y g usadas; las 2-3 curvas
    donde más se pierde, con el consejo.
  - Proveedor de mapa por decidir (OpenStreetMap gratis; satelital con licencia/costo).

## Interfaz (maquetas 2026-11-30)

Maquetas: https://claude.ai/artifact/PpZcqVk6bqWEBvsNuYED2A (privadas del dueño). Estilo de
telemetría profesional: fondo oscuro, números grandes en tipografía condensada, verde = gana,
naranja = pierde (con signo, no sólo color).

- **HUD en vivo (aprobado como base del estilo):** teléfono horizontal; delta contra la mejor
  vuelta grande al centro con barra; tiempo de vuelta, sectores, velocidad, g, minimapa con el
  tramo techado; aviso corto por curva; chip «SIN GPS · ESTIMADO» cuando corresponde.
- **Grilla / grabar:** debe verse la vista de la cámara (encuadre) con indicador REC, compacta
  para no tapar el resto; checklist (montaje, GPS, quieto en la grilla), vueltas de calibración.
- Aceleración, resumen de sesión y «dónde mejorar»: aceptadas por ahora; el dueño las ajustará
  al probar en pista.

## Hoja de ruta de capacidades (decisión del dueño, 2026-11-30)

Referencia de capacidades: RaceChrono (https://racechrono.com/) — lo que hace, no cómo se ve.
La app debe llegar a todas esas capacidades, más lo que la distingue:

- **Editor de HUD en el teléfono (diferencia principal):** piezas que se arrastran sobre el
  video (velocidad número/aguja, delta, tiempo de vuelta y sectores, minimapa, medidor de g,
  tabla de vueltas, 0-100), con tamaño, color y estilo; plantillas guardables y compartibles;
  vista previa al mover la línea de tiempo; exportación en el teléfono (HD, codificador del
  teléfono) y, más adelante, en la nube (largos/4K, de pago).
- **Un solo editor, dos destinos:** el HUD del video y el HUD en vivo. El HUD en vivo tiene una
  versión **estándar** (la maqueta aprobada, por defecto) y una **personalizada** armada en el
  editor; se elige en la grilla.
- Además: GPS externo por Bluetooth (10-25 Hz), biblioteca de pistas, exportar VBO/CSV/NMEA,
  control de GoPro y sincronización con cámaras de acción, varias cámaras con imagen en imagen.
  OBD-II fuera (el kart no tiene).
- Orden propuesto: 0.1 grabación → vueltas/delta/0-100 → editor de HUD (video + en vivo) →
  referencia de pista refinada → coaching → GPS externo y exportaciones → cámaras externas.

## Versión 0.2 (decisiones del dueño, 2026-11-30)

- **HUD en pista rediseñado:** la cámara en vivo al centro y grande (REC + tiempo arriba a la
  izquierda, estado GPS arriba a la derecha, aviso de curva abajo sobre la imagen); a la
  izquierda vuelta actual con su tiempo, delta contra la mejor con barra, última y mejor; a la
  derecha velocidad grande, g y PARAR (mantener). Maqueta `Main` actualizada.
- **Línea de meta:** se marca parado sobre la línea antes de salir («Estoy en la línea de meta»
  en la grilla) y se guarda por pista (por ubicación). Respaldo: si no se marcó, detección
  automática al cerrar la primera vuelta (la primera vuelta no cuenta).
- **0.2 incluye:** HUD nuevo, línea de meta, cronometraje de vueltas (actual, última, mejor),
  delta en vivo contra la mejor, sectores (3 tramos por distancia con delta por sector contra el mejor de cada uno y vuelta ideal; pedido del dueño), medición 0-100 y cada 10 km/h, y la lista de vueltas por sesión.
  Aviso de curva, mapa y coaching quedan para después (el aviso de curva de la maqueta
  no se muestra con valores falsos).

## No objetivos (v1)

Exportar video con HUD, suscripción/cuentas/pagos, GoPro o cámara Bluetooth, sensor de velocidad
en rueda o eje, iPhone, nube.

## Anti-objetivos

- Romper el escáner: tras mover el INS, `:app` compila y sus pruebas pasan sin cambiar su
  comportamiento.
- Bifurcar el INS: nada de copiar archivos del INS dentro de `:kart`.
- Que el HUD muestre como medida algo que es estimación.

## Restricciones

- Solo Android (GNSS crudo). minSdk 30 como el escáner (lo heredan los dispositivos de prueba).
- Kart: vibración fuerte, más derrape que un auto, motor y chasis metálico cerca del teléfono.
- Kotlin 2.1.21, AGP 8.10.1, JDK 17, Compose: lo mismo que `:app`.
- Licencia: AGPL-3.0, como todo el repo. La app de kart es abierta (decisión del dueño); lo que se
  cobra es el servicio (render en la nube, suscripción), no la app. Ojo: si un servidor de pago usa
  código AGPL (p. ej. el INS para reprocesar sesiones) y los usuarios lo usan por la red, su código
  también debe ofrecerse; un servidor que sólo recibe archivos y renderiza video con código propio
  no queda alcanzado.

## Enfoques considerados

1. **Módulo compartido `:ins` en este repo + app `:kart` como segundo módulo (elegido).** Una
   mejora al Kalman sirve a las dos; las pruebas del INS corren una vez. Coste: las dos apps
   conviven en un repo cuyo README habla sólo del escáner.
2. Copiar `ins/` a un repo nuevo: más rápido y separado, pero las dos copias divergen.
3. Librería en un repo propio: lo más limpio, más trabajo de publicación y versionado ahora.

El dueño eligió el 1.

## Cómo se construye (decidido)

### Módulo `:ins`

- Librería **Kotlin/JVM pura** (`org.jetbrains.kotlin.jvm`, sin Android): todo `ins/` ya es Kotlin
  puro salvo `DriftLog.kt`, que usa `org.json` y es específico del escáner → se queda en `:app`.
- Se mueven: `Math3`, `MahonyFilter`, `TranslationKalman`, `StrapdownIns`, `GeoReference`,
  `AccelCalibration`, `ImuStillTest`, `KeyframeSelector`, `OpticalFlow` (incluye
  `OpticalVelocity`), `VisualOdometry` (StrapdownIns depende de estos dos), y sus 12 pruebas de
  `app/src/test/.../ins/` (todas salvo `DriftLogTest`).
- **Se mantiene el paquete `com.tisma.scanner.ins`** para no tocar los imports del escáner
  (decisión del diseñador; renombrar a algo neutro queda para cuando haya nombre de producto).
- Con `git mv`, para conservar el historial.
- `:app` y `:kart` declaran `implementation(project(":ins"))`.

### Ajustes del INS para un vehículo (en `:ins`, sin cambiar el comportamiento del escáner)

Todo nuevo comportamiento es opcional y por defecto apagado, para que el escáner no cambie:

- **Brújula opcional:** en el kart no se le pasa el magnetómetro al filtro (el motor y el chasis
  la falsean); el rumbo lo da la velocidad Doppler del GNSS mientras haya señal.
- **Velocidad máxima:** `StrapdownIns` limita hoy a `MAX_SPEED = 2.0` m/s (mano); pasa a ser
  parámetro, con el valor actual por defecto.
- **Rumbo por el GNSS** (nuevo, apagado por defecto): sin brújula nada corrige el rumbo; se añade
  una corrección del rumbo con el curso GNSS cuando la velocidad y la precisión lo permiten. El
  marco INS hoy está atado al norte magnético (`enuToIns`); en este modo se usa norte verdadero.
- **Umbrales de ZUPT** ya son parámetros del constructor: el kart los fija para que sólo detecte
  reposo real (grilla, boxes), no la vibración.
- **Restricción de vehículo** (nueva): mientras se mueve, velocidad lateral y vertical ≈ 0 en el
  marco del vehículo, aplicada con `TranslationKalman.velocityAlong` con una sigma que admite
  derrape. Necesita la orientación del teléfono respecto del kart: se estima al arrancar (gravedad
  en reposo + dirección de la primera aceleración en recta).
- La odometría visual y la velocidad por cámara no se usan en el kart (suponen una pieza cerca y
  la distancia de enfoque).

### Módulo `:kart` (app)

- **Montaje (decisión del diseñador, a confirmar en pista):** teléfono fijo y rígido en el kart,
  horizontal, pantalla hacia el piloto y cámara trasera hacia adelante. Un solo teléfono muestra
  el HUD y graba video. El servicio en primer plano existe para que un bloqueo de pantalla
  accidental no corte la grabación; el uso normal es con la pantalla encendida.
- El lector del archivo de sesión vive en `:kart` (en código JVM puro, para que el reproductor lo
  use en las pruebas).

- `applicationId` provisional `com.tisma.kart` (decisión del diseñador hasta tener nombre).
- Compose para la UI; servicio en primer plano para la grabación.
- Grabadores propios de sensores, GNSS crudo y video. Pueden basarse en `ImuRecorder` /
  `GpsRecorder` del escáner, que no se mueven a `:ins` porque usan Android.
- Lo específico del kart (vueltas, referencia de pista, ajuste a la referencia, suavizado
  adelante-atrás del tramo sin GPS, HUD) vive en `:kart` y es lógica pura con pruebas de unidad
  sobre datos sintéticos, como hace hoy el escáner con su INS.

### Medición de aceleración (decisiones del diseñador)

- **Automática:** se arma cada vez que el vehículo queda en reposo real (el ZUPT del INS, con
  los umbrales del kart) y arranca al primer movimiento; así sirve la largada en la grilla y
  cualquier salida desde parado, sin tocar nada. También se puede armar a mano.
- **Inicio:** el instante en que la aceleración longitudinal supera el ruido de reposo, sin
  «rollout» (la convención de 1 pie de las revistas de autos); el tiempo puede mostrarse también
  con rollout más adelante.
- **Precisión del tiempo:** el GPS da velocidad 1-10 veces por segundo; entre medidas, la
  velocidad se integra con el acelerómetro (el Kalman del INS), y el cruce de cada umbral se
  interpola. Objetivo: error ≤ 0,1 s frente a la velocidad Doppler del GPS sola, comprobado con
  pruebas sintéticas.
- **Pendiente:** la medición se guarda con la diferencia de altura entre inicio y fin (barómetro
  o GPS), porque una bajada mejora el tiempo.
- Cada medición se guarda en la sesión: umbral, tiempo, distancia recorrida, pendiente.
- **Rango:** la velocidad máxima del filtro (`MAX_SPEED`, hoy 2 m/s) se fija en el kart muy por
  encima de 150 km/h (p. ej. 60 m/s) para no recortar la medida.

### CI

- `.github/workflows/app-android.yml`: añadir `ins/**` y `kart/**` a los `paths`, y
  `:ins:test :kart:assembleDebug :kart:testDebugUnitTest` a la compilación; subir también el APK
  de `:kart`.

## Lo que queda al constructor

- Formato del archivo de sesión (sugerencia: CSV por sensor o un binario con cabecera; debe
  reproducirse en casa para afinar el INS).
- Cómo se marca la línea de meta (tocar en el mapa al calibrar, o el punto de inicio de la vuelta 1).
- Algoritmo de ajuste a la referencia y de suavizado (p. ej. RTS sobre el Kalman), validado con
  pruebas sintéticas que reproduzcan un corte de GPS de 60 s.
- Diseño visual del HUD.
- Orden de trabajo: primero mover `:ins` con el escáner en verde, luego `:kart`.

## Preguntas abiertas

- Las del doc de producto: detección del techo, sensor de velocidad futuro, referencia por pista o
  por piloto, modelo de suscripción.
