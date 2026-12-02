#!/bin/sh
# Restaura somente os quatro apps desativados com autorização em 2026-10-19.
# Usage: sh restore-disabled-apps.sh <adb-serial-or-ip:porta>
set -e
[ -n "$1" ] || { echo "Usage: sh restore-disabled-apps.sh <TV>" >&2; exit 1; }
TV=$1
case "$TV" in *:*) adb connect "$TV" >/dev/null || true ;; esac

for package in \
  com.google.android.apps.tv.dreamx \
  com.google.android.play.games \
  com.google.android.youtube.tvmusic \
  com.nathnetwork.xciptv
do
  adb -s "$TV" shell pm enable --user 0 "$package"
done

echo "Modo ambiente, Play Games, YouTube Music e XCIPTV restaurados para o usuário 0."
