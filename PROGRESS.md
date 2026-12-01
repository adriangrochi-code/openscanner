# Tisma Scanner: progress and handoff

State of the work on the scanner (Android capture app, `tools/` pipeline, `tisma_scan` for Tisma Cloud nodes).
Branch `scanner/next`. Newest first. Each entry says what was done, what was tested and what was not.

## Owner's decisions (2026-11-04)

- Open source under AGPL-3.0, confirmed by the owner directly on 2026-11-05: LICENSE (the full gnu.org text) and
  THIRD_PARTY.md (every dependency and its licence, all AGPL-compatible) are in the repo.
- Only relative poses between shots leave the phone. `gps.csv` stays on the phone, and Tisma Cloud refuses a zip
  that has one.
- Release in January 2027, with the desktop app and the Android slicer app; closed beta in December 2026.
- Changes to `tisma_scan`'s command line or summary are agreed with the Tisma Cloud server session first.
- (Relayed by the QA session, 2026-11-04 23:49 UTC.) The TismaScan-windows node package runs only on the owner's own
  servers and is never given to third parties, so no source companion artifact is needed for it. The note in
  BUNDLED_DLLS.txt still says what would be owed if that ever changed. The scanner app stays AGPL-3.0; the LICENSE
  file waits for the owner's direct confirmation.

## 2026-12-01: Ruta 3D (`:nav` 0.2.0), immersive style with the scanner palette
- Final review fixes (part 2): U-turns say "Pegá la vuelta en U", road-name pill and attribution no longer cover the speed box or "Centrar", "Llegaste" only within 20 m, first-route retry with backoff, RouteProgress built once per route, User-Agent from VERSION_NAME, car.js hidden-car/road-layer/zero-elevation tweaks.

- New look: the UI and the map use the scanner palette (dark greys, purple accent, Barlow Condensed numbers);
  hillshaded terrain, bridges with a shadow and border, tunnels dashed under the streets.
- Destination by long press on the map (purple pin), OSRM route drawn as a bright purple line with a glow, an arrow at
  the next manoeuvre and a card with the next instruction and its distance (✕ clears it); the routing server is
  credited on screen with a "Corregí el mapa" link while a route is shown.
- 3D car: a stylised car built from boxes and cylinders (no third-party model) with three.js 0.185.1 (MIT, bundled
  in `assets/three`, checksum in THIRD_PARTY.md) as a MapLibre custom layer: light grey body, dark glass, pink tail
  lights and a purple halo on the ground. About 4.5 m long at real scale, never smaller than 48 CSS px on screen;
  placed on the terrain elevation, turned to the camera bearing, sliding 1 s between GPS fixes; the map only repaints
  while it moves. ALTA and MEDIA show it; BAJA does not load three.js at all (the speed goes back to the box at the
  bottom left, as it also does if the car fails to load on the phone).
- Speed bubble to the right of the car (purple border, km/h from the GPS) and a road-name pill at the bottom centre
  (the name of the street under the car, from the map's own street data, updated once per second; hidden when there
  is no name; cut to 40 characters with "…").
- Tested: unit tests (roadLabel, car3d per quality, settings JSON), build, and the map page in headless Chromium with
  an empty style (car, halo, bubble at zoom 14/17/19 and hidden in BAJA). Not run on a phone yet.
- What to check on the Honor Magic 6 Lite:
  1. Legibility at night and in daylight: car, route, pill, bubble, instruction card, attribution.
  2. The car: on the road (not sunk into or floating above the terrain, also on hills), pointing the right way,
     sliding smoothly between fixes, readable when zoomed out.
  3. The road-name pill: right name, not flickering at crossings.
  4. Smoothness with the 3D car: the fps chip in ALTA and MEDIA, compared with the 0.1.0 results; BAJA as fallback.

## 2026-12-01: Ruta 3D (`:nav` 0.1.0), final review fixes

- How to measure: **measure while driving** (or as a passenger), with the map following the car. The meter only
  counts frames while the map is loaded and moving (following or panned by hand); a still map sends nothing. Each
  quality is measured separately: changing ALTA/MEDIA/BAJA (or switching the meter off and on) starts from zero. The
  chip says "NN fps · midiendo…" until 15 seconds of movement, then the verdict of the last 30 s.
