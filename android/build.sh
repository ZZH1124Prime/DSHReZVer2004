#!/bin/bash
set +x
source "$(dirname "$0")/paths.sh"
mode="${1:---release}"
case "$mode" in
  --unsigned) ;;
  --release|--upgrade-check|--check-signing)
    source android/signing.sh
    if test "$mode" = --check-signing; then exit 0; fi ;;
  *) echo 'Use --release, --upgrade-check, --check-signing or --unsigned' >&2; exit 2;;
esac
stage="$(mktemp -d "$out/phone.XXXXXX")"
mkdir -p "$stage"/{assets,res/drawable-nodpi,classes,dex}
cp -a android/res/. "$stage/res/"
cp src/brand/main-sidebar.png "$stage/res/drawable-nodpi/skull.png"
cp src/brand/welcome-desktop.png "$stage/res/drawable-nodpi/welcome.png"
if test "$mode" = --unsigned && ! test -s android/artwork/SHA256SUMS; then
    cp src/brand/main-sidebar.png "$stage/res/drawable-nodpi/stone.png"
else
    test -s android/artwork/SHA256SUMS || { echo '缺少已确认的 Android 图标，未签发安装包。' >&2;exit 1; }
    (cd android/artwork && sha256sum --quiet -c SHA256SUMS)
    cp android/artwork/launcher.png "$stage/res/drawable-nodpi/stone.png"
    cp android/artwork/NOTICE.md "$stage/assets/ANDROID-ICON.md"
fi
java -Djava.awt.headless=true android/LauncherDensities.java "$stage/res/drawable-nodpi/stone.png" "$stage/res"
cp android/artwork/NOTICE-B2.md "$stage/assets/ANDROID-B2.md"
cp LICENSE NOTICE "$stage/assets/"
cp src/brand/SOURCE.md "$stage/assets/ARTWORK.md"
cp /usr/share/common-licenses/Apache-2.0 "$stage/assets/Gson-Apache-2.0.txt"
printf '%s\n' 'DSHReZVer2004 Android client, unofficial.' 'Google Gson 2.10.1, copyright Google Inc., Apache License 2.0.' > "$stage/assets/THIRD-PARTY.txt"
source android/components.sh
source android/iroh.sh apk
source android/resources-markdown.sh
read -r code version < <(python3 -I android/resources.py "$stage" "$mode")
if test "$mode" != --unsigned; then
    read -r previous <"$sign/last-version"
    [[ $previous =~ ^[1-9][0-9]*$ ]] || exit 1
    if test "$code" -le "$previous"; then echo "versionCode must exceed $previous" >&2; exit 1; fi
    if test "$mode" = --upgrade-check; then
        dest="$out/compatibility"
        test "$((previous + 1))" = "$code"
    else dest="$out/release";fi
    apk="DSHReZVer2004-Android-$version.apk"
    test ! -e "$dest/$apk"
fi
aapt2 compile --dir "$stage/res" -o "$stage/resources.zip"
aapt2 link -o "$stage/reference.apk" -I "$platform" --manifest "$stage/AndroidManifest.xml" \
    -A "$stage/assets" --extra-packages io.noties.markwon:io.noties.markwon.ext.tables:ru.noties.jlatexmath.android --java "$stage/generated" "$stage/resources.zip"
javac --release 8 -encoding UTF-8 -cp "$platform:$classpath" -d "$stage/classes" "$src"/*.java android/IrohAndroid.java \
    $(find "$stage/generated" -name R.java -print) "$stage/Palette.java"
jar cf "$stage/phone.jar" -C "$stage/classes" .
d8 --release --min-api 26 --lib "$platform" --output "$stage/dex" "$stage/phone.jar" "${libraries[@]}"
(cd "$stage/dex" && unzip -q "$components/slf4j-nop-2.0.13.jar" 'META-INF/services/*' && jar uf "$stage/reference.apk" classes*.dex META-INF/services)
(cd "$stage" && jar uf reference.apk lib)
zipalign -P 16 -f 4 "$stage/reference.apk" "$stage/unsigned.apk"
if test "$mode" = --unsigned; then
    aapt dump badging "$stage/unsigned.apk" | sed -n '1p'
    echo 'Unsigned native UI compilation only.'
    exit 0
fi
apksigner sign --ks "$sign/release.p12" --ks-pass "file:$sign/store.pass" --ks-key-alias "$alias_name" \
    --v4-signing-enabled false --out "$stage/$apk" "$stage/unsigned.apk"
python3 -I android/verify-release.py "$stage/$apk" | tee "$stage/identity.json"
mkdir -p "$dest"
printf '%d\n' "$code" >"$sign/last-version.next"
mv "$sign/last-version.next" "$sign/last-version"
cp "$stage/identity.json" "$dest/$apk.json"
cp "$stage/$apk" "$dest/"
(cd "$dest" && sha256sum "$apk" >"$apk.sha256" && sha256sum -c "$apk.sha256")
