#!/bin/bash
# Builds build/LaunchpadMiniDJ.bwextension with the JDK (21 or newer) and the API that comes with Bitwig.
# Usage: ./build.sh [test] [install]      BITWIG_JAR=/path/to/bitwig.jar if Bitwig is somewhere else
set -euo pipefail
cd "$(dirname "$0")"

find_api() {
  local jar
  for jar in "${BITWIG_JAR:-}" /opt/bitwig-studio/bin/bitwig.jar \
    "/Applications/Bitwig Studio.app/Contents/app/bitwig.jar" \
    "/c/Program Files/Bitwig Studio/bin/bitwig.jar"; do
    [ -n "$jar" ] && [ -f "$jar" ] && { echo "$jar"; return; }
  done
  echo "bitwig.jar not found: set BITWIG_JAR" >&2
  return 1
}

API=$(find_api)
SEP=":"
case "$(uname -s)" in MINGW*|MSYS*) SEP=";" ;; esac
rm -rf build
mkdir -p build/classes
javac --release 21 -Xlint:-options -cp "$API" -d build/classes $(find src/main/java -name '*.java')
cp -r src/main/resources/. build/classes/
jar --create --file build/LaunchpadMiniDJ.bwextension -C build/classes .
echo "Built build/LaunchpadMiniDJ.bwextension"

for action in "$@"; do
  case "$action" in
    test)
      mkdir -p build/test
      javac --release 21 -Xlint:-options -cp "$API${SEP}build/classes" -d build/test $(find src/test/java -name '*.java')
      java -cp "build/test${SEP}build/classes${SEP}$API" com.cyrilgendarme.launchpadmini.Tests
      ;;
    install)
      target="${BITWIG_EXTENSIONS:-$HOME/Bitwig Studio/Extensions}"
      [ -d "$HOME/Documents/Bitwig Studio/Extensions" ] && target="$HOME/Documents/Bitwig Studio/Extensions"
      # Two steps while Bitwig runs. A new file first: the running controller still reads classes from the old
      # one, and crashes if that one is overwritten. Then the same bytes again in place: Bitwig restarts the
      # controller when a file is written, not when it is replaced.
      cp build/LaunchpadMiniDJ.bwextension "$target/.LaunchpadMiniDJ.new"
      mv "$target/.LaunchpadMiniDJ.new" "$target/LaunchpadMiniDJ.bwextension"
      sleep 6 # Bitwig has to notice the new file first
      cat build/LaunchpadMiniDJ.bwextension > "$target/LaunchpadMiniDJ.bwextension"
      echo "Installed in $target"
      ;;
    *) echo "Unknown action: $action" >&2; exit 1 ;;
  esac
done
