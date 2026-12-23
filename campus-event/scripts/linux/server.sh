#!/bin/sh
# 在目前的視窗啟動對外開放的伺服器。參數：資料夾、連接埠（預設是這裡的 data 和 8443）。
# 活動時間以台灣時間計算，不受主機所在時區影響。
cd "$(dirname "$0")" || exit 1
[ $# -gt 0 ] || set -- data
exec java -Duser.timezone=Asia/Taipei -Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dstdout.encoding=UTF-8 \
    -Dsun.stderr.encoding=UTF-8 -Dstderr.encoding=UTF-8 \
    -cp app/campus-event.jar:app/gson.jar campus.server.ServerMain "$@" --public
