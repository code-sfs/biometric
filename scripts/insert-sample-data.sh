#!/bin/bash
# Dev-only sample punch helper (NOT packaged into school builds).
#
# Usage:
#   ./scripts/insert-sample-data.sh preview
#   ./scripts/insert-sample-data.sh update
#   ./scripts/insert-sample-data.sh insert
#   ./scripts/insert-sample-data.sh clear
#   ./scripts/insert-sample-data.sh preview /path/to/application.properties
#   ./scripts/insert-sample-data.sh help
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEPS_DIR="$PROJECT_DIR/build/deps"
OUT_DIR="$PROJECT_DIR/build/scripts-out"

mkdir -p "$DEPS_DIR" "$OUT_DIR"

download() {
  local url="$1"
  local out="$2"
  if [ ! -f "$out" ]; then
    echo "Downloading $(basename "$out")..."
    if command -v wget >/dev/null 2>&1; then
      wget -q -O "$out" "$url"
    else
      curl -fsSL -o "$out" "$url"
    fi
  fi
}

echo "==> Sample data tool (developer only — not part of app package)"
download "https://repo1.maven.org/maven2/com/microsoft/sqlserver/mssql-jdbc/12.8.1.jre11/mssql-jdbc-12.8.1.jre11.jar" \
  "$DEPS_DIR/mssql-jdbc-12.8.1.jre11.jar"
download "https://repo1.maven.org/maven2/com/mysql/mysql-connector-j/9.1.0/mysql-connector-j-9.1.0.jar" \
  "$DEPS_DIR/mysql-connector-j-9.1.0.jar"
download "https://repo1.maven.org/maven2/org/postgresql/postgresql/42.7.4/postgresql-42.7.4.jar" \
  "$DEPS_DIR/postgresql-42.7.4.jar"

if ! command -v javac >/dev/null 2>&1 || ! command -v java >/dev/null 2>&1; then
  echo "ERROR: JDK (javac/java) is required to run this developer script."
  exit 1
fi

CP="$DEPS_DIR/*"
echo "==> Compiling scripts/SampleDataTool.java"
javac --release 17 -cp "$CP" -d "$OUT_DIR" "$PROJECT_DIR/scripts/SampleDataTool.java"

echo "==> Running SampleDataTool $*"
cd "$PROJECT_DIR"
java -cp "$OUT_DIR:$CP" SampleDataTool "$@"
