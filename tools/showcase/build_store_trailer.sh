#!/usr/bin/env bash
set -euo pipefail

here="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"
root="$(cd -- "$here/../.." && pwd -P)"
build="${TMPDIR:-/tmp}/christmas_store_trailer_build"
output="$root/docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4"
gif="$root/docs/showcase/store_trailer_preview.gif"
inspect="${TMPDIR:-/tmp}/christmas_store_trailer_inspect"
raw_dir="${SHOWCASE_RAW_DIR:-$HOME/.gemini/antigravity/brain/4230734e-f90c-4b33-b7dd-2e1ba8033f0a}"
interaction="$root/docs/showcase/ChristmasGenesisLab_Interaction_Demo.mp4"
icon="$root/app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png"
hand_dir="$here/virtual_hand_poses"
audio=""
fps=60
bitrate=5100000
preview=yes
hand=yes

usage() {
    cat <<'HELP'
Usage: build_store_trailer.sh [options]

Build, score, render and decode-verify the 39.50 s V7 PICO Store trailer.
Full-bleed 16:9 (1920×1080) with dual-hand alchemy and direct-contact grabs.
Defaults use the repository root. Supplied paths use the caller's directory.

  --raw-dir DIR       V6 recordings (SHOWCASE_RAW_DIR or the V6 capture folder)
  --interaction PATH  1920×1080 interaction demo MP4
  --icon PATH         Spatial launcher PNG
  --hand-dir DIR      64 PNGs (left_00..31 + right_00..31) and metadata.json
                      (tools/showcase/virtual_hand_poses)
  --no-hand           Omit both hands, contact glows and bursts
  --audio PATH        Use an existing soundtrack instead of generating the score
  --output PATH       Master (docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4)
  --gif PATH          Preview (docs/showcase/store_trailer_preview.gif)
  --no-gif            Skip preview generation and GIF checks
  --inspect-dir DIR   QC frame captures (temporary christmas_store_trailer_inspect)
  --fps 30|60         Output frame rate (60)
  --bitrate BPS       Average H.264 bitrate (5100000)
  -h, --help          Show this help
HELP
}

fail() { printf 'Store trailer failed: %s\n' "$*" >&2; exit 2; }

while (( $# )); do
    case "$1" in
        -h|--help) usage; exit 0 ;;
        --no-hand) hand=no; shift; continue ;;
        --no-gif) preview=no; shift; continue ;;
        --raw-dir|--interaction|--icon|--hand-dir|--audio|--output|--gif|--inspect-dir|--fps|--bitrate)
            [[ $# -ge 2 && -n "${2:-}" && "${2:-}" != --* ]] || fail "missing value for $1" ;;
        *) fail "unknown option $1 (see --help)" ;;
    esac
    case "$1" in
        --raw-dir) raw_dir="$2" ;;
        --interaction) interaction="$2" ;;
        --icon) icon="$2" ;;
        --hand-dir) hand_dir="$2" ;;
        --audio) audio="$2" ;;
        --output) output="$2" ;;
        --gif) gif="$2" ;;
        --inspect-dir) inspect="$2" ;;
        --fps) fps="$2" ;;
        --bitrate) bitrate="$2" ;;
    esac
    shift 2
done

[[ "$fps" == 30 || "$fps" == 60 ]] || fail "--fps must be 30 or 60"
[[ "$bitrate" =~ ^[1-9][0-9]*$ ]] || fail "--bitrate must be a positive integer"
if [[ "$hand" == yes && ! -d "$hand_dir" ]]; then
    fail "missing hand directory $hand_dir. Supply --hand-dir PATH or use --no-hand."
fi

mkdir -p "$build"
for tool in compose_store_trailer verify_showcase; do
    if [[ ! -x "$build/$tool" || "$here/$tool.swift" -nt "$build/$tool" || "${BASH_SOURCE[0]}" -nt "$build/$tool" ]]; then
        printf 'Compiling %s\n' "$tool"
        swiftc -O -warnings-as-errors -target "$(uname -m)-apple-macosx13.0" -module-cache-path "$build/modules" \
            "$here/$tool.swift" -o "$build/$tool"
    fi
done

if [[ -z "$audio" ]]; then
    printf '[1/3] Synthesizing stereo soundtrack\n'
    audio="$build/store_trailer_audio.wav"
    python3 "$here/make_store_trailer_audio.py" --output "$audio"
else
    [[ -f "$audio" && -r "$audio" ]] || fail "cannot read $audio"
    printf '[1/3] Using %s\n' "$audio"
fi

render_args=(--raw-dir "$raw_dir" --interaction "$interaction" --icon "$icon"
             --audio "$audio" --output "$output" --fps "$fps" --bitrate "$bitrate")
qc_args=(--mp4 "$output" --inspect-dir "$inspect" --min-duration 39.0)
if [[ "$hand" == yes ]]; then
    render_args+=(--hand-dir "$hand_dir")
else
    render_args+=(--no-hand)
fi
if [[ "$preview" == yes ]]; then
    render_args+=(--gif "$gif")
    qc_args+=(--gif "$gif")
else
    render_args+=(--no-gif)
    qc_args+=(--skip-gif)
fi

printf '[2/3] Rendering PICO Store trailer\n'
"$build/compose_store_trailer" "${render_args[@]}"
printf '[3/3] Verifying decoded media\n'
"$build/verify_showcase" "${qc_args[@]}"
