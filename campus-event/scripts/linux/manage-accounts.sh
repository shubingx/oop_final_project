#!/bin/sh
# 新增帳號或重設密碼。用 install.sh 安裝的伺服器會先暫停，完成後自動恢復。
cd "$(dirname "$0")" || exit 1
tool="java -Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Duser.timezone=Asia/Taipei \
-cp app/campus-event.jar:app/gson.jar campus.AccountTool"
export LC_ALL=C.UTF-8
if [ "$PWD" != /opt/campus-event ]; then
    exec $tool "${1:-data}"
fi
if [ "$(id -u)" -ne 0 ]; then
    echo "請用 sudo 執行：sudo $PWD/manage-accounts.sh" >&2
    exit 1
fi
# inactive 是管理者自己停掉的，不要替他開；failed 通常是因為公開密碼，改好就能啟動。
if [ "$(systemctl is-active campus-event)" != inactive ]; then
    trap 'systemctl start campus-event' EXIT
    trap 'exit 130' INT TERM
    systemctl stop campus-event
fi
runuser -u campus-event -- $tool /var/lib/campus-event
