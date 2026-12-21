#!/system/bin/sh
# MotoTripSync - boot hook. KernelSU / Magisk run everything in /data/adb/service.d at boot.
( sh /data/adb/tripsync/start-daemon.sh >/dev/null 2>&1 & )
