#!/usr/bin/env bash
# Build one Gboard APK with PixelBoard's patches plus this repo's patches
# (double pinyin, voice typing and Rambler additions).
#
# PixelBoard (https://github.com/Akshayykadam/PixelBoard) provides the package
# rename, signature check fix, Rambler and AI writing tools. Our own
# "Change package name" and "Enable Rambler" patches overlap with those and are
# disabled here; every other patch of this repo stays on.
#
# Usage:
#   scripts/build-with-pixelboard.sh \
#     --cli morphe-desktop-all.jar \
#     --pixelboard patches-1.4.0.mpp \
#     --apk gboard-18.8.3.apk \
#     --keystore my.keystore --password-file my.keystore.password \
#     [--alias Morphe] [--out out/gboard-pixelboard-shuangpin.apk] [--skip-build] \
#     [--rambler-auto-stop SECONDS]   (1-59, default 5)
set -euo pipefail

usage() { sed -n '2,17p' "$0" | sed 's/^# \{0,1\}//'; exit "${1:-1}"; }

repo_dir="$(cd "$(dirname "$0")/.." && pwd)"
cli="" pixelboard="" apk="" keystore="" password_file=""
alias_name="Morphe"
out="$repo_dir/out/gboard-pixelboard-shuangpin.apk"
skip_build=false
auto_stop=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --cli) cli="$2"; shift 2 ;;
    --pixelboard) pixelboard="$2"; shift 2 ;;
    --apk) apk="$2"; shift 2 ;;
    --keystore) keystore="$2"; shift 2 ;;
    --password-file) password_file="$2"; shift 2 ;;
    --alias) alias_name="$2"; shift 2 ;;
    --out) out="$2"; shift 2 ;;
    --skip-build) skip_build=true; shift ;;
    --rambler-auto-stop) auto_stop="$2"; shift 2 ;;
    -h|--help) usage 0 ;;
    *) echo "Unknown argument: $1" >&2; usage ;;
  esac
done

for var in cli pixelboard apk keystore password_file; do
  if [[ -z "${!var}" ]]; then echo "Missing --${var//_/-}" >&2; usage; fi
done
for f in "$cli" "$pixelboard" "$apk" "$keystore" "$password_file"; do
  [[ -f "$f" ]] || { echo "File not found: $f" >&2; exit 1; }
done

our_options=()
if [[ -n "$auto_stop" ]]; then
  if ! [[ "$auto_stop" =~ ^[0-9]+$ ]] || (( auto_stop < 1 || auto_stop > 59 )); then
    echo "--rambler-auto-stop must be 1-59 seconds" >&2; exit 1
  fi
  # Options belong to the next -e of the same -p group.
  our_options=(-O "rambler_auto_stop_seconds=$auto_stop" -e "Rambler auto stop")
fi

password="$(<"$password_file")"

# PixelBoard's startup signature fix needs the SHA-256 of the signing cert.
cert_sha256="$(keytool -list -v -keystore "$keystore" -alias "$alias_name" -storepass "$password" \
  | awk '/SHA256:/ { gsub(":", "", $2); print $2; exit }')"
[[ -n "$cert_sha256" ]] || { echo "Could not read the certificate SHA-256 from $keystore" >&2; exit 1; }

if [[ "$skip_build" == false ]]; then
  (cd "$repo_dir" && ./gradlew buildAndroid -q)
fi
our_mpp="$(ls -t "$repo_dir"/patches/build/libs/patches-*.mpp | grep -v sources | head -n1)"

mkdir -p "$(dirname "$out")"
java -jar "$cli" patch \
  -p "$pixelboard" -e "Package Rename" -O "signing_certificate_sha256=$cert_sha256" \
  -p "$our_mpp" -d "Change package name" -d "Enable Rambler" ${our_options[@]+"${our_options[@]}"} \
  --keystore "$keystore" --keystore-entry-alias "$alias_name" \
  --keystore-password "$password" --keystore-entry-password "$password" \
  -o "$out" "$apk"

echo "Built: $out"