- How to read the results: open "Calidad". Under "Fluidez medida (en movimiento)" there is one line per quality with
  the last measurement of the whole drive in that quality, e.g. `ALTA: Fluido · p10 34 · p50 52 (n=120)` (verdict,
  p10 and p50 in fps, n = seconds of movement measured; "sin medir" if none). Saved in SharedPreferences every 5 s,
  so it survives closing the app; measuring a quality again overwrites its line. Drive ~10 min in ALTA, then ~10 min
  in MEDIA, and compare the lines.
- The screen stays on while following the car (FLAG_KEEP_SCREEN_ON via the view, only while the map is visible). If
  you drag the map (free mode) the normal screen timeout applies again until "Centrar".
- Errors are no longer always "Sin conexión": style/timeout say "Sin conexión: el mapa necesita internet";
  WebGL/MapLibre/lost context/WebView say "Este teléfono no pudo iniciar el mapa 3D (motivo)"; the raw reason is shown
  in small text (send a photo of it if it happens). map.js now fails with "maplibre" or "webgl:<message>" instead of
  an endless spinner, and Kotlin shows "timeout" if nothing answers in 30 s. A lost WebGL context shows the error and
  clears it if MapLibre restores the context.
- WebView render-process deaths: rebuilt automatically up to 3 times per session ("Mapa reiniciado (n)" for 3 s);
  the 4th shows "El mapa se reinició varias veces (memoria). Probá calidad MEDIA o BAJA." (Reintentar allows 3 more).
- CI no longer gets the contact email (public repo and artifacts): the CI nav APK has a User-Agent without email.
  Local builds still take it from `local.properties` (`nav.contactEmail`).
- Tested: `:nav:testDebugUnitTest` (new: FpsMeter, FpsResult, MapErrorText, RenderDeaths), map.js init paths in
  node with stubs. Nothing run on a phone.

## 2026-12-01: Ruta 3D (`:nav` 0.1.0), test build for smoothness

- What the build does: 3D map (terrain + buildings) in a WebView, follow mode with the car in the lower third,
  and a "Calidad" button (top right) with ALTA / MEDIA / BAJA and an FPS meter switch. The choice is saved
  (SharedPreferences), survives a WebView rebuild and a restart, and is applied without reloading the map; the
  follow camera uses the pitch of the chosen quality. The top-left chip shows the fps of the last second and a
  verdict from the last 30 s: "Fluido" (p10 >= 30), "Aceptable" (p10 >= 20), else "Lento".
- What to measure on the Honor Magic 6 Lite (nothing was run on a phone yet; only unit tests and compilation):
  1. Verdict in a city with buildings (e.g. Montevideo centre), map still, then panning and rotating, 1-2 min.
  2. Verdict following on a road (real driving or a passenger), at city and at road speed.
  3. The same with quality ALTA and then MEDIA (and BAJA if needed): note fps (chip), verdict, and whether it
     feels smooth, plus heat and battery over 10 min.
  If ALTA is "Lento" but MEDIA is "Fluido", the default should become MEDIA.

## 2026-11-30: kart app 0.2, final review fixes

- Automatic finish line: no longer placed at the first point above 5 m/s (usually the pits, so a session could get
  zero laps). `LoopCloser` drops a crumb every 2 m and, after more than 200 m and 20 s, when the kart comes back within
  15 m of an earlier crumb with a heading within 30 deg, places the line at the current position (always on track)
  with the travel heading. That first loop does not count; lap 1 opens at the closure. No loop, no line. Grid hint:
  "Se fija sola al cerrar la primera vuelta; mejor marcala".
- Missed crossing on lap 1: the anti-phantom distance guard is now max(50 m, 0.4 x the shortest closed lap) (0.4, not
  the 0.5 the review suggested: half a double lap is exactly one real lap, so 0.5 drops every later lap on a coin
  flip). Sector cuts come from the first lap and are re-derived once if a lap shorter than 85 % of it appears (the
  first one was a double); earlier laps' sectors are recomputed then. Two laps within 15 % freeze the cuts. A lap
  outside +-15 % of the cuts' lap has no sectors (no fake best sectors).
