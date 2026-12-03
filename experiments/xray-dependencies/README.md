# RELAY 2.0.0 ARM64 native build

The Android wrapper is the pinned [AndroidLibXrayLite revision](https://github.com/2dust/AndroidLibXrayLite/tree/e23aca42e775ea9c31dc4e37a3472927caa3b9cf). The patch updates Go dependencies while keeping [Xray-core](https://github.com/XTLS/Xray-core/tree/676eaf66f8f05d4d558ee7a74b4736623d3feeb9) and the [HEV source](https://github.com/heiher/hev-socks5-tunnel/tree/75dbc1e9ace6c70d3d1b94df7c283efe1de7effc) pinned. The submodules, patch, test fixtures and commands below provide the corresponding sources and build steps. See the repository and submodule license files for license terms and authorship.

1. Initialize the pinned submodules. In an isolated copy of the AndroidLibXrayLite working tree, apply `dependencies.patch` with `patch -p1`. Copy both Go test files to the wrapper root and run `go test -v ./...` with Go 1.27.0.
2. Use Android NDK r29 (29.0.14206865), JDK 21, API 24 for the binding and the same x/mobile pin for both tools:

   ```sh
   go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20261011034528-197770444867 \
       golang.org/x/mobile/cmd/gobind@v0.0.0-20261011034528-197770444867
   gomobile init
   GOFLAGS=-buildvcs=false gomobile bind -target=android/arm64 -androidapi 24 -trimpath \
       -ldflags='-s -w -buildid= -checklinkname=0' -o patched-libv2ray.aar ./
   ```

3. Use the original `libv2ray.aar` from the [AndroidLibXrayLite v26.11.9 release](https://github.com/2dust/AndroidLibXrayLite/releases/tag/v26.11.9) as the baseline. Its SHA-256 is `7d428665a2c56f6f9beefe3b18e785af1100cc0dc1da39fbfc0691bff7526859`. Compare the generated public Java API and JNI exports. Combine the tested ARM64 native library with the baseline AAR using `python3 compose-aar.py baseline.aar patched-libv2ray.aar output.aar`. Install the result as `V2rayNG/app/libs/libv2ray.aar`. The Java classes and data assets come from the baseline AAR.
4. Prepare the existing HEV libraries using `compile-hevtun.sh` as in the repository workflow. From `V2rayNG`, build with `./gradlew :app:assemblePlaystoreRelease -PABI_FILTERS=arm64-v8a -PGLASS_RELEASE=true`.

The loopback rule in the WS test applies only to its temporary local HTTP fixture.

For a byte-for-byte ARM64 reproduction of this RC, place the wrapper sources at `/tmp/relay-xray-experiment/src`. The gomobile binding records that absolute module-replacement path. An independent build from that path reproduced the packaged ARM64 `libgojni.so` with SHA-256 `22493a718852a40d43bff450566d3f1b4734833a3f41da6f774073de22e3f77c`.
