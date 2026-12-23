#!/system/bin/sh
PATH=/system/bin:/system/xbin
export PATH

fail() { echo "COLOROS_SCOPE_ERROR $1 $2"; exit 12; }
[ "$(id -u)" = 0 ] || fail all ROOT_DENIED
case "$request_deadline:$target_user" in
    *[!0-9:]*|:*|*:) fail all FAILED ;;
esac
check_deadline() {
    now=$(date +%s) || fail "$1" FAILED
    [ "$now" -lt "$request_deadline" ] || fail "$1" TIMEOUT
}
verified_pid() {
    candidate=$(pidof "$1") || return 1
    case "$candidate" in ''|*[!0-9]*) return 1 ;; esac
    [ "$candidate" -gt 1 ] || return 1
    name=$(tr -d '\000' < "/proc/$candidate/cmdline" 2>/dev/null) || return 1
    [ "$name" = "$1" ] || return 1
    echo "$candidate"
}
case "$operation" in
    STANDARD) targets="launcher systemui phone settings" ;;
    ALL) targets="engine launcher systemui phone settings" ;;
    SYSTEM_UI) targets="systemui" ;;
    LAUNCHER) targets="launcher" ;;
    NAVIGATION) targets="launcher systemui" ;;
    PHONE) targets="phone" ;;
    AOD) targets="engine systemui" ;;
    SETTINGS) targets="settings" ;;
    REBOOT)
        check_deadline reboot
        reply=$(svc power reboot 2>&1) || fail reboot FAILED
        [ -z "$reply" ] || fail reboot FAILED
        echo "COLOROS_SCOPE_OK reboot 0 0"
        echo COLOROS_SCOPES_DONE
        exit 0 ;;
    *) fail all FAILED ;;
esac
optional_pid() {
    pid=$(verified_pid "$1") && { echo "$pid"; return; }
    [ -z "$(pidof "$1")" ] || return 1
    echo 0
}
for target in $targets; do
    case "$target" in
        launcher) old_launcher=$(verified_pid com.android.launcher) || fail launcher TARGET_UNAVAILABLE ;;
        systemui) old_systemui=$(verified_pid com.android.systemui) || fail systemui TARGET_UNAVAILABLE ;;
        phone) old_phone=$(verified_pid com.android.phone) || fail phone TARGET_UNAVAILABLE ;;
        settings) old_settings=$(optional_pid com.android.settings) || fail settings TARGET_UNAVAILABLE ;;
        engine) old_engine=$(optional_pid com.heytap.colorfulengine) || fail engine TARGET_UNAVAILABLE ;;
    esac
done
restart_persistent() {
    scope=$1; package=$2; old_pid=$3
    check_deadline "$scope"
    current=$(verified_pid "$package") || fail "$scope" TARGET_UNAVAILABLE
    [ "$current" = "$old_pid" ] || fail "$scope" TARGET_UNAVAILABLE
    # Let Android recreate the process through its system service bindings.
    kill -TERM "$old_pid" || fail "$scope" FAILED
    attempt=0
    while [ "$attempt" -lt 20 ]; do
        sleep 0.5
        next=$(verified_pid "$package")
        if [ -n "$next" ] && [ "$next" != "$old_pid" ]; then
            echo "COLOROS_SCOPE_OK $scope $old_pid $next"
            return
        fi
        attempt=$((attempt+1))
    done
    fail "$scope" TIMEOUT
}
stop_optional() {
    scope=$1; package=$2; old_pid=$3
    check_deadline "$scope"
    current=$(optional_pid "$package") || fail "$scope" TARGET_UNAVAILABLE
    [ "$current" = "$old_pid" ] || fail "$scope" TARGET_UNAVAILABLE
    [ "$old_pid" != 0 ] || return 0
    kill -TERM "$old_pid" || fail "$scope" FAILED
    attempt=0
    while [ -e "/proc/$old_pid" ] && [ "$attempt" -lt 20 ]; do
        sleep 0.1; attempt=$((attempt+1))
    done
    [ ! -e "/proc/$old_pid" ] || fail "$scope" TIMEOUT
}
restart_settings() {
    stop_optional settings com.android.settings "$old_settings"
    check_deadline settings
    am start --user "$target_user" -W -a android.settings.SETTINGS -p com.android.settings >/dev/null 2>&1 || fail settings FAILED
    attempt=0
    while [ "$attempt" -lt 20 ]; do
        next=$(verified_pid com.android.settings)
        if [ -n "$next" ] && [ "$next" != "$old_settings" ]; then
            echo "COLOROS_SCOPE_OK settings $old_settings $next"
            return
        fi
        sleep 0.5; attempt=$((attempt+1))
    done
    fail settings TIMEOUT
}
for target in $targets; do
    case "$target" in
        launcher) restart_persistent launcher com.android.launcher "$old_launcher" ;;
        systemui) restart_persistent systemui com.android.systemui "$old_systemui" ;;
        phone) restart_persistent phone com.android.phone "$old_phone" ;;
        settings) restart_settings ;;
        engine)
            stop_optional engine com.heytap.colorfulengine "$old_engine"
            echo "COLOROS_SCOPE_OK engine $old_engine 0" ;;
    esac
done
echo COLOROS_SCOPES_DONE
