#!/bin/sh
# Starts Brawler Maker. Needs Java 17 or newer.
here=$(cd "$(dirname "$0")" && pwd)
java=${JAVA_HOME:+$JAVA_HOME/bin/}java
if ! command -v "$java" >/dev/null 2>&1; then
    echo "Brawler Maker needs Java 17 or newer. On Ubuntu, Debian or Mint: sudo apt install default-jre" >&2
    exit 1
fi
major=$("$java" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -n 1)
if [ "${major:-0}" -lt 17 ]; then
    echo "Brawler Maker needs Java 17 or newer, and this is Java ${major:-unknown}." >&2
    exit 1
fi
exec "$java" -Xmx1g -Dbrawlermaker.version=@version@ -cp "$here/lib/*" com.angelfirela.brawlermaker.desktop.MainKt "$@"
