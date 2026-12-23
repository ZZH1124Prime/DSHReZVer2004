# All libraries are pinned to upstream Maven Central release digests.
components="$out/components"
mkdir -p "$components"
classpath=""
libraries=()
while read -r sha location; do
    f="$components/$(basename "$location")"
    if [[ "$location" == com/google/code/gson/gson/* && -n "${GSON_JAR:-}" ]]; then
        # Existing offline builds may explicitly supply the locked jar.
        f="$GSON_JAR"
    elif ! test -f "$f"; then
        curl --proto '=https' --proto-redir '=https' -fsSL --max-time 90 "https://repo.maven.apache.org/maven2/$location" -o "$f.tmp"
        printf '%s  %s\n' "$sha" "$f.tmp" | sha256sum --quiet -c -
        mv "$f.tmp" "$f"
    fi
    printf '%s  %s\n' "$sha" "$f" | sha256sum --quiet -c -
    if [[ "$f" = *.aar ]];then
        unzip -p "$f" classes.jar >"${f%.aar}.jar"
        f="${f%.aar}.jar"
    fi
    classpath="${classpath:+$classpath:}$f"
    libraries+=("$f")
done < android/components.lock
