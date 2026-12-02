#!/bin/sh
# Safe installer: installs PedroTv but never disables the existing launcher.
# Usage: sh install.sh <adb-serial-or-ip> ["pkg1,pkg2,pkg3,pkg4"]
set -e
cd "$(dirname "$0")"

TARGET="$1"; APPS="$2"
[ -n "$TARGET" ] || { echo "Usage: sh install.sh <TV> [\"app1,app2,...\"]" >&2; exit 1; }
command -v adb >/dev/null 2>&1 || { echo "adb não encontrado." >&2; exit 1; }

case "$TARGET" in
  *.*.*.*:*) TV=$TARGET ;;
  *.*.*.*)   TV=$TARGET:5555 ;;
  *)         TV=$TARGET ;;
esac
case "$TV" in *:*) adb connect "$TV" >/dev/null || true ;; esac
DEVICE_STATE=$(adb -s "$TV" get-state 2>/dev/null | tr -d '\r' || true)
[ "$DEVICE_STATE" = device ] || {
  echo "TV indisponível ou não autorizada no ADB: $TV" >&2; exit 1; }

APK=out/pedrotv-home.apk
[ -f "$APK" ] || { echo "Compile primeiro com: sh build.sh" >&2; exit 1; }

# Some TV firmwares temporarily remove third-party accessibility services during an APK update.
# Preserve PedroKeyService only when the user had already enabled it; never opt the user in here.
PEDRO_KEY_SERVICE="br.com.pedroflix.home/br.com.pedroflix.home.PedroKeyService"
ACCESSIBILITY_BEFORE=$(adb -s "$TV" shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r')
RESTORE_PEDRO_KEY_SERVICE=0
case ":$ACCESSIBILITY_BEFORE:" in
  *":$PEDRO_KEY_SERVICE:"*) RESTORE_PEDRO_KEY_SERVICE=1 ;;
esac

echo "Instalando PedroTv sem trocar o launcher atual..."
adb -s "$TV" install -r "$APK"

if [ "$RESTORE_PEDRO_KEY_SERVICE" = 1 ]; then
  adb -s "$TV" shell settings put secure enabled_accessibility_services "$ACCESSIBILITY_BEFORE"
  adb -s "$TV" shell settings put secure accessibility_enabled 1
  echo "PedroKeyService permaneceu habilitado conforme a preferência anterior do usuário."
fi

if [ -n "$APPS" ]; then
  adb -s "$TV" shell am start -n br.com.pedroflix.home/.MainActivity --es apps "\"$APPS\"" >/dev/null
else
  adb -s "$TV" shell am start -n br.com.pedroflix.home/.MainActivity >/dev/null
fi

echo "PedroTv instalado para validação. O HOME atual não foi desativado."
echo "Após testar, a ativação deve ser feita explicitamente e registrada no relatório de mudanças."
