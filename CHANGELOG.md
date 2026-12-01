# NordDrive changelog

## 1.8.0 — 2026-12-01
- **Call card.** During a phone call the player card shows who you're talking to (name, or number), the state (incoming, calling, on a call, on hold) and a running call timer, with the caller's initials as the picture. Tapping it opens the phone app's call screen. Back to the music view when the call ends.
- NordDrive sees calls two ways: Android's Bluetooth hands-free messages, and the head unit phone app's call notification (needs "Music from any app").
- Settings → Calls: switch the card off, allow contact names (looks the number up in the phonebook the phone shared with the stereo), and **Last call signal** shows what NordDrive saw during the last call, to fix it if your phone app isn't recognised.
## 1.7.2 — 2026-12-01
- **Podcast covers.** Online album art used to search only music databases, so podcast episodes never got a cover.
  - **Yle Areena:** Settings → Music → **Yle Areena podcasts** → Add a show (Areena link or number, e.g. 1-4355773). NordDrive reads the show's public Yle RSS feed (name, cover, all episode titles) and shows the show's cover whenever one of its episodes plays, whether the phone sends the show name or only the episode title. Feeds refresh every 6 hours; works offline with the last copy.
  - **Other podcasts:** if a track isn't found as a song, NordDrive tries Apple Podcasts by exact show name, and remembers the show so new episodes get the cover immediately.
  - Tracks with a title but no artist (common for podcasts) are now looked up too.
- "Test the cover search" also reports the Yle Areena and Apple Podcasts steps.
## 1.7.1 — 2026-12-01
- **Album art keeps working when the head unit switches music access off.** Some firmwares switch off "Music from any app" (notification access) after sleep, a restart or an update; without it NordDrive can't see the song, so it can't look up the cover. New in Settings → Music → **Keep them switched on**: after a one-time grant (`adb shell pm grant com.osku.norddrive android.permission.WRITE_SECURE_SETTINGS`, or one tap with root), NordDrive switches notification access, and the Android Auto cover reader if you use it, back on every time it opens and at boot.
- Without the grant, NordDrive counts how often Android switched them off; the count shows in that screen and in Player diagnostics.
- The entry in Android's notification-access list is now called "NordDrive · música" (it still said StradaOS).
## 1.7.0 — 2026-12-01
- **Updated to StradaOS 2.43.0** (automatic sync). All NordDrive features kept; every theme stays unlocked.
- From StradaOS 2.43.0:
  - **Settings that follow your theme.** With a premium theme, the options that theme doesn't use are dimmed and say why (for example, “In Carbono the player sits on the map”). They work again on their own if you change themes.
  - **Right-hand drive.** Carbono can put the app bar on the right, and Premium Cards the music player on the right (thanks, a808designs-cell). The bar position for Premium Cards and Sport Cockpit is now in Settings → App bar.
  - **Settings in three groups:** Display, Your car and StradaOS. The map buttons moved to Map & weather; the idle screen and full screen to System; the bar icons to App bar; the theme's car color and map intensity to Personalization.
  - **Personalization with tabs** “Free themes” and “Premium themes”, two themes per row and a Dark | Light switch on each preview.
- Full upstream notes: https://github.com/lordnordic-debug/StradaOS/releases/tag/v2.43.0
- NordDrive side (merged by hand): the settings group is called NordDrive; the new theme gallery shows Revontuli, Kaamos and Ruska with their own previews and says all themes are free; "Official download" points to NordDrive's GitHub; StradaOS's fake-site warning is not shown in NordDrive's update window.

