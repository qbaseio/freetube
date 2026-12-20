#!/usr/bin/env bash
# Builds a minimal ffmpeg executable for Android and installs it as
# app/src/main/jniLibs/<abi>/libffmpeg.so (DESIGN.md §6.3).
#
#   tools/ffmpeg/build.sh                 # all ABIs
#   ABIS=x86_64 tools/ffmpeg/build.sh     # one ABI
#
# Needs the Android NDK plus host tools: a C compiler (ffmpeg's configure checks one), make, pkg-config,
# nasm (x86_64 assembly), gpg (ffmpeg's signature), curl, tar, xz, sed and awk.
# Debian/Ubuntu: sudo apt install build-essential pkg-config nasm gnupg curl xz-utils
#
# The result is an LGPL build (no --enable-gpl): ffmpeg, LAME (LGPL) and Opus (BSD).
# It reads and writes local files only (protocols: file, pipe), so it has no TLS or network code.
set -euo pipefail

FFMPEG_VERSION=9.1
FFMPEG_SHA256=1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433
FFMPEG_KEY_FINGERPRINT=FCF986EA15E6E293A5644F10B4322F04D67658D8   # "FFmpeg release signing key"
LAME_VERSION=3.100
LAME_SHA256=ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e
OPUS_VERSION=1.6.1
OPUS_SHA256=6ffcb593207be92584df15b32466ed64bbec99109f007c82205f0194572411a1

NDK_VERSION=30.0.16248370
API=37                                   # = minSdk
ABIS=${ABIS:-"arm64-v8a x86_64"}

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
WORK=$HERE/build
SRC=$WORK/src
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}
NDK=${ANDROID_NDK_HOME:-$SDK/ndk/$NDK_VERSION}
TOOLCHAIN=$NDK/toolchains/llvm/prebuilt/linux-x86_64
MAKE="make -j$(nproc)"

# Android 15+ requires 16 KB page alignment for native code.
PAGE_LDFLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"

[ -x "$TOOLCHAIN/bin/clang" ] || { echo "NDK $NDK_VERSION not found at $NDK (set ANDROID_NDK_HOME)" >&2; exit 1; }
for tool in cc make pkg-config nasm gpg curl tar xz sha256sum; do
  command -v $tool >/dev/null || { echo "missing host tool: $tool (see the header of $0)" >&2; exit 1; }
done

fetch() { # url file sha256
  local url=$1 file=$SRC/$2 sum=$3
  mkdir -p "$SRC"
  [ -f "$file" ] || curl -fsSL -o "$file" "$url"
  echo "$sum  $file" | sha256sum -c --quiet - || { echo "checksum mismatch: $file" >&2; rm -f "$file"; exit 1; }
}

unpack() { # archive dir
  rm -rf "$2"; mkdir -p "$2"
  tar -xf "$SRC/$1" -C "$2" --strip-components=1
}

# Checks ffmpeg's release signature in a throwaway keyring (the user's keyring is not touched).
verify_ffmpeg() {
  local gnupg; gnupg=$(mktemp -d)
  trap 'rm -rf "$gnupg"' RETURN
  [ -f "$SRC/ffmpeg-devel.asc" ] || curl -fsSL -o "$SRC/ffmpeg-devel.asc" https://ffmpeg.org/ffmpeg-devel.asc
  [ -f "$SRC/ffmpeg-$FFMPEG_VERSION.tar.xz.asc" ] ||
    curl -fsSL -o "$SRC/ffmpeg-$FFMPEG_VERSION.tar.xz.asc" "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz.asc"
  GNUPGHOME=$gnupg gpg --batch --quiet --import "$SRC/ffmpeg-devel.asc" 2>/dev/null
  GNUPGHOME=$gnupg gpg --batch --status-fd 1 --verify "$SRC/ffmpeg-$FFMPEG_VERSION.tar.xz.asc" "$SRC/ffmpeg-$FFMPEG_VERSION.tar.xz" 2>/dev/null |
    grep -q "^\[GNUPG:\] VALIDSIG $FFMPEG_KEY_FINGERPRINT " ||
    { echo "ffmpeg-$FFMPEG_VERSION.tar.xz: no valid signature by $FFMPEG_KEY_FINGERPRINT" >&2; exit 1; }
}

fetch "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz" "ffmpeg-$FFMPEG_VERSION.tar.xz" $FFMPEG_SHA256
verify_ffmpeg
fetch "https://downloads.sourceforge.net/project/lame/lame/$LAME_VERSION/lame-$LAME_VERSION.tar.gz" "lame-$LAME_VERSION.tar.gz" $LAME_SHA256
fetch "https://downloads.xiph.org/releases/opus/opus-$OPUS_VERSION.tar.gz" "opus-$OPUS_VERSION.tar.gz" $OPUS_SHA256

