#!/bin/sh
# Builds out/pedrotv-home.apk. Needs Java 17 and Android SDK 35 (target remains API 34).
#   macOS:  brew install openjdk@17 && brew install --cask android-commandlinetools
#           sdkmanager "platforms;android-34" "build-tools;34.0.0"
# Use a different app list with: APPS=my-apps.txt sh build.sh
set -e
cd "$(dirname "$0")"

[ -n "$JAVA_HOME" ] || for j in /opt/homebrew/opt/openjdk@17 /usr/local/opt/openjdk@17 /usr/lib/jvm/java-17-openjdk-amd64; do [ -d "$j" ] && JAVA_HOME=$j && break; done
[ -n "$JAVA_HOME" ] && export PATH="$JAVA_HOME/bin:$PATH"
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
[ -n "$SDK" ] || for d in /opt/homebrew/share/android-commandlinetools "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do [ -d "$d" ] && SDK=$d && break; done
BT=${ANDROID_BUILD_TOOLS:-$SDK/build-tools/35.0.0}; JAR=${ANDROID_PLATFORM_JAR:-$SDK/platforms/android-35/android.jar}
[ -f "$JAR" ] && [ -d "$BT" ] || { echo "Android SDK not found. Set ANDROID_HOME and install platforms;android-35 and build-tools;35.0.0." >&2; exit 1; }
BOOT_CP="$JAR:$BT/core-lambda-stubs.jar"
AAPT2="$BT/aapt2"; D8="$BT/d8"; ZIPALIGN="$BT/zipalign"; APKSIGNER="$BT/apksigner"
case "$(uname -s 2>/dev/null || true)" in
  MINGW*|MSYS*|CYGWIN*)
    BOOT_CP="$(cygpath -w "$JAR");$(cygpath -w "$BT/core-lambda-stubs.jar")"
    AAPT2="$BT/aapt2.exe"; D8="$BT/d8.bat"; ZIPALIGN="$BT/zipalign.exe"; APKSIGNER="$BT/apksigner.bat" ;;
esac

rm -rf out; mkdir -p out/classes out/dex out/gen/br/com/pedroflix/home

# Turn the app list into Apps.java.
{
  echo "package br.com.pedroflix.home;"
  echo "final class Apps { static final String[] LIST = {"
  grep -v '^[[:space:]]*#' "${APPS:-apps.txt}" | tr -d ' \t\r' | grep -v '^$' | sed 's/.*/    "&",/'
  echo "}; }"
} > out/gen/br/com/pedroflix/home/Apps.java

"$AAPT2" compile --dir res -o out/compiled-res.zip
"$AAPT2" link -o out/base.apk -I "$JAR" --manifest AndroidManifest.xml --java out/gen \
  --min-sdk-version 21 --target-sdk-version 34 out/compiled-res.zip
javac -encoding UTF-8 -nowarn -Xlint:-options -source 1.8 -target 1.8 -bootclasspath "$BOOT_CP" \
  -d out/classes $(find src out/gen -name "*.java")
"$D8" --min-api 21 --release --lib "$JAR" --output out/dex $(find out/classes -name '*.class')
cp out/base.apk out/unsigned.apk; (cd out/dex && jar uf ../unsigned.apk classes.dex)
"$ZIPALIGN" -f 4 out/unsigned.apk out/aligned.apk

# A signing key is made on first build. Keep key.jks: updates must be signed with the same key.
# (Releases are signed with their own key: set KEYSTORE and KEYSTORE_PASS.)
KS=${KEYSTORE:-key.jks}; PASS=${KEYSTORE_PASS:-tvhome123}
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -storepass "$PASS" -keypass "$PASS" -alias tvhome \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=tvhome" >/dev/null 2>&1
"$APKSIGNER" sign --ks "$KS" --ks-pass "pass:$PASS" --out out/pedrotv-home.apk out/aligned.apk
echo "Built out/pedrotv-home.apk"
