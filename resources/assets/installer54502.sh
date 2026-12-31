# Arguments from InstallerSettings: Android user, operation. No preference names from callers.
set -eu
PATH=/system/bin
[ "$(id -u)" = 0 ] || exit 1
echo HP_ACCESS
user=$1
op=$2
pkg=com.miui.packageinstaller
case "$user" in ''|*[!0-9]*) exit 2;; esac
cd "/data/user/$user/$pkg/shared_prefs"
echo HP_PREFS
file=common.xml
valid() {
    [ -f "$file" ] && [ ! -L "$file" ] && [ ! -e "$file.bak" ]
}
valid || exit 3

# Navigation and readback only. Do not write the installer preferences.
verification() {
    awk -F '"' '
        BEGIN { v="true" }
        /^<map>$/ { maps++ }
        /^<\/map>$/ { ends++ }
        /name="secure_verify_enable"/ {
            if ($0 !~ /^[ \t]*<boolean name="secure_verify_enable" value="(true|false)" *\/>$/) exit 3
            v=$4; nv++
        }
        END {
            if (maps!=1 || ends!=1 || nv>1) exit 3
            print v
        }' "$1"
}

case "$op" in
    READ) ;;
    VERIFY)
        # The system page owns all confirmation and authentication.
        verify=$(verification "$file")
        am start --user "$user" -n "$pkg/com.miui.packageInstaller.ui.secure.SecurityModeVerifyActivity" \
            --ez secure_mode_verification "$verify" >/dev/null
        ;;
    *) exit 2 ;;
esac
valid || exit 3
verify=$(verification "$file")
guard=$(settings --user "$user" get secure miui_safe_mode) || guard=null
case "$guard" in 0|1) ;; *) guard=null;; esac
echo "HP $verify $guard"
