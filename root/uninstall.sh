#!/system/bin/sh
# MotoTripSync - uninstall the root half (daemon, boot hook, state). The LSPosed module app
# is removed separately like any other app.
DIR=/data/adb/tripsync
if [ -f "$DIR/daemon.pid" ]; then
  kill "$(cat "$DIR/daemon.pid")" 2>/dev/null
fi
rm -f /data/adb/service.d/tripsync.sh
rm -rf "$DIR"
echo "MotoTripSync root part removed"
