#!/usr/bin/env bash
set -euo pipefail

here="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"
root="$(cd -- "$here/../.." && pwd -P)"
build="${TMPDIR:-/tmp}/christmas_showcase_build"
raw_dir="${SHOWCASE_RAW_DIR:-$HOME/.gemini/antigravity/brain/4230734e-f90c-4b33-b7dd-2e1ba8033f0a}"
input=""
output="$root/docs/showcase/ChristmasGenesisLab_Showcase_WithAudio.mp4"
gif="$root/docs/showcase/demo_preview.gif"
audio="$here/showcase_audio.wav"
inspect=/tmp/christmas_showcase_inspect
bgm=""
fps=60
start=""
duration=""
bitrate=5400000
sfx=yes
preview=yes

usage() {
    cat <<'HELP'
Usage: build_showcase.sh [options]

Mix the soundtrack, render the four V6 rooms, then decode and verify the results.
Default paths are rooted at the repository. Supplied paths use the caller's directory.

  --input PATH       Use one raw MP4 instead of four clips from SHOWCASE_RAW_DIR
  --bgm PATH         Custom music, e.g. WAV, MP3, M4A, AIFF or CAF (defaults to studio_trailer_score.m4a)
  --output PATH      Master MP4 (docs/showcase/ChristmasGenesisLab_Showcase_WithAudio.mp4)
  --gif PATH         Animated preview (docs/showcase/demo_preview.gif)
  --fps 30|60        Output frame rate (60)
  --start SEC        Single-clip start (4.80). Cues follow the demo at 6.90 s.
  --duration SEC     Single-clip length (33.20). Full QC requires an exact frame at 31 s.
  --bitrate BPS      Average H.264 bitrate (5400000)
  --no-sfx           Mix the music alone
  --no-gif           Skip preview generation and GIF checks
  --inspect-dir DIR  Inspection PNG folder (/tmp/christmas_showcase_inspect)
  -h, --help         Show this help
HELP
}

fail() { printf 'Showcase failed: %s\n' "$*" >&2; exit 2; }

while (( $# )); do
    case "$1" in
        -h|--help) usage; exit 0 ;;
        --no-sfx) sfx=no; shift; continue ;;
        --no-gif) preview=no; shift; continue ;;
        --input|--bgm|--output|--gif|--fps|--start|--trim-start|--duration|--bitrate|--inspect-dir)
            [[ $# -ge 2 && -n "${2:-}" && "${2:-}" != --* ]] || fail "missing value for $1" ;;
        *) fail "unknown option $1 (see --help)" ;;
    esac
    case "$1" in
        --input) input="$2" ;;
        --bgm) bgm="$2" ;;
        --output) output="$2" ;;
        --gif) gif="$2" ;;
        --fps) fps="$2" ;;
        --start|--trim-start) start="$2" ;;
        --duration) duration="$2" ;;
        --bitrate) bitrate="$2" ;;
        --inspect-dir) inspect="$2" ;;
    esac
    shift 2
done

[[ "$fps" == 30 || "$fps" == 60 ]] || fail "--fps must be 30 or 60"
[[ "$bitrate" =~ ^[1-9][0-9]*$ ]] || fail "--bitrate must be a positive integer"
[[ -z "$bgm" || ( -f "$bgm" && -r "$bgm" ) ]] || fail "cannot read $bgm"
render_args=(--audio "$audio" --output "$output" --fps "$fps" --bitrate "$bitrate")
if [[ -n "$input" ]]; then
    [[ -f "$input" && -r "$input" ]] || fail "cannot read $input"
    start="${start:-4.80}"
    duration="${duration:-33.20}"
    render_args+=(--input "$input" --start "$start" --duration "$duration")
    demo_start="$(python3 -c '
import math, sys
try:
    start, duration = map(float, sys.argv[1:])
    if not (math.isfinite(start) and start >= 0 and math.isfinite(duration) and duration > 0):
        raise ValueError
except ValueError:
    sys.exit("Expected a nonnegative --start and positive --duration")
print(round(6.90 - start, 6))
' "$start" "$duration")"

else
    [[ -z "$start" && -z "$duration" ]] || fail "--start and --duration require --input"
    duration=33.20
    demo_start=1.60
    render_args+=(--crossfade 0.35)
    for scene in \
        'raw_v6_livingroom_night.mp4|3.50|13.70|场景 1/4 · 夜间客厅（97面实时空间）' \
        'raw_v6_livingroom_night.mp4|29.70|5.10|场景 1/4 · 夜间客厅（97面实时空间）' \
        'raw_v6_livingroom_day.mp4|3.15|4.80|场景 2/4 · 日间客厅（日间光照适配）' \
        'raw_v6_bedroom_night.mp4|3.20|4.80|场景 3/4 · 圣诞卧室（57面紧凑房型）' \
        'raw_v6_museum_night.mp4|3.15|4.80|场景 4/4 · 宏大展厅（71面大空间）'
    do
        clip="$raw_dir/${scene%%|*}"
        [[ -f "$clip" && -r "$clip" ]] || fail "cannot read $clip"
        render_args+=(--scene "$raw_dir/$scene")
    done
fi

mkdir -p "$build"
for tool in compose_showcase verify_showcase; do
    if [[ ! -x "$build/$tool" || "$here/$tool.swift" -nt "$build/$tool" ]]; then
        printf 'Compiling %s\n' "$tool"
        swiftc -O -target "$(uname -m)-apple-macosx13.0" -module-cache-path "$build/modules" \
            "$here/$tool.swift" -o "$build/$tool"
    fi
done

mix_args=(--duration "$duration" --demo-start "$demo_start" --output "$audio")
qc_args=(--mp4 "$output" --inspect-dir "$inspect")
if [[ -n "$bgm" ]]; then mix_args+=(--bgm "$bgm"); fi
if [[ "$sfx" == no ]]; then mix_args+=(--no-sfx); fi
if [[ "$preview" == yes ]]; then
    render_args+=(--gif "$gif")
    qc_args+=(--gif "$gif")
else
    render_args+=(--no-gif)
    qc_args+=(--skip-gif)
fi

printf '[1/3] Mixing stereo soundtrack\n'
python3 "$here/make_showcase_audio.py" "${mix_args[@]}"
printf '[2/3] Rendering showcase\n'
"$build/compose_showcase" "${render_args[@]}"
printf '[3/3] Verifying decoded media\n'
"$build/verify_showcase" "${qc_args[@]}"
