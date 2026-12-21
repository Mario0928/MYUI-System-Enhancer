#!/system/bin/sh
DIR=/data/adb/tripsync
umask 077
export CLASSPATH="$DIR/tripsync-engine.jar"
[ -f "$DIR/tripsync-engine.jar" ] || { echo "Engine missing"; exit 1; }
[ -n "$(pidof com.motorola.cn.smartservice)" ] || { echo "请先打开 AI 出行"; exit 1; }
capture_tickets() {
    if dumpsys activity activities | grep 'topResumedActivity' | grep -q 'com.MobileTicket/'; then
        rm -f "$DIR/tickets-ui.xml"
        tmp=/data/local/tmp/tripsync-ui-shell.xml
        su 2000 -c "umask 077; uiautomator dump $tmp >/dev/null 2>&1; chmod 600 $tmp" >/dev/null 2>&1
        if [ -s "$tmp" ]; then cp "$tmp" "$DIR/tickets-ui.xml"; chmod 600 "$DIR/tickets-ui.xml"; fi
        rm -f "$tmp"
    fi
}

capture_tickets
if ! app_process /system/bin --nice-name=tripsync-export com.xiaodi.tripsync.Exporter export "$DIR/payload.manual" >/dev/null 2>"$DIR/export-manual.log"; then
    rm -f "$DIR/tickets-ui.xml"; echo "行程读取失败"; exit 1
fi
rm -f "$DIR/tickets-ui.xml"
chmod 600 "$DIR/payload.manual"
am broadcast --user 0 -p com.motorola.cn.smartservice -a com.xiaodi.tripsync.PUSH --es payload "$(cat "$DIR/payload.manual")"
echo "已请求 AI 出行处理；最终结果以 AI 出行为准。"
