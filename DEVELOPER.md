# AttendanceSync — Developer Guide

**Who this is for:** developers who change, build, and package the app.

Support install/run (schools): **[README.md](README.md)**.

School deliverables are **bundled JRE only** (`jpackage`). There is no plain JAR package for schools.

---

## 1. Repository layout

```text
biometric/
├── build.sh                 # ./build.sh [windows|linux|both] — jpackage bundled builds
├── README.md                # Support guide
├── DEVELOPER.md             # This file
├── .gitignore
├── scripts/                 # Dev helpers only — never packaged into school builds
│   ├── insert-sample-data.sh
│   └── SampleDataTool.java
├── config/
│   └── application.properties   # Template copied into app-image config/
└── src/main/java/com/attendance/sync/
    ├── AttendanceSync.java              # Sync engine
    ├── ConfigManager.java               # App home + config/logs paths
    ├── DatabaseConfig.java / SchemaConfig.java / AppConfig.java / ApiConfig.java / SchoolConfig.java
    ├── Constants.java / ManualSyncResult.java / SyncServerUrls.java
    ├── db/DbEngine.java
    ├── db/DatabaseConnectionFactory.java
    └── gui/
        ├── AttendanceSyncLauncher.java  # Main-Class (jpackage)
        ├── SetupWizard.java
        ├── AttendanceSyncGUI.java
        ├── ColumnPicker.java / CalendarDatePicker.java / AppIcon.java
        └── theme/AppTheme.java / Branding.java

build/                       # Generated (mostly gitignored)
├── deps/                    # Downloaded libs (build machine only)
├── classes/ / fat-stage/ / jpackage-input/
└── dist/                    # SCHOOL DELIVERABLES (allowed in git)
    ├── linux/AttendanceSync/            # Linux app-image + config/logs
    ├── AttendanceSync-linux.tar.gz
    ├── windows/                         # On Windows host: full app-image
    │                                    # On Linux host: build kit (package.bat)
    ├── AttendanceSync-windows-build-kit.zip  # From Linux: finish with package.bat on Windows
    └── AttendanceSync-windows.zip            # Full school zip (after packaging on Windows)
```

---

## 2. Runtime flow

```text
jpackage launcher (AttendanceSync / AttendanceSync.exe)
        → AttendanceSyncLauncher
             → SetupWizard if needed
             → AttendanceSyncGUI
                  → Start Service → AttendanceSync sync loop
```

`ConfigManager.appHome()` resolves the install folder (jpackage root or folder containing the JAR) so `config/` and `logs/` sit beside the app, not under `lib/app/`.

---

## 2b. Sample punch data (dev only)

Not part of `./build.sh` / jpackage. Uses JDBC drivers under `build/deps/` and compiles into `build/scripts-out/`.

```bash
./scripts/insert-sample-data.sh preview   # show latest rows only
./scripts/insert-sample-data.sh update    # reset IsSync=0 on existing sample machine/card rows
./scripts/insert-sample-data.sh insert    # insert new sample rows, then preview (default)
./scripts/insert-sample-data.sh clear     # delete ALL rows from the punch table (type YES)
./scripts/insert-sample-data.sh preview build/dist/linux/AttendanceSync/config/application.properties
```

Requires JDK on the build machine and a reachable database matching that config.

---

## 3. Build (bundled JRE only)

### Prerequisites

| Build | Host | Needs |
|-------|------|--------|
| Linux package | **Linux** | JDK 17+ (`jpackage`), **binutils** (`objcopy`) |
| Windows package | **Windows** | JDK 17+ (`jpackage`) |

`jpackage` **cannot cross-compile**. A Linux machine cannot produce a Windows `.exe` app-image.

Install binutils on Ubuntu: `sudo apt-get install -y binutils`

### Commands

```bash
./build.sh linux      # Linux → dist/linux/ + AttendanceSync-linux.tar.gz
./build.sh windows    # On Windows → full zip; on Linux → dist/windows/ build kit
./build.sh            # On Linux: linux package + windows build kit
```

**Windows from Linux:** `./build.sh windows` (or `both`) writes `build/dist/windows/` and `AttendanceSync-windows-build-kit.zip` (fat JAR + `package.bat`). On a Windows PC with JDK 17, unzip and run `package.bat` to produce `AttendanceSync-windows.zip` for schools.

### What the script does

1. Downloads compile deps into `build/deps/` (not for schools).
2. Compiles Java 17 sources and copies `src/main/resources` (branding).
3. Builds an internal fat JAR as **jpackage input only**.
4. Runs **`jpackage --type app-image`** on the matching OS (bundles a JRE).
5. Copies `config/` + `logs/` onto the app-image root.
6. Archives to `AttendanceSync-linux.tar.gz` / `AttendanceSync-windows.zip` (Windows zip after packaging on Windows).

**Schools never get a plain `.bat` + system-Java package.**

### What to give support

- Windows schools: `build/dist/AttendanceSync-windows.zip` (or `windows/AttendanceSync/`)
- Linux schools: `build/dist/AttendanceSync-linux.tar.gz` (or `linux/AttendanceSync/`)

---

## 4. Source change map

| Goal | Edit |
|------|------|
| Theme | `gui/theme/AppTheme.java` |
| Wizard | `gui/SetupWizard.java` |
| Main UI | `gui/AttendanceSyncGUI.java` |
| Sync / API | `AttendanceSync.java` |
| SQL mapping | `SchemaConfig.java` |
| DB engines | `db/DbEngine.java`, `DatabaseConnectionFactory.java`, `build.sh` deps |
| Config paths / defaults | `ConfigManager.java`, `config/application.properties` |
| Entry / CLI forwards | `AttendanceSyncLauncher.java` |

After changes: rebuild with `./build.sh linux` (or `windows` on Windows) and smoke-test the app-image launcher.

---

## 5. Local run / test

```bash
./build.sh linux
# run the bundled app (no system Java required for the app-image itself)
./build/dist/linux/AttendanceSync/bin/AttendanceSync
```

Diagnostics (optional; uses bundled runtime’s java if you invoke engine via `-cp` from the image layout, or JDK on the build machine):

```bash
# from repo during development, after compile — prefer testing the app-image above
```

Force Setup Wizard again: in the **install folder** set `config/application.properties` → `setup.completed=false` and remove `config/.setup-complete`.

---

## 6. Design constraints

- **Java 17** + **jpackage bundled JRE** for all school installs.
- Do not ship plain JAR packages that require system Java.
- Do not install DB servers from the app.
- Multi-engine DB + schema mapping via wizard/properties.
- Support docs only in `README.md`; developer docs only in `DEVELOPER.md`.
