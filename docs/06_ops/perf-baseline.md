# Linux desktop performance baseline (PUKLIC-128)

Measured 2026-11-26 against the Phase 5 targets in `docs/07_roadmap/phases.md`, without a real Discord account.
Harness: `tools/perf` (see its README). Reproduce: `tools/perf/run.sh` (results in `build/perf/<label>.json`).

## Method

- Discord is simulated by `tools/perf/mock_discord.py` (REST v10 + JSON gateway, READY with N full guilds, generated messages).
  The app is pointed at it with `-Dpuklic.discord.apiBase` / `-Dpuklic.discord.gatewayUrl`
  (`DiscordEndpointsConfig.kt`); the token is pre-seeded through a file-backed `secret-tool` stand-in.
- Each sample is a true cold start: fresh `HOME`/XDG tree (empty cache and database), fresh mock server, the packaged
  `createReleaseDistributable` app image (ProGuard-shrunk, see PUKLIC-137 below) launched through `bin/Puklic`.
- Idle = 1 guild, RSS (`VmRSS` of `/proc/<pid>/status`) read 60 s after first frame and READY.
- Active = 10 guilds; `-Dpuklic.dev.autotest=true` loads the first 5 text channels of each guild (50 messages each),
  RSS read 30 s after the auto-test completed.
- Cold start = harness spawn timestamp to the `first-frame` milestone (`StartupTiming`), taken from the idle scenario.
- Median of 3 runs per scenario.

## Environment

- Host: 24 vCPU pod (kernel 6.8), Java 21 (Temurin 21.0.13.1), Compose Multiplatform 1.12.2, Kotlin 2.4.21.
- Rootless Xvfb 1280x800x24 (`tools/perf/setup-xvfb.sh`), Skiko `SOFTWARE_FAST` (CPU renderer, no GPU).
- The host was heavily shared during the runs (load average about 46 on 24 cores), so wall-clock timings are inflated
  and noisy (first run of each series is the slowest, e.g. 13.7 s). Memory numbers are stable (spread under 1 MB).

## Results after PUKLIC-137 (median of 3, 2026-11-26)

| Metric | Target | PUKLIC-128 baseline | Now | Result |
|---|---|---|---|---|
| RSS idle (1 guild) | < 150 MB | 183.6 MB | 149.2 MB (samples 148.8 / 149.2 / 150.1) | PASS, thin margin |
| RSS active (10 guilds, 5 channels each) | < 300 MB | 198.9 MB | 155.4 MB | PASS |

What changed, with the single-run idle RSS measured for each step (same host, noise about 1 to 3 MB):

| Step | Idle RSS |
|---|---|
| Baseline (PUKLIC-128 tuned flags, unshrunk app image) | 182.4 MB |
| ProGuard release shrink + obfuscation (`createReleaseDistributable`, `desktop/app/proguard-rules.pro`) | 162.5 to 166 MB |
| Plus Logback replaced by `java.util.logging` through `slf4j-jdk14` (`JulLogging`) | about -3.5 MB |
| Plus initial heap `-Xms8m -Xmn4m` (was 32 m / 16 m): committed heap 33 MB -> 18 MB | about -8 MB |
| Plus `-XX:TrimNativeHeapInterval=5000` (Linux only, glibc) | about -3.7 MB |

Notes:

- ProGuard keeps `dev.puklic.**`, ktor, kotlinx.coroutines, Skiko, JNA, dbus-java, jnr, sqlite, javacpp whole (reflection, JNI,
  ServiceLoader). Obfuscated `kotlinx.coroutines` fails bytecode verification (`VerifyError: Bad invokespecial` in an obfuscated
  `cancel()`), and shrunk/obfuscated ktor silently loses its engine (session never connects), so both stay unshrunk.
  ServiceLoader implementations (ktor engine, coil fetchers, decompose main-thread checker, dbus transport, slf4j provider) have explicit
  keep rules. ProGuard 7.10.0 is pinned because the default 7.8.0 cannot read Kotlin 2.4 metadata.
- Shipping packages must come from the `...Release...` tasks (`packageReleaseDeb`, `packageReleaseDmg`, `createReleaseDistributable`);
  the plain `package*` tasks produce the unshrunk image (about 20 MB more idle RSS).
- Logging: file rotation is now size based (10 MB x 14 files, no gzip, no daily roll); console and file layouts and the credential
  redaction are unchanged.
