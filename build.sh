#!/bin/bash
# =================================================================
# AttendanceSync build — Bundled JRE only (jpackage)
# Usage:
#   ./build.sh              # Linux + Windows (Windows only if host is Windows)
#   ./build.sh both
#   ./build.sh windows      # Must run on Windows with JDK 17+
#   ./build.sh linux        # Must run on Linux with JDK 17+ and binutils
# =================================================================
set -euo pipefail

TARGET="${1:-both}"
TARGET="$(echo "$TARGET" | tr '[:upper:]' '[:lower:]')"
OS_NAME="$(uname -s 2>/dev/null || echo unknown)"

case "$TARGET" in
  ""|both|windows|linux) ;;
  -h|--help|help)
    echo "Usage: ./build.sh [windows|linux|both]"
    echo ""
    echo "Builds school packages WITH bundled JRE (jpackage)."
    echo "Schools do NOT need Java installed."
    echo ""
    echo "  linux    — full Linux package (must run on Linux; needs JDK 17+ and binutils)"
    echo "  windows  — full Windows package when run on Windows (JDK 17+)."
    echo "             On Linux: stages dist/windows/ build kit to finish on a Windows PC."
    echo "  both     — Linux package on Linux, Windows package on Windows"
    echo "             (jpackage cannot cross-compile between OS)"
    exit 0
    ;;
  *)
    echo "Unknown target: $TARGET"
    echo "Usage: ./build.sh [windows|linux|both]"
    exit 1
    ;;
esac

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD_DIR="$PROJECT_DIR/build"
DEPS_DIR="$BUILD_DIR/deps"
CLASSES_DIR="$BUILD_DIR/classes"
DIST_DIR="$BUILD_DIR/dist"
JPACKAGE_INPUT="$BUILD_DIR/jpackage-input"

echo "==> AttendanceSync build (bundled JRE / jpackage)"
echo "    Target : $TARGET"
echo "    Host OS: $OS_NAME"
echo "    Project: $PROJECT_DIR"

if ! command -v jpackage >/dev/null 2>&1; then
  echo "ERROR: jpackage not found. Install JDK 17+ and ensure jpackage is on PATH."
  exit 1
fi

# Keep other OS artifacts in dist/ — only refresh compile/jpackage inputs here
rm -rf "$CLASSES_DIR" "$JPACKAGE_INPUT" "$BUILD_DIR/fat-stage" "$BUILD_DIR/stage"
mkdir -p "$DEPS_DIR" "$CLASSES_DIR" "$DIST_DIR" "$JPACKAGE_INPUT"

download() {
  local url="$1"
  local out="$2"
  if [ ! -f "$out" ]; then
    echo "    Downloading $(basename "$out")..."
    if command -v wget >/dev/null 2>&1; then
      wget -q -O "$out" "$url"
    else
      curl -fsSL -o "$out" "$url"
    fi
  fi
}

echo "==> Dependencies (build machine only — bundled into the app)"
download "https://repo1.maven.org/maven2/com/formdev/flatlaf/3.5.4/flatlaf-3.5.4.jar" \
  "$DEPS_DIR/flatlaf-3.5.4.jar"
download "https://repo1.maven.org/maven2/com/googlecode/json-simple/json-simple/1.1.1/json-simple-1.1.1.jar" \
  "$DEPS_DIR/json-simple-1.1.1.jar"
download "https://repo1.maven.org/maven2/com/microsoft/sqlserver/mssql-jdbc/12.8.1.jre11/mssql-jdbc-12.8.1.jre11.jar" \
  "$DEPS_DIR/mssql-jdbc-12.8.1.jre11.jar"
download "https://repo1.maven.org/maven2/com/mysql/mysql-connector-j/9.1.0/mysql-connector-j-9.1.0.jar" \
  "$DEPS_DIR/mysql-connector-j-9.1.0.jar"
download "https://repo1.maven.org/maven2/org/postgresql/postgresql/42.7.4/postgresql-42.7.4.jar" \
  "$DEPS_DIR/postgresql-42.7.4.jar"

echo "==> Compile (Java 17)"
find "$PROJECT_DIR/src/main/java" -name "*.java" > "$BUILD_DIR/sources.txt"
javac --release 17 -cp "$DEPS_DIR/*" -d "$CLASSES_DIR" @"$BUILD_DIR/sources.txt"

