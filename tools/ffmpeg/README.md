# ffmpeg for FreeTube

`build.sh` builds the ffmpeg executable the app runs for downloads (see `docs/DESIGN.md` §6.3) and installs it as
`app/src/main/jniLibs/<abi>/libffmpeg.so` for `arm64-v8a` and `x86_64`.

```bash
tools/ffmpeg/build.sh                 # both ABIs, about a minute
ABIS=x86_64 tools/ffmpeg/build.sh     # one ABI
```

Requirements: Android NDK `30.0.16248370` (`$ANDROID_HOME/ndk/…` or `ANDROID_NDK_HOME`), plus host tools:
a C compiler, make, pkg-config, nasm, gpg, curl, tar and xz. On Debian/Ubuntu:

```bash
sudo apt install build-essential pkg-config nasm gnupg curl xz-utils
```

| Component | Version | License |
|---|---|---|
| [FFmpeg](https://ffmpeg.org) | 9.1 | LGPL-2.1-or-later (built without `--enable-gpl`) |
| [LAME](https://lame.sourceforge.io) | 3.100 | LGPL-2.0-or-later |
| [Opus](https://opus-codec.org) | 1.6.1 | BSD-3-Clause |

Source archives are downloaded from the projects' sites and checked against the SHA-256 sums in `build.sh`;
ffmpeg's archive must also be signed by the FFmpeg release signing key (`FCF986EA15E6E293A5644F10B4322F04D67658D8`).
`ffmpeg -buildconf` prints the exact configure line of a binary.