- Verified afterwards (PUKLIC-139, 2026-11-26): `packageReleaseDeb` builds a working `.deb` from the shrunk image (122 MB, Depends and
  `/usr/bin/puklic` symlink injected by `patchDebPostBuild`; `fakeroot` is needed on the host). `jdeps` over the shrunk classpath reports
  no unresolved class reference (only javacpp's build-time Maven mojos). A headless probe on the shrunk jars encodes and decodes Opus
  through the bundled FFmpeg natives, instantiates the libdave MLS client and loads dbus-java (it stops only at the missing session bus).
- Not verified on the build host: `.AppImage` / `.dmg` / `.msi` packaging, a live D-Bus tray against a session bus, a live voice call and
  screen sharing, real GPU rendering (no session bus, audio server, macOS or Windows on that host). The first three Linux items were
  re-checked on a quiet VM, see "Live check of the shrunk build on a Linux VM (PUKLIC-140)".
- The idle margin is about 1 MB; any new eagerly loaded dependency can push it back over the target.
- UI localization (PUKLIC-135): the first `Res.string.*` access runs the static initializer of the generated `String0_commonMainKt` /
  `String1_commonMainKt`, which loads about 200 lambda classes (`-Xlambdas=class`). A/B on the same host and flags (median of 3, shrunk
  image): idle 149.1 -> 151.2 MB, active 154.5 -> 156.1 MB. Idle is therefore about 1 MB over the 150 MB target again; JVM flag
  experiments (`ReservedCodeCacheSize`, `-Xss`, string deduplication, trim interval) moved it by at most 1 MB and were not adopted.
- PUKLIC-141: the generated accessors (`val Res.string.x by lazy { ... }`) are rewritten after generation by
  `build-logic/.../ResourceAccessorRewriter.kt` (hooked into `generateResourceAccessorsFor*` in `shared/compose-ui/build.gradle.kts`).
  The properties stay lazy, thread-safe and identity-stable, but each value is built in a shared `when` function (40 keys per class), so
  the first `Res.string.*` access loads about 8 classes instead of about 200. Same host and flags, median of 3, shrunk image: idle
  151.2 -> 149.8 MB (samples 149.3 / 150.2 / 149.8), active 156.1 -> 155.9 MB. PASS again, but the margin is only about 0.2 MB.

## Results before PUKLIC-137 (median of 3)

| Metric | Target | Default JVM flags | Tuned (shipped) | Result |
|---|---|---|---|---|
| RSS idle (1 guild) | < 150 MB | 249.4 MB | 183.6 MB | FAIL |
| RSS active (10 guilds, 5 channels each) | < 300 MB | 289.4 MB | 198.9 MB | PASS |
| Cold start to first frame | < 2 s | 8.5 s | 7.4 s | FAIL in this environment (not representative) |

"Default JVM flags" is the same build with the tuning flags removed from `Puklic.cfg` (G1, no heap limits).
"Tuned" is what `desktop/app/build.gradle.kts` now ships: `-XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xms32m -Xmx512m
-Xmn16m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -XX:-UsePerfData`, plus `-Xlambdas=class -Xsam-conversions=class`
for first-party JVM modules. Tuned idle split: RssAnon 149.5 MB, RssFile 34.1 MB. Time to READY processed was 5.8 s (tuned idle).

## Where the idle memory goes (Native Memory Tracking, tuned, idle)

Committed: Java heap 35 MB, Metaspace 54 MB, Symbols 27 MB, Code cache 10 MB, class space 8 MB, threads 3 MB.
About 11,000 classes are loaded (Compose UI/foundation/material3 about 3,700, Kotlin stdlib/coroutines/serialization,
Ktor about 700, Logback about 570, Skiko/Skia about 330). JDK classes are not served from CDS because the jlink runtime
that Compose builds has no CDS archive.

## Experiments that did not help (idle RSS, single runs)

PUKLIC-137: Logback -> `java.util.logging` alone (+3 MB only, kept because it adds up); base CDS archive of the JDK classes
(`-Xshare:dump` into the runtime image, about -0.7 MB, not kept); trimmed heap-free ratios (5/15), `-XX:ReservedCodeCacheSize=24m`,
`-XX:CICompilerCount=1` (together about -1 MB, not kept); ProGuard with ktor and coroutines shrunk (broken, see above).

PUKLIC-128:

| Experiment | Idle RSS |
|---|---|
| Tuned baseline | about 193 MB (NMT run) |
| jlink runtime with `--generate-cds-archive` (base CDS) | 189 MB |
| Plus dynamic AppCDS archive (`-XX:+AutoCreateSharedArchive`) | 205 MB |
| `MALLOC_ARENA_MAX=1` | 192 MB |
| Smaller code cache, heap and thread stacks, one compiler thread | 198 MB |

## Animated GIF impact (PUKLIC-134)

Same `active` scenario (10 guilds) with `--gif-every 5`: every fifth mock message carries a 240x180, 10-frame GIF (`tools/perf/assets/anim.gif`),
median of 3 runs.

| Build | RSS active |
|---|---|
| Animated decoder registered | 189 MB |
| Static first frame only | 198 MB |

No measurable increase (the difference is run-to-run noise). CPU use of playback was not measured.

## Cold start on a quiet machine (PUKLIC-138)

Machine: temporary VM, Ubuntu 24.04, 8 vCPU, 12 GB RAM, real X11 session (`:0`, XFCE), virtio-gpu with software GL (llvmpipe, no
hardware acceleration), load average below 1. Build: ProGuard-shrunk `createReleaseDistributable` of `main` at 3195f40, shipped launcher
config, mock Discord on loopback. Spawn to milestone, 3 runs per render API (5 runs for the first row):

| `SKIKO_RENDER_API` | main-entered | session-connected | first-frame (runs) |
|---|---|---|---|
| `SOFTWARE_FAST` | about 1.0 s | about 2.2 s | 3.5 / 3.6 / 3.7 / 3.7 / 3.7 s, median 3.5 s |
| `OPENGL` (llvmpipe) | about 1.0 s | about 2.2 s | 3.7 to 4.6 s |
| `SOFTWARE` | about 1.0 s | about 2.2 s | 3.7 to 3.9 s |

Result: cold start to first frame is about 3.6 s, the 2 s target is NOT met. About 1.0 s is JVM start until `main`, the remaining
2.6 s is from `main` to the first frame (DI graph, session connect at 2.2 s, Compose window and first composition). Not measured:
real GPU (the VM only has llvmpipe), a physical desktop CPU, a warm class-data-sharing archive.

## Live check of the shrunk build on a Linux VM (PUKLIC-140)

Same VM as above (Ubuntu 24.04, XFCE session with session D-Bus and PipeWire, virtio-gpu, llvmpipe). Build: ProGuard-shrunk
`createReleaseDistributable` of `main` at b757ceb; mock Discord on loopback.

- Start and render: the shrunk image logs in against the mock and paints the full UI (server rail, channel list, localized texts,
  icons) on a virtual display (`Xvfb`). No keep rule was missing. The real VM display grabs black for the shrunk **and** the unshrunk
  image (the Compose canvas is mapped, the log shows `first-frame`), so that is a property of the VM display, not of ProGuard;
  verify rendering on a real display or Xvfb.
- `.AppImage`: `desktop/app/src/main/appimage/build-appimage.sh` over the shrunk app image produces a 130 MB
  `Puklic-<version>-x86_64.AppImage` (appimagetool 1.9.1). Started with `--appimage-extract-and-run` it reaches `first-frame`
  (3.8 s JVM uptime) and paints the same UI; idle RSS of the process is about 166 MB right after start (not the 60 s sampled value).
  Jenkins `PUKLIC/build-installers` builds `.deb` and `.AppImage` from every push to `main`.
- Voice stack in the shrunk jars (headless probe): the bundled FFmpeg natives provide `libopus` (encode and decode), `libx264`
  and `libvpx` encoders and an H.264 decoder; `DefaultVoiceClient`, `LibdaveDaveSessionFactory`, `DefaultScreenShareClient`, JNA and
  dbus-java load without error. A live voice call needs a real Discord voice server (the mock has no voice gateway) and was not run.
- Tray: `LinuxTrayService` (and the macOS one) is a no-op stub that nothing in the app uses, so there is no tray to verify on any
  platform; tracked in its own issue.
- `.dmg` and `.msi`: not built in CI (Jenkins has only a `mac-arm64` agent and no Windows agent); they stay a manual build on
  the Mac and a Windows host.

## Cold start optimisation (PUKLIC-145)

Result: cold start to first frame went from 3.5 s to about 1.5 s (target < 2 s met) and idle RSS dropped by about 12 MB, on the
quiet VM of PUKLIC-138 (real X11 session, llvmpipe, `SKIKO_RENDER_API=SOFTWARE_FAST`, mock Discord on loopback). Medians of 3 to 5
runs, spawn to milestone:

| Build | main-entered | graph-created | session-connected | first-frame | Idle RSS (VM) |
|---|---|---|---|---|---|
| Before (`main` at 119c792, shrunk image) | 1.0 s | - | 2.1 s | 3.5 s | 161.3 MB |
| Start-up warm-up only (also what the AppImage gets) | 0.9 s | 1.3 s | 1.9 s | 2.8 s | 161.8 MB |
| AppCDS archive only | 0.7 s | - | 1.2 s | 2.05 s | 150.4 MB |
| Warm-up + AppCDS archive, in-place image | 0.56 s | 0.7 s | 0.95 s | 1.52 s | 149.4 MB |
| Warm-up + AppCDS archive, installed from the `.deb` | 0.64 s | 0.77 s | 1.04 s | 1.63 s | 149.8 MB |

On the Xvfb pod the same archive gives idle RSS 137.6 / 137.8 MB (before 149.2 MB), so the
0.8 MB margin of PUKLIC-137 grew to about 12 MB. The idle RSS of the VM is about 12 MB above the Xvfb figures elsewhere in this document (real X server, different libraries); only
the differences are comparable. The archive lowers RSS because the class metadata is mapped from the file instead of being copied
into Metaspace (RssAnon -24 MB, RssFile +12 MB).

What was kept:

1. **AppCDS archive** (`-XX:SharedArchiveFile=$APPDIR/puklic.jsa`, Linux launcher config). The JDK classes and about 10,000 classes of
   the app are parsed, verified and linked once at build/install time instead of at every start. The `jlink` runtime has no default
   CDS archive, so this is a static archive dumped with the image's own runtime from a class list.
   - The class list comes from a training run of the shrunk image (`tools/perf/cds_archive.py`: mock Discord, first frame, session,
     channel auto-test). Gradle task `recordCdsClassList` runs it before `packageReleaseDeb` and fails soft (a warning, the `.deb`
     is then built without an archive), because it needs a display (`DISPLAY` or `tools/perf/setup-xvfb.sh`) and `python3`.
   - The archive records the absolute class path and the jar timestamps and is rejected (silently, the JVM starts normally) when the
     jars are somewhere else. Relocation of the app class path does not work in JDK 21 for this layout (checked: `Unable to map
     shared spaces` with `-Xshare:on`). So the `.deb` ships `puklic.classlist` and its `postinst` dumps `puklic.jsa` next to the
     jars at install and upgrade (about 20 s, no display needed, 61 MB on disk, removed by `postrm`; a failed dump deletes the file
     and is ignored). `tools/perf/cds_archive.py --app-dir ...` dumps in place for the perf harness.
   - **AppImage** (PUKLIC-148): the mount path changes on every start, so the archive cannot ship inside the image. `AppRun` instead
     runs the first start straight from the mount and launches `prepare-cds-cache.sh` in the background, which copies the payload
     to `${XDG_CACHE_HOME:-~/.cache}/puklic/appimage/<build-id>` (about 190 MB incl. the 61 MB archive), dumps the archive there
     from the shipped `puklic.classlist` and marks the copy ready; every later start runs the cached copy and so gets the `.deb`
     start-up time. One preparer at a time (mkdir lock), older builds are removed, a failed attempt leaves nothing. Checked
     locally: 6,840 of 7,016 loaded classes come from the archive when started from a different mount path. Dev runs get no archive.
   - **Jenkins** (`jervis-ci/Jenkinsfile.puklic`, PUKLIC-148): the job used to build the unshrunk `packageDistributionForCurrentOS`
     installers, i.e. neither ProGuard nor the class list. It now builds `packageReleaseDeb` + `createReleaseDistributable` under
     `xvfb-run` (container gets python3, Xvfb and the X/GL client libraries) and fails the build when `puklic.classlist` is missing.
2. **Parallel start-up warm-up** (`StartupWarmup`): the native SQLite library (extracted and loaded on first database access,
   including a process spawn in sqlite-jdbc's OS detection) and the Skia system font scan run on two daemon threads from the first
   line of `main`, while the UI thread initialises AWT, logging and the dependency graph. Worth about 0.65 s on its own and no RSS cost.
3. `StartupTiming` no longer loads `java.lang.management` (about 50 ms on the first milestone) and has a `graph-created` milestone.

Tried and rejected:

- `-XX:+UnlockDiagnosticVMOptions -XX:ArchiveRelocationMode=0` (map the archive at its preferred address, skips relocation): no
  change within noise (1.55 to 1.65 s).
- Dynamic archive (`-XX:ArchiveClassesAtExit` / `-XX:+AutoCreateSharedArchive`): needs a base archive, which the `jlink` runtime
  does not have (PUKLIC-128 measured +12 MB RSS for it).
- Moving the whole `DependencyGraph.create()` to a background thread: Decompose asserts the main thread when `RootComponent` is
  built, so only the UI-independent parts (SQLite, fonts) are warmed up.

Still on the critical path (class-load log, `-Xlog:class+load`): JVM boot plus AWT/Swing init until `main` (0.55 s), the dependency
graph (0.15 s: database schema, HTTP client), window creation and first composition (about 0.8 s).

Reproduce on a Linux machine with a display (or Xvfb): `tools/perf/run.sh` builds the image; then
`python3 tools/perf/cds_archive.py --app-dir desktop/app/build/compose/binaries/main-release/app/Puklic` creates the archive in place and
`python3 tools/perf/measure.py --app-dir ... --scenarios idle` reports `firstFrameMs`, `sessionConnectedMs` and RSS. Remove
`lib/app/puklic.jsa` from the image to measure the "no archive" case.

## Desktop tray (PUKLIC-146)

Same pod and harness as above (shrunk image, Xvfb, `SKIKO_RENDER_API=SOFTWARE_FAST`, median of 3, no AppCDS archive); the three
rows are different builds of the same tree, measured one after the other:

| Build | Idle RSS | Active RSS |
|---|---|---|
| `main` before the tray (HEAD 8704c27) | 150.2 MB | 155.7 MB |
| Tray, no session bus (the harness default; `LinuxTrayService` returns before it touches dbus-java) | 150.4 MB | 155.9 MB (1 run) |
| Tray with a session bus and a StatusNotifierWatcher (item registered, icon + menu served) | 160.4 MB | 165.6 MB |

- The pod measured `main` at 150.2 MB idle (the 149.8 MB of PUKLIC-137 was a different pod run), so the comparison is against the
  same-day figure. The tray costs nothing measurable when the host has no tray (`DBUS_SESSION_BUS_ADDRESS` / `$XDG_RUNTIME_DIR/bus`
  absent) because dbus-java is not even loaded; the icon is only rendered after a successful connect.
- With a tray host the tray costs about **+10 MB** (RssAnon +9.6 MB): dbus-java, jnr-ffi class generation and the connection threads,
  plus Java2D icon rendering. That is above the 150 MB idle target on every desktop that shows the tray; Jan accepted this on 2026-11-30 and raised the idle target to < 160 MB for a desktop with a tray host (< 150 MB stays the target without one). A plain JVM test
  (`Mem` harness, AWT already loaded) puts dbus-java with the jnr transport at +17 MB and with the JDK-native unix-socket transport
  (`dbus-java-transport-native-unixsocket`) at +10 MB, so the transport is the largest part; the native transport cannot connect to
  `unix:abstract=` session buses (the JDK has no abstract unix sockets), which is why it was not switched app-wide here.
- Found by this live check, fixed in the same change: the jlinked runtime lacked `jdk.security.auth`, so every dbus-java connection failed in the
  shrunk build with `NoClassDefFoundError: com.sun.security.auth.module.UnixSystem` (tray, and the portal D-Bus calls of screen sharing).
  `jdk.security.auth` is now in the `modules(...)` list of `desktop/app/build.gradle.kts`.
- Verified live against a real StatusNotifierWatcher on a private session bus (dbus-java watcher, `gdbus` as the host side): the packaged
  shrunk build registers `org.kde.StatusNotifierItem-<pid>-1`; `GetAll` of the item, `GetLayout`/`GetGroupProperties`/`Event` of
  dbusmenu and `Activate` answer correctly and a state change bumps the menu revision. Not verified: a real panel (Plasma, XFCE, waybar,
  GNOME extension), macOS `NSStatusItem` (compiled only), the Windows AWT tray (compiled only).

## Conclusion and caveats

- JVM tuning cut idle RSS by 66 MB and active RSS by 90 MB. The active target is met with margin.
- (Historical, before PUKLIC-137) Idle (184 MB vs 150 MB) was not met. The remainder is class metadata and symbols of the Compose, Ktor and Logback
  stacks; further reduction needs structural work (fewer eager-loaded libraries, trimming Logback, ProGuard/R8 shrinking of the app
  image), not flags. Tracked as follow-up work in PUKLIC-128.
- Cold start was first measured only under load (5.8 to 8.5 s, not a valid verdict). The quiet-machine re-measurement
  (PUKLIC-138, below) shows about 3.6 s, so the 2 s target was not met; PUKLIC-145 (above) brings it to about 1.5 s with an AppCDS archive (`.deb`, and the AppImage from its second start on) and 2.8 s without one (AppImage first start).
- The mock has no TLS, no CDN (avatars and icons are `null`) and a warm OS page cache; a real account pulls more data.
- Not verified: macOS, Windows, real GPU rendering, real Discord traffic.
