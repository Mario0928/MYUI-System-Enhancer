#!/system/bin/sh
DIR=/data/adb/tripsync
umask 077
export CLASSPATH="$DIR/tripsync-engine.jar"
[ -f "$DIR/tripsync-engine.jar" ] || exit 1
old=$(cat "$DIR/daemon.pid" 2>/dev/null)
if [ -n "$old" ] && [ "$old" != "$$" ] && kill -0 "$old" 2>/dev/null; then exit 0; fi
echo $$ > "$DIR/daemon.pid"
while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 5; done

BL_PATH="/sys/class/backlight/panel0-backlight/brightness"
is_screen_on() {
    if [ -r "$BL_PATH" ]; then
        read -r bl < "$BL_PATH" 2>/dev/null
        [ -n "$bl" ] && [ "$bl" -gt 0 ] 2>/dev/null
        return $?
    fi
    dumpsys power 2>/dev/null | grep -q 'mWakefulness=Awake'
}

is_12306_foreground() {
    pidof com.MobileTicket >/dev/null 2>&1 || return 1
    dumpsys activity activities 2>/dev/null | grep 'topResumedActivity' | grep -q 'com.MobileTicket/'
}

capture_tickets() {
    if is_12306_foreground; then
        rm -f "$DIR/tickets-ui.xml"
        tmp=/data/local/tmp/tripsync-ui-shell.xml
        su 2000 -c "umask 077; uiautomator dump $tmp >/dev/null 2>&1; chmod 600 $tmp" >/dev/null 2>&1
        if [ -s "$tmp" ]; then cp "$tmp" "$DIR/tickets-ui.xml"; chmod 600 "$DIR/tickets-ui.xml"; fi
        rm -f "$tmp"
    fi
}

last_sig=""
last_pid=""
last_push=0
while true; do
    # Pause all polling and exports while screen is off (CLOCK_MONOTONIC sleep does not wake CPU from deep sleep)
    if ! is_screen_on; then
        sleep 5
        continue
    fi

    capture_tickets
    sig=""
    for f in /data/user/0/com.MobileTicket/files/mmkv/homeData /data/user/0/com.umetrip.android.msky.app/files/mmkv/com.umetrip.android.msky.app_multi /data/user/0/com.umetrip.android.msky.app/files/mmkv/com.umetrip.android.msky.app_weex; do
        sig="$sig$(stat -c '%Y %s' "$f" 2>/dev/null)"
    done
    now=$(date +%s)
    app_pid=$(pidof com.motorola.cn.smartservice)
    if [ -n "$app_pid" ] && { [ -s "$DIR/tickets-ui.xml" ] || [ "$sig" != "$last_sig" ] || [ "$app_pid" != "$last_pid" ] || [ $((now-last_push)) -ge 300 ]; }; then
        if app_process /system/bin --nice-name=tripsync-export com.xiaodi.tripsync.Exporter export "$DIR/payload.new" >/dev/null 2>"$DIR/export.log"; then
            chmod 600 "$DIR/payload.new"
            mv -f "$DIR/payload.new" "$DIR/payload.json"
            am broadcast --user 0 -p com.motorola.cn.smartservice -a com.xiaodi.tripsync.PUSH --es payload "$(cat "$DIR/payload.json")" >/dev/null 2>&1
            last_sig="$sig"
            last_pid="$app_pid"
            last_push="$now"
        fi
    fi
    rm -f "$DIR/tickets-ui.xml"

    waited=0
    while [ "$waited" -lt 60 ]; do
        sleep 4
        waited=$((waited+4))
        if ! is_screen_on; then break; fi
        if is_12306_foreground; then break; fi
    done
done
