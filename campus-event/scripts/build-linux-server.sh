#!/usr/bin/env bash
# 產生雲端主機用的 target/campus-event-server.tar.gz。不含 Java，也不含測試帳號。需要 JDK 17 以上。
set -euo pipefail
cd "$(dirname "$0")/.."

out=target/server/campus-event-server
rm -rf target/server
mkdir -p "$out/app"
mvn -B -ntp -q package -DskipTests
cp target/campus-event.jar "$out/app/"
gson=$(sed -n 's:.*<gson.version>\(.*\)</gson.version>.*:\1:p' pom.xml)
mvn -B -ntp -q org.apache.maven.plugins:maven-dependency-plugin:3.11.0:copy \
    -Dartifact="com.google.code.gson:gson:$gson" -Dmdep.stripVersion=true -DoutputDirectory="$PWD/$out/app"
cp scripts/linux/* "$out/"
cp docs/對外開放.md "$out/README.md"
tar -C target/server --owner=0 --group=0 -czf target/campus-event-server.tar.gz campus-event-server
ls -lh target/campus-event-server.tar.gz
