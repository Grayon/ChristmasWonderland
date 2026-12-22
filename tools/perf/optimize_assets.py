#!/usr/bin/env python3
"""Offline Asset & Geometry Optimizer for Christmas Genesis Lab (com.genesislab.christmas).

Pure stock Python 3 (stdlib only: struct, json, math, zlib, pathlib) — zero GPU/Blender/adb load.
Reproducible & idempotent:
  1. Rebuilds 7 over-tessellated procedural models parametrically at crisp low-poly counts
     (100% watertight manifold, exact AABB dimensions & pivots, 0 BLEND on decor_ledge_snow).
  2. Merges compatible micro-primitives per mesh node across all 42 GLBs while strictly
     preserving every articulated creature joint node, hierarchy, and float32 translation.
  3. Downscales fire_hearth_00..15.png (256x256 -> 128x128 RGBA) via straight-alpha Lanczos-3.
  4. Removes unused assets (box.usdz, decor_snow_drift.glb) and updates models/manifest.json.
  5. Losslessly fast-starts bgm_christmas_waltz.m4a (moves moov ahead of mdat, updates stco/co64).
  6. Runs strict glTF 2.0 binary, geometry, normal, color, AABB, and joint validation on all 42 GLBs.
"""
from collections import Counter, defaultdict
import json
import math
from math import cos, pi, sin, sqrt, tau
import os
from pathlib import Path
import re
import struct
import sys
import zlib

REPO = Path(__file__).resolve().parents[2]
TOOLS_DIR = REPO / "tools"
ASSETS_DIR = REPO / "app/src/main/assets"
MODELS_DIR = ASSETS_DIR / "models"
TEXTURES_DIR = ASSETS_DIR / "textures"
AUDIO_DIR = ASSETS_DIR / "audio"

sys.path.insert(0, str(TOOLS_DIR))
import generate_christmas_models as gen  # read-only procedural Mesh/math primitives

# Re-export short aliases from generator (read-only)
O, X, Y, Z = gen.O, gen.X, gen.Y, gen.Z
SNOW, IVORY, ICE, BLUE = gen.SNOW, gen.IVORY, gen.ICE, gen.BLUE
RED, RUBY, WINE, PINK = gen.RED, gen.RUBY, gen.WINE, gen.PINK
PINE, FIR, JADE, MINT = gen.PINE, gen.FIR, gen.JADE, gen.MINT
GOLD, BRASS, HONEY, ORANGE = gen.GOLD, gen.BRASS, gen.HONEY, gen.ORANGE
DARK, WOOD, BARK, COOKIE = gen.DARK, gen.WOOD, gen.BARK, gen.COOKIE
MAT, METAL = gen.MAT, gen.METAL
SHIMMER, FAIRY, ICING = gen.SHIMMER, gen.FAIRY, gen.ICING
GREEN, VELVET, LACQUER = gen.GREEN, gen.VELVET, gen.LACQUER
FROST, BERRY, LIGHTS = gen.FROST, gen.BERRY, gen.LIGHTS
add, sub, mul, dot, cross, unit = gen.add, gen.sub, gen.mul, gen.dot, gen.cross, gen.unit
angles, polar, xy, bounds, tint, float3 = (
    gen.angles, gen.polar, gen.xy, gen.bounds, gen.tint, gen.float3,
)
Mesh, bevel, candy_finish, bethlehem = gen.Mesh, gen.bevel, gen.candy_finish, gen.bethlehem
ease, snow_tint, snow_patch = gen.ease, gen.snow_tint, gen.snow_patch


