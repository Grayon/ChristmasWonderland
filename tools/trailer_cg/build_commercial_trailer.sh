#!/usr/bin/env bash
set -euo pipefail

here="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"
root="$(cd -- "$here/../.." && pwd -P)"
build="${TMPDIR:-/tmp}/christmas_commercial_trailer_build"
keyart="$root/docs/showcase/store_poster_bg.png"
endcard="$root/docs/showcase/store_endcard_bg.png"
renders="$here/renders"
raw="${SHOWCASE_RAW_DIR:-$HOME/.gemini/antigravity/brain/4230734e-f90c-4b33-b7dd-2e1ba8033f0a}"
icon="$root/vibelab/assets/icon_1024x1024.jpg"
output="$root/docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4"
gif="$root/docs/showcase/store_trailer_preview.gif"
inspect="${TMPDIR:-/tmp}/christmas_commercial_trailer_inspect"
audio=""
fps=60
bitrate=5300000
preview=yes

usage() {
    cat <<'HELP'
Usage: build_commercial_trailer.sh [options]

Score, render and decode-verify the 38.50 s V8 PICO Store trailer on macOS.
Defaults use the repository root. Supplied paths use the caller's directory.

  --keyart PATH       Opening artwork (docs/showcase/store_poster_bg.png)
  --endcard-bg PATH   Closing artwork (docs/showcase/store_endcard_bg.png)
  --renders-dir DIR   Four Blender shot folders (tools/trailer_cg/renders)
  --raw-dir DIR       V7 room recordings (raw_v6_*.mp4, or set SHOWCASE_RAW_DIR)
  --icon PATH         Spatial launcher PNG (mipmap-xxxhdpi)
  --audio PATH        Use an existing soundtrack and skip synthesis
  --output PATH       Master (docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4)
  --gif PATH          Preview (docs/showcase/store_trailer_preview.gif)
  --no-gif            Skip preview generation and verification
  --inspect-dir DIR   QC frame captures (temporary christmas_commercial_trailer_inspect)
  --fps 30|60         Output frame rate (60)
  --bitrate BPS       Average H.264 bitrate (5300000)
  -h, --help          Show this help
HELP
}

fail() { printf 'Commercial trailer failed: %s\n' "$*" >&2; exit 2; }

while (( $# )); do
    case "$1" in
        -h|--help) usage; exit 0 ;;
        --no-gif) preview=no; shift; continue ;;
        --keyart|--endcard-bg|--renders-dir|--raw-dir|--icon|--audio|--output|--gif|--inspect-dir|--fps|--bitrate)
            [[ $# -ge 2 && -n "${2:-}" && "${2:-}" != --* ]] || fail "missing value for $1" ;;
        *) fail "unknown option $1 (see --help)" ;;
    esac
    case "$1" in
        --keyart) keyart="$2" ;;
        --endcard-bg) endcard="$2" ;;
        --renders-dir) renders="$2" ;;
        --raw-dir) raw="$2" ;;
        --icon) icon="$2" ;;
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

# Check each numbered path. Lookdev stills and duplicate takes cannot fill a gap.
missing=0
check_shot() {
    local dir="$renders/$1" count="$2" i path first="" gaps=0
    for ((i=1; i<=count; ++i)); do
        printf -v path '%s/frame_%04d.png' "$dir" "$i"
        if [[ ! -f "$path" || ! -s "$path" || ! -r "$path" ]]; then
            if [[ -z "$first" ]]; then first="$path"; fi
            gaps=$((gaps + 1))
        fi
    done
    if (( gaps )); then
        printf '%s: %d/%d frames missing, empty or unreadable. First: %s\n' "$1" "$gaps" "$count" "$first" >&2
        missing=$((missing + gaps))
    fi
}
check_shot shot_1_alchemy 132
check_shot shot_2_fireplace 120
check_shot shot_3_fox_throw 132
check_shot shot_4_dressup_sleigh 144
(( missing == 0 )) || fail "waiting for $missing Blender frames in $renders"

mkdir -p "$build"
for source in "$here/compose_commercial_trailer.swift" "$root/tools/showcase/verify_showcase.swift"; do
    tool="${source##*/}"
    printf 'Compiling %s\n' "$tool"
    swiftc -O -warnings-as-errors -target "$(uname -m)-apple-macosx13.0" -module-cache-path "$build/modules" \
        "$source" -o "$build/${tool%.swift}"
done

if [[ -z "$audio" ]]; then
    printf '[1/3] Synthesizing stereo soundtrack\n'
    audio="$build/commercial_trailer_audio.wav"
    python3 "$here/make_commercial_audio.py" --output "$audio"
else
    [[ -f "$audio" && -r "$audio" ]] || fail "cannot read $audio"
    printf '[1/3] Using %s\n' "$audio"
fi

render_args=(--keyart "$keyart" --endcard-bg "$endcard" --renders-dir "$renders" --raw-dir "$raw"
             --icon "$icon" --audio "$audio" --output "$output" --fps "$fps" --bitrate "$bitrate")
qc_args=(--mp4 "$output" --inspect-dir "$inspect" --min-duration 38.0)
if [[ "$preview" == yes ]]; then
    render_args+=(--gif "$gif")
    qc_args+=(--gif "$gif")
else
    render_args+=(--no-gif)
    qc_args+=(--skip-gif)
fi
printf '[2/3] Rendering PICO Store trailer\n'
"$build/compose_commercial_trailer" "${render_args[@]}"
printf '[3/3] Verifying decoded media\n'
"$build/verify_showcase" "${qc_args[@]}"
