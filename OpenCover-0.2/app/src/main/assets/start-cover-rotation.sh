#!/system/bin/sh
if pidof oc_cover_rotate >/dev/null; then
    echo 'OpenCover rotation service is already running.'
    exit 0
fi
package=dev.opencover.globalrotation
apk=$(pm path --user 0 "$package" | sed -n '1s/^package://p')
uid=$(pm list packages --user 0 -U "$package" | sed -n 's/^package:dev\.opencover\.globalrotation uid:\([0-9][0-9]*\)$/\1/p')
if [ ! -r "$apk" ] || [ -z "$uid" ]; then
    echo 'Install OpenCover in the owner profile first.' >&2
    exit 1
fi
CLASSPATH="$apk" nohup app_process /system/bin --nice-name=oc_cover_rotate dev.opencover.phone.RotationServer "$uid" </dev/null >/dev/null 2>&1 &
rotation_pid=$!
sleep 1
if kill -0 "$rotation_pid" 2>/dev/null; then
    echo 'OpenCover rotation service started.'
else
    echo 'The rotation service exited. Install the current OpenCover APK and try again.' >&2
    exit 1
fi