- Marking the line: only fixes with accuracy <= 8 m and standing still count; it ends as soon as the last 5 are within
  4 m of their mean, waiting up to 15 s. Otherwise "GPS impreciso, esperá y volvé a marcar" (or "Sin GPS" if no fix at
  all). tracks.json is written (fsync) on a background executor, as is the saved-line lookup on the first position.
- Standing start from a line with no heading: the line takes the kart's nose heading (mount forward through the INS
  attitude, only once the INS heading is aligned) while standing on it, and before lap 1, a kart that stood still
  on the line (within +-8 m along it and inside the half width sideways, so not in the pits beside it) and then passes
  it above 3 m/s within 30 m opens lap 1 at the departure instant, even if it never "crossed" (started ahead of the
  line, or crossed below 3 m/s). The learned heading is saved back to tracks.json (`finish_line_heading` event).
- 0-100 on the real INS path: new `AccelInsSimTest` drives `StrapdownIns(VehicleOptions())` with the copied
  `KartSim` and feeds `AccelTimer` like `RecordingService` (50 Hz, same speed and longitudinal accel). Findings and
  fixes: the first launch of a session was never measured (the mount learns "forward" from that very push, so the
  longitudinal accel was 0): without a mount the horizontal linear accel magnitude is used. With strong idle
  vibration (sigma 1.5 m/s2) the INS `stationary` flickers and the timer never armed: it also arms at < 0.3 m/s with no
  acceleration. Before heading alignment the INS does not fuse GNSS velocity and drifted (0-100 up to 0.21 s short):
  the speed fed to the timer is pulled to the GNSS Doppler (tau 0.5 s, above 3 m/s, only until aligned). t0 uses a
  0.1 s smoothed accelerometer (the 0.2 s display one made it 40-80 ms late). Max error over 30 runs (5 seeds x
  vibration 0.05/0.5/1.5 x {4 m/s2, 2.5 m/s2 with the phone rotated 90 deg and tilted 15 deg}): 0.067 s for 0-50,
  0.052 s for 0-100. No GNSS latency in the simulator.
