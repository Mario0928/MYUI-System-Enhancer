#!/system/bin/sh
# MotoTripSync - start the daemon detached. Called at boot by /data/adb/service.d/tripsync.sh
# and right after installation. Returns immediately.
DIR=/data/adb/tripsync

# Wait for credential-encrypted storage (user 0 unlocked) so the app caches are readable.
n=0
until [ -d /data/user/0/com.MobileTicket ] || [ "$n" -ge 120 ]; do
  sleep 5
  n=$((n + 1))
done

setsid nohup sh "$DIR/tripsyncd.sh" </dev/null >/dev/null 2>&1 &
