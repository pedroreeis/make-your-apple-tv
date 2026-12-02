#!/bin/sh
# Restaura o Google TV Home sem remover a PedroTv.
# Usage: sh undo.sh <adb-serial-or-ip>
set -e
[ -n "$1" ] || { echo "Usage: sh undo.sh <TV>" >&2; exit 1; }
case "$1" in
  *.*.*.*:*) TV=$1 ;;
  *.*.*.*)   TV=$1:5555 ;;
  *)         TV=$1 ;;
esac
case "$TV" in *:*) adb connect "$TV" >/dev/null || true ;; esac

# Remove apenas a ponte de Ajustes PedroTv e preserva outros serviços de Acessibilidade.
enabled=$(adb -s "$TV" shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r')
if [ -n "$enabled" ] && [ "$enabled" != "null" ]; then
  remaining=$(printf '%s\n' "$enabled" | tr ':' '\n' |
    grep -Ev '^br\.com\.pedroflix\.home/(br\.com\.pedroflix\.home)?\.PedroKeyService$' |
    paste -sd ':' -)
  if [ -n "$remaining" ]; then
    adb -s "$TV" shell settings put secure enabled_accessibility_services "$remaining"
  else
    adb -s "$TV" shell settings delete secure enabled_accessibility_services >/dev/null
    adb -s "$TV" shell settings put secure accessibility_enabled 0
  fi
fi

# Ordem segura: restaurar o HOME de recuperação e o launcher original antes de defini-lo como HOME.
adb -s "$TV" shell pm enable --user 0 com.google.android.tungsten.setupwraith >/dev/null 2>&1 || true
adb -s "$TV" shell pm enable --user 0 com.google.android.apps.tv.launcherx >/dev/null 2>&1 || true
adb -s "$TV" shell cmd role add-role-holder --user 0 android.app.role.HOME com.google.android.apps.tv.launcherx >/dev/null 2>&1 || true
adb -s "$TV" shell cmd package set-home-activity --user 0 com.google.android.apps.tv.launcherx/.home.HomeActivity >/dev/null 2>&1 || true
adb -s "$TV" shell input keyevent KEYCODE_HOME
echo "Google TV Home restaurado; PedroTv continua instalada."