- Minor: live delta no longer blanks near the end of the lap (past the best lap's distance it compares with its end);
  two lines more than 150 m apart (was 500 m) are different tracks; the session detail shows an error instead of
  crashing on an unreadable session; the grid's "guardada" is re-evaluated each time the grid shows, after marking and
  when a fresh location arrives (the grid now asks for one); HUD numbers ignore the system font scale and the speed
  shrinks to fit its column.
- Tested: `:kart:testDebugUnitTest` 178 tests, `:ins:test` 61, `:kart:assembleDebug`, `:app:assembleDebug`. `:ins` not
  modified. Screens compiled only (no Robolectric). Nothing run on a phone.
- **To verify on track**: (1) without marking, drive out of the pits: "finish_line_auto" in events.csv after the
  first full lap, and laps from then on; (2) mark the line standing on it: it should say "guardada" within ~5-15 s, or
  "GPS impreciso" under trees/roof; start a session standing on the line: lap 1 should open at departure, and the next
  session's tracks.json line should have a heading; (3) 0-100 from the grid, including the very first launch of a
  session, and compare with a reference if available; watch for a run not armed at idle (vibration) and for the chip
  value vs. feel; (4) a lap where you go wide of the line: the next laps must still count and sectors stay sane;
  (5) with a large system font, the HUD speed and left column must not clip; (6) a second circuit within a few hundred
  metres keeps its own line.

## 2026-11-30: kart app 0.2 (laps, sectors, delta, 0-100, camera in the HUD centre)

- HUD (landscape, mockup `Main`): three columns 170 dp | camera | 150 dp. Left: "VUELTA n" and the running lap time,
  delta vs the best lap with a centred bar (green to the left when gaining, orange to the right when losing, full at
  ±1 s), S1/S2/S3 deltas vs the best of each sector (until S1 of the new lap closes it shows the last lap's three),
  last and best lap. Centre: the live camera (the same PreviewView, only moved and resized: never rebound, so the
  video is not cut), REC + session time chip top-left (plus "levelling", missing sensors, disk full), GPS chip or
  "SIN GPS · ESTIMADO" top-right, the acceleration chip ("0-100 6.84 s", or the highest threshold reached) bottom-centre
  during a run and for 10 s after it, and "Sin video" / "Video cortado" over the picture when not recording video.
  Right: big speed, g, PARAR (hold 1 s, time-based as in 0.1). No corner advice in 0.2.
- Grid: "Línea de meta: guardada / automática" in the checklist (a saved line within 2 km of the last known location)
  and an "ESTOY EN LA LÍNEA DE META" button: 5 s of GPS standing still, then "Meta guardada para esta pista" or
  "Sin GPS: no se pudo marcar". Without precise location it asks for it first.
- Sessions: each session shows lap count, best and ideal; tapping it opens a detail with every lap and its three
  sectors (best lap highlighted, best sector of each column in green) and the best time per acceleration threshold.
- Lap logic fixes from the Task 3 review: a line marked mid-session keeps lap numbers increasing in laps.csv; a real
  crossing on the step where the position source switches GPS <-> INS now counts (only a jump larger than
  speed · dt + 5 m is treated as a source jump and skipped). New integration test drives a real
  `StrapdownIns(vehicle = VehicleOptions())` with the `:ins` kart simulator through levelling, first fix and a heading
  snap after the first fix: INS -> lat/lon stays at ~0.4 m mean / 1.4 m p95 from the truth.
- `:kart` is 0.2.0 (versionCode 2).
- Tested: `:kart:testDebugUnitTest` 151 tests, `:ins:test` 61, `:kart:assembleDebug`, `:app:assembleDebug`. Robolectric
  is still unavailable (Maven 429), so the screens are only compiled, not rendered in tests. Nothing run on a phone.
- **To test on track**: mark the line standing on it (grid message, then "guardada" in the checklist on the next
  visit); laps with GPS noise near the line (no phantom laps when stopped or crawling, numbers keep increasing after
  marking the line again mid-session); the delta sign and bar against what you feel; sector colours; a standing start
  for the 0-100 chip (and the table in the session detail); the camera in the HUD centre all session long without
  video cuts (check `video_start` / `video_stop` in events.csv and that the video has no gaps when entering the HUD);
  the camera box position after the rotation to landscape; GPS-lost chip under a roof.

## 2026-11-30: kart app 0.1, final review fixes

- Video is written in 5-minute segments (`video.mp4`, `video-2.mp4`, ...; `video_segment` in events.csv): if the
  process dies only the current segment is lost. A video attempt only counts as working when CameraX sends its
  Start; after 20 attempts without one (500 ms apart, also for resumes after a cut) the HUD says "Sin video" and
  events.csv gets one `video_give_up`. If the camera refuses 60 fps it binds again without a frame-rate target (30).
- Tapping the "Grabando sesión" notification returns to the same activity (singleTask) instead of stacking a second
  one that cut the video. Only precise location counts as GPS: with "Approximate" the grid says so and the HUD says
  GPS is off. Raw GNSS uses full tracking on Android 12+. The HUD locks the landscape side it entered with, keeps
  REC/time clear of the camera cut-out, and PARAR fires after 1 s by time (works with animations off).
- Signing: `kart/debug.keystore` is a fixed debug key committed on purpose (debug only, password "android", not a
  secret), so a new APK installs over the old one without uninstalling (which would delete the sessions);
  `hasFragileUserData` makes Android offer to keep the data on uninstall.
- Tested: `:kart:testDebugUnitTest` 75 tests (new: video attempt cap/give-up, segment roll-over classification,
  precise vs approximate location, sessions folder), `:ins:test` 61, `:kart:assembleDebug` (signed with the
  committed key, SHA-256 AB:59:5C:EA:…:F5:CA) and `:app:assembleDebug`. Still nothing run on a phone.
- **To check on the first phone run**: permission flow on Android 14/15 (camera, precise location, notifications;
  recording still starts if some are refused); tap the notification while recording (same screen, video keeps
  going); lock the screen during a session and unlock (video resumes in `video-2.mp4`); "Detener" from the
  notification (back to the grid, `video_stop` and `stop` in events.csv); a recording of 30 min or more (segments
  every 5 min, heat, battery, no gaps longer than about a second between segments); choose "Approximate" location
  (grid warning, HUD "GPS APAGADO"); installing a newer APK over this one keeps the sessions.

## 2026-11-30: kart app 0.1 (`:kart`, recording)

- What exists: a separate Android app (`com.tisma.kart`) that records a kart session to
  `Android/data/com.tisma.kart/files/sessions/<yyyyMMdd-HHmmss>/`: IMU, GNSS fixes and raw GNSS, events, meta.json
  and rear-camera video (1080p, 60 fps when the phone offers it, no audio). A foreground service keeps recording with
  the screen locked; the live INS (vehicle mode) gives speed and g at 10 Hz.
- Screens: grid (portrait: camera preview with REC chip, a "before you go out" checklist: phone mounted (tap to
  confirm), GPS, camera, still on the grid), live HUD (landscape: REC dot + session time, GPS chip or "SIN GPS ·
  ESTIMADO", big speed and g in the centre, status card, PARAR = hold 1 s, screen kept on) and Sessions (newest first,
  date, duration, size; "Compartir" zips the folder and opens the Android share sheet). No laps, delta, sectors or
  corner advice yet (plan 3): the HUD shows no placeholder numbers.
- Without location permission it records sensors + video and the HUD says GPS is off; without camera permission it
  records without video. If the video is cut (app sent to the background) it continues in `video-2.mp4`, ... on return.
- Tested: JVM unit tests (`:kart:testDebugUnitTest`, 49 tests: session format round trip and replay, live state,
  video helpers, HUD model, session list/zip; `:ins:test`, 61), and `:kart:assembleDebug` / `:app:assembleDebug` build.
- **Not tested**: nothing has run on a phone yet: permissions flow, camera bind and video orientation in landscape,
  the hidden-preview trick that keeps the camera bound across screens, GNSS/IMU rates, battery and heat over a
  session, share sheet. The Robolectric/Roborazzi screenshots of the screens were skipped: Maven Central answers 429
  for the Robolectric runtime jar here; to be added when it downloads (or in CI).

## 2026-11-30: INS vehicle mode

- INS vehicle mode (:ins, `VehicleOptions`): no compass, learned phone mount, non-holonomic constraint and heading
  from the GPS (350aa3a). GNSS horizontal position/velocity is fused only once the heading is aligned with the GPS,
  so any initial heading works (5cb4db7); the later heading correction is time-based (τ 7 s) and only when nearly
  straight (58edaf1). In simulation (KartSim, oval at 20 m/s), 20 s without GNSS at 1.5 m/s² vibration: 5.3 m
  with the constraint and 65.1 m without it (mount rotated 70°/90°/40°: 6.4 m and 20.7 m; drift during the outage
  0.45 m and 24.7 m). Heading at 0.5 m/s² vibration: an initial error of 40° (or 110° from the mount, or 180° on a
  slow launch) stays under 1.1° after 30 s; with 150 ms GNSS latency, under 0.7° on the straights. Not yet tried on
  a real kart.

## 2026-11-06: scale bias, cloud upload in the background

- Mat scale: AprilTag corner refinement instead of cornerSubPix (5ac5396): +0.4 % -> +0.03 to +0.06 % in synthetic
  views (see the mat entry below).
- Following a job on Tisma Cloud now survives network drops and 5xx (CloudClient.waitForJob, 88fe29f), tested with
  tools/fake_tisma_cloud.py --flaky-jobs.
- The upload and the wait for the result are protected by the foreground service (notification with progress,
  wake lock), like the processing; the service has holders so the upload ending does not stop the processing's
  protection.
- Then the whole send moved to WorkManager: cloud/CloudSend.kt (the logic, no Android, tested against
  fake_tisma_cloud.py: cut after one chunk, resumed on the same upload, part and measures downloaded) and
  CloudSendWorker (foreground notification, needs network, retries with exponential backoff up to 20 times, so it
  survives the app being closed and resumes when the network comes back). The ViewModel queues it and shows its
  state, also after the app is reopened. Dependency androidx.work 2.10.0 (Apache-2.0, in THIRD_PARTY.md).
  107 unit tests pass. **Not tested on a phone**: if Android refuses the foreground start from the background,
  the work still runs (and is retried if stopped), only without its notification.
- Tisma Cloud's scan-e2e.yml now runs scanner/next through master, node and result zip, on its pushes and every
  Monday 06:17 UTC: if it goes red after a change here, the node contract moved; tell the server session first.
- APK for the owner: dist/TismaScanner-0.1.0-debug-<commit>.apk (dist/ is not in git).

## 2026-11-04: scale accuracy, Windows package

- **The mat's scale was never used on Tisma Cloud**: tisma_scan and TismaServer never pass `--mat`, so every
  cloud scan took its scale from the focus or the INS (5-10 %). Now (d720958) reconstruct.py looks for the
  standard mat (make_scan_mat.py's default, 30 mm markers) in every scan. As the marker size is assumed, it is
  kept only with a spread under 2 % and within 20 % of the focus/INS scale; a mat with other markers needs its
  .json with `--mat`. Measured on synthetic views of the mat (tools/test_reconstruct.py): **+0.34 %** scale error,
  spread 0.07 %; a 40 mm mat is rejected. **Not tested** on a real printed mat or through COLMAP end to end. If a
  scan has no focus sweep and no INS movement, a wrong-size mat would be used without a check.
- Windows package: with COLMAP.bat, `%1` cuts the arguments at commas (the camera parameters), and QT_PLUGIN_PATH is
  `lib\plugins`. tisma_scan.exe (PyInstaller) passed its DLL directory on to COLMAP: reset while starting a program
  (3852e82). **Green** on scanner/next, runs 41903305452 (74af7ee) and 41903680499 (d720958): colmap.exe alone,
  `tisma_scan.exe --check`, and the synthetic box (16 views, 640x480) with the package up to pieza.stl:
  42.43 x 32.49 x 20.62 mm (+6 %, +8 %, +3 %, scale from the INS: the synthetic scan has no ArUco mat), closed
  mesh, 26.70 cm3, 16 min on a Windows runner without an NVIDIA card. Sent to the server session.
- CPU e2e on scanner/next: green for 815ed82 (run 41895135244), d720958 (41903680460) and the chessboard mat
  9cb085b (41909006923). Windows green for 9cb085b (41909007022).
- Licences of the Windows package (asked by QA through the server session; 830da96, run 41910637103 green): the
  COLMAP/OpenMVS licence checks now fail the job, every licence/notice file of both release zips is kept in
  licenses/colmap-release/ and licenses/openmvs-release/, and the OpenMVS v2.4.0 source ships as
  source/openMVS-2.4.0-source.zip. The releases ship no notices at all for the 95 DLLs they bundle, so
  server/third_party/ maps each DLL to its library (dlls.csv), keeps each library's official licence text (texts/,
  sources.csv) and check_bundled.py puts them in licenses/third-party/ + licenses/BUNDLED_DLLS.txt, failing the job
  on an unmapped DLL (1d07f56; package step green in run 41919077404).
- **Open:** libspqr.dll (SuiteSparse SPQR) is GPL-2.0+; Qt 5, GMP, LibRaw and CHOLMOD are LGPL. Their source must be
  offered with the package (Qt's archive link is in BUNDLED_DLLS.txt; the others are not done). Agreed with the
  server session (its view, not legal advice; the owner decides): while the package only runs on Tisma's own
  machines (beta, Tisma Cloud nodes) it is not conveyed, so nothing blocks the beta. Only if the owner's rule (never given to
  third parties) changed: a TismaScan-windows-source artifact with the exact sources of those libraries at the DLLs' versions, and a
  written offer in BUNDLED_DLLS.txt (whose note says so, 994a1c2). If the versions cannot be pinned from the
  official binaries, build COLMAP and OpenMVS in CI.

## 2026-11-04: setup

- `scanner/next` = `scan/cpu-pipeline` at cb85aef, which already has all of `cloud/tisma-cloud`. Nothing was left to
  merge.
- Pipeline tests (`python3 -m pytest tools/`): 12 passed, locally with Python 3.13 and opencv-contrib 5.0.0. Open3D
  0.20 needs `libegl1 libgl1` on Linux.
- App: `./gradlew :app:assembleDebug :app:testDebugUnitTest` with Android SDK 35 and JDK 21: the debug APK builds and
  the 105 unit tests pass (0 failed), at 0f8500f. Not run on an emulator or a phone in this session.
  In a cloud session, Maven Central (repo.maven.apache.org) answered 429 through the proxy on every try. What got
  through, on this machine only and not in the repo: a Gradle init script that swaps Maven Central for Google's
  mirror (https://maven-central.storage-download.googleapis.com/maven2/), and Robolectric's android-all-instrumented
  jars (14 and 15) and nativeruntime-dist-compat put in ~/.m2/repository from that mirror, with their sha1 checked.
- Full CPU path (CI "Escaneo completo en el procesador", run 41880333430 at 193b2aa, Ubuntu 24.04, COLMAP 3.9.1
  without CUDA, OpenMVS v2.3.0 built without CUDA): synthetic 40 x 30 x 20 mm box -> pieza.stl measuring
  41.17 x 31.08 x 20.14 mm (+2.9 %, +3.6 %, +0.7 %; the scale comes from the INS trajectory). It took 21 min on the
  runner. The mesh is not watertight, so there is no volume. **Not run in this session**: building OpenMVS here was
  refused by the session's permissions (it downloads and builds outside code), so the local check stops at COLMAP.
- Windows node package (TismaServer.exe workflow, runs 24 and 25): fails at the first COLMAP step. Through
  `colmap/COLMAP.bat`, cmd.exe splits the commas of `--ImageReader.camera_params`, and COLMAP refuses the camera.
  Fix (tisma_scan.bundled_programs): use `colmap/bin/colmap.exe` and set what COLMAP.bat sets (its `lib/` on the
  PATH, `QT_PLUGIN_PATH`), also when the person sets TISMA_COLMAP to a COLMAP.bat (e964132, 815ed82). Agreed with
  the server session, which now leaves server-windows.yml to this session; it keeps the tisma-cloud side. Checked by
  the unit test; the Windows CI run on scanner/next has to confirm it. PR #2 (scan/cpu-pipeline) does not have this
  fix yet: how it gets there is the owner's call.

## What needs an NVIDIA GPU

- Nothing for a scan to finish: on the processor, COLMAP does SIFT and matching, and OpenMVS
  (`DensifyPointCloud`) does the dense cloud.
- With CUDA it is faster: COLMAP's SIFT on the GPU, and the COLMAP dense cloud (`patch_match_stereo`), which only
  exists with CUDA. `tisma_scan --check` says which one this machine uses.

## Open for the beta

- The mats: the owner publishes them (2026-11-04) so anyone can print one, from a small sheet to a big one.
  `python3 tools/make_scan_mat.py --all --out-dir tapetes` makes A6, A5, A4, A3, Letter, Legal and Tabloid, each
  as PDF at the exact page size (what to print, at "actual size"), PNG with its DPI, and .json. Owner's idea: a
  chessboard of fixed squares, so any sheet works. It is a ChArUco-like board: 20 mm squares, a 15 mm
  DICT_4X4_250 marker in each white square, dark texture in the black ones (unique points for SIFT). Synthetic
  views at 35 cm, 2560 px: scale +0.37 to +0.40 % on every sheet at first. Cause found (2026-11-06): cornerSubPix
  is made for X-corners and pulled the markers' L-corners outwards. With the detector's AprilTag refinement:
  **+0.03 to +0.06 %** on A6, A4 and Tabloid at 25, 35 and 55 cm (spread under 0.12 %). It costs 0.25 s per 3200 px
  photo, so at most 80 photos spread over the scan are used (MAT_MAX_IMAGES).
  Not yet tried: printing one, and a full scan on it through COLMAP. It uses a lot of black ink.

## Next

1. The full path on a real or turntable photo set (not only the synthetic box), with measured accuracy.
2. Capture: coverage, "Listo para enviar", resuming uploads, accuracy of the scale (mat > focus > INS).
3. User docs: docs/GUIA.md (es) and docs/GUIDE.md (en) are written from the code's labels and thresholds;
   to be checked against the app on a phone with the QA session.
