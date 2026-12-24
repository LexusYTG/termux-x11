#!/data/data/com.termux/files/usr/bin/bash
# Compila e instala Termux:X11 desde Termux. Uso: ./build.sh
# Otra arquitectura: ABI=x86_64 ./build.sh
set -euo pipefail
cd "$(dirname "$0")"

ABI="${ABI:-arm64-v8a}"
APK=lorie-app/build/outputs/apk/default/release/termux-x11-default-release.apk

for c in git cmake ninja gradle adb; do
    command -v "$c" >/dev/null || { echo "Falta: $c"; exit 1; }
done

[ -f lorie/src/main/cpp/xserver/meson.build ] || git submodule update --init --recursive

# Usar el CMake de Termux
v=$(cmake --version | awk 'NR==1{print $3}')
sed -i "s/cmake\.version \"[^\"]*\"/cmake.version \"$v\"/" lorie/build.gradle
grep -qs '^cmake.dir=' local.properties || echo "cmake.dir=$PREFIX" >> local.properties

# Compilar una sola arquitectura
sed -i '/ndk\.abiFilters/d' lorie/build.gradle
sed -i "/externalNativeBuild\.cmake\.arguments/a\\        ndk.abiFilters \"$ABI\"" lorie/build.gradle

gradle :lorie-app:assembleDefaultRelease

if adb get-state >/dev/null 2>&1; then
    adb install -r "$APK"
else
    echo "Sin ADB conectado. APK en: $PWD/$APK"
fi