echo "==> Copy resources (branding, etc.)"
if [ -d "$PROJECT_DIR/src/main/resources" ]; then
  cp -r "$PROJECT_DIR/src/main/resources/." "$CLASSES_DIR/"
fi

echo "==> Fat JAR (jpackage input — not a school deliverable)"
FAT_STAGE="$BUILD_DIR/fat-stage"
rm -rf "$FAT_STAGE"
mkdir -p "$FAT_STAGE"
(
  cd "$FAT_STAGE"
  for j in "$DEPS_DIR"/*.jar; do
    jar xf "$j"
  done
  cp -r "$CLASSES_DIR"/* .
  rm -rf META-INF/*.SF META-INF/*.RSA META-INF/*.DSA 2>/dev/null || true
)
cat > "$BUILD_DIR/MANIFEST.MF" << EOF
Main-Class: com.attendance.sync.gui.AttendanceSyncLauncher
Implementation-Title: AttendanceSync
Implementation-Version: 2.0
EOF
jar cfm "$JPACKAGE_INPUT/AttendanceSync.jar" "$BUILD_DIR/MANIFEST.MF" -C "$FAT_STAGE" .

# After jpackage, place writable config/logs on the app-image root
finalize_app_image() {
  local app_root="$1"
  mkdir -p "$app_root/config" "$app_root/logs"
  if [ -f "$PROJECT_DIR/config/application.properties" ]; then
    cp "$PROJECT_DIR/config/application.properties" "$app_root/config/"
  fi
}

build_linux_bundled() {
  echo "==> Linux bundled package (jpackage)"
  if [[ "$OS_NAME" != Linux* ]]; then
    echo "ERROR: Linux bundled builds must be run on Linux (current OS: $OS_NAME)."
    return 1
  fi
  if ! command -v objcopy >/dev/null 2>&1; then
    echo "ERROR: objcopy not found (required by jpackage/jlink)."
    echo "       Install binutils, e.g.: sudo apt-get install -y binutils"
    return 1
  fi

  local dest_parent="$DIST_DIR/linux"
  rm -rf "$dest_parent"
  mkdir -p "$dest_parent"

  jpackage \
    --type app-image \
    --name AttendanceSync \
    --app-version 2.0 \
    --input "$JPACKAGE_INPUT" \
    --main-jar AttendanceSync.jar \
    --main-class com.attendance.sync.gui.AttendanceSyncLauncher \
    --dest "$dest_parent" \
    --java-options "-Xms256m" \
    --java-options "-Xmx512m"

  finalize_app_image "$dest_parent/AttendanceSync"

  (
    cd "$dest_parent"
    tar -czf "$DIST_DIR/AttendanceSync-linux.tar.gz" AttendanceSync
  )
  echo "    -> $dest_parent/AttendanceSync/"
  echo "    -> $DIST_DIR/AttendanceSync-linux.tar.gz"
}

# Stage a kit so Linux/mac hosts still produce dist/windows/ (finish on Windows).
stage_windows_build_kit() {
  local dest_parent="$DIST_DIR/windows"
  rm -rf "$dest_parent"
  mkdir -p "$dest_parent/jpackage-input"
  cp "$JPACKAGE_INPUT/AttendanceSync.jar" "$dest_parent/jpackage-input/"

  cat > "$dest_parent/package.bat" << 'EOF'
@echo off
REM Finish Windows school package on a Windows PC with JDK 17+ (jpackage on PATH).
setlocal
cd /d "%~dp0"

where jpackage >nul 2>&1
if errorlevel 1 (
  echo ERROR: jpackage not found. Install JDK 17+ and add it to PATH.
  exit /b 1
)

if exist AttendanceSync rmdir /s /q AttendanceSync

jpackage --type app-image --name AttendanceSync --app-version 2.0 ^
  --input jpackage-input --main-jar AttendanceSync.jar ^
  --main-class com.attendance.sync.gui.AttendanceSyncLauncher ^
  --dest . --java-options "-Xms256m" --java-options "-Xmx512m"
if errorlevel 1 exit /b 1

if not exist AttendanceSync\config mkdir AttendanceSync\config
if not exist AttendanceSync\logs mkdir AttendanceSync\logs
if exist config\application.properties copy /Y config\application.properties AttendanceSync\config\ >nul

powershell -NoProfile -Command "Compress-Archive -Path AttendanceSync -DestinationPath AttendanceSync-windows.zip -Force"
echo.
echo Done:
echo   %cd%\AttendanceSync\
echo   %cd%\AttendanceSync-windows.zip
echo Copy that zip/folder to school PCs. Java is bundled — schools do not install Java.
endlocal
EOF

  mkdir -p "$dest_parent/config"
  if [ -f "$PROJECT_DIR/config/application.properties" ]; then
    cp "$PROJECT_DIR/config/application.properties" "$dest_parent/config/"
  fi

  cat > "$dest_parent/README.txt" << EOF
AttendanceSync — Windows package kit
====================================

jpackage cannot build a Windows app from Linux/macOS.
This folder is ready to finish on a Windows PC with JDK 17+.

1. Copy this entire "windows" folder to a Windows machine.
2. Install JDK 17+ and ensure "jpackage" works in Command Prompt.
3. Double-click package.bat (or run it from cmd).
4. Deliver AttendanceSync-windows.zip (or the AttendanceSync folder) to schools.

Schools do NOT need Java installed after packaging.
EOF

  (
    cd "$DIST_DIR"
    if command -v zip >/dev/null 2>&1; then
      zip -qr "$DIST_DIR/AttendanceSync-windows-build-kit.zip" windows
      echo "    -> $DIST_DIR/AttendanceSync-windows-build-kit.zip"
    else
      tar -czf "$DIST_DIR/AttendanceSync-windows-build-kit.tar.gz" windows
      echo "    -> $DIST_DIR/AttendanceSync-windows-build-kit.tar.gz"
    fi
  )
  echo "    -> $dest_parent/  (run package.bat on Windows to finish)"
}

build_windows_bundled() {
  echo "==> Windows bundled package (jpackage)"
  case "$OS_NAME" in
    MINGW*|MSYS*|CYGWIN*|Windows_NT)
      ;;
    *)
      if [[ "$OS_NAME" == Linux* ]] || [[ "$OS_NAME" == Darwin* ]]; then
        echo "NOTE: Full Windows app-image requires Windows + JDK 17."
        echo "      Staging dist/windows/ build kit for finishing on a Windows PC..."
        stage_windows_build_kit
        return 0
      fi
      ;;
  esac

  local dest_parent="$DIST_DIR/windows"
  rm -rf "$dest_parent"
  mkdir -p "$dest_parent"

  jpackage \
    --type app-image \
    --name AttendanceSync \
    --app-version 2.0 \
    --input "$JPACKAGE_INPUT" \
    --main-jar AttendanceSync.jar \
    --main-class com.attendance.sync.gui.AttendanceSyncLauncher \
    --dest "$dest_parent" \
    --java-options "-Xms256m" \
    --java-options "-Xmx512m"

  finalize_app_image "$dest_parent/AttendanceSync"

  (
    cd "$dest_parent"
    if command -v zip >/dev/null 2>&1; then
      zip -qr "$DIST_DIR/AttendanceSync-windows.zip" AttendanceSync
    else
      tar -czf "$DIST_DIR/AttendanceSync-windows.tar.gz" AttendanceSync
    fi
  )
  echo "    -> $dest_parent/AttendanceSync/"
  ls "$DIST_DIR"/AttendanceSync-windows.* 2>/dev/null || true
}

FAILED=0

case "$TARGET" in
  windows)
    build_windows_bundled || FAILED=1
    ;;
  linux)
    build_linux_bundled || FAILED=1
    ;;
  both|"")
    if [[ "$OS_NAME" == Linux* ]]; then
      build_linux_bundled || FAILED=1
      echo ""
      echo "==> Also staging Windows build kit (finish with package.bat on Windows)"
      stage_windows_build_kit || FAILED=1
    elif [[ "$OS_NAME" == Darwin* ]]; then
      echo "==> Full app-image not built on macOS (use Linux or Windows hosts)"
      stage_windows_build_kit || FAILED=1
      echo "    For Linux school package, run ./build.sh linux on a Linux PC."
    else
      build_windows_bundled || FAILED=1
      echo ""
      echo "==> Linux skipped on this host"
      echo "    Run ./build.sh linux on a Linux PC with JDK 17 + binutils to produce AttendanceSync-linux.tar.gz"
    fi
    ;;
esac

echo ""
if [ "$FAILED" -ne 0 ]; then
  echo "==> Build finished with errors"
  exit 1
fi
echo "==> Done (bundled JRE packages only — copy dist archives/folders to schools)"
echo "Artifacts under: $DIST_DIR"
find "$DIST_DIR" -maxdepth 2 \( -type f -o -type d \) 2>/dev/null | sed 's|^|  |' || true
