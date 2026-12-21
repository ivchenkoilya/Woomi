#!/bin/bash
set -euo pipefail
bash ci/weave.sh
ndk=${ANDROID_NDK_HOME:-$(ls -dv "$ANDROID_HOME"/ndk/* | tail -1)}
bin=$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin
echo "Native build with $ndk"
root=$PWD
(cd bridge && go mod tidy && go test vless.go vless_test.go provider.go provider_test.go)
build(){
 local out="$root/app/src/personal/jniLibs/$1" target="$bin/${2}-linux-android30"
 mkdir -p "$out" "$root/app/src/main/jniLibs/$1"
 if test -f studio/stage.cpp; then
   "$target-clang++" -std=c++17 -O3 -fvisibility=hidden -fPIC -shared -static-libstdc++ -Wl,-z,max-page-size=16384 studio/stage.cpp -lGLESv3 -landroid -llog -o "$root/app/src/main/jniLibs/$1/libstage.so"
 fi
 (cd bridge && CGO_ENABLED=1 GOOS=android GOARCH=$3 CC="$target-clang" go build -trimpath -buildmode=c-shared -ldflags '-s -w -checklinkname=0 -extldflags=-Wl,-z,max-page-size=16384' -o "$out/librelay.so" .)
 rm -f "$out/librelay.h"
}
# anet 0.0.5 used by the Android core needs the net.zoneCache linkname.
build x86_64 x86_64 amd64 &
pid=$!
build arm64-v8a aarch64 arm64
wait "$pid"