for ABI in $ABIS; do
  case $ABI in
    arm64-v8a) TRIPLE=aarch64-linux-android; ARCH=aarch64; CPU=armv8-a ;;
    x86_64)    TRIPLE=x86_64-linux-android;  ARCH=x86_64;  CPU=x86-64 ;;
    *) echo "unsupported ABI $ABI" >&2; exit 1 ;;
  esac
  echo "=== $ABI"
  B=$WORK/$ABI
  PREFIX=$B/prefix
  export CC="$TOOLCHAIN/bin/$TRIPLE$API-clang"
  export CXX="$TOOLCHAIN/bin/$TRIPLE$API-clang++"
  export AR=$TOOLCHAIN/bin/llvm-ar RANLIB=$TOOLCHAIN/bin/llvm-ranlib STRIP=$TOOLCHAIN/bin/llvm-strip NM=$TOOLCHAIN/bin/llvm-nm
  export CFLAGS="-O2 -fPIC" LDFLAGS="$PAGE_LDFLAGS"

  # LAME (MP3 encoder), static.
  unpack "lame-$LAME_VERSION.tar.gz" "$B/lame"
  (cd "$B/lame" &&
    ./configure --host=$TRIPLE --prefix="$PREFIX" --enable-static --disable-shared \
      --disable-frontend --disable-decoder --disable-gtktest --disable-analyzer-hooks &&
    $MAKE && $MAKE install) >"$B/lame.log" 2>&1 || { tail -30 "$B/lame.log"; exit 1; }

  # Opus (encoder and decoder), static.
  unpack "opus-$OPUS_VERSION.tar.gz" "$B/opus"
  (cd "$B/opus" &&
    ./configure --host=$TRIPLE --prefix="$PREFIX" --enable-static --disable-shared \
      --disable-doc --disable-extra-programs &&
    $MAKE && $MAKE install) >"$B/opus.log" 2>&1 || { tail -30 "$B/opus.log"; exit 1; }

  # ffmpeg's configure finds libopus through pkg-config: look only at this ABI's prefix, never at the host's .pc files.
  export PKG_CONFIG_LIBDIR=$PREFIX/lib/pkgconfig PKG_CONFIG_PATH=

  unpack "ffmpeg-$FFMPEG_VERSION.tar.xz" "$B/ffmpeg"
  (cd "$B/ffmpeg" && ./configure \
    --target-os=android --arch=$ARCH --cpu=$CPU --enable-cross-compile \
    --cc="$CC" --cxx="$CXX" --ar="$AR" --ranlib="$RANLIB" --strip="$STRIP" --nm="$NM" \
    --pkg-config=pkg-config --pkg-config-flags=--static \
    --extra-cflags="-O2 -I$PREFIX/include" \
    --extra-ldflags="-L$PREFIX/lib $PAGE_LDFLAGS" \
    --extra-libs="-lm" \
    --enable-static --disable-shared \
    --disable-autodetect --disable-everything --disable-doc --disable-debug \
    --disable-network --disable-ffplay --disable-ffprobe --disable-avdevice --disable-swscale \
    --enable-ffmpeg --enable-avfilter --enable-swresample \
    --enable-libmp3lame --enable-libopus \
    --enable-protocol=file,pipe \
    --enable-demuxer=mov,matroska,webm_dash_manifest,mp3,aac,ogg,flac,wav,image2,image_jpeg_pipe,image_png_pipe,image_webp_pipe,webvtt \
    --enable-muxer=mp4,ipod,mov,matroska,webm,mp3,ogg,opus,adts,flac \
    --enable-decoder=aac,aac_latm,mp3,mp3float,opus,libopus,vorbis,flac,pcm_s16le,mjpeg,png,webp,webvtt \
    --enable-encoder=libmp3lame,aac,libopus,movtext,webvtt \
    --enable-parser=aac,aac_latm,opus,vorbis,mpegaudio,flac,h264,hevc,vp8,vp9,av1,mjpeg,png,webp \
    --enable-bsf=aac_adtstoasc,vp9_superframe,extract_extradata,av1_frame_split \
    --enable-filter=aresample,aformat,anull,null,abuffer,abuffersink,buffer,buffersink,format \
    >"$B/ffmpeg-configure.log" || { tail -30 "$B/ffmpeg-configure.log"; tail -30 "$B/ffmpeg/ffbuild/config.log" 2>/dev/null; exit 1; })
  (cd "$B/ffmpeg" && $MAKE >"$B/ffmpeg-make.log" 2>&1 || { tail -40 "$B/ffmpeg-make.log"; exit 1; })

  OUT=$ROOT/app/src/main/jniLibs/$ABI
  mkdir -p "$OUT"
  "$STRIP" --strip-all -o "$OUT/libffmpeg.so" "$B/ffmpeg/ffmpeg"

  # Every LOAD segment must be aligned to at least 16 KB, and the code must have no text relocations
  # (Android refuses to load those; hand-written assembly is where they would come from).
  if "$TOOLCHAIN/bin/llvm-readelf" -dW "$OUT/libffmpeg.so" | grep -qE "TEXTREL"; then
    echo "$ABI: text relocations in output" >&2; exit 1
  fi
  for align in $("$TOOLCHAIN/bin/llvm-readelf" -lW "$OUT/libffmpeg.so" | awk '$1=="LOAD" {print $NF}'); do
    (( align >= 16384 )) || { echo "$ABI: LOAD segment aligned to $align, need 16 KB" >&2; exit 1; }
  done
  echo "$ABI: $(du -h "$OUT/libffmpeg.so" | cut -f1) -> ${OUT#$ROOT/}"
done
