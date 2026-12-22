#!/usr/bin/env python3
"""Strict local validator matching pico-release-cli-cn 0.1.16 rules."""
import os
import re
import struct
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
YAML_PATH = os.path.join(ROOT, "vibelab.yaml")
CHECKLIST_PATH = os.path.join(ROOT, "docs", "VIBELAB_RELEASE_CHECKLIST.md")

LIMITS = {
    "name": 50,
    "slogan": 80,
    "description": 1000,
    "tag_count": 1,
    "version_name": 50,
    "version_notes": 1000,
    "contact_email_bytes": 155,
    "review_notes": 1000,
    "custom_ai_tool": 20,
    "custom_tech_stack": 20,
    "teammate_count": 3,
    "teammate_len": 20,
    "detail_min": 1,
    "detail_max": 7,
    "video_max": 3,
    "icon_max_bytes": 4 * 1024 * 1024,
    "img_max_bytes": 5 * 1024 * 1024,
    "video_max_bytes": 500 * 1024 * 1024,
}

ALLOWED_TAGS = {
    "vibelab_server_vibe_app_tag_utility",
    "vibelab_server_vibe_app_tag_productivity",
    "vibelab_server_vibe_app_tag_education",
    "vibelab_server_vibe_app_tag_social_lifestyle",
    "vibelab_server_vibe_app_tag_media_entertainment",
    "vibelab_server_vibe_app_tag_strategy",
    "vibelab_server_vibe_app_tag_role_playing",
    "vibelab_server_vibe_app_tag_casual_puzzle",
    "vibelab_server_vibe_app_tag_action_shooter",
    "vibelab_server_vibe_app_tag_competitive",
    "vibelab_server_all_apps_type_other",
}
ALLOWED_CATEGORIES = {"game", "application"}
ALLOWED_VISIBILITY = {"public", "private"}
ALLOWED_FEATURES = {
    "body_tracking",
    "hand_tracking",
    "eye_tracking",
    "expression_simulation",
    "avatar",
    "mixed_reality",
    "mixed_reality_capture",
    "controller_support",
    "none",
}
REPO_RE = re.compile(
    r"^https://github\.com/[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})/[A-Za-z0-9._-]+(?:\.git)?/?$"
)
EMAIL_RE = re.compile(r"^[^\s@]+@[^\s@]+\.[^\s@]+$")


def load_yaml(path: str) -> dict:
    try:
        import yaml  # type: ignore
        with open(path, "r", encoding="utf-8") as fh:
            return yaml.safe_load(fh)
    except ImportError:
        out = subprocess.check_output(
            ["ruby", "-ryaml", "-rjson", "-e", "puts JSON.generate(YAML.load_file(ARGV[0]))", path],
            text=True,
        )
        import json
        return json.loads(out)


def image_dims(path: str) -> tuple[int, int, str]:
    out = subprocess.check_output(
        ["sips", "-g", "pixelWidth", "-g", "pixelHeight", "-g", "format", path],
        text=True,
    )
    w = re.search(r"pixelWidth:\s*(\d+)", out)
    h = re.search(r"pixelHeight:\s*(\d+)", out)
    f = re.search(r"format:\s*(\S+)", out)
    if not (w and h and f):
        raise ValueError(f"Could not parse image metadata for {path}: {out}")
    return int(w.group(1)), int(h.group(1)), f.group(1).lower()


def check_image(rel_path: str, req_w: int, req_h: int, max_bytes: int, label: str, errors: list[str]):
    full = os.path.join(ROOT, rel_path)
    ext = os.path.splitext(rel_path)[1].lower()
    if ext not in {".jpg", ".jpeg", ".png"}:
        errors.append(f"{label}: invalid extension {ext} ({rel_path})")
        return
    if not os.path.isfile(full):
        errors.append(f"{label}: missing file {rel_path}")
        return
    size = os.path.getsize(full)
    if size <= 0 or size > max_bytes:
        errors.append(f"{label}: invalid size {size} B (limit {max_bytes} B) for {rel_path}")
        return
    w, h, fmt = image_dims(full)
    if fmt not in {"jpeg", "png"}:
        errors.append(f"{label}: unsupported actual format '{fmt}' for {rel_path}")
    if w != req_w or h != req_h:
        errors.append(f"{label}: dimensions must be {req_w}x{req_h}, got {w}x{h} ({rel_path})")
    print(f"  PASS {label}: {rel_path} ({w}x{h}, {fmt.upper()}, {size / (1024*1024):.2f} MiB)")


