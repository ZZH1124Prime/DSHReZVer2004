#!/bin/bash
source "$(dirname "$0")/paths.sh"
source android/components.sh
source android/iroh.sh jvm
classes="$(mktemp -d "$out/test.XXXXXX")"
trap 'rm -rf -- "$classes"' EXIT
javac --release 8 -encoding UTF-8 -cp "$classpath" -d "$classes" "$src/Host.java" "$src/Follow.java" "$src/Transcript.java" "$src/Takeover.java" "$src"/{P2p,Parts,Pages,Transport,Nearby,ConnectionInfo,Duplex,RelaySocket,EyeActions,Blue,BlueStore,ModelBook,RemoteModels,HistorySource,Segments,PortableConfig,DeviceSpace,MenuStack}.java android/tests/{Smoke,P2pCheck,LinkCheck,BlueSmoke,SpaceSmoke,FleetCheck,BackupCheck,NavigationCheck}.java
if [[ "${1:-}" == --p2p ]];then
    if [[ ! -s build/p2p/iroh-ffi/target/ci/libiroh_ffi.so ]];then bash scripts/iroh.sh --jvm;fi
    QA_P2P=1 timeout 100 /usr/bin/python3 -I -u android/tests/controlled.py "$classes:$classpath"
    exit 0
fi
if [[ "${1:-}" == --multi ]];then
    limit=480
    if [[ -n "${QA_PACE:-}" ]];then limit=7950;fi
    QA_MULTI=1 timeout "$limit" /usr/bin/python3 -I -u android/tests/controlled.py
    exit 0
fi
if [[ "${1:-}" == --recovery ]];then
    # Isolated Host only. The packaged Electron process stays offscreen.
    ulimit -c 0
    QA_GUI_CRASH=1 timeout 140 /usr/bin/python3 -I -u android/tests/controlled.py "$classes:$classpath"
    QA_NEARBY=1 QA_CRASH=1 timeout 105 /usr/bin/python3 -I -u android/tests/controlled.py "$classes:$classpath"
    exit 0
fi
if [[ "${1:-}" == --hosts ]];then
    QA_FLEET=suite timeout 155 /usr/bin/python3 -I -u android/tests/controlled.py "$classes:$classpath"
    exit 0
fi
if [[ "${1:-}" == --parts ]];then
    QA_NEARBY=1 QA_PARTS=1 timeout 132 /usr/bin/python3 -I -u android/tests/controlled.py "$classes:$classpath"
    exit 0
fi
if [[ "${1:-}" == --roam ]];then
    # Dual-stack loopback only, including a controlled slow IPv6 WSS hop.
    QA_NEARBY=1 QA_ROAM=1 timeout 125 /usr/bin/python3 -I -u android/tests/controlled.py "$classes:$classpath"
    exit 0
fi
if [[ "${1:-}" == --soak ]];then
    # The final crash is injected only into the disposable loopback fixture.
    QA_NEARBY=1 QA_SOAK=30min QA_CRASH=1 JDK_JAVA_OPTIONS="-Xmx64m -Xms16m -XX:+UseSerialGC" \
        timeout 2000 /usr/bin/python3 -I -u android/tests/controlled.py "$classes:$classpath"
    exit 0
fi
java -cp "$classes:$classpath" io.github.dshrezver2004.phone.NavigationCheck
java -cp "$classes:$classpath" io.github.dshrezver2004.phone.BlueSmoke
java -cp "$classes:$classpath" io.github.dshrezver2004.phone.SpaceSmoke
java -cp "$classes:$classpath" io.github.dshrezver2004.phone.BackupCheck
timeout 80 /usr/bin/python3 -I -u android/tests/controlled.py "$classes:$classpath"
QA_NEARBY=1 timeout 100 /usr/bin/python3 -I -u android/tests/controlled.py "$classes:$classpath"
