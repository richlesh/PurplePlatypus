#!/usr/bin/env bash
# Runs the PurplePlatypus command-line exporter from a source build.
#
#   scripts/purpleplatypus-export.sh -i input.md -o output.html --self-contained
#
# Uses the jar built by "mvn package" (app/target/PurplePlatypus-*.jar), or the jar
# named by $PURPLEPLATYPUS_JAR. Java 21 or later is taken from $JAVA_HOME, else PATH.
# Installed copies of PurplePlatypus include a "purpleplatypus-export" launcher that
# needs neither this script nor a separate Java.
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

jar="${PURPLEPLATYPUS_JAR:-}"
if [ -z "$jar" ]; then
  for f in "$script_dir"/../app/target/PurplePlatypus-*.jar; do
    case "$f" in *-sources.jar|*-javadoc.jar|*/original-*) continue ;; esac
    [ -f "$f" ] && jar="$f" && break
  done
fi
if [ -z "$jar" ] || [ ! -f "$jar" ]; then
  echo "purpleplatypus-export: PurplePlatypus jar not found; run 'mvn package' first or set PURPLEPLATYPUS_JAR" >&2
  exit 1
fi

if [ -n "${JAVA_HOME:-}" ]; then
  java="$JAVA_HOME/bin/java"
else
  java="$(command -v java || true)"
fi
if [ -z "$java" ] || [ ! -x "$java" ]; then
  echo "purpleplatypus-export: java not found; install Java 21 or later or set JAVA_HOME" >&2
  exit 1
fi

# Newer JDKs warn about JavaFX's native-library loading (24+) and its use of
# sun.misc.Unsafe (24+); allow both. The Unsafe option only exists from JDK 23.
major="$("$java" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)"
extra=(--enable-native-access=ALL-UNNAMED)
if [ "${major:-0}" -ge 23 ]; then
  extra+=(--sun-misc-unsafe-memory-access=allow)
fi

# GTK's accessibility bridge prints a warning when no accessibility bus is running
export NO_AT_BRIDGE=1

exec "$java" "${extra[@]}" \
  -Dapple.awt.UIElement=true \
  --add-opens java.base/java.lang=ALL-UNNAMED \
  --add-opens java.base/java.util=ALL-UNNAMED \
  -cp "$jar" com.glowingcat.ExportCli "$@"
