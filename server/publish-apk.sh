#!/usr/bin/env bash
# Puts one release APK and a small download page in the web folder that nginx serves.
# Use: server/publish-apk.sh 0.1.1
set -euo pipefail
VER=${1:?version, for example 0.1.1}
HERE=$(cd "$(dirname "$0")/.." && pwd)
APK="$HERE/releases/timetravel-drivers-$VER.apk"
WEB=${WEB_DIR:-/var/www/timetravel}
[ -f "$APK" ] || { echo "Missing $APK" >&2; exit 1; }
SUM=$(sha256sum "$APK" | cut -d' ' -f1)
mkdir -p "$WEB"
install -m 644 "$APK" "$WEB/timetravel-drivers-$VER.apk"
install -m 644 "$APK" "$WEB/app.apk.new" && mv "$WEB/app.apk.new" "$WEB/app.apk"
cat > "$WEB/index.html" <<HTML
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Time Travel for Drivers</title>
<style>
  body { margin: 0; background: #000; color: #e6e6e6; font: 17px/1.5 ui-monospace, Menlo, Consolas, monospace; }
  main { max-width: 34rem; margin: 0 auto; padding: 3rem 1.25rem; }
  h1 { color: #ffb300; font-size: 1.5rem; margin: 0 0 .5rem; }
  p { color: #a0a0a0; }
  a.get { display: block; margin: 2rem 0 1rem; padding: 1rem; text-align: center; background: #ffb300; color: #000; font-weight: bold; text-decoration: none; border-radius: 10px; }
  a { color: #ffb300; }
  code { color: #707070; font-size: .75rem; word-break: break-all; }
</style>
</head>
<body>
<main>
  <h1>Time Travel for Drivers</h1>
  <p>See how much time a different speed gives you on the trip you drive now. An Android companion to Waze.</p>
  <a class="get" href="/app.apk">Download version $VER for Android</a>
  <p>Open the file on your phone and allow the installation.</p>
  <p>SHA-256<br><code>$SUM</code></p>
  <p><a href="https://github.com/alexnegru/timetravelfordrivers">Source code on GitHub</a></p>
</main>
</body>
</html>
HTML
echo "Published $VER to $WEB"
