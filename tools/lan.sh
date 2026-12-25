#!/bin/sh
# Test builds on the home network, past GitHub: builds "Torrento Drive Test" (a separate app beside the released one)
# and serves it from this computer. The app finds the next build there by itself, as it finds releases on GitHub.
#
#   tools/lan.sh          build the next test version and serve it
#   tools/lan.sh serve    only serve the last one (after a restart of the computer, for example)
#
# This computer's address is built into the app: PORT and HOST can be set to override it.
set -eu
cd "$(dirname "$0")/.."
PORT=${PORT:-8123}
HOST=${HOST:-$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || hostname -I | cut -d' ' -f1)}
url="http://$HOST:$PORT"
mkdir -p dist/lan

if [ "${1:-}" != serve ]; then
    build=$(($(cat dist/build 2>/dev/null || echo 0) + 1))
    tools/engine.sh
    ./gradlew -q testDebugUnitTest assembleLocal -PlocalBuild="$build" -PlocalUpdates="$url"
    version="$(sed -n 's/.*versionName = "\(.*\)"/\1/p' app/build.gradle.kts).$build"
    cp app/build/outputs/apk/local/app-local.apk dist/lan/torrento-drive-test.apk
    # the description last: a TV must not see a version whose file isn't there yet
    printf '{"version":"%s","apk":"torrento-drive-test.apk"}\n' "$version" > dist/lan/latest.json
    printf '<!doctype html><meta charset="utf-8"><title>Torrento Drive Test</title><h1><a href="torrento-drive-test.apk">Torrento Drive Test %s</a></h1>\n' "$version" > dist/lan/index.html
    echo "$build" > dist/build
    echo "Torrento Drive Test $version"
fi

if curl -sf -o /dev/null "http://127.0.0.1:$PORT/latest.json"; then
    echo "Already served: $url"
else
    nohup python3 -m http.server "$PORT" --directory dist/lan > dist/server.log 2>&1 &
    echo "$!" > dist/server.pid
    echo "Serving $url (to stop: kill $(cat dist/server.pid))"
fi
