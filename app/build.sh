#!/bin/sh
# Builds dist/NokiaMessenger-VERSION.jar and .jad. Needs a JDK, ecj 3.16, ProGuard 6 and
# the MIDP 2.0, CLDC 1.1 and JSR-75 API jars from MicroEmulator 2.0.4 (all free downloads).
# res/*.dic are made by tools/makedict.py, res/emoji*.png by tools/makeemoji.py.
# On Debian/Ubuntu: apt install libecj-java proguard-cli
set -e
cd "$(dirname "$0")"
VERSION=${VERSION:-1.1.3}
NAME=NokiaMessenger-$VERSION
LIB=${LIB:-$HOME/lib}
ECJ=${ECJ:-/usr/share/java/eclipse-ecj-3.16.0.jar}
PROGUARD=${PROGUARD:-/usr/share/java/proguard.jar}
API=$LIB/cldcapi11-2.0.4.jar:$LIB/midpapi20-2.0.4.jar:$LIB/microemu-jsr-75-2.0.4.jar
rm -rf build dist
mkdir -p build/classes dist
# JSR-135 is missing in those jars. api/ declares the part of it that is used.
java -cp "$ECJ" org.eclipse.jdt.internal.compiler.batch.Main -source 1.3 -target 1.1 -bootclasspath "$API" \
    -d build/api api
API=build/api:$API
java -cp "$ECJ" org.eclipse.jdt.internal.compiler.batch.Main -source 1.3 -target 1.1 -encoding UTF-8 -bootclasspath "$API" \
    -d build/classes src/nokiamsg
cat > build/attributes <<EOF
MIDlet-Name: Messenger
MIDlet-Version: $VERSION
MIDlet-Vendor: Home
MIDlet-1: Messenger, /icon.png, nokiamsg.App
MIDlet-Icon: /icon.png
MicroEdition-Configuration: CLDC-1.1
MicroEdition-Profile: MIDP-2.0
EOF
# Optional: fills in the gateway address on the phone, for example GATEWAY=192.168.1.10:8090 ./build.sh
if [ -n "$GATEWAY" ]; then
    echo "Gateway-Address: $GATEWAY" >> build/attributes
fi
jar cfm build/raw.jar build/attributes -C build/classes . -C res .
# Adds the StackMap data that a phone's class verifier needs, and nothing else.
java -jar "$PROGUARD" -injars build/raw.jar -outjars "dist/$NAME.jar" \
    -libraryjars "$LIB/cldcapi11-2.0.4.jar" -libraryjars "$LIB/midpapi20-2.0.4.jar" \
    -libraryjars "$LIB/microemu-jsr-75-2.0.4.jar" \
    -libraryjars build/api -microedition -dontshrink -dontoptimize -dontobfuscate
{
    cat build/attributes
    echo "MIDlet-Jar-URL: $NAME.jar"
    echo "MIDlet-Jar-Size: $(wc -c < "dist/$NAME.jar" | tr -d ' ')"
} > "dist/$NAME.jad"