## 1.6.0 — 2026-11-29
- **Updated to StradaOS 2.40.0** (from 2.29.0, 172 upstream changes). New from upstream:
  - Three new home themes: **Carbono**, **Premium Cards** and **Sport Cockpit** — all unlocked, like every theme in NordDrive (no license key needed).
  - **Welcome screen** at power-on with a spoken greeting (shows the NordDrive logo and name).
  - New map: pinch to zoom and explore, smooth zoom, and a glide back to the car.
  - Export the factory Bluetooth app (for units whose Bluetooth music doesn't show), plus many fixes.
- **Online album art** now uses StradaOS's own lookup (MusicBrainz + Cover Art Archive, iTunes as fallback, with a "Test" button) instead of NordDrive's iTunes-only one. Still **on by default** in NordDrive.
- NordDrive's map centring (on the visible part of the map) now works together with the new map: themes that set their own map focus (like Sport Cockpit) use theirs, the rest use NordDrive's.
- Revontuli, Kaamos and Ruska join the new "Faro family" so they share the new themes' map and card pieces.
- Fixed brand names missed in 1.0.0: the top-bar logo label, the accent colour name, the About section and the bar-icon style now say NordDrive.
- Upstream's new CI workflows are parked in `.github/workflows-stradaos/` like the others (not run on this repo).

## 1.5.3 — 2026-11-21
- **Radio on non-FYT units** (Qualcomm MSM8953 / com.spd.radio and similar): since these stacks have no tuner API, NordDrive now controls the factory radio through its Android **media session** instead. The radio screen shows the current station, with Open factory radio, play/pause and next/previous (seek). Direct frequency tuning and presets stay in the factory app (not exposed by these units). FYT units keep the full NordDrive radio. Needs "Music from any app" (notification access) enabled.

## 1.5.2 — 2026-11-21
- **Airsoft is now the main tab** in NordDrive tools, and the tools open to it by default. Tab order is now Airsoft, Workinfo, Trips, Parking, Road, Home Assistant, Ecofleet — your things first. The home-screen chip opens Airsoft when there's a game and no road warning.
- **Radio diagnostics platform scan** now also lists active **media sessions** (package + current title), **media-browser services**, and radio launch intents, and puts them above the properties. On non-FYT units (like this Qualcomm MSM8953 Ainavi) the tuner is driven through the media system, so this identifies the exact app and interface to control.

## 1.5.1 — 2026-11-21
- Radio → Diagnostics now appends a **platform scan**: key system properties (brand, model, board, platform, MCU version, FYT/TS/MTK markers) and the installed radio / MCU / system apps. This identifies non-FYT units (like the Ainavi H6, which is not FYT) so their tuner-control method can be added. Save it to Downloads and share it.

## 1.5.0 — 2026-11-21
- **Ecofleet / ABAX driving log** (NordDrive tools → Ecofleet (ABAX)): connects to the ABAX Open API (ecofleet.com is now ABAX) and classifies each trip in your official ABAX mileage log as **work** or **private**, automatically.
  - Rule: a trip is marked **BusinessTrip** when it starts or ends at a known work place (your Workinfo sites, own work sites or saved Work), or when its time overlaps your work (a Workinfo shift or a running NordDrive task). Everything else, including when nothing confirms work, is **PrivateTrip** — the safe default.
  - Only trips still "Unknown" in ABAX are touched, so anything you set yourself or in the ABAX app is never overridden. Re-classified trips are remembered and not touched again.
  - Trip list on the stereo shows each trip's class with one-tap Work/Private buttons to fix any by hand.
  - Setup: create OAuth2 API credentials at developers.abax.cloud (client id + secret, scope open_platform.trips) and enter them on the stereo. Production/sandbox toggle. Uses only the documented trip endpoints (GET /v4/trips, PATCH commercial-class and work-trip). The secret is stored privately on the stereo, never shown.
  - This is scoped per-account OAuth, not a company-wide key — a cleaner fit than the Workinfo key for the mileage log, since the ABAX record is the official driving log anyway.

## 1.4.1 — 2026-11-21
- **Workplace in the work panel**: a big 📍 button at the top shows the current workplace; tap it for the list — Workinfo's sites (via the API) plus your own work places and saved Work — nearest first with distance, and a search box when the list is long.
- Arriving at a known workplace selects it automatically (can be turned off: NordDrive tools → Workinfo → Auto workplace).
- Changing workplace while a task runs splits the time: what's done so far stays on the old site, the task continues on the new one.
- Workinfo sites' addresses are looked up on the map (a few per refresh, remembered), so arriving at any company site counts as being at work.
- Day summary totals hours per workplace — task.
- Shifts and work orders still show in the panel, but only when there are some.

## 1.4.0 — 2026-11-21
- **Work panel** on the right of the home screen, shown automatically while you're parked at a work site, during a Workinfo shift (from 15 min before to 15 min after), or while a task is being timed:
  - today's shift / work orders and hours already logged in Workinfo;
  - the running task with its time (h:mm), and Workinfo's task list (or your own list without the API) as buttons — tap to switch task, tap the running one to stop;
  - "›" hides it (a 💼 tab on the right edge brings it back; it reappears the next time you arrive at work), "Summary" opens the task log.
- **Task log** (NordDrive tools → Workinfo): today's entries with times, site and hours (tap ✕ to delete one), summaries for today/yesterday with hours per task and total, as text and QR to type into Workinfo. Own task list when the API isn't connected. Work panel on/off.
- The Workinfo API still can't switch tasks itself, so the timing lives in NordDrive and goes to Workinfo by hand.

## 1.3.1 — 2026-11-21
- **Workinfo API (read-only)** in NordDrive tools → Workinfo: enter the company API key (workinfo.app → Settings → API keys) and pick yourself from the user list (only names and ids are kept).
  - Today's shifts and work orders addressed to you, with the site address and a Navigate button (address looked up once via OpenStreetMap).
  - Sites from your shifts and today's reports become work sites automatically, so the arrive/leave reminders work at every job site; the arrival reminder shows today's shift.
  - Hours logged today; the leaving-work reminder is skipped when hours are already logged.
  - Work kilometres per day for the last week: NordDrive trips vs. Workinfo kilometre reports, with days missing from Workinfo highlighted.
  - Home screen chip shows a shift starting within 2 hours.
  - Uses only GET requests to https://app.pomolle.fi/api/companies/v1 (the API has no calls for clocking in or saving kilometres).

## 1.3.0 — 2026-11-21
- **NordDrive tools** (dock button "NordDrive", Settings → Connection → NordDrive tools, or tap the chip at the top of the home screen):
  - **Road** — Fintraffic Digitraffic open data: nearest road weather station (road surface + air temperature, road condition), the forecast for the road section you're on (normal / poor / very poor, ice, slush, snow, frost) and traffic announcements (accidents etc.) within 20 km. Refreshes every 10 min or after 5 km.
  - **Home Assistant** — your HA address + long-lived token; buttons that call any service (e.g. switch.toggle for the block heater, cover.toggle for the garage). Sends device_tracker.norddrive (position, driving/parked) and sensor.norddrive_battery / _speed / _road_temperature / _trip_km every minute.
  - **Trips** — every drive recorded automatically (starts above 12 km/h, ends after 4 min stopped; survives the unit losing power): times, km, duration, max speed, start/end street via OpenStreetMap. Mark work/private, export GPX per trip or CSV of all trips to Downloads/NordDrive.
  - **Workinfo** — trips starting/ending at your saved Work place (or extra work sites) are marked Work; arriving at work reminds you to clock in, leaving reminds you to clock out (with an optional clock-in QR code to scan, and a button for the Workinfo app if it's installed on the unit). Day summary of work trips (times, from → to, km, total) as text + QR for Workinfo's driving log.
  - **Parking** — where the car was left at the end of the last trip, distance from here, QR that opens the spot in Apple Maps on the iPhone.
  - **Airsoft** — upcoming games from kuulaportti.fi within 150 km of Home (or filtered by team/field names), with date, field, organiser, players and a Navigate button.
- **Home screen chip** — top centre: slippery road (red), near-freezing (amber), accident within 5 km, airsoft game today, otherwise the road temperature. Can be turned off.
- **Steering wheel** — with the NordDrive radio playing and favourites saved, wheel ▲/▼ jumps between favourites instead of the head unit's preset list (toggle in radio Diagnostics).
- **Radio diagnostics** — tuner type, platform, learned tuning method and the last 150 commands/updates; can be saved to Downloads/NordDrive/radio-log.txt.
- **GitHub release workflow** — `.github/workflows/norddrive-release.yml` builds, signs and publishes NordDrive-x.y.z.apk when you push a tag like v1.3.0. The original StradaOS workflows are kept in `.github/workflows-stradaos/` (not run).

## 1.2.1 — 2026-11-21
- Phone hotspot watcher (Settings → Connection → Phone internet): while the screen has no Wi-Fi it scans every 40 s and connects to the phone's hotspot as soon as it shows up; also checks right when the phone connects by Bluetooth. Default network: any saved network with "iPhone" in its name, or pick one.
- Reminder: if the phone is connected by Bluetooth but its hotspot is still missing after ~2.5 min, a message asks you to turn on Personal Hotspot (at most every 30 min; can be turned off). The Status row shows what it last saw.

## 1.2.0 — 2026-11-21
- Three new home screen themes, each with its own layout, background, glass colours, map tint and speedometer colour (Settings → Appearance → Themes, next to Aurora, Cobalto and Faro):
  - **Revontuli**: night sky with green/violet northern lights and stars; wide panoramic map on the left, weather + maintenance side by side under it, speedometer + car on the right. Green accent.
  - **Kaamos**: polar night, near-black with a cold blue horizon; speedometer + car in the middle like an instrument cluster, map left, weather + maintenance right, player across the bottom. Ice-blue accent, almost monochrome map.
  - **Ruska**: autumn leaves in orange, red and gold on warm dark brown; player as a banner across the top, then car, weather + maintenance and a tall map on the right. Orange accent, warm map.
  - In portrait they use Faro's portrait layout with their own colours.
- Online updates: the updater now downloads `NordDrive-x.y.z.apk` from the uusitalo/NordDrive releases (it was still looking for a StradaOS file name). `update.json` points at NordDrive.

## 1.1.0 — 2026-11-21
- NordDrive radio for FYT head units (MCU tuner, e.g. Ainavi H6 / ST TDA7708): full-screen page with big station name + frequency, RDS radio text, stereo/TP/TA flags, a drag-to-tune dial (tap a side = one step), seek and step, FM/AM, Stereo/Local/AF/TA switches, 12 named favourites (tap = tune, hold = save/delete), and the head unit's station list filled by "Search stations".
- Talks to the tuner through FYT's com.syu.ms service (radio module 1). Learns on first tune whether this unit wants direct-MCU or band-limit frequency commands and remembers it. Protocol credit: FYT launcher's FinalRadio constants and github.com/nikhil914/CarRadio's protocol notes.
- Home screen: the Radio shortcut opens it; the player shows the station and radio text; ⏮/⏭ jump between favourites (seek if none), ▶/⏸ turns the radio on/off; tapping the player opens the radio page.
- Auto-play no longer switches to Bluetooth while the radio is playing.
- Settings → Music → Radio: "Use NordDrive radio" (on by default on FYT units; off = factory radio app) and "Open the radio".

## 1.0.2 — 2026-11-21
- Album art for Bluetooth music (e.g. iPhone): songs that arrive without a cover get one from the iTunes Search API by artist + title. Covers are saved on the head unit (max ~60 MB), so repeats work offline. Settings → Music: "Find album art online" (on by default) and "Delete saved covers". Radio station names are skipped.
- Auto-play: at app start and when the phone connects by Bluetooth, music starts by itself. Settings → Music → Bluetooth audio: Off / Bluetooth (default) / Preferred app. Skipped if something is already playing or Android Auto is active.
- Map centring: your position now sits in the middle of the part of the map you can see, and slides smoothly when buttons/cards over the map appear or hide (it used to stay where it fit with the buttons visible).

## 1.0.1 — 2026-11-21
- All themes unlocked: Faro no longer needs a donation license.

## 1.0.0 — 2026-11-21
- First NordDrive release: a personal fork of StradaOS 2.29.0 (GPL-3.0) for Osku's Android 9 head unit (1280×720).
- New app name, package (`com.osku.norddrive`) and icon, so it installs next to StradaOS instead of replacing it.
- Defaults for Finland: km/h and 24-hour clock out of the box (°C was already the default). Both can still be changed in Settings.
- Update check now looks at github.com/uusitalo/NordDrive instead of StradaOS releases.

---

Original StradaOS history below.

# Historial de cambios

Las notas detalladas de cada versión están en [`changelogs/`](changelogs) y en [Releases](../../releases).

## 2.9.4 — Lista para tiendas F-Droid
- Instalada desde F-Droid/IzzyOnDroid: se actualiza por la tienda; los avisos de GitHub son opcionales y explicados.

## 2.9.3 — El inicio vuelve a ser lo primero que ves
- «Audio Bluetooth» ya no se abre solo al arrancar.
- Cambio automático a Bluetooth: en prueba y apagado por defecto; ▶ en el inicio pasa el sonido a Bluetooth.
- Revisar qué app abre cada botón (asistente y Accesos y apps).

## 2.9.2 — Actualizaciones confiables y compatibilidad
- Consulta todas las fuentes de actualización y usa la más nueva; muestra el resultado de cada una.
- Audio Bluetooth automático también al venir de la radio.
- Tabla de compatibilidad por versión de Android y marca (Ajustes → Sistema).

## 2.9.1 — Arreglo del audio Bluetooth
- Play después de pausar funciona de nuevo con el audio automático.
- Si el sonido no es Bluetooth cuando el celular empieza a sonar, abre «Audio Bluetooth» un instante y vuelve a donde estabas.

## 2.9.0 — Audio Bluetooth sin abrir la app de fábrica
- La música del celular suena al darle play, sin abrir la app «Audio Bluetooth» (automático en Clinkway/Autochips).
- Otras marcas: opción para abrir la app de música Bluetooth un momento al conectar el celular.
- El botón ▶ del inicio activa el audio Bluetooth. Diagnóstico Bluetooth.

## 2.8.0 — Primera versión pública
- Proyecto abierto en GitHub (GPL-3.0).
- Avisos de actualización desde GitHub, con descarga directa o código QR.
- *Acerca de*: buscar actualizaciones, estrella en GitHub, donar y reportar problemas.

## 2.7
- Ajustes rediseñados con barra lateral y categorías.
- Modo oscuro / claro / automático.
- Clima (°C/°F) y brillo del mapa.

## 2.1 – 2.6 · StradaOS
- Nuevo nombre e ícono, y compatibilidad con Android moderno (permisos e instalación en Android 7+, música en Android 5+).
- Mapa en vivo con varias fuentes compatibles con Android 4.x, y diagnóstico.
- Botones de Android Auto y CarPlay, y elección del método de conexión del celular.
- Protección contra apps de espejo (EasyConnection) que bloquean el USB.

## 2.0
- Versión universal: asistente inicial, foto del vehículo con quitado de fondo y color de acento.

## 1.0 – 1.9 · Picanto Launcher (prototipo)
- Pantalla de inicio, reproductor con carátula, lectura de la pista por Bluetooth (Autochips) y Android Auto, y compatibilidad con Android 4.1.
