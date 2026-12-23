# Source from a script inside android/. No SDK changes, online resolution or superuser required.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
root="$PWD"
jdk="${JAVA_HOME:-$HOME/.local/opt/zulu17.70.201-ca-jdk17.0.21.1-linux_x64}"
sdk="${ANDROID_HOME:-$HOME/.local/opt/android-sdk-dshrez}"
tools="$sdk/build-tools/35.0.0"
platform="$sdk/platforms/android-35/android.jar"
out="$root/build/android"
src="$root/android/src/io/github/dshrezver2004/phone"
export JAVA_HOME="$jdk" PATH="$jdk/bin:$tools:$PATH"
python3 -I scripts/upstream.py
test -f "$platform" && test -x "$tools/d8"
mkdir -p "$out"
