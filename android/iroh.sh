# Sourced by both JVM tests and the APK build. Compile the official UniFFI
# sources to Java 8 bytecode; never ship the JVM jar's desktop native binaries.
iroh="$root/build/p2p/maven"
mkdir -p "$iroh"
(
  cd "$iroh"
  compiler=''
  while read -r hash location; do
    f=$(basename "$location")
    if ! test -f "$f";then
      curl --proto '=https' --proto-redir '=https' -fsSL --max-time 180 "https://repo.maven.apache.org/maven2/$location" -o "$f.tmp"
      echo "$hash  $f.tmp" | sha256sum --quiet -c -
      mv "$f.tmp" "$f"
    fi
    echo "$hash  $f" | sha256sum --quiet -c -
    case "$f" in
      *sources.jar) unzip -p "$f" computer/iroh/iroh_ffi.kt > iroh_ffi.kt;;
      kotlin-stdlib-2.0.21.jar) ;;
      *.aar) unzip -p "$f" classes.jar > "$(basename "$f" .aar)-android.jar"
        for abi in arm64-v8a armeabi-v7a x86_64 x86;do
          unzip -oq "$f" "jni/$abi/*.so"
        done;;
      *.jar) compiler="$compiler:$iroh/$f";;
    esac
  done < "$root/android/iroh.lock"
  stamp=$(sha256sum "$root"/android/{IrohTransport.kt,iroh.sh,iroh.lock}|sha256sum|cut -d' ' -f1)
  if ! test -f transport.jar || ! test -f transport.sha || ! grep -qx "$stamp" transport.sha;then
    java -cp "$(echo "$compiler"|cut -c2-)" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
      -no-stdlib -no-reflect -jvm-target 1.8 -language-version 2.0 -opt-in=kotlin.ExperimentalUnsignedTypes \
      -cp "kotlin-stdlib-2.0.21.jar:kotlinx-coroutines-core-jvm-1.9.0.jar:jna-5.17.0.jar" \
      -d carrier.tmp.jar iroh_ffi.kt "$root/android/IrohTransport.kt"
    mv carrier.tmp.jar transport.jar
    echo "$stamp" >transport.sha
  fi
)
bindings=(transport.jar kotlin-stdlib-2.0.21.jar kotlinx-coroutines-core-jvm-1.9.0.jar)
if [[ "$1" = apk ]];then
  bindings+=(jna-5.17.0-android.jar kotlinx-coroutines-android-1.9.0.jar)
  cp android/Iroh-MIT.txt "$stage/assets/"
  echo 'Iroh 2.0.0 (MIT), JNA 5.17.0, Kotlin runtime 2.0.21 and kotlinx.coroutines 1.9.0 (Apache 2.0, included).' >> "$stage/assets/THIRD-PARTY.txt"
  for abi in arm64-v8a armeabi-v7a x86_64 x86; do
    mkdir -p "$stage/lib/$abi"
    cp "$iroh/jni/$abi"/{libiroh_ffi,libjnidispatch}.so "$stage/lib/$abi/"
  done
else
  bindings+=(jna-5.17.0.jar)
fi
for f in "${bindings[@]}";do
  libraries+=("$iroh/$f")
  classpath="$classpath:$iroh/$f"
done
