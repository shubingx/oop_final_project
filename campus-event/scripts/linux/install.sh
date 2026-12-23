#!/bin/sh
# 在 Ubuntu 或 Debian 的雲端主機安裝伺服器，開機時自動啟動。再執行一次就是更新，資料會保留。
set -eu
cd "$(dirname "$0")"
if [ "$(id -u)" -ne 0 ]; then
    echo "請用 sudo 執行：sudo ./install.sh" >&2
    exit 1
fi

java_version() {
    java -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -n 1
}
version=$(java_version)
if [ "${version:-0}" -lt 17 ]; then
    echo "安裝 Java……"
    apt-get update -q
    apt-get install -y -q default-jre-headless
    version=$(java_version)
    if [ "${version:-0}" -lt 17 ]; then
        echo "這台主機的 Java 太舊，需要 17 以上。請改用 Ubuntu 24.04、Debian 12 或更新的版本。" >&2
        exit 1
    fi
fi

id campus-event >/dev/null 2>&1 || useradd --system --no-create-home --shell /usr/sbin/nologin campus-event
systemctl stop campus-event 2>/dev/null || true
install -d /opt/campus-event/app
install -m 644 app/*.jar /opt/campus-event/app/
install -m 755 server.sh manage-accounts.sh /opt/campus-event/
install -m 644 campus-event.service /etc/systemd/system/
systemctl daemon-reload
systemctl enable campus-event
since=$(date '+%Y-%m-%d %H:%M:%S')
systemctl start campus-event

tries=0
until journalctl -u campus-event --since "$since" -o cat | grep -q "Ctrl+C"; do
    tries=$((tries + 1))
    if [ "$tries" -ge 60 ] || ! systemctl is-active --quiet campus-event; then
        echo "伺服器沒有啟動，紀錄如下：" >&2
        journalctl -u campus-event --since "$since" -o cat >&2
        exit 1
    fi
    sleep 1
done
journalctl -u campus-event --since "$since" -o cat | sed '/Ctrl+C/d;/^Started/d'
cat <<'TEXT'
安裝完成，開機時會自動啟動。接下來：
  1. 在主機商的防火牆開放 TCP 8443。主機有開 ufw 的話，再執行：sudo ufw allow 8443/tcp
  2. 建立主辦者帳號：sudo /opt/campus-event/manage-accounts.sh
  3. 把主機的公開 IP 和上面的識別碼交給使用者
TEXT