def check_mp4(rel_path: str, max_bytes: int, label: str, errors: list[str]):
    full = os.path.join(ROOT, rel_path)
    ext = os.path.splitext(rel_path)[1].lower()
    if ext != ".mp4":
        errors.append(f"{label}: must be .mp4 ({rel_path})")
        return
    if not os.path.isfile(full):
        errors.append(f"{label}: missing file {rel_path}")
        return
    size = os.path.getsize(full)
    if size <= 12 or size > max_bytes:
        errors.append(f"{label}: invalid size {size} B (limit {max_bytes} B) for {rel_path}")
        return
    with open(full, "rb") as fh:
        hdr = fh.read(12)
    if hdr[4:8] != b"ftyp":
        errors.append(f"{label}: missing MP4 ftyp header at bytes 4..8 ({rel_path})")
        return
    print(f"  PASS {label}: {rel_path} (MP4 ftyp OK, {size / (1024*1024):.2f} MiB)")


def main() -> int:
    errors: list[str] = []
    if not os.path.isfile(YAML_PATH):
        print("FAIL: missing vibelab.yaml", file=sys.stderr)
        return 1

    cfg = load_yaml(YAML_PATH)
    app = cfg.get("app") or {}
    ver = cfg.get("version") or {}
    bld = cfg.get("build") or {}

    print("[1/4] Checking text & metadata fields...")
    for key, limit, src, label in [
        ("name", LIMITS["name"], app, "app.name"),
        ("slogan", LIMITS["slogan"], app, "app.slogan"),
        ("description", LIMITS["description"], app, "app.description"),
        ("name", LIMITS["version_name"], ver, "version.name"),
        ("notes", LIMITS["version_notes"], ver, "version.notes"),
    ]:
        val = str(src.get(key, "")).strip()
        if not val:
            errors.append(f"{label} is required")
        elif len(val) > limit:
            errors.append(f"{label} length {len(val)} exceeds {limit}")
        else:
            print(f"  PASS {label}: {len(val)}/{limit} chars")

    email = ver.get("contact_email")
    if email is not None and str(email) != "":
        es = str(email).strip()
        eb = len(es.encode("utf-8"))
        if not EMAIL_RE.match(es) or eb > LIMITS["contact_email_bytes"]:
            errors.append(f"version.contact_email invalid or >{LIMITS['contact_email_bytes']} bytes: {es}")
        else:
            print(f"  PASS version.contact_email: {es} ({eb}/{LIMITS['contact_email_bytes']} bytes)")

    rn = ver.get("review_notes")
    if rn is not None and str(rn) != "":
        rns = str(rn).strip()
        if len(rns) > LIMITS["review_notes"]:
            errors.append(f"version.review_notes length {len(rns)} exceeds {LIMITS['review_notes']}")
        else:
            print(f"  PASS version.review_notes: {len(rns)}/{LIMITS['review_notes']} chars")

    tags = app.get("tags") or []
    if len(tags) != LIMITS["tag_count"] or not all(t in ALLOWED_TAGS for t in tags):
        errors.append(f"app.tags must contain exactly 1 valid preset key, got {tags}")
    else:
        print(f"  PASS app.tags: {tags}")

    cat = app.get("category")
    if cat not in ALLOWED_CATEGORIES:
        errors.append(f"app.category invalid: {cat}")
    else:
        print(f"  PASS app.category: {cat}")

    repo_url = str(bld.get("repo_url", "")).strip()
    if not REPO_RE.match(repo_url):
        errors.append(f"build.repo_url invalid: {repo_url}")
    else:
        print(f"  PASS build.repo_url: {repo_url}")

    vis = bld.get("repo_visibility")
    if vis not in ALLOWED_VISIBILITY:
        errors.append(f"build.repo_visibility invalid: {vis}")
    else:
        print(f"  PASS build.repo_visibility: {vis}")

    ts = str(bld.get("tech_stack", "")).strip()
    if not ts or len(ts) > LIMITS["custom_tech_stack"]:
        errors.append(f"build.tech_stack invalid: {ts}")
    else:
        print(f"  PASS build.tech_stack: {ts}")

    ai_tool = str(bld.get("ai_tool", "")).strip()
    if not ai_tool or len(ai_tool) > LIMITS["custom_ai_tool"]:
        errors.append(f"build.ai_tool invalid: {ai_tool}")
    else:
        print(f"  PASS build.ai_tool: {ai_tool}")

    ai_model = str(bld.get("ai_model", "")).strip()
    if not ai_model:
        errors.append("build.ai_model is required")
    else:
        print(f"  PASS build.ai_model: {ai_model}")

    feats = bld.get("features") or []
    if not feats or not all(f in ALLOWED_FEATURES for f in feats):
        errors.append(f"build.features invalid: {feats}")
    else:
        print(f"  PASS build.features: {feats}")

    teammates = bld.get("teammates") or []
    if len(teammates) > LIMITS["teammate_count"] or any(len(str(x)) > LIMITS["teammate_len"] for x in teammates):
        errors.append(f"build.teammates invalid: {teammates}")
    else:
        print(f"  PASS build.teammates: {teammates}")

    print("[2/4] Checking visual & video assets...")
    check_image(app.get("icon", ""), 1024, 1024, LIMITS["icon_max_bytes"], "app.icon", errors)
    check_image(app.get("landscape", ""), 2560, 1440, LIMITS["img_max_bytes"], "app.landscape", errors)

    details = app.get("detail_images") or []
    if not (LIMITS["detail_min"] <= len(details) <= LIMITS["detail_max"]):
        errors.append(f"app.detail_images count must be 1..7, got {len(details)}")
    for idx, p in enumerate(details, 1):
        check_image(p, 2560, 1440, LIMITS["img_max_bytes"], f"app.detail_images[{idx}]", errors)

    videos = app.get("videos") or []
    if len(videos) > LIMITS["video_max"]:
        errors.append(f"app.videos count must be <=3, got {len(videos)}")
    for idx, v in enumerate(videos, 1):
        check_mp4(v.get("file", ""), LIMITS["video_max_bytes"], f"app.videos[{idx}].file", errors)
        check_image(v.get("cover", ""), 2560, 1440, LIMITS["img_max_bytes"], f"app.videos[{idx}].cover", errors)

    print("[3/4] Checking privacy hygiene (zero /Users/ paths)...")
    for p in (YAML_PATH, CHECKLIST_PATH):
        if os.path.isfile(p):
            txt = open(p, "r", encoding="utf-8").read()
            if "/Users/" in txt:
                errors.append(f"Private path '/Users/' found in {os.path.relpath(p, ROOT)}")
            else:
                print(f"  PASS clean paths: {os.path.relpath(p, ROOT)}")

    print("[4/4] Checking repo hygiene (.vibelab ignored, LICENSE present)...")
    gi = open(os.path.join(ROOT, ".gitignore"), "r", encoding="utf-8").read()
    if ".vibelab/" not in gi:
        errors.append(".gitignore missing '.vibelab/'")
    else:
        print("  PASS .gitignore ignores .vibelab/")
    if not os.path.isfile(os.path.join(ROOT, "LICENSE")):
        errors.append("Missing LICENSE file")
    else:
        print("  PASS LICENSE present")

    if errors:
        print("\nVALIDATION FAILED:", file=sys.stderr)
        for e in errors:
            print(f"  - {e}", file=sys.stderr)
        return 1

    print("\nALL VIBELAB VALIDATION CHECKS PASSED (100% COMPLIANT).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
