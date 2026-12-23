#!/usr/bin/env bash
# 產生 Windows 免安裝版 dist/campus-event-windows.zip（內含 Java 執行環境）。
# 在 Linux 執行；需要 mvn、zip，以及主版本相同的兩份 JDK 17：
#   JAVA_HOME         本機使用的 JDK
#   WINDOWS_JDK_HOME  解壓縮後的 Windows x64 JDK（只用到裡面的 jmods）
#   VC_RUNTIME_DIR    放有 vcruntime140.dll、vcruntime140_1.dll、msvcp140.dll 的資料夾（選填）
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?}" "${WINDOWS_JDK_HOME:?}"

out=dist/campus-event
rm -rf dist
mkdir -p "$out/app/lib"

mvn -B -ntp -q package -DskipTests
cp target/campus-event.jar "$out/app/"
jsoup=$(sed -n 's:.*<jsoup.version>\(.*\)</jsoup.version>.*:\1:p' pom.xml)
gson=$(sed -n 's:.*<gson.version>\(.*\)</gson.version>.*:\1:p' pom.xml)
for library in "org.jsoup:jsoup:$jsoup" "com.google.code.gson:gson:$gson"; do
    mvn -B -ntp -q org.apache.maven.plugins:maven-dependency-plugin:3.11.0:copy \
        -Dartifact="$library" -Dmdep.stripVersion=true -DoutputDirectory="$PWD/$out/app"
done

version=$(sed -n 's:.*<javafx.version>\(.*\)</javafx.version>.*:\1:p' pom.xml)
for module in base graphics controls fxml; do
    mvn -B -ntp -q org.apache.maven.plugins:maven-dependency-plugin:3.11.0:copy \
        -Dartifact="org.openjfx:javafx-$module:$version:jar:win" -DoutputDirectory="$PWD/$out/app/lib"
done

"$JAVA_HOME/bin/jlink" --module-path "$WINDOWS_JDK_HOME/jmods" \
    --add-modules java.base,java.desktop,java.logging,java.net.http,java.scripting,java.xml,jdk.crypto.ec,jdk.httpserver,jdk.unsupported,jdk.charsets,jdk.localedata \
    --include-locales=en,zh-TW --strip-debug --no-header-files --no-man-pages --compress=2 \
    --output "$out/runtime"
if [ -n "${VC_RUNTIME_DIR:-}" ]; then
    cp "$VC_RUNTIME_DIR"/{vcruntime140,vcruntime140_1,msvcp140}.dll "$out/runtime/bin/"
fi

for file in scripts/windows/*.bat; do
    sed 's/\r*$/\r/' "$file" > "$out/$(basename "$file")" # cmd 需要 CRLF 換行
done
git archive HEAD data | tar -x -C "$out" # 只放入庫的範例資料，不帶入本機測試時的變更
mkdir -p "$out/docs"
cp README.md "$out/"
cp docs/對外開放.md "$out/docs/"
(cd dist && zip -qr campus-event-windows.zip campus-event)
ls -lh dist/campus-event-windows.zip