# ---------------------------------------------------------------------------
# 1. Material Bucket Definitions (Standard glTF 2.0 PBR, zero extensions)
# ---------------------------------------------------------------------------
BUCKET_DEFS = {
    "opt_matte": dict(
        name="opt_matte",
        pbrMetallicRoughness=dict(
            metallicFactor=0.0, roughnessFactor=0.68, baseColorFactor=[1, 1, 1, 1]
        ),
    ),
    "opt_fireplace_matte": dict(
        name="opt_fireplace_matte",
        pbrMetallicRoughness=dict(
            metallicFactor=0.0, roughnessFactor=0.76, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[0.018, 0.012, 0.008],
    ),
    "opt_foliage_matte": dict(
        name="opt_foliage_matte",
        pbrMetallicRoughness=dict(
            metallicFactor=0.0, roughnessFactor=0.66, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[0.025, 0.065, 0.032],
    ),
    "opt_snow": dict(
        name="opt_snow",
        pbrMetallicRoughness=dict(
            metallicFactor=0.0, roughnessFactor=0.50, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[0.32, 0.38, 0.46],
    ),
    "opt_floor_snow": dict(
        name="opt_floor_snow",
        pbrMetallicRoughness=dict(
            metallicFactor=0.02, roughnessFactor=0.43, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[0.42, 0.48, 0.56],
    ),
    "opt_ledge_snow": dict(
        name="opt_ledge_snow",
        pbrMetallicRoughness=dict(
            metallicFactor=0.02, roughnessFactor=0.43, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[0.44, 0.50, 0.58],
    ),
    "opt_icicle_opaque": dict(
        name="opt_icicle_opaque",
        pbrMetallicRoughness=dict(
            metallicFactor=0.22, roughnessFactor=0.10, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[0.35, 0.72, 0.95],
    ),
    "opt_metallic": dict(
        name="opt_metallic",
        pbrMetallicRoughness=dict(
            metallicFactor=0.76, roughnessFactor=0.20, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[0.14, 0.10, 0.04],
    ),
    "opt_fireplace_metal": dict(
        name="opt_fireplace_metal",
        pbrMetallicRoughness=dict(
            metallicFactor=0.74, roughnessFactor=0.28, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[0.05, 0.03, 0.01],
    ),
    "opt_emissive_warm": dict(
        name="opt_emissive_warm",
        pbrMetallicRoughness=dict(
            metallicFactor=0.06, roughnessFactor=0.18, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[1.0, 0.84, 0.30],
    ),
    "opt_emissive_fire": dict(
        name="opt_emissive_fire",
        pbrMetallicRoughness=dict(
            metallicFactor=0.05, roughnessFactor=0.24, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[1.0, 0.30, 0.08],
    ),
    "opt_emissive_ruby": dict(
        name="opt_emissive_ruby",
        pbrMetallicRoughness=dict(
            metallicFactor=0.12, roughnessFactor=0.16, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[1.0, 0.15, 0.14],
    ),
    "opt_emissive_cool": dict(
        name="opt_emissive_cool",
        pbrMetallicRoughness=dict(
            metallicFactor=0.10, roughnessFactor=0.22, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[0.35, 0.92, 1.0],
    ),
    "opt_emissive_violet": dict(
        name="opt_emissive_violet",
        pbrMetallicRoughness=dict(
            metallicFactor=0.0, roughnessFactor=0.80, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[0.55, 0.23, 1.0],
    ),
    "opt_emissive_bulbs": dict(
        name="opt_emissive_bulbs",
        pbrMetallicRoughness=dict(
            metallicFactor=0.08, roughnessFactor=0.18, baseColorFactor=[1, 1, 1, 1]
        ),
        emissiveFactor=[0.42, 0.36, 0.28],
    ),
    "opt_blend_glass": dict(
        name="opt_blend_glass",
        pbrMetallicRoughness=dict(
            metallicFactor=0.0, roughnessFactor=0.12, baseColorFactor=[1, 1, 1, 0.17]
        ),
        alphaMode="BLEND",
    ),
    "opt_blend_steam": dict(
        name="opt_blend_steam",
        pbrMetallicRoughness=dict(
            metallicFactor=0.0, roughnessFactor=0.42, baseColorFactor=[1, 1, 1, 0.37]
        ),
        alphaMode="BLEND",
    ),
    "opt_blend_frost": dict(
        name="opt_blend_frost",
        pbrMetallicRoughness=dict(
            metallicFactor=0.0, roughnessFactor=0.42, baseColorFactor=[1, 1, 1, 0.52]
        ),
        alphaMode="BLEND",
    ),
    "opt_blend_chimney_steam": dict(
        name="opt_blend_chimney_steam",
        pbrMetallicRoughness=dict(
            metallicFactor=0.0, roughnessFactor=0.42, baseColorFactor=[1, 1, 1, 0.73]
        ),
        emissiveFactor=[0.53, 0.48, 0.42],
        alphaMode="BLEND",
    ),
}

MATTE_MATS = {
    "velvet", "festive_pine", "festive_red", "plush_velvet", "fur_warm", "fur_cream",
    "cookie_warm", "terracotta", "cream_stone", "soot_brick", "soot_bounce",
    "charred_bark", "tangerine", "night", "candle_ivory",
}
SNOW_MATS = {
    "snow_tip", "snowman_snow", "fox_snow", "penguin_white", "plush_fur",
    "floor_snow", "ledge_snow",
}
METAL_MATS = {
    "gold_shimmer", "polished", "festive_red_metal", "sapphire",
    "antique_bronze", "wrought_iron", "berry_glow",
}
BULB_MATS = {"bulb_gold", "bulb_ruby", "bulb_cyan", "bulb_emerald", "bulb_amber", "fairy_gold"}


def classify_material(model_name, node_name, mat_name):
    """Map an original (or already-optimized) material name to its target PBR bucket."""
    if mat_name in BUCKET_DEFS:
        return mat_name

    # Dedicated per-model budgets ensuring visual fidelity + strict draw-call targets
    if model_name == "decor_floor_snow_blanket":
        return "opt_floor_snow"

    if model_name == "decor_ledge_snow":
        if mat_name == "icicle_crystal":
            return "opt_icicle_opaque"
        return "opt_ledge_snow"

    if model_name == "decor_ceiling_garland":
        if mat_name in BULB_MATS:
            return "opt_emissive_bulbs"
        if mat_name in METAL_MATS:
            return "opt_metallic"
        return "opt_foliage_matte"

    if model_name == "prop_fireplace":
        if mat_name == "bulb_gold":
            return "opt_emissive_warm"
        if mat_name in ("hearth_ember", "coal_ember", "bulb_ruby", "bulb_amber"):
            return "opt_emissive_fire"
        if mat_name in METAL_MATS:
            return "opt_fireplace_metal"
        return "opt_fireplace_matte"

    if model_name in ("prop_glowing_tree", "prop_xmas_tree"):
        if mat_name in BULB_MATS:
            return "opt_emissive_bulbs"
        if mat_name in SNOW_MATS:
            return "opt_snow"
        if mat_name in METAL_MATS:
            return "opt_metallic"
        return "opt_foliage_matte"

    if model_name == "prop_gingerbread_house":
        if mat_name == "chimney_steam":
            return "opt_blend_chimney_steam"
        if mat_name in ("window_honey", "coal_ember"):
            return "opt_emissive_warm"
        if mat_name in SNOW_MATS:
            return "opt_snow"
        return "opt_matte"

    if model_name == "prop_gift_box":
        if mat_name in METAL_MATS or mat_name in BULB_MATS:
            return "opt_metallic"
        return "opt_matte"

    # Articulated creatures — preserve EVERY joint node & signature moving lights
    if model_name == "prop_christmas_elf":
        if node_name == "arm_r":
            if mat_name == "elf_lantern":
                return "opt_emissive_warm"
            if mat_name in METAL_MATS:
                return "opt_metallic"
        return "opt_matte"

    if model_name == "prop_reindeer":
        if node_name == "head" and mat_name == "rudolph_nose":
            return "opt_emissive_ruby"
        return "opt_matte"

    if model_name == "prop_gingerbread_man":
        if node_name == "body" and mat_name in ("berry_glow", "bulb_emerald"):
            return "opt_metallic"
        return "opt_matte"

    if model_name == "prop_penguin":
        if node_name == "head" and mat_name in SNOW_MATS:
            return "opt_snow"
        return "opt_matte"

    if model_name == "prop_snowman":
        if mat_name in SNOW_MATS:
            return "opt_snow"
        return "opt_matte"

    if model_name == "prop_arctic_fox":
        if node_name == "tail":
            return "opt_snow" if mat_name in SNOW_MATS else "opt_snow"
        if mat_name in SNOW_MATS:
            return "opt_snow"
        return "opt_matte"

    # Multi-bulb static props
    if model_name in ("prop_fairy_lights", "prop_music_box"):
        if mat_name in BULB_MATS:
            return "opt_emissive_bulbs"
        if mat_name in METAL_MATS:
            return "opt_metallic"
        return "opt_matte"

    # Blend surfaces (genuine glass/steam/frost only)
    if mat_name == "glass":
        return "opt_blend_glass"
    if mat_name == "steam":
        return "opt_blend_steam"
    if mat_name == "frost":
        return "opt_blend_frost"
    if mat_name == "chimney_steam":
        return "opt_blend_chimney_steam"

    # Accessories (instanced multiple times — keep crisp & lean)
    if model_name in ("prop_santa_hat", "prop_mini_stocking"):
        if mat_name in SNOW_MATS:
            return "opt_snow"
        if mat_name in METAL_MATS:
            return "opt_metallic"
        return "opt_matte"

    # General elements & props
    if mat_name in ("bulb_gold", "fairy_gold", "elf_lantern", "window_honey", "gold", "rune"):
        return "opt_emissive_warm"
    if mat_name in ("fire", "ruby", "rudolph_nose", "hearth_ember", "coal_ember", "bulb_ruby", "bulb_amber"):
        return "opt_emissive_fire"
    if mat_name in ("ice", "mint", "snow_crystal", "fox_tail_ice", "bulb_cyan", "bulb_emerald"):
        return "opt_emissive_cool"
    if mat_name == "violet":
        return "opt_emissive_violet"
    if mat_name in SNOW_MATS:
        if model_name in ("prop_cocoa", "elem_snow", "elem_frost"):
            return "opt_snow"
        return "opt_matte"
    if mat_name in METAL_MATS:
        return "opt_metallic"
    return "opt_matte"


# ---------------------------------------------------------------------------
# 2. Parametric Low-Poly Builders for the 7 Over-Tessellated Models
# ---------------------------------------------------------------------------
def crystal_opt(m, p, u, normal, r, phase, mat="snow_crystal"):
    """Crisp 5-point frost glint crystal (10 tris, closed manifold)."""
    v = cross(normal, u)
    rim = []
    for l, a in enumerate(angles(5, phase)):
        d = r * (0.78 if l % 2 else 1.0)
        rim.append(add(add(p, mul(normal, 1.0)), add(mul(u, d * cos(a)), mul(v, d * 0.78 * sin(a)))))
    top_pt = add(p, mul(normal, 4.3))
    bot_pt = sub(p, mul(normal, 3.0))
    for l, b in enumerate(rim):
        m.tri(rim[l - 1], b, top_pt, SNOW if l % 2 else ICE, mat)
        m.tri(b, rim[l - 1], bot_pt, ICE, mat)


def build_floor_snow_blanket_opt():
    """Exact 1.500x0.075x1.150m pillowed snow blanket (<=1,100 tris, 1 opaque prim)."""
    m = Mesh()
    pillows = [
        (-488, -85, 204, 132, 38), (-289, -235, 213, 145, 59), (11, -352, 187, 113, 42),
        (294, -182, 276, 135, 52), (468, 58, 200, 146, 39), (-78, -42, 305, 137, 67),
        (-319, 176, 248, 126, 46), (106, 213, 207, 132, 55), (324, 329, 185, 111, 31),
        (-169, 365, 212, 111, 35),
    ]

    def sample(a, t):
        r = t * (1 + 0.078 * sin(3 * a - 0.68) + 0.060 * cos(5 * a + 0.8)
                 + 0.041 * sin(8 * a - 1) + 0.023 * cos(13 * a))
        x, z = 730 * r * cos(a), 542 * r * sin(a)
        wind = z + 0.16 * x + 42 * sin(0.011 * x + 0.002 * z)
        deposits = [h * math.exp(-((x - u) / w) ** 2 - ((wind - v) / d) ** 2)
                    for u, v, w, d, h in pillows]
        peak, second = sorted(deposits, reverse=True)[:2]
        height = sum(h ** 5 for h in deposits) ** 0.2
        y = (height + 9 + 4 * sin(0.019 * wind + 0.007 * x)) * ease((1 - t) / 0.29)
        value = ease(y / 64) * (1 - 0.52 * (second / max(1, peak)) ** 2)
        return (x, y, z), snow_tint(value)

    n, rings = 34, 12
    top = [[sample(a, j / rings) for a in angles(n)] for j in range(rings, 0, -1)] + [[sample(0, 0)]]
    snow_patch(m, top, "floor_snow", "C6E6FA")

    candidates = [(k, j) for k in range(2, rings - 1) for j in range(n) if top[k][j][0][1] > 26]
    distance = {ij: 1e6 for ij in candidates}
    for i in range(18):
        k, j = max(candidates, key=lambda ij: distance[ij] * top[ij[0]][ij[1]][0][1] ** 1.4)
        p = top[k][j][0]
        u = unit(sub(top[k + 1][j][0], top[k - 1][j][0]))
        normal = unit(cross(u, sub(top[k][(j + 1) % n][0], top[k][j - 1][0])))
        crystal_opt(m, p, u, normal, 19 + i % 7 if i % 3 == 0 else 8 + i % 5, i * 2.399, "floor_snow")
        for a, b in candidates:
            q = top[a][b][0]
            distance[a, b] = min(distance[a, b], (p[0] - q[0]) ** 2 + (p[2] - q[2]) ** 2)
    return m


def icicle_opt(m, x, z, length, seed):
    """Crisp 4-sided fluted opaque icy crystal icicle (16 tris, closed manifold)."""
    w = 12 + 0.087 * length
    rows = [[(x, -length, z)]]
    for i, (y, r) in enumerate([(-0.46 * length, 0.48), (-2.0, 1.0)]):
        row = []
        for j, a in enumerate(angles(4, seed + 0.14 * (i - 1))):
            radius = w * r * (0.86 if j % 2 else 1.0)
            row.append((x + radius * cos(a), y, z + 0.45 * radius * sin(a)))
        rows.append(row)
    rows.append([(x, 10.0, z)])
    m.skin(rows, [SNOW, "88E2FF", "CEF7FF", SNOW], "icicle_crystal", smooth=False)


def build_ledge_snow_opt():
    """Exact 1.880x0.230x0.280m ledge snow + 20 OPAQUE icicles (<=1,200 tris, 2 OPAQUE prims)."""
    m = Mesh()
    x_steps = 32
    rows = [[(-940.0, 0.0, 105.0)]]
    for i in range(1, x_steps):
        x = -940.0 + 1880.0 * i / x_steps
        edge = ease((940.0 - abs(x)) / 110.0)
        curl = 10 + 8 * (0.5 + 0.5 * cos(x * 0.068 + 0.82 * sin(0.017 * x))) + 4 * (0.5 + 0.5 * sin(0.033 * x))
        front = 140.0 - 1.6 * (1 - cos(0.064 * x))
        profile = []
        for z in (-140, -110, -58, 5, 58, 104, 128):
            v = z + 31 * sin(0.012 * x) + 17 * cos(0.021 * x)
            wind = 17 * sin(0.013 * x - 0.011 * z) + 8 * cos(0.027 * x + 0.014 * z)
            ridge = 19 * math.exp(-((v - 45) / 48) ** 2) + 15 * math.exp(-((v + 54) / 58) ** 2)
            h = (51 + wind + ridge) * ease((z + 140) / 101.0) * (1 - 0.72 * ease((z - 78) / 64.0))
            profile.append((z, h))
        profile += [
            (front, 1.0),
            (126.0, -curl),
            (112.0, -curl * 0.30),
            (105.0, 0.0),
        ]
        rows.append([
            (x, y * edge, 105.0 + (z - 105.0) * math.sqrt(edge if z < 105 else ease((940.0 - abs(x)) / 56.0)))
            for z, y in profile
        ])
    rows.append([(940.0, 0.0, 105.0)])
    scale = 90.0 / max(y for row in rows for _, y, _ in row)
    rows = [[(x, y * scale if y > 0 else y, z) for x, y, z in row] for row in rows]
    g = m.group()
    section_size = len(rows[1])
    for a, b in zip(rows, rows[1:]):
        for j in range(section_size):
            points = [a[j % len(a)], b[j % len(b)]]
            if len(b) > 1:
                points.append(b[j - 1])
            if len(a) > 1:
                points.append(a[j - 1])
            colors = [snow_tint(0.17 + 0.83 * ease((y + 16) / 89.0)) for _, y, _ in points]
            emit = m.tri if len(points) == 3 else m.quad
            emit(*points, colors, "ledge_snow", g if j else 0)

    # 10 surface frost glints merged into ledge_snow
    for i in range(10):
        k = 3 + int(i * (x_steps - 6) / 9)
        j = max(range(2, 6), key=lambda idx: rows[k][idx][1] if rows[k][idx][1] < 85 else -1)
        p = rows[k][j]
        u = unit(sub(rows[k + 1][j], rows[k - 1][j]))
        normal = unit(cross(sub(rows[k][j + 1], rows[k][j - 1]), u))
        crystal_opt(m, p, u, normal, 9 + 4 * (i % 3), i * 2.399, "ledge_snow")

    # All 20 icicles preserved along the front lip (exact -140mm max drop)
    lengths = (61, 111, 83, 52, 133, 96, 68, 48, 117, 76, 140, 87, 56, 105, 124, 65, 79, 137, 94, 54)
    for i, length in enumerate(lengths):
        x = -857 + 1714 * i / 19 + 17 * sin(i * 2.42)
        if i in (0, 19):
            x = (-1 if i == 0 else 1) * (875 - 12 - 0.087 * length)
        icicle_opt(m, x, 125.5 + 0.45 * sin(i * 3.74), length, 0 if i in (0, 19) else 1.71 * i)
    return m


def satin_opt(m, path, across, widths, thickness, fork=0):
    """Crisp 4-sided beveled satin ribbon (50% fewer tris than 8-sided, sharp highlights)."""
    profile = [(1.0, 0.0), (0.0, 1.25), (-1.0, 0.0), (0.0, -1.25)]
    rows = []
    for i, p in enumerate(path):
        t = unit(sub(path[min(i + 1, len(path) - 1)], path[max(0, i - 1)]))
        v = unit(cross(across, t))
        u = cross(t, v)
        row = []
        for a, b in profile:
            inset = fork * (1 - abs(a)) if i == len(path) - 1 else 0
            row.append(add(sub(p, mul(t, inset)), add(mul(u, widths[i] * a), mul(v, thickness * b))))
        rows.append(row)
    g = m.group()
    for lo, hi in zip(rows, rows[1:]):
        for j in range(4):
            c = HONEY if j in (0, 2) else ("F2A82D" if j == 1 else GOLD)
            m.quad(lo[j - 1], hi[j - 1], hi[j], lo[j], c, SHIMMER, g)
    m.cap(rows[0], BRASS, SHIMMER)
    if fork:
        # Close each side of the V-notch cleanly without spanning across the notch
        m.tri(rows[-1][1], rows[-1][0], rows[-1][3], GOLD, SHIMMER)
        m.tri(rows[-1][3], rows[-1][2], rows[-1][1], GOLD, SHIMMER)
    else:
        m.cap(rows[-1][::-1], GOLD, SHIMMER)


def build_gift_box_opt():
    """Exact 240x235x240mm beveled gift box + 8-petal gold bow + tag (<=2,200 tris, 2 prims)."""
    m = Mesh()
    bevel(m, (0, 66, 0), (220, 132, 220), 5, RUBY, VELVET, corner=10)
    bevel(m, (0, 130, 0), (222, 8, 222), 1.6, WINE, VELVET, corner=9)
    bevel(m, (0, 148, 0), (232, 30, 232), 4, RED, VELVET, corner=11)
    for a in angles(4, pi / 2):
        def face(x, y, d):
            return add(polar(d, a, y), polar(x, a - pi / 2))
        for h, w, d in [(12, 204, 110), (138, 214, 116), (158, 211, 116)]:
            m.box(face(0, h, d), (w, 1.6, 1.4), GOLD, SHIMMER, yaw=a - pi / 2)
        for sign in (-1, 1):
            x = 69 * sign
            for b in angles(3, pi / 6):
                m.box(face(x, 63, 110.6), (25, 1.9, 1.2), GOLD, SHIMMER, roll=b, yaw=a - pi / 2)
            m.gem(face(x, 63, 111), 4.0, HONEY, SHIMMER)
    for a in (0, pi / 2):
        half = [(1, 109), (8, 112), (126, 112), (136, 118), (159, 118),
                (165, 111), (170 if a == 0 else 165, 24)]
        path = [polar(d, a, y) for y, d in half] + [polar(-d, a, y) for y, d in reversed(half)]
        satin_opt(m, path, polar(1, a - pi / 2), [19] * len(path), 1.9)
    for sign in (-1, 1):
        path = [
            (sign * x, y, z) for x, y, z in [
                (7, 174, 6), (36, 170, 68), (48, 166.5, 111), (49, 161, 119.3),
                (49, 139, 119.6), (49, 131, 115.2), (48, 118, 112.7), (44, 80 + sign * 6, 112.9),
            ]
        ]
        satin_opt(m, path, X, [9, 14.5, 15.2, 15.8, 16, 16, 17, 19], 1.95, fork=15)
    for inner in (False, True):
        for k, a in enumerate(angles(4, (0.09 if inner else pi / 4) + 0.04)):
            length = (64 if inner else 102) * (1 + 0.035 * cos(k * 4))
            height = (63 if inner else 44) * (1 + 0.055 * sin(k * 4))
            path, widths = [], []
            for i in range(9):
                t = i / 8
                r = 6 + length * sin(pi * t) ** 1.1
                h = 173 + height * (sin(pi * t) ** 0.65) * (0.56 + 0.61 * cos(pi * t)) + (6 if inner else 0)
                path.append(add(polar(r, a, h), polar((t - 0.5) * 13, a + pi / 2)))
                widths.append((10 if inner else 11) + (9 if inner else 12) * sin(pi * t) ** 0.7)
            satin_opt(m, path, polar(1, a + pi / 2), widths, 2.6)
    m.ball((0, 197, 0), (24, 23, 22), GOLD, SHIMMER, 8, 4)
    m.pipe([(0, 180, -13), (0, 212, -16), (0, 219, 0), (0, 212, 16), (0, 178, 13)],
           6, HONEY, SHIMMER, 4)
    a, scale = -0.215, 0.76

    def tag(x, y, z):
        return (94 + scale * (x * cos(a) - (y - 21) * sin(a)),
                118 + scale * (x * sin(a) + (y - 21) * cos(a)), z)

    m.pipe([(3, 186, 19), (32, 175, 55), (66, 168, 95), (82, 161, 116.5),
            (86, 148, 118.5), (91, 132, 117), tag(0, 21, 115.3)], 1.25, GOLD, SHIMMER, 4)
    outline = [(-19, -29), (19, -29), (19, 17), (8, 30), (-8, 30), (-19, 17)]
    m.plaque([tag(x, y, 0)[:2] for x, y in outline], 113.5, 3.5 * scale, SNOW, FROST)
    m.ring(tag(0, 21, 115.2), 3.2 * scale, 1.15 * scale, GOLD, SHIMMER, 6, 3, True)
    m.ball(tag(0, -5, 115), mul((12, 12, 2.4), scale), RUBY, LACQUER, 8, 3)
    m.star(tag(0, -5, 116.6), 8 * scale, 5, HONEY, "bulb_gold", phase=pi / 2 + a)
    return m


def garland_bow_opt(m, x):
    """Crisp 4-sided velvet & gold garland bow preserving exact silhouette."""
    def ribbon(path, across, widths, fork=False):
        profile = [(1, 0), (0, 10), (-1, 0), (0, -10)]
        rows = []
        for i, p in enumerate(path):
            t = unit(sub(path[min(i + 1, len(path) - 1)], path[max(0, i - 1)]))
            v = unit(cross(across, t))
            u = cross(t, v)
            row = []
            for a, b in profile:
                inset = 36 * (1 - abs(a)) if fork and i == len(path) - 1 else 0
                row.append(add(sub(p, mul(t, inset)), add(mul(u, widths[i] * a), mul(v, b))))
            rows.append(row)
        g = m.group()
        for lo, hi in zip(rows, rows[1:]):
            for j in range(4):
                trim = j == 0
                c = HONEY if trim else (RED if j in (1, 2) else RUBY)
                m.quad(lo[j - 1], hi[j - 1], hi[j], lo[j], c, SHIMMER if trim else VELVET, g)
        m.cap(rows[0], BRASS, SHIMMER)
        if fork:
            m.tri(rows[-1][1], rows[-1][0], rows[-1][3], GOLD, SHIMMER)
            m.tri(rows[-1][3], rows[-1][2], rows[-1][1], GOLD, SHIMMER)
        else:
            m.cap(rows[-1][::-1], GOLD, SHIMMER)

    for s in (-1, 1):
        def at(u, v, w):
            return x + s * u, v, 80 + w
        loop = [at(9, 0, -21), at(145, 42, -16), at(120, 12, 50), at(8, -3, 25)]
        ribbon(loop, (0, 1, 0.34), [20, 66, 56, 20])
        ribbon([at(8, -8, 1), at(62, -110, 18), at(118, -212 + s * 13, 42)],
               mul(X, s), [23, 40, 49], fork=True)
    m.ball((x, 0, 106), (45, 47, 46), GOLD, SHIMMER, 4, 2)


def build_ceiling_garland_opt():
    """Exact 4.20x0.68x0.26m 3-arch ceiling garland (<=1,800 tris, 3 prims)."""
    m = Mesh()
    knots = (-2050, -683, 683, 2050)
    for arch, (left, right) in enumerate(zip(knots, knots[1:])):
        span = right - left
        a = 815
        half = span / (2 * a)

        def frame(t):
            u = math.asinh((2 * t - 1) * math.sinh(half))
            p = ((left + right) * 0.5 + a * u, a * (math.cosh(u) - math.cosh(half)), 0)
            tangent = unit((1, math.sinh(u), 0))
            return p, tangent, cross(Z, tangent)

        def radial(up, angle):
            return add(mul(up, cos(angle)), mul(Z, sin(angle)))

        core = [frame(i / 5)[0] for i in range(6)]
        core[0] = add(core[0], (-61, 26, 0))
        core[-1] = add(core[-1], (61, 26, 0))
        m.pipe(core, [0] + [78] * 4 + [0], PINE, GREEN, 4)

        for i in range(6):
            p, tangent, up = frame((i + 0.5) / 6)
            for j in range(3):
                seed = 2.39 * i + 4.77 * j + arch
                angle = j * tau / 3 + 0.76 * (i % 2) + 0.26 * sin(seed) + arch * 0.23
                out = radial(up, angle)
                along = mul(tangent, (1 if i < 3 else -1) * (185 + 25 * cos(seed)))
                root = add(sub(p, mul(along, 0.16)), mul(out, 21))
                shoulder = add(add(p, mul(along, 0.36)), mul(out, 64))
                tip = add(add(p, along), mul(radial(up, angle + 0.19 * sin(seed)), 114 + 14 * sin(seed * 3)))
                m.pipe([root, shoulder, tip], [0, 74 + 7 * cos(seed), 0],
                       [PINE, FIR if (j + i) % 2 else JADE, JADE if j % 3 else "52ED9A"], GREEN, 3)

        p, tangent, up = frame(0.5)
        for j in range(2):
            out = radial(up, 0.36 + j * pi)
            m.pipe([add(p, mul(tangent, -68)), add(p, mul(out, 64)),
                    add(add(p, mul(out, 116)), mul(tangent, 74))],
                   [0, 62, 0], [PINE, FIR, JADE], GREEN, 3)

        for phase, c, mat in [(0, GOLD, SHIMMER), (pi, RED, LACQUER)]:
            coil = []
            for i in range(8):
                p, _, up = frame(i / 7)
                radius = 35 if i in (0, 7) else 86 if i in (1, 6) else 104
                coil.append(add(p, mul(radial(up, phase + 3 * tau * i / 7), radius)))
            m.pipe(coil, [0] + [18] * 6 + [0], c, mat, 3)

        for i in range(8):
            p, _, up = frame(0.10 + 0.80 * i / 7)
            out = radial(up, (1.08, 2.28, 1.42, 2.56, 1.31, 2.02)[i % 6])
            c, mat = LIGHTS[i % 4]
            m.pipe([add(p, mul(out, d)) for d in (40, 124, 147)], [0, 32, 0], c, mat, 3)

        for i in range(4):
            u = (2 * (i + 0.5) / 4 - 1) * half
            p = (left + span * (i + 0.5) / 4, a * (math.cosh(u) - math.cosh(half)), 24)
            k = (4 * arch + i) % 3
            q = add(p, (0, -(195, 168, 207, 174)[i], 0))
            m.pipe([p, add(q, (0, (44, 56, 29)[k], 0))], 5, GOLD, SHIMMER, 3)
            if k == 0:
                gen.garland_star(m, q)
            elif k == 1:
                m.ball(q, 55, RUBY, LACQUER, 4, 2)
                m.pipe([add(q, (0, 42, 0)), add(q, (0, 66, 0))], [18, 12], GOLD, SHIMMER, 3)
            else:
                lip = add(q, (0, -34, 0))
                m.lathe(lip, [(0, 59), (16, 54), (34, 40), (74, 30), (86, 0)],
                        [BRASS, HONEY, GOLD, GOLD, HONEY], SHIMMER, 4)
                m.gem(add(lip, (0, -5, 0)), 18, BRASS, SHIMMER)
    for x in knots:
        garland_bow_opt(m, x)
    return m


def peppermint_opt(m, p, r, side=0):
    """8-wedge red & vanilla peppermint pinwheel (48 tris)."""
    u, v = polar(1, side), polar(1, side + pi / 2)

    def q(a, d, h):
        return add(p, add(add(mul(u, r * d * cos(a)), (0, r * d * sin(a), 0)), mul(v, r * h)))

    for i, a in enumerate(angles(8)):
        b = a + pi / 4
        c, mat = (RED, VELVET) if i % 2 else (SNOW, ICING)
        m.tri(q(0, 0, 0.44), q(a, 1.0, 0.20), q(b, 1.0, 0.20), c, mat)
        m.quad(q(a, 1.0, 0.20), q(a, 1.0, -0.28), q(b, 1.0, -0.28), q(b, 1.0, 0.20), c, mat)
        m.tri(q(0, 0, -0.28), q(b, 1.0, -0.28), q(a, 1.0, -0.28), c, mat)


def gumdrop_opt(m, p, r, c):
    m.lathe(p, [(0, r), (0.72 * r, 0.88 * r), (1.26 * r, 0)],
            [tint(c, 0.78), c, IVORY], candy_finish(c), 5)


def build_gingerbread_house_opt():
    """Exact 300x280x240mm frosted gingerbread cottage (<=4,500 tris, 4 prims)."""
    m = Mesh()
    bevel(m, (0, 6, 8), (294, 12, 234), 3, COOKIE, "cookie_warm", corner=21)
    bevel(m, (0, 14, 8), (300, 13, 240), 4, SNOW, ICING, corner=23)
    m.plaque([(-104, 17), (104, 17), (104, 129), (0, 207), (-104, 129)], -6, 164, COOKIE, "cookie_warm")

    # 4 corner candy-cane columns + under-eave piping + yard gumdrops
    for s in (-1, 1):
        for z in (-88, 76):
            p = (s * 103, 18, z)
            rows = [[add(p, polar(9, a - j * 1.15, 21.6 * j)) for a in angles(6)] for j in range(6)]
            g = m.group()
            for lo, hi in zip(rows, rows[1:]):
                for j in range(6):
                    white = j % 2 == 0
                    m.quad(lo[j - 1], hi[j - 1], hi[j], lo[j], SNOW if white else RED, ICING if white else VELVET, g)
            m.cap(rows[0], RED, VELVET)
            m.cap(rows[-1][::-1], SNOW, ICING)
        m.pipe([(-103 + j * 25.75, 124 - 6 * (j % 2), -6 + s * 84) for j in range(9)], 3.8, SNOW, ICING, 3)
        for i, x in enumerate((48, 76, 108)):
            gumdrop_opt(m, (x * s, 20, 95 + 4 * sin(i)), 8.5 + i % 2 * 1.5, [JADE, RED, GOLD][i])
        for z, c in [(-55, JADE), (0, RED), (55, GOLD)]:
            m.gem((s * 119, 24, z), (9, 9, 9), c, candy_finish(c))

    for i, (x, z) in enumerate([(-9, 96), (8, 96), (-1, 107), (-9, 117), (8, 117)]):
        c = [RED, JADE, GOLD, BLUE, RED][i]
        m.gem((x, 21, z), (8, 3.8, 6), c, candy_finish(c))

    # Glowing windows + fanlight + arched door + wreath
    for a in angles(4):
        side = abs(sin(a)) > 0.5
        for sign in (-1, 1):
            x = sign * (40 if side else 64)
            d = 104 if side else (76 if cos(a) > 0 else 88)

            def pane(u, y, z):
                return add(polar(d + z, a + pi / 2, y), polar(x + u, a))

            for h, w, height, offset, depth, c, mat in [
                (75, 49, 59, 1, 6, BARK, MAT), (75, 41, 51, 5, 4, HONEY, "window_honey"),
                (75, 4, 53, 9, 4, WOOD, MAT), (78, 44, 4, 9, 4, WOOD, MAT),
                (45, 56, 7, 8, 11, IVORY, ICING), (105, 52, 6, 7, 10, SNOW, ICING),
            ]:
                m.box(pane(0, h, offset), (w, height, depth), c, mat, yaw=a)
            for j in (-1, 1):
                m.pipe([pane(23 * j, 47, 6), pane(23 * j, 104, 6)], 2.4, IVORY, ICING, 3)
            m.pipe([pane(j * 12, 109 - 4 * (j % 2), 7) for j in range(-2, 3)], 2.8, SNOW, ICING, 3)

    m.pipe([(0, 149, 75), (0, 149, 81)], 23, BARK, n=10)
    m.pipe([(0, 149, 81), (0, 149, 84)], 20, HONEY, "window_honey", 10)
    m.ring((0, 149, 84), 21, 3.7, SNOW, ICING, 10, 4, True)
    for a in (0, pi / 2):
        m.box((0, 149, 86), (39, 3.7, 3), WOOD, roll=a)
    m.gem((0, 149, 88), 4, GOLD, SHIMMER)

    def door(r):
        return [(-r, 17), (r, 17)] + [(r * cos(a * pi / 6), 73 + r * sin(a * pi / 6)) for a in range(7)]

    m.plaque(door(31), 80, 10, BARK)
    m.plaque(door(24), 86, 4, GOLD, "window_honey")
    m.box((0, 37, 89), (47, 39, 3), ORANGE, "coal_ember")
    for x in (-21, 0, 21):
        m.box((x, 37, 91), (2, 38, 2), COOKIE, "cookie_warm")
    m.box((0, 56, 91), (46, 4, 3), BARK)
    m.pipe([(x, y, 89) for x, y in door(30)[1:] + [door(30)[0]]], 4.6, IVORY, ICING, 4)
    m.ring((0, 77, 92), 13, 4.6, FIR, GREEN, 8, 4, True)
    for i, a in enumerate(angles(5)):
        m.gem(add((0, 77, 96), xy(13, a)), 3.0, RED if i % 2 else JADE, BERRY if i % 2 else GREEN)
    m.gem((15, 47, 95), 4.5, GOLD, SHIMMER)

    # Frosted roof + gables + scalloped eaves + chimney + soft steam
    candy = [RED, JADE, GOLD, "FF5592", BLUE]
    for s in (-1, 1):
        m.box((s * 65, 166, -8), (166, 16, 193), BARK, roll=-s * 0.616)
    xs = [-140, -135, -100, -52, 0, 52, 100, 135, 140]

    def roof_y(x):
        return 232 - 0.70 * abs(x) - max(0, abs(x) - 134) * 1.65

    zs = [-110 + 34 * j for j in range(7)]  # -110 .. +94 (exact span!)
    rows = [[(x, roof_y(x) + 2.0 * sin(j * 3.1 + i * 0.9), z) for j, z in enumerate(zs)]
            for i, x in enumerate(xs)]
    g = m.group()
    for left, right in zip(rows, rows[1:]):
        for j in range(len(zs) - 1):
            m.quad(left[j], left[j + 1], right[j + 1], right[j],
                   ["F6EFED", "E6F3FF", SNOW, "F8EDDD"], ICING, g)
    perimeter = rows[0][:-1] + [row[-1] for row in rows[:-1]]
    perimeter += rows[-1][:0:-1] + [row[0] for row in rows[:0:-1]]
    under = [(x, 211 - 0.70 * abs(x) + max(0, abs(x) - 129) * 0.59, z) for x, _, z in perimeter]
    for j, top_p in enumerate(perimeter):
        m.quad(top_p, perimeter[j - 1], under[j - 1], under[j], "D5EAFA", ICING)
    for sign in (-1, 1):
        half = [p for p in under if p[0] * sign >= 0]
        for j, b in enumerate(half):
            m.tri(b, half[j - 1], (sign * 67, 164, -8), IVORY, ICING)

    for sign in (-1, 1):
        z = -8 + sign * 101
        contour = [(x, roof_y(x) - 9, z) for x in xs]
        m.pipe(contour, 10, SNOW, ICING, 4)
        for j in range(-4, 5):
            x = j * 31
            h = roof_y(x) - 9
            m.ball((x, h, z + sign * 2), (14, 15 + 2.5 * cos(j * 2.2), 9), SNOW, ICING, 4, 2)
        for x in (-97, 97):
            peppermint_opt(m, (x, roof_y(x) - 10, z + sign * 10), 12, 0 if sign > 0 else pi)
        for i in range(7):
            x, zside = 134 * sign, -96 + 30.0 * i
            h = 22 + 10 * (0.5 + 0.5 * sin(5 * i + sign))
            m.lathe((x, 136, zside), [(-h, 0), (-10, 11), (1, 10), (6, 0)],
                    ["BCE4FF", IVORY, SNOW, SNOW], ICING, 4, aspect=1.15)
            if i % 2 == 0:
                gumdrop_opt(m, (sign * 126, 142, zside), 8.5, candy[(i + sign) % 5])
        for k in range(-1, 3):
            for slope in (-1, 1):
                line = []
                for t in range(5, 126, 15):
                    zline = 68 * k + slope * (t - 60) * 0.79
                    if -104 <= zline <= 88:
                        line.append((sign * t, roof_y(t) + 1.8, zline))
                if len(line) > 1:
                    m.pipe([line[0], line[-1]], 2.9, SNOW, ICING, 3)
        m.pipe([(sign * 106, 119 - 6 * (i % 2), -86 + 27 * i) for i in range(7)], 4.0, IVORY, ICING, 3)

    m.pipe([(0, 230, -108), (0, 230, 93)], 8, SNOW, ICING, 5)
    for i in range(7):
        gumdrop_opt(m, (0, 233, -96 + 30.5 * i), 10.5, candy[i % 5])
    peppermint_opt(m, (0, 225, 105), 14)

    m.box((-72, 204, -42), (35, 62, 38), WOOD)
    for j in range(3):
        m.box((-72, 200 + 12 * j, -42), (37, 10, 40), ["B54732", "CE6533"][j % 2])
    bevel(m, (-72, 234, -42), (51, 16, 52), 4, SNOW, ICING)
    m.box((-72, 242, -42), (29, 2, 28), BARK)

    # Keep exact 280.4mm high point for identical house height fit
    for x, y, z, rx, ry, rz, dx, dz in [
        (-72, 248, -42, 8, 8.5, 8, -1, 1), (-69, 258, -45, 14, 11.5, 13, 2, -2.5),
        (-52, 265, -56, 15, 11.5, 13, 4, -2), (-39, 272.4, -63, 9.5, 8, 8.5, -2, 1.5),
    ]:
        rows_s = []
        for i in range(5):
            t = -cos(pi * i / 4)
            r = sin(pi * i / 4) * (1 + 0.14 * t)
            p = (x + dx * t, y + ry * t, z + dz * t)
            if i in (0, 4):
                rows_s.append([p])
            else:
                rows_s.append([add(p, (rx * r * cos(a), 0.8 * r * sin(3 * a + x), rz * r * sin(a)))
                               for a in angles(6)])
        m.skin(rows_s, [IVORY, "FFF9E7", SNOW, SNOW, SNOW], "chimney_steam")
    return m


def bough_opt(m, a, radius, y, width, height, seed):
    """Snow-draped pine bough with 2 lateral shoots (44 tris, watertight manifold)."""
    u, v = polar(1, a), polar(1, a + pi / 2)
    lean = 0.26 * sin(seed * 2)

    def pt(r, h, w=0):
        return add(mul(u, r * radius), add((0, y + height * h, 0), mul(v, width * (w + lean * r * r))))

    rows = [[pt(0.15, 0.92)]]
    snow = 0.34 + 0.08 * cos(seed * 2.8)
    for i, (r, h, w, t, f) in enumerate([
        (0.54, 0.74, 0.95, 0.29, 0.28),
        (0.86, 0.34, 0.56, 0.17, 0.58 + 0.08 * sin(seed)),
    ]):
        drift = 0.08 * cos(seed + i * 1.7)
        shift = t * (0.10 + 0.08 * i)
        row = []
        for sign in (1, -1):
            row.extend([
                pt(r + 0.048, h - t * (0.57 + sign * drift), sign * w),
                pt(r + shift * 0.8, h + t * (0.62 + sign * drift), sign * w * (f + sign * drift)),
            ])
        crest = pt(r + shift + 0.01, h + t + 0.04, 0.045 * sin(seed + i))
        rows.append([row[0], row[1], crest, row[3], row[2], pt(r - shift, h - t)])

    tip = pt(1.018, 0, lean * 0.4)
    drop = 0.152 + 0.029 * sin(seed * 1.3)
    offset = lean * 0.24
    lip = [
        tip,
        pt(1.006, drop + 0.009 * cos(seed), offset + 0.16),
        pt(1.023, drop + 0.048, offset),
        pt(1.006, drop - 0.009 * cos(seed), offset - 0.16),
        tip, tip,
    ]
    nose = pt(1.017, drop - 0.022, offset + 0.018 * sin(seed))
    rows.append(lip)

    for sign in (-1, 1):
        d = 0.063 * sin(seed * 1.86 + sign)
        shoot = [pt(0.42, 0.84, sign * 0.22), pt(0.744, 0.49 + d, sign * 0.68), pt(0.94 + d, 0.105 + d, sign * 0.88)]
        m.pipe(shoot, [0, width * (0.35 + d), 0], [PINE, JADE if sign > 0 else FIR, FIR], GREEN, 3)

    g = m.group()
    green = [PINE, FIR, JADE, "18AB68"]

    def shade(i, j, white):
        if white:
            return SNOW if j == 2 else ("DAF2FF" if i < 2 else "C7E6F6")
        if j == 5:
            return PINE
        if j in (0, 4):
            return tint(green[i], 0.79 + 0.17 * cos(seed + j))
        return tint(green[i], 1 + 0.22 * sin(seed))

    for i, (lo, hi) in enumerate(zip(rows, rows[1:])):
        for j in range(6):
            k = (j + 1) % 6
            white = j in (1, 2) and i >= 1
            corners = [
                (lo[j % len(lo)], shade(i, j, white)),
                (hi[j % len(hi)], shade(i + 1, j, white)),
                (hi[k % len(hi)], shade(i + 1, k, white)),
                (lo[k % len(lo)], shade(i, k, white)),
            ]
            if len(lo) == 1:
                corners.pop()
            if hi[j] == hi[k]:
                corners.pop(2)
            points, colors = zip(*corners)
            emit = m.tri if len(points) == 3 else m.quad
            emit(*points, list(colors), ICING if white else GREEN, g)
    for j in range(4):
        white = j in (1, 2)
        m.tri(lip[j], nose, lip[j + 1],
              [shade(3, j, white), "D3EBFB" if white else FIR, shade(3, j + 1, white)],
              ICING if white else GREEN, g)
    return tip


def bauble_opt(m, p, r, c, a):
    """Round 5-sided holiday ornament + gold crimp cap (24 tris)."""
    mat = LACQUER if c in (RED, RUBY) else SHIMMER if c == GOLD else "sapphire"
    rows = [[add(p, (0, -r, 0))]]
    for sign in (-1, 1):
        rows.append([add(p, polar(0.92 * r, t, sign * 0.44 * r)) for t in angles(5, a - sign * pi / 10)])
    rows.append([add(p, (0, r, 0))])
    m.skin(rows, [tint(c, 0.55), tint(c, 0.85), tint(c, 1.22), c], mat)
    rings = [[add(p, polar(w * r, t, h * r)) for t in angles(4, a)] for h, w in [(0.75, 0.32), (1.19, 0.21)]]
    m.skin(rings, [GOLD, HONEY], SHIMMER)


def tree_base_opt(m, lit):
    rows = []
    for r, y, wave in [(550, 0, 0), (546, 20, 5), (490, 31, 6), (445, 35, 4), (150, 49, 4)]:
        rows.append([polar(r + wave * 0.66 * sin(7 * a), a, y + wave * cos(7 * a + 0.003 * r))
                     for a in angles(12)])
    m.skin([[(0, 0, 0)]] + rows + [[(0, 53, 0)]], [WINE] * 7, VELVET,
           bands=[(WINE, VELVET), (GOLD, SHIMMER), (RED, VELVET),
                  (GOLD, SHIMMER), (RUBY, VELVET), (WINE, VELVET)])
    bark = [[polar(r * (1 + 0.08 * (-1) ** i), a + y * 0.0005, y) for i, a in enumerate(angles(8))]
            for r, y in [(100, 44), (80, 180), (67, 581)]]
    g = m.group()
    grain = [tint("B06439" if i % 2 == 0 else BARK, 0.94 + 0.14 * sin(i * 4)) for i in range(8)]
    for lo, hi in zip(bark, bark[1:]):
        for i in range(8):
            m.quad(lo[i - 1], hi[i - 1], hi[i], lo[i], [grain[i - 1], grain[i - 1], grain[i], grain[i]], MAT, g)
    m.cap(bark[0], BARK, MAT)
    m.cap(bark[-1][::-1], BARK, MAT)
    if not lit:
        return
    for i, (x, z, s, h, a, c) in enumerate([
        (-304, 245, 161, 128, -0.32, BLUE), (-95, 349, 184, 158, 0.14, RED),
        (138, 338, 164, 109, -0.27, JADE), (330, 181, 145, 143, 0.46, GOLD),
    ]):
        band = RED if i == 3 else GOLD
        wrap = ("sapphire", VELVET, GREEN, SHIMMER)[i]
        ribbon = LACQUER if i == 3 else SHIMMER
        u, v = polar(1, a), polar(1, a + pi / 2)

        def local(dx, y, dz):
            return add((x, 32 + y, z), add(mul(u, dx), mul(v, dz)))

        m.box(local(0, h * 0.46, 0), (0.94 * s, h * 0.92, 0.94 * s), c, wrap, yaw=a)
        m.box(local(0, h * 0.92, 0), (s, h * 0.17, s), tint(c, 1.26), wrap, yaw=a)
        for w, d in [(0.17, 1.016), (1.016, 0.17)]:
            m.box(local(0, h * 0.515, 0), (w * s, 1.026 * h, d * s), band, ribbon, yaw=a)
        for sign in (-1, 1):
            loop = [local(sign * s * b, h + s * k, s * zoff) for b, k, zoff in
                    [(0, 0.085, 0), (0.28, 0.22, -0.03), (0.34, 0.10, 0.045), (0, 0.085, 0.02)]]
            m.pipe(loop, s * 0.048, band, ribbon, 3)
        m.gem(local(0, h + 0.1 * s, 0), s * 0.104, band, ribbon)


def festoons_opt(m, lit, shells):
    def surface(a, y):
        u, v = polar(1, a), polar(1, a + pi / 2)
        radius = 0
        for bottom, top, tri in shells:
            if bottom <= y < top:
                line = []
                for j, q in enumerate(tri):
                    p = tri[j - 1]
                    if (p[1] <= y) != (q[1] <= y):
                        b = add(p, mul(sub(q, p), (y - p[1]) / (q[1] - p[1])))
                        line.append((dot(b, u), dot(b, v)))
                (x, b), (z, d) = line
                if (b < 0) != (d < 0):
                    radius = max(radius, x + (z - x) * b / (b - d))
        return radius

    count = 78 if lit else 56
    samples = []
    for i in range(count + 1):
        t = i / count
        a = 0.77 + tau * 5.12 * t
        phase = 3.6 * a + 0.5
        drape = 39 * cos(phase)
        if lit:
            span = (phase / tau) % 1 - 0.5
            drape = 0.4 * drape + 0.6 * (128 * (math.cosh(2.1 * span) - 1) - 30)
        y = 409 + 1164 * t + drape + 12 * sin(1.6 * a)
        samples.append((a, y))

    radii = [max(surface(a, y), 593 - 0.397 * (y - 329)) for a, y in samples]
    for i in range(count):
        a, y = samples[i]
        b, h = samples[i + 1]
        limit = max(surface(a + t * (b - a), y + t * (h - y)) for t in (0.25, 0.5, 0.75)) / cos((b - a) / 2)
        radii[i] = max(radii[i], limit)
        radii[i + 1] = max(radii[i + 1], limit)
    for _ in range(10 if lit else 5):
        radii = [radii[0]] + [max(b, (a + c) * 0.5) for a, b, c in zip(radii, radii[1:], radii[2:])] + [radii[-1]]
    path = [polar(r + 12, a, y) for (a, y), r in zip(samples, radii)]
    for end in (0, -1):
        p = path[end]
        anchor = min((q for _, _, tri in shells for q in tri), key=lambda q: math.dist(p, q))
        path[end] = add(anchor, mul(sub(p, anchor), 0.12))

    if lit:
        m.pipe(path, 6.5, GOLD, SHIMMER, 3)
        for p in path[::13]:
            m.gem(p, 16, GOLD, SHIMMER)
        bulbs = LIGHTS + ((ORANGE, "bulb_amber"),)
        for i in range(0, count, 2):
            p = mul(add(path[i], path[i + 1]), 0.5)
            c, mat = bulbs[(i // 2) % len(bulbs)]
            m.ball(p, (30, 34, 30), c, mat, 4, 2)
    else:
        rows = []
        for p, (a, _) in zip(path, samples):
            rows.append([add(p, polar(r, a, h)) for r, h in [(-6, 20), (9, 10), (9, -10), (-6, -20)]])
        g = m.group()
        for lo, hi in zip(rows, rows[1:]):
            for j in range(4):
                trim = j in (0, 2)
                m.quad(lo[j - 1], hi[j - 1], hi[j], lo[j], HONEY if trim else RED,
                       SHIMMER if trim else VELVET, g)
        m.cap(rows[0], GOLD, SHIMMER)
        m.cap(rows[-1][::-1], GOLD, SHIMMER)


def build_tree_opt(lit):
    """Exact 1.36x2.05m (glowing) / 1.16x1.75m (xmas) tree at ~4.8k / ~3.9k tris."""
    m = Mesh()
    m.lathe(O, [(325, 0), (402, 442), (565, 393), (882, 300), (1186, 207), (1495, 87), (1724, 0)],
            [PINE, PINE, FIR, PINE, FIR, PINE, JADE], GREEN, 8)
    ornaments = []
    for j, n in enumerate((11, 10, 9, 8, 8, 7)):
        r, y = 631 - 88 * j, 329 + 218 * j
        count = ([6, 6, 5, 4, 4, 3] if lit else [5, 5, 4, 3, 3, 3])[j]
        decorated = {int(k * n / count + j * 0.87) % n for k in range(count)}
        for i, a in enumerate(angles(n, pi / 2 + j * 0.259)):
            seed = i * 7.37 + j * 13.29
            a += 0.035 * sin(seed * 3.3)
            reach = r * (1 + 0.053 * sin(seed * 2.08) + 0.019 * cos(seed * 0.7))
            fall = 254 - 5 * j + 24 * cos(seed * 1.88)
            tip = bough_opt(m, a, reach, y + 36 * sin(seed * 0.81), r * pi / n * 1.36, fall, seed)
            if i in decorated:
                ornaments.append((j, i, a, tip))
    for i, a in enumerate(angles(5)):
        m.lathe(O, [(1505, 0), (1615, 58, 42 * cos(a), 42 * sin(a)), (1724, 0, 19 * cos(a), 19 * sin(a))],
                [PINE, JADE, FIR], GREEN, 4)
    shells = [(min(p[1] for p in tri), max(p[1] for p in tri), tri)
              for faces in m.faces.values() for tri, _, _ in faces]
    festoons_opt(m, lit, shells)
    for k, (j, i, a, tip) in enumerate(ornaments):
        r = 46 - 2.3 * j
        center = add(tip, polar(9, a, -r * 0.96))
        bauble_opt(m, center, r, [RED, GOLD, "48DDFF", RUBY, GOLD, "3276FF", RED][k % 7], a)
    tree_base_opt(m, lit)
    bethlehem(m, lit)
    return m


PARAMETRIC_REBUILDS = {
    "decor_floor_snow_blanket": (build_floor_snow_blanket_opt, "bottom_center", (1500, 75, 1150)),
    "decor_ledge_snow": (build_ledge_snow_opt, "ledge_top", (1880, 230, 280)),
    "decor_ceiling_garland": (build_ceiling_garland_opt, "center", (4200, 680, 260)),
    "prop_gift_box": (build_gift_box_opt, "bottom_center", (240, 235, 240)),
    "prop_gingerbread_house": (build_gingerbread_house_opt, "bottom_center", (300, 280, 240)),
    "prop_xmas_tree": (lambda: build_tree_opt(False), "bottom_center", (1160, 1750, 1160)),
    "prop_glowing_tree": (lambda: build_tree_opt(True), "bottom_center", (1360, 2050, 1360)),
}


# ---------------------------------------------------------------------------
# 3. Universal GLB Reader, Material-Bucket Primitive Merger & GLB Writer
# ---------------------------------------------------------------------------
def read_glb(raw):
    magic, version, length, jlen, jtag = struct.unpack_from("<4sIII4s", raw, 0)
    assert magic == b"glTF" and version == 2 and length == len(raw) and jtag == b"JSON"
    doc = json.loads(raw[20:20 + jlen])
    blen, btag = struct.unpack_from("<I4s", raw, 20 + jlen)
    assert btag == b"BIN\0"
    blob = raw[28 + jlen:28 + jlen + blen]
    return doc, blob


def read_accessor(doc, blob, idx):
    a = doc["accessors"][idx]
    v = doc["bufferViews"][a["bufferView"]]
    start = v["byteOffset"] + a.get("byteOffset", 0)
    count = a["count"]
    ctype = a["componentType"]
    atype = a["type"]
    if atype == "SCALAR":
        fmt = {5121: "<B", 5123: "<H", 5125: "<I"}[ctype]
        step = struct.calcsize(fmt)
        return [x for (x,) in struct.iter_unpack(fmt, blob[start:start + count * step])]
    elif atype == "VEC3":
        assert ctype == 5126
        return list(struct.iter_unpack("<3f", blob[start:start + count * 12]))
    elif atype == "VEC4":
        assert ctype == 5126
        return list(struct.iter_unpack("<4f", blob[start:start + count * 16]))
    raise ValueError(f"Unsupported accessor {atype}/{ctype}")


def adjust_vertex_color(color, old_mat, new_mat, is_already_opt):
    """Preserve baseColorFactor baking + subtle albedo compensation when lowering emission."""
    r, g, b = color[:3]
    pbr = old_mat.get("pbrMetallicRoughness", {})
    bcf = pbr.get("baseColorFactor", [1.0, 1.0, 1.0, 1.0])
    r = min(1.0, max(0.0, r * bcf[0]))
    g = min(1.0, max(0.0, g * bcf[1]))
    b = min(1.0, max(0.0, b * bcf[2]))

    if is_already_opt:
        return (r, g, b)

    old_em = old_mat.get("emissiveFactor") or [0.0, 0.0, 0.0]
    new_em = new_mat.get("emissiveFactor") or [0.0, 0.0, 0.0]

    # When merging multi-colored bulbs into opt_emissive_bulbs, boost hue saturation
    if new_mat["name"] == "opt_emissive_bulbs":
        # Blend original bulb emissive tint into COLOR_0 so each bulb keeps its vivid color
        r = min(1.0, max(r, 0.65 * old_em[0] + 0.35 * r))
        g = min(1.0, max(g, 0.65 * old_em[1] + 0.35 * g))
        b = min(1.0, max(b, 0.65 * old_em[2] + 0.35 * b))
        return (r, g, b)

    # For non-black colored matte surfaces whose subtle night-ambient lift was removed,
    # apply gentle albedo lift so colors stay warm & vibrant while dark eyes/soot stay dark.
    peak = max(r, g, b)
    if peak > 0.08:
        dr = max(0.0, old_em[0] - new_em[0])
        dg = max(0.0, old_em[1] - new_em[1])
        db = max(0.0, old_em[2] - new_em[2])
        r = min(1.0, r + 0.32 * dr)
        g = min(1.0, g + 0.32 * dg)
        b = min(1.0, b + 0.32 * db)
    return (r, g, b)


def merge_glb_materials(model_name, raw):
    """Merge compatible primitives within each mesh node while preserving all nodes/joints."""
    doc, blob = read_glb(raw)
    old_mats = doc.get("materials", [])
    nodes = doc.get("nodes", [])
    old_meshes = doc.get("meshes", [])

    # Map mesh_index -> node_name
    mesh_to_node = {}
    for n in nodes:
        if "mesh" in n:
            mesh_to_node[n["mesh"]] = n.get("name", "")

    blob_out = bytearray()
    views_out = []
    accs_out = []
    meshes_out = []
    used_buckets = {}  # bucket_name -> mat_index

    def add_vec3(vals):
        data = b"".join(struct.pack("<3f", *v) for v in vals)
        blob_out.extend(bytes(-len(blob_out) % 4))
        views_out.append(dict(buffer=0, byteOffset=len(blob_out), byteLength=len(data), target=34962))
        blob_out.extend(data)
        unpacked = list(struct.iter_unpack("<3f", data))
        lo = [min(v[i] for v in unpacked) for i in range(3)]
        hi = [max(v[i] for v in unpacked) for i in range(3)]
        accs_out.append(dict(
            bufferView=len(views_out) - 1, componentType=5126, type="VEC3",
            count=len(vals), min=lo, max=hi,
        ))
        return len(accs_out) - 1

    def add_indices(ids, max_v):
        use_u32 = max_v >= 65536
        fmt = "<I" if use_u32 else "<H"
        ctype = 5125 if use_u32 else 5123
        data = b"".join(struct.pack(fmt, i) for i in ids)
        blob_out.extend(bytes(-len(blob_out) % 4))
        views_out.append(dict(buffer=0, byteOffset=len(blob_out), byteLength=len(data), target=34963))
        blob_out.extend(data)
        accs_out.append(dict(
            bufferView=len(views_out) - 1, componentType=ctype, type="SCALAR",
            count=len(ids), min=[min(ids)], max=[max(ids)],
        ))
        return len(accs_out) - 1

    for mi, mesh in enumerate(old_meshes):
        node_name = mesh_to_node.get(mi, mesh.get("name", ""))
        # Group primitives by bucket (preserving first-seen order)
        groups = defaultdict(list)
        bucket_order = []
        for prim in mesh["primitives"]:
            old_mat = old_mats[prim["material"]]
            old_mname = old_mat.get("name", "")
            bname = classify_material(model_name, node_name, old_mname)
            if bname not in groups:
                bucket_order.append(bname)
            groups[bname].append((prim, old_mat, old_mname in BUCKET_DEFS))

        prims_out = []
        for bname in bucket_order:
            new_mat = BUCKET_DEFS[bname]
            mat_idx = used_buckets.setdefault(bname, len(used_buckets))

            v_lookup = {}
            v_pos, v_nrm, v_col = [], [], []
            idx_out = []

            for prim, old_mat, already_opt in groups[bname]:
                pos = read_accessor(doc, blob, prim["attributes"]["POSITION"])
                nrm = read_accessor(doc, blob, prim["attributes"]["NORMAL"])
                col = read_accessor(doc, blob, prim["attributes"]["COLOR_0"])
                ids = read_accessor(doc, blob, prim["indices"])

                # Build local vertex remapping (only referencing vertices used by indices)
                local_map = {}
                for k in range(0, len(ids), 3):
                    i0, i1, i2 = ids[k], ids[k + 1], ids[k + 2]
                    # Guard against any degenerate triangle
                    a, b, c = pos[i0], pos[i1], pos[i2]
                    fc = cross(sub(b, a), sub(c, a))
                    if dot(fc, fc) <= 1e-24:
                        continue
                    for idx_old in (i0, i1, i2):
                        mapped = local_map.get(idx_old)
                        if mapped is None:
                            p = pos[idx_old]
                            n = nrm[idx_old]
                            nlen = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
                            if abs(nlen - 1.0) > 1e-5:
                                if nlen > 1e-12:
                                    n = float3((n[0] / nlen, n[1] / nlen, n[2] / nlen))
                                else:
                                    flen = sqrt(dot(fc, fc))
                                    n = float3((fc[0] / flen, fc[1] / flen, fc[2] / flen))
                            cv = float3(adjust_vertex_color(col[idx_old], old_mat, new_mat, already_opt))
                            key = (p, n, cv)
                            mapped = v_lookup.get(key)
                            if mapped is None:
                                mapped = len(v_pos)
                                v_lookup[key] = mapped
                                v_pos.append(p)
                                v_nrm.append(n)
                                v_col.append(cv)
                            local_map[idx_old] = mapped
                        idx_out.append(mapped)

            assert v_pos and idx_out, f"Empty merged primitive in {model_name}/{node_name}/{bname}"
            attrs = {
                "POSITION": add_vec3(v_pos),
                "NORMAL": add_vec3(v_nrm),
                "COLOR_0": add_vec3(v_col),
            }
            prims_out.append(dict(
                attributes=attrs,
                indices=add_indices(idx_out, len(v_pos) - 1),
                material=mat_idx,
                mode=4,
            ))

        m_entry = dict(name=mesh.get("name", node_name), primitives=prims_out)
        if "extras" in mesh:
            m_entry["extras"] = mesh["extras"]
        meshes_out.append(m_entry)

    blob_out.extend(bytes(-len(blob_out) % 4))
    materials_out = [BUCKET_DEFS[bname] for bname in used_buckets]
    doc_out = dict(
        asset=dict(version="2.0", generator="Christmas Genesis Lab Perf Optimizer"),
        scene=doc.get("scene", 0),
        scenes=doc.get("scenes", [dict(nodes=[0])]),
        nodes=nodes,
        meshes=meshes_out,
        buffers=[dict(byteLength=len(blob_out))],
        bufferViews=views_out,
        accessors=accs_out,
        materials=materials_out,
    )
    jbytes = json.dumps(doc_out, separators=(",", ":"), allow_nan=False).encode("utf-8")
    jbytes += b" " * (-len(jbytes) % 4)
    total = 28 + len(jbytes) + len(blob_out)
    return (
        struct.pack("<4sIII4s", b"glTF", 2, total, len(jbytes), b"JSON")
        + jbytes
        + struct.pack("<I4s", len(blob_out), b"BIN\0")
        + bytes(blob_out)
    )


# ---------------------------------------------------------------------------
# 4. Pure-Python Straight-Alpha Lanczos-3 PNG Resizer (256x256 -> 128x128)
# ---------------------------------------------------------------------------
def _paeth(a, b, c):
    p = a + b - c
    pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
    if pa <= pb and pa <= pc:
        return a
    return b if pb <= pc else c


def read_png_rgba(path):
    raw = path.read_bytes()
    assert raw[:8] == b"\x89PNG\r\n\x1a\n", f"Invalid PNG signature: {path}"
    pos = 8
    idat = bytearray()
    width = height = 0
    while pos < len(raw):
        clen, ctype = struct.unpack_from(">I4s", raw, pos)
        cdata = raw[pos + 8:pos + 8 + clen]
        pos += 12 + clen
        if ctype == b"IHDR":
            width, height, bit_depth, color_type, comp, filt, interlace = struct.unpack(">IIBBBBB", cdata)
            assert bit_depth == 8 and color_type == 6 and comp == 0 and filt == 0 and interlace == 0, (
                f"Expected 8-bit non-interlaced RGBA PNG in {path}"
            )
        elif ctype == b"IDAT":
            idat.extend(cdata)
        elif ctype == b"IEND":
            break
    decomp = zlib.decompress(bytes(idat))
    stride = width * 4
    bpp = 4
    rows = []
    prev = bytearray(stride)
    off = 0
    for _ in range(height):
        ftype = decomp[off]
        off += 1
        line = bytearray(decomp[off:off + stride])
        off += stride
        if ftype == 0:
            pass
        elif ftype == 1:
            for i in range(bpp, stride):
                line[i] = (line[i] + line[i - bpp]) & 0xFF
        elif ftype == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 0xFF
        elif ftype == 3:
            for i in range(stride):
                a = line[i - bpp] if i >= bpp else 0
                line[i] = (line[i] + ((a + prev[i]) >> 1)) & 0xFF
        elif ftype == 4:
            for i in range(stride):
                a = line[i - bpp] if i >= bpp else 0
                b = prev[i]
                c = prev[i - bpp] if i >= bpp else 0
                line[i] = (line[i] + _paeth(a, b, c)) & 0xFF
        else:
            raise ValueError(f"Unknown PNG filter {ftype}")
        rows.append(line)
        prev = line
    return width, height, rows


def write_png_rgba(path, width, height, rows):
    def chunk(ctype, payload):
        crc = zlib.crc32(ctype + payload) & 0xFFFFFFFF
        return struct.pack(">I", len(payload)) + ctype + payload + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    # Use Sub filter (1) or Paeth; simple Sub filter gives strong compression on smooth flames
    raw_scan = bytearray()
    prev = bytes(width * 4)
    for row in rows:
        # Pick best filter per scanline (None vs Sub vs Up) by min abs sum
        best_f = 0
        best_line = row
        best_score = sum(x if x < 128 else 256 - x for x in row)
        sub_line = bytearray(len(row))
        for i in range(len(row)):
            sub_line[i] = (row[i] - (row[i - 4] if i >= 4 else 0)) & 0xFF
        score = sum(x if x < 128 else 256 - x for x in sub_line)
        if score < best_score:
            best_f, best_line, best_score = 1, sub_line, score
        up_line = bytearray((row[i] - prev[i]) & 0xFF for i in range(len(row)))
        score = sum(x if x < 128 else 256 - x for x in up_line)
        if score < best_score:
            best_f, best_line = 2, up_line
        raw_scan.append(best_f)
        raw_scan.extend(best_line)
        prev = row
    compressed = zlib.compress(bytes(raw_scan), level=9)
    out = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", compressed) + chunk(b"IEND", b"")
    path.write_bytes(out)


def _lanczos3_weights(src_n, dst_n):
    scale = src_n / dst_n
    support = 3.0 * scale
    table = []
    for i in range(dst_n):
        center = (i + 0.5) * scale - 0.5
        lo = max(0, int(math.floor(center - support)))
        hi = min(src_n - 1, int(math.ceil(center + support)))
        ws = []
        wsum = 0.0
        for j in range(lo, hi + 1):
            x = (j - center) / scale
            if abs(x) < 1e-12:
                w = 1.0
            elif abs(x) < 3.0:
                px = pi * x
                w = (sin(px) / px) * (sin(px / 3.0) / (px / 3.0))
            else:
                w = 0.0
            if w != 0.0:
                ws.append((j, w))
                wsum += w
        table.append([(j, w / wsum) for j, w in ws])
    return table


def resize_rgba_lanczos3_straight(width, height, rows, dst_w, dst_h):
    """Separable Lanczos-3 on independent R, G, B, A channels (preserves straight-alpha flame hue)."""
    wx = _lanczos3_weights(width, dst_w)
    wy = _lanczos3_weights(height, dst_h)

    # Horizontal pass -> float list per row
    horiz = []
    for y in range(height):
        src = rows[y]
        out_r = [0.0] * dst_w
        out_g = [0.0] * dst_w
        out_b = [0.0] * dst_w
        out_a = [0.0] * dst_w
        for x in range(dst_w):
            r = g = b = a = 0.0
            for sx, w in wx[x]:
                o = sx * 4
                r += src[o] * w
                g += src[o + 1] * w
                b += src[o + 2] * w
                a += src[o + 3] * w
            out_r[x], out_g[x], out_b[x], out_a[x] = r, g, b, a
        horiz.append((out_r, out_g, out_b, out_a))

    # Vertical pass -> uint8 RGBA rows
    out_rows = []
    for y in range(dst_h):
        line = bytearray(dst_w * 4)
        wy_row = wy[y]
        for x in range(dst_w):
            r = g = b = a = 0.0
            for sy, w in wy_row:
                hr, hg, hb, ha = horiz[sy]
                r += hr[x] * w
                g += hg[x] * w
                b += hb[x] * w
                a += ha[x] * w
            o = x * 4
            line[o] = 0 if r <= 0 else (255 if r >= 255 else int(r + 0.5))
            line[o + 1] = 0 if g <= 0 else (255 if g >= 255 else int(g + 0.5))
            line[o + 2] = 0 if b <= 0 else (255 if b >= 255 else int(b + 0.5))
            line[o + 3] = 0 if a <= 0 else (255 if a >= 255 else int(a + 0.5))
        out_rows.append(line)
    return out_rows


def optimize_fire_hearth_pngs():
    before_bytes = 0
    after_bytes = 0
    resized = 0
    for i in range(16):
        p = TEXTURES_DIR / f"fire_hearth_{i:02d}.png"
        before_bytes += p.stat().st_size
        w, h, rows = read_png_rgba(p)
        if (w, h) != (128, 128):
            out_rows = resize_rgba_lanczos3_straight(w, h, rows, 128, 128)
            write_png_rgba(p, 128, 128, out_rows)
            resized += 1
        # Verify readback
        vw, vh, _ = read_png_rgba(p)
        assert (vw, vh) == (128, 128), f"{p} failed 128x128 verification"
        after_bytes += p.stat().st_size
    return resized, before_bytes, after_bytes


# ---------------------------------------------------------------------------
# 5. Lossless MP4 Fast-Start (moov before mdat with stco/co64 shift)
# ---------------------------------------------------------------------------
CONTAINER_ATOMS = {b"moov", b"trak", b"mdia", b"minf", b"stbl", b"edts", b"udta", b"meta"}


def _parse_top_atoms(data):
    atoms = []
    pos = 0
    n = len(data)
    while pos < n:
        sz, tag = struct.unpack_from(">I4s", data, pos)
        if sz == 1:
            sz = struct.unpack_from(">Q", data, pos + 8)[0]
        elif sz == 0:
            sz = n - pos
        atoms.append((tag, pos, sz))
        pos += sz
    assert pos == n
    return atoms


def _shift_moov_chunk_offsets(moov_bytes, delta):
    buf = bytearray(moov_bytes)

    def walk(start, end):
        pos = start
        while pos + 8 <= end:
            sz, tag = struct.unpack_from(">I4s", buf, pos)
            hdr = 8
            if sz == 1:
                sz = struct.unpack_from(">Q", buf, pos + 8)[0]
                hdr = 16
            elif sz == 0:
                sz = end - pos
            assert sz >= hdr and pos + sz <= end
            if tag == b"stco":
                count = struct.unpack_from(">I", buf, pos + hdr + 4)[0]
                for i in range(count):
                    off_pos = pos + hdr + 8 + i * 4
                    val = struct.unpack_from(">I", buf, off_pos)[0] + delta
                    assert 0 <= val < (1 << 32), "stco overflow"
                    struct.pack_into(">I", buf, off_pos, val)
            elif tag == b"co64":
                count = struct.unpack_from(">I", buf, pos + hdr + 4)[0]
                for i in range(count):
                    off_pos = pos + hdr + 8 + i * 8
                    val = struct.unpack_from(">Q", buf, off_pos)[0] + delta
                    struct.pack_into(">Q", buf, off_pos, val)
            elif tag in CONTAINER_ATOMS:
                # 'meta' is a FullBox (4 extra version/flags bytes before child boxes)
                child_start = pos + hdr + (4 if tag == b"meta" else 0)
                walk(child_start, pos + sz)
            pos += sz

    walk(8, len(buf))
    return bytes(buf)


def faststart_m4a(path):
    """Move moov ahead of mdat losslessly. Returns (changed, before_atoms, after_atoms)."""
    data = path.read_bytes()
    atoms = _parse_top_atoms(data)
    tags = [t for t, _, _ in atoms]
    if b"moov" not in tags or b"mdat" not in tags:
        return False, tags, tags
    moov_idx = tags.index(b"moov")
    mdat_idx = tags.index(b"mdat")
    if moov_idx < mdat_idx:
        return False, tags, tags

    # Build new layout: [atoms before mdat (e.g. ftyp, free)] + [shifted moov] + [mdat and others]
    _, moov_pos, moov_sz = atoms[moov_idx]
    _, mdat_pos, mdat_sz = atoms[mdat_idx]
    # Only handle clean layout where mdat is immediately before or shifted by exact +moov_sz
    prefix = b"".join(data[p:p + s] for i, (t, p, s) in enumerate(atoms) if i < mdat_idx)
    middle_and_rest = b"".join(
        data[p:p + s] for i, (t, p, s) in enumerate(atoms) if i >= mdat_idx and i != moov_idx
    )
    shifted_moov = _shift_moov_chunk_offsets(data[moov_pos:moov_pos + moov_sz], moov_sz)
    new_data = prefix + shifted_moov + middle_and_rest
    assert len(new_data) == len(data), "faststart size mismatch"
    # Verify mdat bytes are 100% bit-identical
    new_atoms = _parse_top_atoms(new_data)
    new_mdat = next((p, s) for t, p, s in new_atoms if t == b"mdat")
    assert new_data[new_mdat[0]:new_mdat[0] + new_mdat[1]] == data[mdat_pos:mdat_pos + mdat_sz]
    path.write_bytes(new_data)
    return True, tags, [t for t, _, _ in new_atoms]


# ---------------------------------------------------------------------------
# 6. Strict GLB Validator (Binary, Geometry, Normals, Colors, AABB & Joints)
# ---------------------------------------------------------------------------
STRICT_TARGETS = {
    "prop_christmas_elf": (8, None, False),
    "prop_reindeer": (8, None, False),
    "prop_fireplace": (4, None, False),
    "prop_gingerbread_man": (7, None, False),
    "prop_penguin": (7, None, False),
    "prop_glowing_tree": (4, 5500, False),
    "prop_xmas_tree": (3, 4500, False),
    "prop_gingerbread_house": (4, 4500, False),
    "prop_gift_box": (2, 2200, False),
    "decor_ceiling_garland": (3, 1800, False),
    "decor_floor_snow_blanket": (1, 1100, True),
    "decor_ledge_snow": (2, 1200, True),
}


def validate_glb(name, raw, baseline_entry=None, check_manifold=False):
    magic, version, length, jlen, jtag = struct.unpack_from("<4sIII4s", raw, 0)
    assert (magic, version, length, jtag) == (b"glTF", 2, len(raw), b"JSON"), f"{name}: bad header"
    assert jlen % 4 == 0, f"{name}: JSON chunk not 4-byte aligned"
    doc = json.loads(raw[20:20 + jlen])
    blen, btag = struct.unpack_from("<I4s", raw, 20 + jlen)
    blob = raw[28 + jlen:]
    assert btag == b"BIN\0" and blen == len(blob) and blen % 4 == 0, f"{name}: bad BIN chunk"
    assert doc["buffers"] == [{"byteLength": blen}], f"{name}: buffer length mismatch"
    assert doc["asset"]["version"] == "2.0", f"{name}: bad glTF version"
    assert doc.get("scene") == 0 and doc.get("scenes") == [{"nodes": [0]}], f"{name}: bad scene"

    mats = doc["materials"]
    accs = doc["accessors"]
    bvs = doc["bufferViews"]
    nodes = doc["nodes"]
    meshes = doc["meshes"]

    # Validate accessor layout & exact min/max bounds
    for ai, a in enumerate(accs):
        v = bvs[a["bufferView"]]
        assert v["byteOffset"] % 4 == 0, f"{name}: bv[{a['bufferView']}] unaligned"
        assert v["byteOffset"] + v["byteLength"] <= blen, f"{name}: bv overflow"
        vals = read_accessor(doc, blob, ai)
        if a["type"] == "SCALAR":
            assert [min(vals)] == a["min"] and [max(vals)] == a["max"], f"{name}: idx min/max mismatch"
        else:
            assert all(math.isfinite(x) for row in vals for x in row), f"{name}: NaN/Inf in accessor {ai}"
            lo = [min(row[i] for row in vals) for i in range(3)]
            hi = [max(row[i] for row in vals) for i in range(3)]
            assert lo == a["min"] and hi == a["max"], f"{name}: vec3 accessor {ai} min/max mismatch"

    # Check articulated node hierarchy & translations
    if name in gen.ARTICULATED:
        expected_joints = list(gen.ARTICULATED[name])
        assert nodes[0]["name"] == "root" and nodes[0]["children"] == list(range(1, len(expected_joints) + 1))
        actual_joints = [n["name"] for n in nodes[1:]]
        assert actual_joints == expected_joints, f"{name}: joints {actual_joints} != {expected_joints}"
        if baseline_entry is not None:
            for bn, an in zip(baseline_entry["nodes"], nodes):
                assert bn["name"] == an["name"], f"{name}: node name mismatch"
                if "translation" in bn:
                    assert an.get("translation") == bn["translation"], f"{name}/{bn['name']}: translation changed"

    pts_world = []
    total_prims = 0
    total_tris = 0
    total_verts = 0
    blend_tris = 0
    blend_prims = 0

    for n in nodes:
        if "mesh" not in n:
            continue
        mesh = meshes[n["mesh"]]
        t = n.get("translation", [0.0, 0.0, 0.0])
        edges = {}
        for p in mesh["primitives"]:
            total_prims += 1
            assert p.get("mode", 4) == 4
            assert 0 <= p["material"] < len(mats)
            mat = mats[p["material"]]
            pos = read_accessor(doc, blob, p["attributes"]["POSITION"])
            nrm = read_accessor(doc, blob, p["attributes"]["NORMAL"])
            col = read_accessor(doc, blob, p["attributes"]["COLOR_0"])
            ids = read_accessor(doc, blob, p["indices"])
            assert len(pos) == len(nrm) == len(col), f"{name}: attr count mismatch"
            assert len(ids) % 3 == 0 and len(ids) > 0, f"{name}: bad index count"
            assert max(ids) < len(pos) and min(ids) >= 0, f"{name}: index OOB"
            assert len(set(ids)) == len(pos), f"{name}: unreferenced vertices"
            for nv in nrm:
                l2 = dot(nv, nv)
                assert abs(l2 - 1.0) < 1e-4, f"{name}: non-unit normal {nv} ({l2})"
            for cv in col:
                assert all(0.0 <= c <= 1.0 for c in cv), f"{name}: COLOR_0 out of [0,1]: {cv}"
            tri_count = len(ids) // 3
            total_tris += tri_count
            total_verts += len(pos)
            if mat.get("alphaMode", "OPAQUE") != "OPAQUE":
                blend_tris += tri_count
                blend_prims += 1
            for k in range(0, len(ids), 3):
                i0, i1, i2 = ids[k], ids[k + 1], ids[k + 2]
                a, b, c = pos[i0], pos[i1], pos[i2]
                fc = cross(sub(b, a), sub(c, a))
                assert dot(fc, fc) > 1e-24, f"{name}: degenerate triangle"
                if check_manifold:
                    assert all(dot(fc, nrm[idx]) > 0 for idx in (i0, i1, i2)), f"{name}: inverted normal"
                    for u, v in ((a, b), (b, c), (c, a)):
                        edges.setdefault((min(u, v), max(u, v)), []).append(u < v)
            for x, y, z in pos:
                pts_world.append((x + t[0], y + t[1], z + t[2]))
        if check_manifold:
            assert all(len(pair) == 2 for pair in edges.values()), f"{name}: open/non-manifold edge"
            assert all(pair[0] != pair[1] for pair in edges.values()), f"{name}: inconsistent winding"

    lo = [min(p[i] for p in pts_world) for i in range(3)]
    hi = [max(p[i] for p in pts_world) for i in range(3)]
    dims = [hi[i] - lo[i] for i in range(3)]

    max_dim_err_pct = 0.0
    if baseline_entry is not None:
        bdims = baseline_entry["dims"]
        for axis in range(3):
            err = abs(dims[axis] - bdims[axis]) / max(bdims[axis], 1e-6) * 100.0
            max_dim_err_pct = max(max_dim_err_pct, err)
            assert err <= 5.0, f"{name}: axis {axis} dim drift {err:.2f}% ({dims[axis]} vs {bdims[axis]})"

    if name in STRICT_TARGETS:
        max_p, max_t, no_blend = STRICT_TARGETS[name]
        assert total_prims <= max_p, f"{name}: prims {total_prims} > target {max_p}"
        if max_t is not None:
            assert total_tris <= max_t, f"{name}: tris {total_tris} > target {max_t}"
        if no_blend:
            assert blend_tris == 0 and blend_prims == 0, f"{name}: unexpected BLEND ({blend_tris} tris)"

    return dict(
        bytes=len(raw),
        prims=total_prims,
        blend_prims=blend_prims,
        mats=len(mats),
        tris=total_tris,
        verts=total_verts,
        blend_tris=blend_tris,
        min=lo,
        max=hi,
        dims=[round(d, 6) for d in dims],
        max_dim_err_pct=round(max_dim_err_pct, 4),
        materials=[m["name"] for m in mats],
        emissive={m["name"]: m["emissiveFactor"] for m in mats if "emissiveFactor" in m},
    )


# ---------------------------------------------------------------------------
# 7. Main Entry Point
# ---------------------------------------------------------------------------
def main():
    baseline_path = None
    for idx, arg in enumerate(sys.argv[1:]):
        if arg == "--baseline" and idx + 2 <= len(sys.argv[1:]):
            baseline_path = Path(sys.argv[idx + 2])
    baseline_glbs = {}
    if baseline_path and baseline_path.exists():
        baseline_glbs = json.loads(baseline_path.read_text()).get("glbs", {})

    # 1. Remove unused assets
    deleted = []
    for unused in (ASSETS_DIR / "box.usdz", MODELS_DIR / "decor_snow_drift.glb"):
        if unused.exists():
            sz = unused.stat().st_size
            unused.unlink()
            deleted.append((str(unused.relative_to(REPO)), sz))

    # 2. Load existing manifest to preserve metadata (role, pivot, radius, dynamicFlameOrigin, articulatedNodes)
    manifest_path = MODELS_DIR / "manifest.json"
    old_manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    old_models_meta = old_manifest.get("models", {})
    old_models_meta.pop("decor_snow_drift", None)

    # 3. Optimize all 42 GLBs (parametric low-poly rebuild for 7 + material merge for all 42)
    glb_paths = sorted(MODELS_DIR.glob("*.glb"))
    assert len(glb_paths) == 42, f"Expected 42 GLBs after removing decor_snow_drift, found {len(glb_paths)}"

    new_models_meta = {}
    results = {}
    for path in glb_paths:
        name = path.stem
        if name in PARAMETRIC_REBUILDS:
            builder, pivot, size = PARAMETRIC_REBUILDS[name]
            mesh = builder()
            raw_built = gen.encode(name, mesh, pivot, size)
            raw_opt = merge_glb_materials(name, raw_built)
            is_rebuilt = True
        else:
            raw_opt = merge_glb_materials(name, path.read_bytes())
            is_rebuilt = False

        stats = validate_glb(
            name, raw_opt,
            baseline_entry=baseline_glbs.get(name),
            check_manifold=is_rebuilt,
        )
        path.write_bytes(raw_opt)
        # Re-read from disk & re-validate to guarantee integrity
        stats = validate_glb(
            name, path.read_bytes(),
            baseline_entry=baseline_glbs.get(name),
            check_manifold=is_rebuilt,
        )
        results[name] = stats

        # Update manifest entry preserving existing structural metadata
        meta = dict(old_models_meta.get(name, {}))
        meta["file"] = name + ".glb"
        meta["min"] = stats["min"]
        meta["max"] = stats["max"]
        meta["dimensions"] = stats["dims"]
        meta["triangles"] = stats["tris"]
        meta["vertices"] = stats["verts"]
        meta["bytes"] = stats["bytes"]
        meta["materials"] = stats["materials"]
        meta["emissive"] = stats["emissive"]
        new_models_meta[name] = meta

    # 4. Update manifest.json
    new_manifest = dict(old_manifest)
    new_manifest["count"] = len(new_models_meta)
    new_manifest["triangles"] = sum(m["triangles"] for m in new_models_meta.values())
    new_manifest["glbBytes"] = sum(m["bytes"] for m in new_models_meta.values())
    new_manifest["models"] = new_models_meta
    manifest_path.write_text(json.dumps(new_manifest, indent=2, allow_nan=False) + "\n", encoding="utf-8")

    # 5. Downscale fire_hearth_00..15.png (256x256 -> 128x128 RGBA)
    resized_n, fire_before, fire_after = optimize_fire_hearth_pngs()

    # 6. Fast-start bgm_christmas_waltz.m4a (optional lossless moov relocation)
    bgm_path = AUDIO_DIR / "bgm_christmas_waltz.m4a"
    bgm_changed, bgm_before, bgm_after = faststart_m4a(bgm_path)

    # Summary print
    tot_prims = sum(v["prims"] for v in results.values())
    tot_tris = sum(v["tris"] for v in results.values())
    tot_blend = sum(v["blend_tris"] for v in results.values())
    tot_bytes = sum(v["bytes"] for v in results.values())
    max_err = max(v["max_dim_err_pct"] for v in results.values())
    print(f"OK: {len(results)} GLBs validated | prims={tot_prims} | tris={tot_tris:,} | "
          f"blend_tris={tot_blend:,} | glb_bytes={tot_bytes:,} | max_aabb_err={max_err:.4f}%")
    print(f"Fire hearth PNGs: resized={resized_n}/16 | bytes={fire_before:,} -> {fire_after:,}")
    print(f"Deleted: {deleted}")
    print(f"BGM faststart: changed={bgm_changed} | {bgm_before} -> {bgm_after}")
    for name in sorted(STRICT_TARGETS):
        s = results[name]
        b = baseline_glbs.get(name, {})
        print(f"  {name:26s} prims: {b.get('prims','?'):>2} -> {s['prims']:>2} | "
              f"tris: {b.get('tris','?'):>5} -> {s['tris']:>5} | "
              f"blend: {b.get('blend_tris','?'):>4} -> {s['blend_tris']:>4} | "
              f"dim_err: {s['max_dim_err_pct']:.4f}%")


if __name__ == "__main__":
    main()
