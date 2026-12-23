# Package the native Android AAR resources/IDs together with their corresponding classes.
for module in core-4.6.2 ext-tables-4.6.2 jlatexmath-android-0.2.0;do
    unzip -p "$components/$module.aar" res/values/values.xml >"$stage/res/values/${module//[.-]/_}.xml"
done
unzip -qo "$components/jlatexmath-android-0.2.0.aar" 'assets/*' -d "$stage"
cp android/licenses/*.txt "$stage/assets/"
cp /usr/share/common-licenses/GPL-2 "$stage/assets/GPL-2.txt"
unzip -p "$components/commonmark-0.13.0.jar" META-INF/LICENSE.txt >"$stage/assets/CommonMark.txt"
unzip -p "$components/slf4j-api-2.0.13.jar" META-INF/LICENSE.txt >"$stage/assets/SLF4J.txt"
cat >>"$stage/assets/THIRD-PARTY.txt" <<'TXT'
Markwon 4.6.2, Apache License 2.0. CommonMark Java 0.13.0 (BSD).
Java-WebSocket 1.6.0 and SLF4J 2.0.13 (MIT).
JLaTeXMath Android 0.2.0 (GPL-2.0 or later with linking exception), unmodified.
Matching sources: https://repo.maven.apache.org/maven2/ru/noties/jlatexmath-android/0.2.0/jlatexmath-android-0.2.0-sources.jar
TXT
