#!/usr/bin/env bash

set -Eeuo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
source "$SCRIPT_DIR/common.sh"
twidget_dir=$(CDPATH= cd -- "$SCRIPT_DIR/../twidget" && pwd)
crate_dir="$twidget_dir/rust"
for required in "$crate_dir/Cargo.toml" "$twidget_dir/twidget/rust/crates/renderer/Cargo.toml" \
                "$twidget_dir/widget-sandbox/packages/rust/crates/host/Cargo.toml" "$twidget_dir/nova-safe/nova_meter/Cargo.toml"; do
  if [ ! -f "$required" ]; then
    echo "error: $required not found (git submodule update --init jni/twidget)" >&2
    exit 1
  fi
done
profile=release

if ! command -v cargo >/dev/null 2>&1 || ! command -v rustup >/dev/null 2>&1; then
  echo "error: cargo and rustup are needed (rust-toolchain.toml picks the toolchain)" >&2
  exit 1
fi

cd "$crate_dir"
RUSTC=$(rustup which rustc)
export RUSTC

rust_target_of() {
  case "$1" in
    arm64-v8a) echo aarch64-linux-android ;;
    armeabi-v7a) echo armv7-linux-androideabi ;;
    x86) echo i686-linux-android ;;
    x86_64) echo x86_64-linux-android ;;
    *) echo "error: unsupported ABI: $1" >&2; return 1 ;;
  esac
}

missing_targets=
installed_targets=$(rustup target list --installed)
for abi in $ABIS; do
  target=$(rust_target_of "$abi")
  if ! printf '%s\n' "$installed_targets" | grep -qx "$target"; then
    missing_targets="$missing_targets $target"
  fi
done
if [ -n "$missing_targets" ]; then
  echo "error: Rust Android targets are not installed:$missing_targets" >&2
  echo "install them with: (cd $crate_dir && rustup target add$missing_targets)" >&2
  exit 1
fi

target_dir=${CARGO_TARGET_DIR:-"$crate_dir/target/android"}
mkdir -p "$target_dir"
target_dir=$(CDPATH= cd -- "$target_dir" && pwd)
export CARGO_TARGET_DIR="$target_dir"

rust_sysroot=$("$RUSTC" --print sysroot)
unset RUSTFLAGS
CARGO_ENCODED_RUSTFLAGS=
append_rustflag() {
  if [ -n "$CARGO_ENCODED_RUSTFLAGS" ]; then
    CARGO_ENCODED_RUSTFLAGS="$CARGO_ENCODED_RUSTFLAGS$(printf '\037')"
  fi
  CARGO_ENCODED_RUSTFLAGS="$CARGO_ENCODED_RUSTFLAGS$1"
}
append_rustflag "--remap-path-prefix=$twidget_dir=/twidget"
append_rustflag "--remap-path-prefix=$target_dir=/twidget-target"
append_rustflag "--remap-path-prefix=$rust_sysroot=/rust-sysroot"
append_rustflag "-Cdebuginfo=0"
export CARGO_ENCODED_RUSTFLAGS
export CARGO_INCREMENTAL=0
export SOURCE_DATE_EPOCH=1
export TZ=UTC
export LC_ALL=C

commit_of() {
  local dir=$1; shift
  local commit
  commit=$(git -C "$dir" rev-parse --short=12 HEAD 2>/dev/null || echo unknown)
  if [ -n "$(git -C "$dir" status --porcelain -- "$@" 2>/dev/null)" ]; then
    commit="$commit-dirty"
  fi
  echo "$commit"
}
nova_commit=$(commit_of "$twidget_dir/nova" nova_vm nova_embed nova_embed_ffi nova_meter small_string wtf8 regress nova_vm_derive Cargo.toml)
twidget_commit=$(commit_of "$twidget_dir/twidget" rust litehtml/include/litehtml/master_css.h)
sandbox_commit=$(commit_of "$twidget_dir/widget-sandbox" packages/rust packages/core/profile.json)
client_commit=$(commit_of "$twidget_dir" rust)
export NOVA_EMBED_COMMIT="$nova_commit"

echo "Building the twidget Rust archives"
echo "  crate:      $crate_dir ($client_commit)"
echo "  twidget:    $twidget_commit, widget-sandbox: $sandbox_commit, nova: $nova_commit"
echo "  rustc:      $("$RUSTC" --version)"
echo "  profile:    $profile"
echo "  target dir: $target_dir"

temporary_archive=
cleanup() {
  if [ -n "$temporary_archive" ] && [ -f "$temporary_archive" ]; then
    unlink "$temporary_archive"
  fi
}
trap cleanup EXIT HUP INT TERM

for abi in $ABIS; do
  rust_target=$(rust_target_of "$abi")
  case "$abi" in
    armeabi-v7a|x86) overflow_checks=true ;;
    *) overflow_checks=false ;;
  esac

  destination="$(abi_output_dir "$abi")/libtwidget_rust.a"

  echo "Building $abi ($rust_target)"
  CARGO_PROFILE_RELEASE_OVERFLOW_CHECKS=$overflow_checks \
    cargo rustc --lib --locked --profile "$profile" --target "$rust_target" --crate-type staticlib

  artifact="$target_dir/$rust_target/$profile/libtwidget_rust.a"
  if [ ! -f "$artifact" ]; then
    echo "error: Cargo did not emit $artifact" >&2
    exit 1
  fi

  mkdir -p "$(dirname "$destination")"
  temporary_archive=$(mktemp "$(dirname "$destination")/.libtwidget_rust.a.XXXXXX")
  cp "$artifact" "$temporary_archive"
  chmod 0644 "$temporary_archive"
  mv -f "$temporary_archive" "$destination"
  temporary_archive=
  finalize_archive "$destination"

  bytes=$(wc -c < "$destination" | tr -d ' ')
  echo "Wrote $destination ($bytes bytes)"
done

headers="$INCLUDE_DIR/twidget_rust"
mkdir -p "$headers"
cp "$crate_dir/include/twidget_rust.h" "$headers/twidget_rust.h"
rm -f "$headers/nova_engine.h"
record="$headers/COMMITS"
touch "$record"
for abi in $ABIS; do
  { grep -v "^$abi " "$record" || true
    printf '%s client=%s twidget=%s widget-sandbox=%s nova=%s\n' "$abi" "$client_commit" "$twidget_commit" "$sandbox_commit" "$nova_commit"
  } | sort > "$record.tmp"
  mv -f "$record.tmp" "$record"
done
echo "Wrote $headers (twidget_rust.h, COMMITS)"

echo "All twidget Rust archives are ready."
