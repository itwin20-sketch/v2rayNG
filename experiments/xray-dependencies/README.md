# ARM64 Xray dependency experiment

RELAY Preview 2 is the base. The AndroidLibXrayLite gitlink and the Xray source revision stay pinned. Apply the dependency patch with `patch -p1` in an isolated copy of the wrapper at its gitlink revision, then copy both Go test files to the wrapper root.

Run `go test -v ./...` with Go 1.27.0. Use the x/mobile revision in go.mod, Android NDK r29 and API 24 to generate the ARM64 binding:

```sh
GOFLAGS=-buildvcs=false gomobile bind -target=android/arm64 -androidapi 24 -trimpath \
    -ldflags='-s -w -buildid= -checklinkname=0' -o libv2ray.aar ./
```

Compare the generated public Java API and exported JNI symbols with the Preview 2 AAR. For the experiment APK, replace only `jni/arm64-v8a/libgojni.so` in the Preview 2 AAR and build with `ABI_FILTERS=arm64-v8a`. Preserve the Java classes, other ABIs and all data assets. The loopback rule in the WS test applies only to its temporary local HTTP fixture.
