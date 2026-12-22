#!/usr/bin/env python3
"""Procedural Christmas miniatures. Author in mm, export metres, +Y up, +Z face.
Run with stock Python 3. No downloaded geometry, renderer or glTF library needed.
"""
from collections import Counter
import json
import math
from math import sin, cos, pi, tau, sqrt
from pathlib import Path
import re
import struct

OUT = Path(__file__).resolve().parents[1] / "app/src/main/assets/models"
O, X, Y, Z = (0, 0, 0), (1, 0, 0), (0, 1, 0), (0, 0, 1)
SNOW, IVORY, ICE, BLUE = "FAFEFF", "FFF3D6", "A7F3FF", "319FFF"
RED, RUBY, WINE, PINK = "FF2442", "DC1438", "9A183B", "FF9293"
PINE, FIR, JADE, MINT = "106E4F", "159E63", "20CC7E", "74F7BE"
GOLD, BRASS, HONEY, ORANGE = "FFD64D", "D28D38", "FFEF9E", "FF8522"
DARK, WOOD, BARK, COOKIE = "232038", "AF5832", "622F25", "E89040"
MAT, METAL = "velvet", "polished"
GLOW = {"gold": (1, .78, .30), "fire": (1, .35, .12), "ice": (.35, .92, 1),
        "ruby": (1, .18, .15), "mint": (.07, .88, .53), "violet": (.55, .23, 1),
        "night": (.015, .048, .18), "rune": (.65, .34, .07),
        "chimney_steam": (.53, .48, .42)}
ALPHA = {"glass": .17, "steam": .37, "chimney_steam": .73, "frost": .52, "icicle_crystal": .86}
# Dedicated surfaces only. Emission is added in linear space, independently
# of the vertex colours, so these must never be shared with the dark substrates.
NIGHT_PBR = {
    #                   metal, rough, emission
    "festive_pine":   (0.00, .66, (.025, .095, .045)),
    "festive_red":    (0.04, .56, (.11, .015, .022)),
    "festive_red_metal": (.62, .22, (.16, .02, .03)),
    "sapphire":       (0.55, .21, (.015, .12, .30)),
    "snow_tip":       (0.00, .52, (.32, .38, .46)),
    "snow_drift":     (0.00, .45, (.40, .46, .54)),
    "snow_crystal":   (0.25, .18, (.55, .90, 1.0)),
    "ledge_snow":     (0.00, .44, (.44, .50, .58)),
    "floor_snow":     (0.00, .45, (.42, .48, .56)),
    "icicle_crystal": (0.18, .12, (.35, .72, .95)),
    "fairy_gold":     (0.10, .18, (1.0, .85, .30)),
    "gold_shimmer":   (0.84, .18, (.30, .22, .05)),
    "bulb_gold":      (0.08, .18, (1.0, .85, .30)),
    "bulb_ruby":      (0.08, .18, (1.0, .20, .22)),
    "bulb_cyan":      (0.08, .18, (.30, .95, 1.0)),
    "bulb_emerald":   (0.08, .18, (.25, 1.0, .50)),
    "bulb_amber":     (0.08, .18, (1.0, .58, .12)),
    "coal_ember":     (0.00, .32, (1.0, .36, .05)),
    "charred_bark":   (0.00, .87, (.026, .009, .004)),
    "soot_brick":     (0.00, .88, (.018, .008, .005)),
    "soot_bounce":    (0.00, .88, (.08, .022, .005)),
    "hearth_ember":   (0.00, .55, (1.0, .28, .03)),
    "antique_bronze": (0.76, .32, (.085, .036, .009)),
    "wrought_iron":   (0.68, .46, (.026, .017, .014)),
    "terracotta":     (0.00, .74, (.12, .031, .013)),
    "cream_stone":    (0.00, .68, (.16, .105, .052)),
    "window_honey":   (0.00, .25, (1.0, .82, .28)),
    "rudolph_nose":   (0.15, .16, (1.0, .14, .14)),
    "snowman_snow":   (0.00, .54, (.28, .33, .40)),
    "penguin_white":  (0.00, .56, (.24, .28, .34)),
    "fox_snow":       (0.00, .52, (.30, .36, .44)),
    "fox_tail_ice":   (0.12, .20, (.45, .92, 1.0)),
    "elf_lantern":    (0.05, .18, (1.0, .85, .32)),
    "fur_warm":       (0.00, .72, (.065, .032, .014)),
    "fur_cream":      (0.00, .72, (.17, .12, .066)),
    "cookie_warm":    (0.00, .68, (.075, .038, .012)),
    "berry_glow":     (0.35, .20, (.30, .04, .05)),
    "tangerine":      (0.04, .48, (.19, .052, .006)),
    "candle_ivory":   (0.00, .54, (.27, .18, .08)),
    "plush_fur":      (0.00, .78, (.30, .30, .31)),
    "plush_velvet":   (0.00, .68, (.11, .014, .022)),
}
SHIMMER, FAIRY, ICING = "gold_shimmer", "fairy_gold", "snow_tip"
GREEN, VELVET, LACQUER = "festive_pine", "festive_red", "festive_red_metal"
FROST, BERRY = "snowman_snow", "berry_glow"
LIGHTS = ((HONEY,"bulb_gold"),(RED,"bulb_ruby"),(ICE,"bulb_cyan"),(MINT,"bulb_emerald"))


def add(a, b):
    return a[0]+b[0], a[1]+b[1], a[2]+b[2]


def sub(a, b):
    return a[0]-b[0], a[1]-b[1], a[2]-b[2]


def mul(a, f):
    return a[0]*f, a[1]*f, a[2]*f


def dot(a, b):
    return a[0]*b[0]+a[1]*b[1]+a[2]*b[2]


def cross(a, b):
    return a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]


def unit(a):
    return mul(a, 1/sqrt(dot(a, a)))


def angles(n, phase=0):
    return [phase+tau*i/n for i in range(n)]


def polar(r, a, y=0):
    return r*cos(a), y, r*sin(a)


def xy(r, a, z=0):
    return r*cos(a), r*sin(a), z


def bounds(pts):
    axes = list(zip(*pts))
    return list(map(min, axes)), list(map(max, axes))


def tint(color, f=1):
    if isinstance(color, str):
        channels = [v/255 for v in bytes.fromhex(color)]
        color = [v/12.92 if v <= .04045 else ((v+.055)/1.055)**2.4 for v in channels]
    return tuple(min(1, f*v) for v in color)


def check(ok, why):
    if not ok:
        raise ValueError(why)


def float3(v):
    return struct.unpack("<3f", struct.pack("<3f", *v))


def model_frame(points, pivot, size):
    """Fit the entire model once, before moving any mesh into joint space."""
    lo, hi = bounds(points)
    mid = list(mul(add(lo, hi), .5))
    if pivot == "bottom_center":
        mid[1] = lo[1]
    if pivot == "top_center":
        mid[1] = hi[1]
    if pivot == "ledge_top":
        mid[1] = 0.0  # Keep the tabletop fixed between the cap and overhang.
    if pivot == "back_center":
        mid[2] = lo[2]
    if size is None:
        scale = [.048/max(math.dist(p, mid) for p in points)]*3
    else:
        shared = next(d/(b-a) for d, a, b in zip(size, lo, hi) if d)
        scale = [.001*(d/(b-a) if d else shared) for d, a, b in zip(size, lo, hi)]
    return mid, scale


def metres(p, frame):
    mid, scale = frame
    return tuple((x-y)*s for x,y,s in zip(p,mid,scale))


class Mesh:
    """Connected strips use a common winding and angle-weighted smoothing.
    Split normals at creases. Different materials can share a smoothing group.
    """
    def __init__(self):
        self.faces = {}
        self.serial = 0

    def group(self):
        self.serial += 1
        return self.serial

    def tri(self, a, b, c, color, mat=MAT, group=0):
        colors = color if isinstance(color, list) else [color]*3
        self.faces.setdefault(mat, []).append(((a, b, c), colors, group))

    def quad(self, a, b, c, d, color, mat=MAT, group=0):
        colors = color if isinstance(color, list) else [color]*4
        self.tri(a, b, c, colors[:3], mat, group)
        self.tri(a, c, d, [colors[0], *colors[2:]], mat, group)

    def cap(self, row, c, mat):
        for i in range(1, len(row)-1):
            self.tri(row[0], row[i], row[i+1], c, mat)

    def skin(self, rows, colors, mat, smooth=True, closed=False, bands=None, caps=True):
        n = max(map(len, rows))
        g = self.group() if smooth else 0
        for i in range(len(rows) if closed else len(rows)-1):
            k = (i+1) % len(rows)
            lo, hi = rows[i], rows[k]
            ca, cb = colors[i], colors[k]
            material = mat
            if bands:
                ca, material = bands[i]
                cb = ca
            for j in range(n):
                a, d = lo[j % len(lo)], lo[(j+1) % len(lo)]
                b, c = hi[j % len(hi)], hi[(j+1) % len(hi)]
                if a == d:
                    self.tri(a, b, c, [ca, cb, cb], material, g)
                elif b == c:
                    self.tri(a, b, d, [ca, cb, ca], material, g)
                else:
                    self.quad(a, b, c, d, [ca, cb, cb, ca], material, g)
        if not closed and caps:
            self.cap(rows[0], colors[0], mat)
            self.cap(rows[-1][::-1], colors[-1], mat)

    def lathe(self, p, profile, c, mat=MAT, n=10, smooth=True, aspect=1, bands=None):
        # Stations are (height, radius[, X shift, Z shift]). Zero radius = one pole.
        rows = []
        for y, r, *offset in profile:
            dx, dz = (offset+[0, 0])[:2]
            q = add(p, (dx, y, dz))
            rows.append([add(q, (r*cos(a), 0, aspect*r*sin(a))) for a in angles(n)] if r else [q])
        colors = c if isinstance(c, list) else [tint(c, .74+.36*i/(len(rows)-1)) for i in range(len(rows))]
        self.skin(rows, colors, mat, smooth, bands=bands)

    def ball(self, p, radii, c, mat=MAT, n=8, steps=4):
        x, y, z = (radii,)*3 if isinstance(radii, (int, float)) else radii
        profile = [(-y, 0)]+[(-y*cos(pi*i/steps), x*sin(pi*i/steps)) for i in range(1, steps)]+[(y, 0)]
        self.lathe(p, profile, c, mat, n, aspect=z/x)

    def bead(self, p, r, c=GOLD, mat=METAL):
        self.ball(p, r, c, mat, 5, 3)

    def gem(self, p, r, c=HONEY, mat="gold"):
        self.ball(p, r, c, mat, 4, 2)

    def pipe(self, path, radii, c, mat=MAT, n=6, bands=None, caps=True):
        rows, u = [], None
        for i, p in enumerate(path):
            r = radii[i] if isinstance(radii, (list, tuple)) else radii
            t = unit(sub(path[min(i+1, len(path)-1)], path[max(i-1, 0)]))
            if u is None or abs(dot(u, t)) > .999:
                u = unit(cross(t, X if abs(t[0]) < .8 else Z))
            else:
                u = unit(sub(u, mul(t, dot(t, u))))
            v = cross(u, t)
            rows.append([add(p, add(mul(u, r*cos(a)), mul(v, r*sin(a)))) for a in angles(n)] if r else [p])
        self.skin(rows, c if isinstance(c, list) else [c]*len(path), mat, bands=bands, caps=caps)

    def ring(self, p, r, wire, c=GOLD, mat=METAL, n=24, sides=5, vertical=False, aspect=1):
        rows = []
        for a in angles(n):
            u = xy(1, a) if vertical else polar(1, a)
            v = Z if vertical else mul(Y, -1)
            q = add(p, (u[0]*r, u[1]*r*aspect, u[2]*r*aspect))
            rows.append([add(q, add(mul(u, wire*cos(b)), mul(v, wire*sin(b)))) for b in angles(sides)])
        self.skin(rows, [c]*n, mat, closed=True)

    def box(self, p, size, c, mat=MAT, roll=0, yaw=0):
        u, w = polar(1, yaw), polar(1, yaw+pi/2)
        axes = [add(mul(u, cos(roll)), mul(Y, sin(roll))), sub(mul(Y, cos(roll)), mul(u, sin(roll))), w]
        axes = [mul(a, d/2) for a, d in zip(axes, size)]
        for i in range(3):
            for s in (-1, 1):
                q = add(p, mul(axes[i], s))
                corners = [add(q, add(mul(axes[i-2], j*s), mul(axes[i-1], k)))
                           for j, k in [(-1,-1), (1,-1), (1,1), (-1,1)]]
                self.quad(*corners, [tint(c, .84+.22*(a[1] > p[1])) for a in corners], mat)

    def plaque(self, outline, z, depth, c, mat=MAT):
        """Convex CCW XY profile, extruded towards the viewer."""
        lo = [(x, y, z-depth/2) for x, y in outline]
        hi = [(x, y, z+depth/2) for x, y in outline]
        self.cap(lo[::-1], tint(c, .8), mat)
        self.cap(hi, c, mat)
        for j in range(len(lo)):
            self.quad(lo[j-1], lo[j], hi[j], hi[j-1], tint(c, .72), mat)

    def star(self, p, r, points=5, c=GOLD, mat=METAL, inner=.43, flat=False, phase=pi/2, relief=1):
        axis = Y if flat else Z
        rim = []
        for i, a in enumerate(angles(2*points, phase)):
            d = r*(inner if i%2 else .72 if points == 8 and i%4 else 1)
            rim.append(add(p, polar(d, -a) if flat else xy(d, a)))
        for j in range(len(rim)):
            self.tri(rim[j-1], rim[j], add(p, mul(axis, .31*r*relief)),
                     tint(c, .65 if j%2 else 1.22), mat)
            self.tri(rim[j], rim[j-1], sub(p, mul(axis, .22*r*relief)), c, mat)

    def points(self):
        return (p for faces in self.faces.values() for tri, _, _ in faces for p in tri)

    def indexed(self, pivot, size, *, frame=None, translation=O):
        pts = set(self.points())
        if frame is None:
            frame = model_frame(pts, pivot, size)
        # Subtract the already-rounded hinge before rounding local positions.
        # At the floor this gives exactly -ty, including after BIN readback.
        pos = {p:float3(sub(metres(p,frame),translation)) for p in pts}
        normal = {}
        parts = {}
        for mat, faces in self.faces.items():
            parts[mat] = []
            for tri, colors, g in faces:
                tri = tuple(pos[p] for p in tri)
                a, b, c = tri
                face = unit(cross(sub(b, a), sub(c, a)))
                parts[mat].append((tri, colors, g, face))
                if g:
                    for i, p in enumerate(tri):
                        v, w = sub(tri[i-1], p), sub(tri[i-2], p)
                        weight = math.atan2(math.hypot(*cross(v, w)), dot(v, w))
                        normal[g,p] = add(normal.get((g,p), O), mul(face, weight))
        normal = {k:unit(v) for k,v in normal.items()}
        for mat, faces in parts.items():
            lookup, ids = {}, []
            for tri, colors, g, face in faces:
                for p, c in zip(tri, colors):
                    n = normal[g,p] if g else face
                    # Preserve hard creases where averaging would flip a normal.
                    if dot(n, face) < .035:
                        n = face
                    vertex = (p, n, tint(c))
                    ids.append(lookup.setdefault(vertex, len(lookup)))
            yield mat, lookup.keys(), ids


def material(name):
    metal, rough = (.78, .24) if name == METAL else (0, .8)
    if name in NIGHT_PBR:
        metal, rough, emission = NIGHT_PBR[name]
    elif name in ALPHA:
        rough = .12 if name == "glass" else .42
    m = dict(name=name, pbrMetallicRoughness=dict(metallicFactor=metal, roughnessFactor=rough,
             baseColorFactor=[1, 1, 1, ALPHA.get(name, 1)]))
    if name in NIGHT_PBR:
        m["emissiveFactor"] = list(emission)
    elif name in GLOW:
        m["emissiveFactor"] = list(GLOW[name])
    if name in ALPHA:
        m["alphaMode"] = "BLEND"
    return m


def encode(name, mesh, pivot, size):
    if not isinstance(mesh, Mesh):
        return write_glb_hierarchy(name, mesh, pivot, size)
    return pack_glb([dict(name=name, mesh=0)], [(name, mesh.indexed(pivot,size))], pivot)


def write_glb_hierarchy(name, parts, pivot, size):
    """Encode ordered (node name, mesh, hinge in mm) parts as siblings."""
    names = [key for key,_,_ in parts]
    check(names and len(set(names))==len(names) and "root" not in names and
          all(re.fullmatch(r"[a-z][a-z0-9_]*",key) for key in names), name+": invalid part names")
    frame = model_frame({p for _,mesh,_ in parts for p in mesh.points()}, pivot, size)
    nodes = [dict(name="root", children=list(range(1,len(parts)+1)))]
    meshes = []
    for i,(key,mesh,hinge) in enumerate(parts):
        t = float3(metres(hinge,frame))
        nodes.append(dict(name=key, mesh=i, translation=t))
        meshes.append((key,mesh.indexed(pivot,size,frame=frame,translation=t)))
    return pack_glb(nodes, meshes, pivot)


def pack_glb(nodes, streams, pivot):
    blob, views, accessors, meshes, material_ids = bytearray(), [], [], [], {}
    def accessor(values, indices=False):
        fmt = "<H" if indices else "<3f"
        data = b"".join(struct.pack(fmt, *v) for v in values)
        blob.extend(bytes(-len(blob)%4))
        views.append(dict(buffer=0, byteOffset=len(blob), byteLength=len(data),
                          target=34963 if indices else 34962))
        blob.extend(data)
        lo, hi = bounds(struct.iter_unpack(fmt, data))
        accessors.append(dict(bufferView=len(views)-1, componentType=5123 if indices else 5126,
                              type="SCALAR" if indices else "VEC3", count=len(data)//struct.calcsize(fmt),
                              min=lo, max=hi))
        return len(accessors)-1
    for name,stream in streams:
        primitives = []
        for mat, vertices, ids in stream:
            attrs = {k:accessor(v) for k, v in zip(("POSITION", "NORMAL", "COLOR_0"), zip(*vertices))}
            primitives.append(dict(attributes=attrs, indices=accessor([(i,) for i in ids], True),
                                   material=material_ids.setdefault(mat,len(material_ids)), mode=4))
        meshes.append(dict(name=name, primitives=primitives, extras=dict(units="m", front="+Z", pivot=pivot)))
    blob.extend(bytes(-len(blob)%4))
    doc = dict(asset=dict(version="2.0", generator="Christmas Genesis Lab"),
               scene=0, scenes=[dict(nodes=[0])], nodes=nodes, meshes=meshes,
               buffers=[dict(byteLength=len(blob))], bufferViews=views, accessors=accessors,
               materials=[material(mat) for mat in material_ids])
    data = json.dumps(doc, separators=(",", ":"), allow_nan=False).encode()
    data += b" "*(-len(data)%4)
    return (struct.pack("<4sIII4s", b"glTF", 2, 28+len(data)+len(blob), len(data), b"JSON")
            +data+struct.pack("<I4s", len(blob), b"BIN\0")+blob)


# ---- Shared jewellery, foliage and fabric
def leaf(m, p, tip, width, c=JADE, normal=Z, holly=False, mat=GREEN):
    d = sub(tip, p)
    v = mul(unit(cross(normal, d)), width)
    up = mul(unit(cross(d, v)), width*.45)
    mid = add(p, mul(d, .5))
    profile = [(.23,.88), (.34,.55), (.57,1), (.65,.6), (.83,.7)] if holly else [(.47,1)]
    rim = [p]+[add(add(p, mul(d, t)), mul(v, -s)) for t,s in profile]+[tip]
    rim += [add(add(p, mul(d, t)), mul(v, s)) for t,s in profile[::-1]]
    for i in range(len(rim)):
        m.tri(rim[i-1], rim[i], add(mid, up), tint(c, 1.16 if i <= len(rim)//2 and i else .72),mat)
        m.tri(rim[i], rim[i-1], sub(mid, up), tint(c, .64),mat)


def bow(m, p, s, c=RED, tails=True, trim=False):
    for sign in (-1, 1):
        def at(x, y, z):
            return add(p, mul((x*sign, y, z), s))
        loop = [at(.02,0,0), at(.46,.36,0), at(.83,.38,.04), at(.94,.13,.1),
                at(.84,-.16,.16), at(.46,-.16,.19), at(.04,0,.14)]
        m.pipe(loop, [s*r for r in (.1,.14,.15,.17,.15,.14,.1)], c, VELVET, 4 if s>70 else 6)
        if tails:
            path = [at(.05,0,0), at(.36,-.37,-.03), at(.5,-.83,.06), at(.7,-1,.13)]
            m.pipe(path, [s*r for r in (.13,.16,.18,.15)], c, VELVET, 4)
            if trim:
                m.pipe([add(q, (0,0,s*.157)) for q in path], s*.025, GOLD, SHIMMER, 4)
        if trim:
            m.pipe([add(q, (0,0,s*.142)) for q in loop], s*.026, GOLD, SHIMMER, 4)
    knot,mat = (GOLD,SHIMMER) if trim else (c,VELVET)
    m.ball(add(p, (0,0,.14*s)), (.26*s,.27*s,.22*s), knot, mat)


def bell(m, p, r, n=10):
    m.lathe(p, [(y*r,d*r) for y,d in [(0,.97),(.13,1),(.32,.78),(.97,.65),(1.32,.46),(1.47,0)]],
            [BRASS,HONEY,GOLD,GOLD,HONEY,BRASS], SHIMMER, n)
    m.bead(add(p, (0,-.08*r,0)), r*.32, BRASS,SHIMMER)


def flake(m, p, r, fern=False):
    for a in angles(6, pi/2):
        def q(d, angle=0):
            return add(p, xy(d*r,a+angle))
        m.pipe([q(.07),q(.91)], r*.069, ICE, ICING, 4)
        for sign in (-1,1):
            for t in ([.32,.6] if fern else [.48]):
                m.pipe([q(t,.018*sign),q(t+.29,sign*.29)], [r*.067,0], SNOW, ICING, 4)
        m.gem(q(.93), r*.105, ICE, "ice")
    m.star(add(p,(0,0,.045*r)),r*.47,6,SNOW,inner=.62)


def fire(m, p, s, tongues=3):
    for k, (x,h,w,z) in enumerate([(0,1,.32,0),(-.29,.67,.17,.02),(.27,.54,.18,.07),(0,.63,.19,.23)][:tongues]):
        f = -1 if k%2 else 1
        m.lathe(add(p,mul((x,0,z),s)), [(y*h*s,r*s*w,dx*s*f) for y,r,dx in
                [(0,0,0),(.16,.94,0),(.38,1,.04),(.7,.45,-.07),(1,0,.1)]],
                [RED,ORANGE,GOLD,HONEY,SNOW] if k != 3 else [ORANGE,GOLD,HONEY,IVORY,SNOW],
                "gold" if k == 3 else "fire", 7, aspect=.76)


def parcel(m, p, s, c=RUBY, band=GOLD):
    def block(y, dims, color, mat):
        m.box(add(p,(0,s*y,0)), mul(dims,s), color, mat)
    wrap = GREEN if c==JADE else "sapphire" if c==BLUE else VELVET
    block(.34,(.94,.68,.94),c,wrap)
    block(.68,(1,.16,1),tint(c,1.28),wrap)
    for a,b in [(.15,1.012),(1.012,.15)]:
        block(.385,(a,.77,b),band,SHIMMER)
    m.gem(add(p,(0,.82*s,0)),(.18*s,.12*s,.12*s),band,SHIMMER)


def cane(m, p, height, a, n=5):
    steps = [(0,i*.125) for i in range(7)]
    steps.extend((.175*(1-cos(t*pi/6)), .75+.175*sin(t*pi/6)) for t in range(1,8))
    path = [add(p,polar(height*(x+.21*y),a,height*y)) for x,y in steps]
    m.pipe(path,height*.049,SNOW,ICING,n,bands=[(RED,VELVET) if i%2 else (SNOW,ICING)
                                               for i in range(len(path)-1)])


# ---- Alchemy tokens, normalized to a 48 mm bounding sphere
def element(key):
    m = Mesh()
    if key in ("snow","frost"):
        fern = key == "frost"
        flake(m,O,39,fern)
        if not fern:
            m.ring(O,43,4.7,ICE,"frost",32,6,True)
            m.ring(O,44,1.1,SNOW,"ice",24,3,True)
        else:
            for a in angles(6):
                m.gem(xy(25,a), (3,3,4))
            m.ring(O,17,1.7,BLUE,METAL,18,4,True)
    elif key == "pine":
        m.lathe((0,-30,0),[(-11,0),(-4,18),(3,24),(9,14),(12,0)], [PINE,JADE,MINT,FIR,PINE],METAL,8,False)
        m.pipe([(-10,-27,0),(0,5,0),(13,39,0)], [3,2,0],WOOD)
        for i in range(6):
            for side in (-1,1):
                p = (-9+i*3.4,-23+i*9,0)
                leaf(m,p,add(p,(side*(29-i*2.7)+5,15+i,(-1)**i*5)),5,[PINE,FIR,JADE,MINT][(i+1)//2])
        for j in range(4):
            for a in angles(5,j*.61):
                p = add((13,-18+j*5,11),polar(6-j*.6,a))
                m.gem(p,(4,5,4),[BARK,WOOD,"BD7245",COOKIE][j],MAT)
        for x,y in [(-13,4),(-6,10),(-4,1)]:
            m.bead((x,y,7),5,RED)
    elif key == "flame":
        fire(m,(0,-31,0),71,4)
        m.ball((0,-32,0),(27,8,22),ORANGE,"fire",12)
        m.ring((0,-33,0),26,3,BRASS,n=16)
        for i in range(4):
            m.star(((-1)**i*(15+i*4),32-i*9,3),4,4,HONEY,"gold")
    elif key == "starlight":
        m.star(O,45,8,GOLD,METAL,.33)
        m.star((0,0,10),23,8,HONEY,"gold")
        m.ring(O,34,2.1,n=32,vertical=True)
        m.ball((0,0,15),8,IVORY,"gold")
        for a in angles(8,pi/8):
            m.gem(xy(34,a),3)
    elif key == "magic_dust":
        path = [xy(34,1.16+i*.205,-3) for i in range(21)]
        m.pipe(path,[9*sin(pi*i/20) if 0<i<20 else 0 for i in range(21)],GOLD,METAL,7)
        m.star((5,4,3),21,5,"B785FF","violet")
        for i in range(13):
            p = xy(14+2.2*i,-1.2+.41*i,9*sin(i))
            m.star(p,3+i%4,4,HONEY if i%2 else "B691FF","gold" if i%2 else "violet")
    elif key == "ice_crystal":
        for side in (-1,1,0):
            m.lathe((side*18,-25,0),[(-13,0),(0,11),(27 if side else 47,13,side*5),
                    (40 if side else 69,0,side*9)],[BLUE,"44C4F4",ICE,SNOW],MAT,7,False)
        for a in angles(7):
            m.pipe([polar(10,a,9),polar(18,a,29)],[4,0],ICE,"ice",5)
        m.star((0,0,14),10,4,SNOW,"ice")
        m.ring((0,-22,0),19,2.2,n=16)
    elif key == "bell":
        bell(m,(0,-25,0),32,16)
        m.ring((0,-22,0),31,2.2,HONEY,n=20)
        m.ring((0,25,0),9,3,n=12,vertical=True)
        bow(m,(0,21,17),19)
        for s in (-1,1):
            leaf(m,(0,20,9),(s*31,32,8),8,JADE,Z,True)
    elif key == "sugar":
        for i in range(7):
            p = polar(17,i*2.4,i*5-17)
            m.box(p,(22,22,22),[SNOW,"FFE5ED",IVORY][i%3],roll=i*.53,yaw=i*.81)
        path = [polar(32,i*.36,i*1.75-28) for i in range(33)]
        m.pipe(path,3.4,SNOW,n=6,bands=[(PINK if i//2%2 else SNOW,MAT) for i in range(32)])
        for p in path[::4]:
            m.star(p,5,4,SNOW,"ice")
    elif key == "gingerbread":
        m.pipe([(0,0,-7),(0,0,7)],33,COOKIE,n=24)
        for a in angles(16):
            m.ball(xy(32,a),(7,7,6),COOKIE,MAT,6,3)
            m.gem(xy(26,a,8),2.5,IVORY,MAT)
        m.ring((0,0,7),30,2,IVORY,MAT,24,4,True)
        m.star((0,0,8),23,5,IVORY,MAT)
        m.star((0,0,11),16,5,RUBY,METAL)
    elif key == "ribbon":
        bow(m,(0,6,0),39,RED,True,True)
        for side in (-1,1):
            leaf(m,(0,8,-6),(side*21,36,-5),8,FIR,Z,True)
        m.bead((0,9,14),6,RUBY)
    elif key == "snowfall":
        for x,y,r in [(-22,11,15),(-7,19,19),(12,16,17),(25,9,12),(0,8,17)]:
            m.ball((x,y,0),(r,r*.87,r*.77),[ICE,SNOW,SNOW,SNOW,SNOW],MAT,9)
        for i in range(6):
            p = (-28+11*i,-14-(i%3)*9,3)
            m.star(p,6,6,ICE,"ice",.27)
            m.gem(add(p,(0,0,2)),2,SNOW,MAT)
    elif key == "wonderland":
        m.pipe([xy(40,3.53+i*.19) for i in range(13)],[0,4,7,9,10,11,12,11,10,9,7,4,0],SNOW,n=7)
        for x,h in [(-19,9),(19,14),(0,26)]:
            m.lathe((x,0,0),[(-31,10),(h-6,8),(h-3,11),(h,11)],ICE,MAT,8,False)
            m.lathe((x,h,0),[(0,12),(18,0)],[BLUE,SNOW],METAL,8,False)
            m.box((x,h-12,8),(4,9,2),HONEY,"gold")
            m.gem((x,h+18,0),3)
        m.star((0,3,11),7,4,SNOW,"ice")
    elif key == "aurora":
        for j in range(2):
            path = [(-35+5*i,13*sin(i*.54+j*.9)+j*11-6,11*cos(i*.54+j*.9)) for i in range(15)]
            m.pipe(path,[0]+[5]*13+[0],[MINT if i<7 else ICE if i<11 else HONEY for i in range(15)],
                   ("mint","ice")[j],5)
        m.ring(O,41,1.6,n=26,vertical=True)
        for a in angles(7,pi/2):
            m.star(xy(41,a),5.5,4,HONEY,"gold")
    elif key == "santa_miracle":
        m.ring(O,41,2,n=25,vertical=True)
        m.star((0,10,0),27,8,HONEY,"gold")
        for i in range(5):
            x = (i-2)*11
            m.pipe([(x,-10,2),(x*1.27,9+5*(i%2),4)],[7,0],GOLD,METAL,5)
            m.gem((x*1.27,9+5*(i%2),4),3,RED,"ruby")
        parcel(m,(-14,-26,5),15)
        m.plaque([(2,-23),(19,-23),(29,-13),(16,-16),(3,-10)],6,6,RED)
        m.pipe([(0,-26,8),(22,-26,8),(30,-21,8),(29,-17,8)],1.5,GOLD,METAL)
    else:
        raise ValueError(key)
    return m


# ---- Table miniatures
def cocoa():
    m = Mesh()
    m.lathe(O,[(0,32),(6,38),(82,46),(88,45),(89,41),(76,39)],
            [WINE,RUBY,RED,RUBY,IVORY,IVORY],VELVET,16)
    m.lathe(O,[(78,40),(81,40)],"542523",MAT,16)
    m.pipe([(38+30*sin(i*pi/10),48+27*cos(i*pi/10),0) for i in range(11)],8,RUBY,VELVET,n=7)
    for y in (18,67):
        m.lathe(O,[(y-2,40+.106*y),(y+2,40+.106*y)],SNOW,FROST,16)
    for a in angles(7,pi/2):
        u = polar(1,a+pi/2)
        p = polar(43,a,43)
        for b in angles(3,pi/2):
            v = add(mul(u,13*cos(b)),(0,13*sin(b),0))
            m.pipe([sub(p,v),add(p,v)],1.65,SNOW,FROST,n=4)
    for x,z,a in [(-14,13,.19),(9,6,-.21),(-9,-9,.05)]:
        m.pipe([(x,79,z),(x+13*a,93,z+3)],9,SNOW,FROST,n=7)
    m.pipe([(13,74,-13),(30,118,-20)],5.5,"C4612C","cookie_warm",n=8)
    for j in range(2):
        path = [(-13+19*j+4*sin(i*.82+j),92+i*5,4-j*7) for i in range(9)]
        m.pipe(path,[0,2,3,3,2.5,2,1.8,1,0],SNOW,"steam",4)
    return m


def pillar(m, x, y, z, h, r, c, flame=True):
    m.lathe((x,y,z),[(0,r*.94),(h*.9,r),(h,r*.92),(h*.96,0)],[tint(c,.7),c,IVORY,HONEY],
            "candle_ivory" if c==IVORY else VELVET,10)
    for i,a in enumerate(angles(4,.44)):
        p = add((x,y+h,z),polar(r*.9,a))
        m.pipe([add(p,(0,-h*(.14+.07*(i%3)),0)),add(p,(0,-r*.21,0)),p],
               [0,r*.17,r*.12],IVORY,"candle_ivory",n=5)
    m.pipe([(x,y+h*.96,z),(x,y+h+r*.32,z)],r*.065,DARK,n=4)
    if flame:
        m.lathe((x,y+h+r*.12,z),[(0,0),(.39*r,.36*r),(.68*r,.29*r),(1.47*r,0,.21*r)],
                [ORANGE,GOLD,HONEY,IVORY],"bulb_gold",7)
    else:
        m.bead((x,y+h+r*.32,z),2.8,ORANGE,"coal_ember")


def candle():
    m = Mesh()
    m.lathe(O,[(0,46),(6,52),(10,72),(20,76),(16,64),(11,0)],[BRASS,GOLD,BRASS,HONEY,GOLD,BRASS],SHIMMER,16)
    pillar(m,-20,9,-8,125,27,RUBY)
    pillar(m,25,9,16,83,21,IVORY)
    for i in range(4):
        leaf(m,(0,22,46),((-1)**i*(48+i*2),27,22+i*14),11,JADE if i%2 else FIR,Y,True)
    for x,z in [(-12,48),(3,54),(8,40)]:
        m.bead((x,31,z),9,RED,BERRY)
    return m


def bevel(m, p, dims, cut, color, mat=MAT, roll=0, corner=None):
    """Mitred corners, separate chamfer normals and a flat top for stacking."""
    x, y, z = mul(dims, .5)
    radius = corner or cut*1.6
    rows = []
    for h, inset in [(-y,cut), (cut-y,0), (y-cut,0), (y,cut)]:
        w, d, k = x-inset, z-inset, radius-.58*inset
        ring = [(w,d-k),(w-k,d),(k-w,d),(-w,d-k),(-w,k-d),(k-w,-d),(w-k,-d),(w,k-d)]
        rows.append([add(p,(u*cos(roll)-h*sin(roll),h*cos(roll)+u*sin(roll),v)) for u,v in ring])
    colors = [tint(color,v) for v in (.60,.83,1.05,1.28)]
    for i in range(3):
        m.skin(rows[i:i+2],colors[i:i+2],mat,smooth=False,caps=False)
    m.cap(rows[0],colors[0],mat)
    m.cap(rows[-1][::-1],colors[-1],mat)


def satin(m, path, across, widths, thickness, fork=0, crimson=False):
    """Sweep a convex ribbon cross-section with narrow selvages. The centre
    pair recedes at a fork, leaving both cut ends closed around the notch.
    """
    profile = [(1,0),(.87,.79),(0,1.28),(-.87,.79),(-1,0),(-.87,-.79),(0,-1.28),(.87,-.79)]
    rows = []
    for i, p in enumerate(path):
        t = unit(sub(path[min(i+1,len(path)-1)],path[max(i-1,0)]))
        v = unit(cross(across,t))
        u = cross(t,v)
        row = []
        for a,b in profile:
            inset = fork*(1-abs(a)) if i == len(path)-1 else 0
            row.append(add(sub(p,mul(t,inset)),add(mul(u,widths[i]*a),mul(v,thickness*b))))
        rows.append(row)
    g = m.group()
    for lo,hi in zip(rows,rows[1:]):
        for j in range(8):
            trim = j in (0,1,4,5)
            c = (RED if j in (2,3) else RUBY) if crimson else ("F2A82D" if j in (2,7) else GOLD)
            m.quad(lo[j-1],hi[j-1],hi[j],lo[j],HONEY if trim else c,
                   VELVET if crimson and not trim else SHIMMER,g)
    m.cap(rows[0],BRASS,SHIMMER)
    # Close each half separately so a swallowtail has no triangles across the V.
    for ids in [(2,3,4,5,6),(6,7,0,1,2)]:
        m.cap([rows[-1][j] for j in reversed(ids)],GOLD,SHIMMER)


def gift_box():
    m = Mesh()
    bevel(m,(0,66,0),(220,132,220),5,RUBY,VELVET,corner=10)
    bevel(m,(0,130,0),(222,8,222),1.6,WINE,VELVET,corner=9)
    bevel(m,(0,148,0),(232,30,232),4,RED,VELVET,corner=11)
    # Gilt pinstripes and two small stamped snow rosettes on each face.
    for a in angles(4,pi/2):
        def face(x,y,d):
            return add(polar(d,a,y),polar(x,a-pi/2))
        for h,w,d in [(12,204,110),(138,214,116),(158,211,116)]:
            m.box(face(0,h,d),(w,1.6,1.4),GOLD,SHIMMER,yaw=a-pi/2)
        for sign in (-1,1):
            x = 69*sign
            for b in angles(3,pi/6):
                m.box(face(x,63,110.6),(25,1.9,1.2),GOLD,SHIMMER,roll=b,yaw=a-pi/2)
                for s in (-1,1):
                    m.gem(face(x+13*s*cos(b),63+13*s*sin(b),111),2.6,HONEY,SHIMMER)
            m.bead(face(x,63,111),3.7,GOLD,SHIMMER)
    # Each unbroken band runs up one face, around the lip and down the opposite
    # face. Arch the upper one across the lower one at the crossing.
    for a in (0,pi/2):
        half = [(1,109),(5,112),(124,112),(131,114),(136,118),(158,118),
                (163,116),(165,111),(165,54),(170 if a==0 else 165,24)]
        path = [polar(d,a,y) for y,d in half]+[polar(-d,a,y) for y,d in reversed(half)]
        satin(m,path,polar(1,a-pi/2),[19]*len(path),1.9)
    for sign in (-1,1):
        # Follow both bevels of the lid, then tuck under the lip. Hold X
        # through the turn so both selvages clear the step at the same height.
        path = [(sign*x,y,z) for x,y,z in [(7,174,6),(31,171,52),(42,168,94),
                (48,166.8,110),(49,166,114),(49,164,117.4),(49,160,119.3),
                (49,156,119.6),(49,139,119.6),(49,136,119.1),(49,133,117),
                (49,130.5,114.8),(49,127,113.7),(49,124,112.9),(48,118,112.7),
                (46,107,112.7),(44,80+sign*6,112.9)]]
        satin(m,path,X,[9,14,15,15,15,15.5]+[16]*9+[17,19],1.95,15)
    # Bent satin loops. Four open horizontal petals alternate with the upright tier.
    for inner in (False,True):
        for k,a in enumerate(angles(4, (.09 if inner else pi/4)+.04)):
            length = (64 if inner else 102)*(1+.035*cos(k*4))
            height = (63 if inner else 44)*(1+.055*sin(k*4))
            path, widths = [], []
            for i in range(15):
                t = i/14
                r = 6+length*sin(pi*t)**1.1
                h = 173+height*(sin(pi*t)**.65)*(.56+.61*cos(pi*t)) + (6 if inner else 0)
                path.append(add(polar(r,a,h),polar((t-.5)*13,a+pi/2)))
                widths.append((10 if inner else 11)+(9 if inner else 12)*sin(pi*t)**.7)
            satin(m,path,polar(1,a+pi/2),widths,2.6)
    m.ball((0,197,0),(24,23,22),GOLD,SHIMMER,12,7)
    m.pipe([(0,180,-13),(0,206,-18),(0,219,-6),(0,219,7),(0,205,19),(0,178,13)],
           6,HONEY,SHIMMER,6)
    # Hang the tag from its eyelet, 19 mm farther right. Scale the stationery
    # to the clear panel and cant it back inwards to stay inside the corner.
    a, scale = -.215, .76
    def tag(x,y,z):
        return (94+scale*(x*cos(a)-(y-21)*sin(a)),118+scale*(x*sin(a)+(y-21)*cos(a)),z)
    m.pipe([(3,186,19),(19,179,39),(36,174,59),(51,171.5,77),(65,168.4,93),
            (75,166,106),(80,164,113),(82,161,116.5),(84,157,118.3),(86,149,118.5),
            (89,138,118.3),(91,132,117),(92.5,126,115.9),tag(0,21,115.3)],1.25,GOLD,SHIMMER,6)
    outline = [(-19,-29),(19,-29),(19,17),(8,30),(-8,30),(-19,17)]
    m.plaque([tag(x,y,0)[:2] for x,y in outline],113.5,3.5*scale,SNOW,FROST)
    m.ring(tag(0,21,115.2),3.2*scale,1.15*scale,GOLD,SHIMMER,10,4,True)
    m.ball(tag(0,-5,115),mul((12,12,2.4),scale),RUBY,LACQUER,12,5)
    m.star(tag(0,-5,116.6),8*scale,5,HONEY,"bulb_gold",phase=pi/2+a)
    for s in (-1,1):
        path = [tag(s*x,y,115) for x,y in [(7,-25),(15,-25),(15,-17)]]
        m.pipe(path,.95*scale,GOLD,SHIMMER,4)
    return m


def candy_cane():
    m = Mesh()
    m.lathe(O,[(0,42),(10,48),(74,48),(90,39),(102,42)],ICE,"glass",10)
    for y,r in [(8,48),(78,46),(95,41)]:
        m.lathe(O,[(y-5,r),(y+5,r)],RED if y!=95 else GOLD,LACQUER if y!=95 else SHIMMER,10)
    for i,a in enumerate(angles(5,pi/2)):
        cane(m,polar(13,a,9+i%2*14),181,a,4)
    for s in (-1,1):
        m.pipe([(0,76,47),(s*26,88,48),(s*31,74,50),(0,75,51),(s*16,49,55)],
               [4,7,7,4,6],JADE,GREEN,4)
    m.bead((0,76,55),8,GOLD,SHIMMER)
    return m


def snow_globe():
    m = Mesh()
    m.lathe(O,[(0,66),(9,74),(17,65),(35,59),(43,70)], [BARK,WOOD,BARK,WOOD,BRASS],MAT,16)
    for y,r in [(10,72),(43,69)]:
        m.ring((0,y,0),r,3,GOLD,SHIMMER,16,4)
    m.lathe(O,[(42,65),(50,63),(57,0)],SNOW,FROST,12)
    for i in range(3):
        r = 37-i*7
        m.lathe((-23,50+24*i,-4),[(0,r),(10,r*.82),(46,0)],[PINE,JADE,MINT],GREEN,8)
        m.lathe((-23,50+24*i,-4),[(18,r*.67),(47,0)],SNOW,FROST,8)
    m.star((-23,149,-4),11,5,HONEY,"bulb_gold")
    m.plaque([(0,53),(47,53),(47,81),(23,102),(0,81)],14,36,RED,VELVET)
    for s in (-1,1):
        m.box((23+s*14,92,14),(42,6,45),SNOW,FROST,roll=-s*.72)
        m.box((23+s*13,70,33),(9,11,3),HONEY,"window_honey")
    m.box((23,64,33),(9,21,3),BARK)
    for i in range(16):
        m.gem(polar(57,i*2.4,78+i*37%82),2.5,SNOW,FROST)
    # Only the outward glass surface blends. Reflections are narrow opaque inlays.
    m.lathe((0,122,0),[(-79,48),(-51,74),(-15,89),(20,88),(52,73),(77,46),(90,0)],
            [ICE,ICE,SNOW,ICE,SNOW,SNOW,ICE],"glass",14)
    m.pipe([(-70,145,51),(-63,161,50),(-49,180,48),(-33,194,42)],[0,3,4,0],SNOW,FROST,n=4)
    return m


def peppermint(m, p, r, side=0):
    """Pinwheel of swept red and vanilla sugar around a raised centre."""
    u,v = polar(1,side),polar(1,side+pi/2)
    def q(a,d,h):
        return add(p,add(add(mul(u,r*d*cos(a)),(0,r*d*sin(a),0)),mul(v,r*h)))
    for i,a in enumerate(angles(12)):
        b = a+pi/6
        c,mat = (RED,VELVET) if i%2 else (SNOW,ICING)
        m.tri(q(0,0,.46),q(a+.43,.51,.39),q(b+.43,.51,.39),c,mat)
        m.quad(q(a+.43,.51,.39),q(a,1,.21),q(b,1,.21),q(b+.43,.51,.39),c,mat)
        m.quad(q(a,1,.21),q(a,1,-.28),q(b,1,-.28),q(b,1,.21),c,mat)
        m.tri(q(0,0,-.28),q(b,1,-.28),q(a,1,-.28),c,mat)


def candy_finish(c):
    return {GOLD:SHIMMER, JADE:GREEN, BLUE:"sapphire"}.get(c,BERRY)


def gumdrop(m, p, r, c):
    m.lathe(p,[(0,r),(.69*r,.91*r),(1.11*r,.61*r),(1.26*r,0)],
            [tint(c,.75),c,tint(c,1.35),IVORY],candy_finish(c),7)


def bakery_windows(m):
    for a in angles(4):
        side = abs(sin(a))>.5
        for sign in (-1,1):
            x = sign*(40 if side else 64)
            d = (104 if side else 76 if cos(a)>0 else 88)
            def pane(u,y,z):
                return add(polar(d+z,a+pi/2,y),polar(x+u,a))
            for h,w,height,offset,depth,c,mat in [(75,49,59,1,6,BARK,MAT),(75,41,51,5,4,HONEY,"window_honey"),
                    (75,4,53,9,4,WOOD,MAT),(78,44,4,9,4,WOOD,MAT),
                    (45,56,7,8,11,IVORY,ICING),(105,52,6,7,10,SNOW,ICING)]:
                m.box(pane(0,h,offset),(w,height,depth),c,mat,yaw=a)
            for j in (-1,1):
                m.pipe([pane(23*j,47,6),pane(23*j,104,6)],2.4,IVORY,ICING,5)
            m.pipe([pane(j*8,109-4*(j%2),7) for j in range(-3,4)],2.7,SNOW,ICING,4)
    # Round fanlight in a gingerbread bezel.
    m.pipe([(0,149,75),(0,149,81)],23,BARK,n=16)
    m.pipe([(0,149,81),(0,149,84)],20,HONEY,"window_honey",16)
    m.ring((0,149,84),21,3.7,SNOW,ICING,16,5,True)
    for a in (0,pi/2):
        m.box((0,149,86),(39,3.7,3),WOOD,roll=a)
    m.bead((0,149,88),4,GOLD,SHIMMER)
    # Arched, warmly backlit opening with a low orange apron and a holly wreath.
    def door(r):
        return [(-r,17),(r,17)]+[(r*cos(a*pi/10),73+r*sin(a*pi/10)) for a in range(11)]
    m.plaque(door(31),80,10,BARK)
    m.plaque(door(24),86,4,GOLD,"window_honey")
    m.box((0,37,89),(47,39,3),ORANGE,"coal_ember")
    for x in (-21,0,21):
        m.box((x,37,91),(2,38,2),COOKIE,"cookie_warm")
    m.box((0,56,91),(46,4,3),BARK)
    m.pipe([(x,y,89) for x,y in door(30)[1:]+[door(30)[0]]],4.6,IVORY,ICING,6)
    m.ring((0,77,92),13,4.6,FIR,GREEN,12,5,True)
    for i,a in enumerate(angles(7)):
        m.bead(add((0,77,96),xy(13,a)),2.8,RED if i%2 else JADE,BERRY if i%2 else GREEN)
    m.bead((15,47,95),4.5,GOLD,SHIMMER)


def ginger_roof(m):
    candy = [RED,JADE,GOLD,"FF5592",BLUE]
    # A joined ridge and gently quilted frosting with a thick, rounded eave.
    # The last ring curls under the exposed cookie edge.
    for s in (-1,1):
        m.box((s*65,166,-8),(166,16,193),BARK,roll=-s*.616)
    xs = [-140,-137,-129,-99,-66,-33,0,33,66,99,129,137,140]
    def roof_y(x):
        return 232-.70*abs(x)-max(0,abs(x)-134)*1.65
    rows = []
    for i,x in enumerate(xs):
        rows.append([(x,roof_y(x)+2.1*sin(j*2.12+i*.8),-110+17*j) for j in range(13)])
    g = m.group()
    for left,right in zip(rows,rows[1:]):
        for j in range(12):
            m.quad(left[j],left[j+1],right[j+1],right[j],
                   ["F6EFED","E6F3FF",SNOW,"F8EDDD"],ICING,g)
    # Seal the overhanging frosting at the cookie line. Split the underside
    # along the ridge so it stays pitched all the way across the gables.
    perimeter = rows[0][:-1]+[row[-1] for row in rows[:-1]]
    perimeter += rows[-1][:0:-1]+[row[0] for row in rows[:0:-1]]
    under = [(x,211-.70*abs(x)+max(0,abs(x)-129)*.59,z) for x,_,z in perimeter]
    for j,top in enumerate(perimeter):
        m.quad(top,perimeter[j-1],under[j-1],under[j],"D5EAFA",ICING)
    for sign in (-1,1):
        half = [p for p in under if p[0]*sign>=0]
        for j,b in enumerate(half):
            m.tri(b,half[j-1],(sign*67,164,-8),IVORY,ICING)
    for sign in (-1,1):
        # Icing on both gables, with tapered drops between the broad scallops.
        z = -8+sign*101
        contour = [(x,roof_y(x)-9,z) for x in xs]
        m.pipe(contour,10,SNOW,ICING,6)
        for j in range(-7,8):
            x = j*18
            h = roof_y(x)-9
            m.ball((x,h,z+sign*2),(12,14+3*cos(j*2.4),9),SNOW,ICING,6,3)
        for x in (-97,97):
            peppermint(m,(x,roof_y(x)-10,z+sign*10),12,0 if sign>0 else pi)
        for i in range(11):
            x,zside = 134*sign,-99+18.1*i
            h = 21+11*(.5+.5*sin(5*i+sign))
            m.lathe((x,136,zside),[(-h,0),(-h+5,6),(-8,11),(1,10),(6,0)],
                    ["BCE4FF",SNOW,IVORY,SNOW,SNOW],ICING,6,aspect=1.15)
            if i%2==0:
                gumdrop(m,(sign*126,142,zside),8,candy[(i+sign)%5])
        # Cross-hatched piped sugar follows the two sloped roof panels.
        for k in range(-2,4):
            for slope in (-1,1):
                line = []
                for t in range(3,127,5):
                    zline = 54*k+slope*(t-60)*.79
                    if -105<=zline<=89:
                        line.append((sign*t,roof_y(t)+1.8,zline))
                if len(line)>1:
                    m.pipe([line[0],line[-1]],2.7,SNOW,ICING,5)
        # The under-eave piping continues around the candy columns.
        m.pipe([(sign*106,119-6*(i%2),-86+13.5*i) for i in range(13)],3.8,IVORY,ICING,5)
    m.pipe([(0,230,-108),(0,230,93)],8,SNOW,ICING,8)
    for i in range(9):
        gumdrop(m,(0,233,-99+23*i),10,candy[i%5])
    peppermint(m,(0,225,105),14)
    # Mortared chimney stack and a rolled frosting cap.
    m.box((-72,204,-42),(35,62,38),WOOD)
    for j in range(3):
        for k in range(1+j%2):
            x = -72 if j%2==0 else -81+18*k
            m.box((x,200+12*j,-42),(37 if j%2==0 else 17,10,40),["B54732","CE6533"][j%2])
    bevel(m,(-72,234,-42),(51,16,52),4,SNOW,ICING)
    m.box((-72,242,-42),(29,2,28),BARK)
    # Overlapping billows drift in X and Z. Keep the last plume at the
    # original 280.4 mm high point so fitting the model leaves the house alone.
    for x,y,z,rx,ry,rz,dx,dz in [
            (-72,248,-42,8,8.5,8,-1,1),(-69,258,-45,14,11.5,13,2,-2.5),
            (-52,265,-56,15,11.5,13,4,-2),(-39,272.4,-63,9.5,8,8.5,-2,1.5)]:
        rows = []
        for i in range(7):
            t = -cos(pi*i/6)
            r = sin(pi*i/6)*(1+.16*t)
            p = (x+dx*t,y+ry*t,z+dz*t)
            if i in (0,6):
                rows.append([p])
            else:
                rows.append([add(p,(rx*r*cos(a),.9*r*sin(3*a+x),rz*r*sin(a))) for a in angles(12)])
        m.skin(rows,[IVORY,IVORY,"FFF9E7",SNOW,SNOW,SNOW,SNOW],"chimney_steam")


def gingerbread_house():
    m = Mesh()
    bevel(m,(0,6,8),(294,12,234),3,COOKIE,"cookie_warm",corner=21)
    bevel(m,(0,14,8),(300,13,240),4,SNOW,ICING,corner=23)
    m.plaque([(-104,17),(104,17),(104,129),(0,207),(-104,129)],-6,164,COOKIE,"cookie_warm")
    for s in (-1,1):
        for z in (-88,76):
            # Helical candy stripes run uninterrupted from the sill to the roof.
            p = (s*103,18,z)
            rows = [[add(p,polar(9,a-j*.79,13.5*j)) for a in angles(8)] for j in range(9)]
            g = m.group()
            for lo,hi in zip(rows,rows[1:]):
                for j in range(8):
                    white = j%4<2
                    m.quad(lo[j-1],hi[j-1],hi[j],lo[j],SNOW if white else RED,ICING if white else VELVET,g)
            m.cap(rows[0],RED,VELVET)
            m.cap(rows[-1][::-1],SNOW,ICING)
        m.pipe([(-103+j*12.875,124-6*(j%2),-6+s*84) for j in range(17)],3.5,SNOW,ICING,5)
        for i,x in enumerate((48,70,93,117)):
            gumdrop(m,(x*s,20,95+4*sin(i)),8+i%2*2,[JADE,RED,GOLD,"ED5C90"][i])
        for z,c in [(-57,JADE),(-34,RED),(33,RED),(56,GOLD)]:
            m.gem((s*119,24,z),(9,9,9),c,candy_finish(c))
    for i,(x,z) in enumerate([(-9,96),(8,96),(-1,106),(-10,116),(8,117)]):
        c = [RED,JADE,GOLD,BLUE,RED][i]
        m.bead((x,21,z),(8,3.6,6),c,candy_finish(c))
    bakery_windows(m)
    ginger_roof(m)
    return m


def music_box():
    m = Mesh()
    m.lathe(O,[(0,64),(7,76),(17,71),(43,71),(52,78),(58,72)], [BARK,WOOD,BARK,WOOD,BARK,WOOD],MAT,14)
    for y in (13,48):
        m.lathe(O,[(y,75),(y+5,75)],GOLD,SHIMMER,14)
    for a in angles(8):
        m.gem(polar(72,a,31),6,HONEY,FAIRY)
    for a in angles(5,pi/2):
        x,_,z = polar(50,a)
        m.pipe([(x,56,z),(x,146,z)],3,GOLD,SHIMMER,5)
        m.star((x,92+9*sin(2*a),z),16,5,RED if x<0 else GOLD,LACQUER if x<0 else SHIMMER)
    m.lathe(O,[(56,14),(97,8),(141,16)],GOLD,SHIMMER,8)
    m.lathe(O,[(137,79),(149,79)],RED,VELVET,16)
    rim = [polar(82,a,149) for a in angles(16)]
    m.cap(rim,IVORY,ICING)
    for i,a in enumerate(angles(16)):
        m.tri(rim[i],(0,198,0),rim[(i+1)%16],RED if i%2 else IVORY,VELVET if i%2 else ICING)
        m.gem(polar(79,a,142),5,*LIGHTS[i%4])
    m.star((0,205,0),19,5,GOLD,"bulb_gold")
    m.pipe([(67,31,0),(97,31,0)],4,GOLD,SHIMMER,6)
    for sign in (-1,1):
        m.ring((100,31+sign*8,0),8,2.5,GOLD,SHIMMER,8,4,True)
    return m


# ---- Characters. Eye highlights are geometry so the expression survives low light.
def eyes(m, x, y, z, r, cheeks=True):
    for side in (-1,1):
        m.ball((side*x,y,z),(r,r*1.24,r*.68),DARK,MAT,8)
        m.bead((side*x-r*.24,y+r*.41,z+r*.59),r*.29,SNOW,MAT)
        if cheeks:
            m.ball((side*x*1.47,y-r*1.56,z-r*.53),(r*1.16,r*.61,r*.38),PINK,MAT,6,3)


def scarf(m, y, r, z, c):
    cloth,trim = (GREEN,"penguin_white") if c==FIR else (VELVET,FROST)
    m.lathe((0,y,z),[(-24,r*.87),(-15,r),(8,r*1.02),(21,r*.89)],
            [tint(c,.65),c,tint(c,1.3),c],cloth,16,aspect=.92)
    m.ring((0,y-8,z),r,3.5,SNOW,trim,16,4,aspect=.92)
    path = [(r*(.38+.24*t+.06*sin(t*5)),y-t*r*1.3,z+r*(.85+.19*sin(t*2.9))) for t in [i/8 for i in range(9)]]
    m.pipe(path,17,c,cloth,n=6,bands=[(SNOW,trim) if i in (1,4,6) else (c,cloth) for i in range(8)])


# Facing +Z, anatomical left is +X. Each free part contains its own pivot.
SIDES = ((1,"l"),(-1,"r"))


def snowman():
    body, head = Mesh(), Mesh()
    parts = [("body",body,(0,285,0)), ("head",head,(0,358,0))]
    body.lathe(O,[(0,49),(9,72),(33,104),(73,134),(119,145),(167,133),
                  (205,103),(231,60),(241,0)],SNOW,FROST,16,aspect=.96)
    body.ball((0,285,0),(113,105,108),SNOW,FROST,16,8)
    for y,z in [(307,106),(261,105),(211,96)]:
        body.ball((0,y,z),11,DARK,MAT,6,3)
    scarf(body,358,97,0,RED)
    for s,side in SIDES:
        arm = Mesh()
        joint = (s*88,285,0)
        elbow,tip = (s*156,318,0),(s*220,331+31*s,8)
        fork = add(elbow,mul(sub(tip,elbow),.57))
        arm.pipe([(s*70,276,0),(s*78,280,0),joint,(s*111,296,0),elbow,fork,tip],
                 [0,16,19,12,10,8,4],[BARK,WOOD,WOOD,WOOD,"BF6733",WOOD,BARK],n=7)
        arm.pipe([elbow,(s*168,344,3),(s*164,360,5)],[8,6,3],WOOD,n=6)
        arm.pipe([fork,add(fork,(s*22,-17,8))],[7,3],WOOD,n=5)
        parts.append(("arm_"+side,arm,joint))
    head.ball((0,425,0),(100,91,96),SNOW,FROST,16,8)
    eyes(head,36,441,87,10)
    for i in range(-3,4):
        head.bead((i*12,391+1.65*i*i,88-.22*i*i),4.6,DARK,MAT)
    head.pipe([(0,421,87),(2,421,104),(22,429,168)], [15,14,0],ORANGE,"tangerine",n=9)
    # Tilt the entire hat, including its band and crest, around the brim.
    hat = Mesh()
    hat.lathe(O,[(0,109),(12,107),(14,73),(98,79),(105,74)],["171525",DARK,"171525",DARK,"403950"],MAT,16)
    hat.lathe(O,[(17,75),(39,77)],RED,VELVET,16)
    for dx,dy in [(-34,4),(15,34)]:
        leaf(hat,(-32,31,71),(-32+dx,31+dy,74),11,JADE,Z,True)
    for x,y in [(-41,28),(-26,28),(-34,40)]:
        hat.bead((x,y,74),8,RED,BERRY)
    for mat, faces in hat.faces.items():
        for pts, colors, g in faces:
            head.tri(*[(x*.99+y*.14,487+y*.99-x*.14,z) for x,y,z in pts],colors,mat,g+head.serial if g else 0)
    return parts


def penguin():
    body, head = Mesh(), Mesh()
    parts = [("body",body,(0,158,-6)), ("head",head,(0,223,2))]
    ink,white = "20325C","penguin_white"
    body.ball((0,158,-6),(132,154,111),ink,MAT,16,8)
    body.ball((0,145,46),(107,126,79),SNOW,white,14,6)
    scarf(body,234,113,0,FIR)
    for s,side in SIDES:
        wing = Mesh()
        joint = (s*101,201,-4)
        wing.pipe([(s*78,209,-5),(s*87,206,-5),joint,(s*132,185,0),
                   (s*167,160,14),(s*200,147,24),(s*218,151,31)],
                  [0,23,32,39,32,16,0],["344E7F",ink,ink,ink,"192542","21345D","45608B"],n=10)
        parts.append(("wing_"+side,wing,joint))
    for s,side in SIDES:
        foot = Mesh()
        joint = (s*54,53,24)
        foot.lathe((s*54,0,24),[(18,25),(44,27),(57,25),(69,18),(77,0)],ORANGE,"tangerine",8)
        foot.lathe((s*57,0,54),[(0,37),(6,46),(17,53),(27,48),(36,35,0,-7),(41,0,0,-18)],
                   ["BE4211",ORANGE,"FF9D24","FFAF39","FF9821",ORANGE],"tangerine",10,aspect=1.27)
        for i in (-1,0,1):
            foot.bead((s*57+i*26,16,110-abs(i)*10),(18,14,24),"FFAA30","tangerine")
        parts.append(("foot_"+side,foot,joint))
    head.ball((0,304,3),(117,106,105),ink,MAT,16,8)
    for s,_ in SIDES:
        head.ball((s*39,297,66),(55,65,47),SNOW,white,12,6)
    eyes(head,44,312,110,12)
    head.pipe([(0,289,100),(0,283,123),(0,275,148)],[19,16,0],ORANGE,"tangerine",n=8)
    head.lathe((0,366,0),[(0,106),(48,85,9),(86,46,44),(91,25,91),(57,0,131)],
               [WINE,RED,RED,RUBY,WINE],VELVET,14,aspect=.91)
    head.ring((0,371,0),96,21,SNOW,white,20,6,aspect=.92)
    head.ball((129,420,5),29,SNOW,white,10,5)
    head.star((-50,400,67),19,5,GOLD,SHIMMER,relief=1.6)
    return parts


def quadruped_legs(parts, fox=False):
    # The upper rings roll over the shoulder/hip centre into a rounded pole.
    # The lower caps are flat and coplanar, including the offset hind paws.
    stations = (("f",51),("b",-88)) if fox else (("f",64),("b",-160))
    for label,z in stations:
        for s,side in SIDES:
            leg = Mesh()
            if fox:
                x = s*51
                joint = (x,144,z)
                dz = 13 if label=="f" else -6
                leg.lathe((x,0,z),[(16,17,s*3,dz),(54,19,s*3,dz-3),(88,23,s*3,-5),
                                   (122,30,0,-3),(145,32),(161,23),(169,0)],
                          ["DAE8FA",SNOW,"E5F3FF","DBE8FC",SNOW,SNOW,SNOW],"fox_snow",9)
                leg.lathe((x+s*3,0,z+dz+10),[(0,20),(6,26),(17,30),(29,25,0,-4),(39,0,0,-9)],
                          SNOW,"fox_snow",10,aspect=1.24)
            else:
                x = s*67
                joint = (x,216,z)
                dz = 19 if label=="f" else -8
                leg.lathe((x,0,z),[(18,24,s*5,dz-4),(58,23,s*5,dz-6),(94,22,s*5,dz-9),
                                   (138,31,s*4,-12),(181,39,s*3,-4),(210,41),(231,29),(242,0)],
                          [WOOD,"BC6434","CF7236","D47A42","E59452","D47A42","D47A42",WOOD],"fur_warm",8)
                leg.lathe((x+s*5,0,z+dz),[(0,32),(9,34),(28,32,0,-2),(43,24,0,-6)],
                          ["251B2B","43232C",BARK,"844028"],MAT,8,aspect=1.18)
            parts.append(("leg_"+label+side,leg,joint))


def reindeer():
    body, head, tail = Mesh(), Mesh(), Mesh()
    parts = [("body",body,(0,243,-48)), ("head",head,(0,417,165))]
    coat,fur,cream = "D47A42","fur_warm","fur_cream"
    body.ball((0,243,-48),(123,117,200),coat,fur,16,8)
    body.ball((0,254,125),(98,118,96),IVORY,cream,12,6)
    body.lathe((0,0,106),[(235,61),(331,88,0,17),(397,78,0,37),
                          (422,66,0,51),(439,0,0,57)],coat,fur,12)
    body.lathe((0,334,121),[(-19,94),(17,97)],JADE,GREEN,14)
    for i in range(5):
        bell(body,add((0,306,121),polar(97,pi/2+(i-2)*.65)),13,6)
    for s,_ in SIDES:
        for i in range(4):
            y,z = 289+16*(i%2),-32-31*i
            x = 120*sqrt(1-((y-243)/117)**2-((z+48)/200)**2)
            body.bead((s*x,y,z),10,IVORY,cream)
        body.ball((s*44,263,192),(34,47,23),IVORY,cream,7,4)
        head.pipe([(s*81,469,147),(s*135,499,135),(s*181,534,130)],[21,32,0],coat,fur,n=8)
        leaf(head,(s*100,478,166),(s*170,525,142),18,"FFAF8A",mat=fur)
        paths = [[(62,492),(90,569),(148,602),(163,665)],[(95,573),(84,620),(95,651)],
                 [(144,602),(191,621),(207,651)],[(158,640),(135,660),(136,680)]]
        for i,path in enumerate(paths):
            head.pipe([(s*x,y,107-i*3) for x,y in path],[17,15,12,5] if not i else [12,9,3],
                      "A35E2E",fur,n=8)
        head.bead((s*136,680,98),4,WOOD,MAT)
    head.ball((0,445,156),(133,120,119),coat,fur,16,7)
    head.ball((0,401,241),(87,60,68),IVORY,cream,12,5)
    eyes(head,55,462,260,14,False)
    head.ball((0,421,308),(37,30,28),RED,"rudolph_nose",12,5)
    head.bead((-12,435,328),7,SNOW,FROST)
    quadruped_legs(parts)
    rump = (0,276,-219)
    tail.pipe([(0,262,-200),(0,269,-208),rump,(0,303,-251),(0,334,-276),(0,349,-288)],
              [0,20,29,37,19,0],[coat,coat,"F6C485",IVORY,IVORY,SNOW],cream,n=8)
    parts.append(("tail",tail,rump))
    return parts


def arctic_fox():
    body, head, tail = Mesh(), Mesh(), Mesh()
    parts = [("body",body,(0,162,-18)), ("head",head,(0,207,95))]
    fur,white,ice = "EBF9FF","fox_snow","fox_tail_ice"
    body.ball((0,162,-18),(94,90,146),fur,white,16,8)
    body.ball((0,183,78),(84,89,66),SNOW,white,12,6)
    body.lathe((0,203,87),[(-11,91),(12,94)],RED,VELVET,14)
    bow(body,(0,195,178),42,RUBY,False)
    head.ball((0,291,116),(134,111,103),fur,white,16,8)
    for s,_ in SIDES:
        head.lathe((s*69,0,107),[(298,51),(365,45,s*12),(444,0,s*32)],
                   [fur,SNOW,"C5E4FF"],white,10,aspect=.68)
        head.lathe((s*83,0,134),[(339,20,0,3),(361,26,0,5),(390,15,s*6,-3),(421,0,s*14,-14)],
                   ["FFABB2","FF889C","FF92A6","FFCED0"],MAT,8,aspect=.23)
        head.ball((s*56,255,168),(69,50,50),SNOW,white,10,5)
        for y,x in [(278,150),(251,137)]:
            head.pipe([(s*87,y,131),(s*x,y-13,124)],[34,0],SNOW,white,n=8)
    head.ball((0,266,203),(49,36,43),SNOW,white,10,5)
    eyes(head,51,299,211,12,False)
    head.ball((0,275,242),(19,13,13),DARK)
    head.bead((-6,280,253),3,SNOW,white)
    quadruped_legs(parts,fox=True)
    rump = (0,154,-138)
    # A single continuous sweep across the icy colour break avoids coplanar
    # caps where the illuminated tip grows out of the brush.
    path = [(12,157,-116),(6,155,-126),rump,(-28,146,-185),(-84,159,-219),
            (-135,196,-214),(-164,242,-189),(-172,286,-157),
            (-174,322,-126),(-160,355,-104),(-133,377,-97)]
    bands = [(c,white) for c in ("CADFF7","CCE2F9","D4EBFF",fur,SNOW,fur,"D7F4FF")]
    tail.pipe(path,[0,23,35,51,68,72,66,55,43,23,0],fur,white,12,
              bands=bands+[(ICE,ice),(ICE,ice),(SNOW,ice)])
    tail.star((-172,315,-84),24,4,SNOW,ice,relief=1.6)
    parts.append(("tail",tail,rump))
    return parts


def icing_wave(m, p, across, along, radius, depth):
    """Pipe a scallop around the curved front half of a wrist or ankle."""
    path = []
    for i in range(-4,5):
        a = i*.34
        q = add(p,mul(across,radius*sin(a)))
        path.append(add(add(q,mul(along,5*cos(pi*i/2))),(0,0,depth*cos(a))))
    m.pipe(path,5,SNOW,FROST,n=6)


def gingerbread_man():
    body, head = Mesh(), Mesh()
    parts = [("body",body,(0,221,0)), ("head",head,(0,294,0))]
    warm = "cookie_warm"
    body.lathe(O,[(112,0),(119,54),(143,85),(181,101),(218,98),(259,105),
                  (284,92),(305,58),(319,0)],COOKIE,warm,16,aspect=.46)
    bow(body,(0,284,42),47,RED,False)
    for i,y in enumerate((239,200,161)):
        z = 45 if i<2 else 41
        body.ball((0,y,z),(15,15,11),JADE if i==1 else RED,"bulb_emerald" if i==1 else BERRY,8)
        body.bead((-4,y+5,z+8),3.4,SNOW,FROST)
    head.ball((0,367,0),(111,98,50),COOKIE,warm,18,8)
    for s,_ in SIDES:
        head.ball((s*41,385,45),(11,14,7),DARK,MAT,8)
        head.bead((s*41-3,390,51),3.5,SNOW,FROST)
        head.ball((s*66,359,39),(14,9,5),PINK,MAT,8)
    smile = [(i*10,332+1.52*i*i,47-.14*i*i) for i in range(-4,5)]
    head.pipe(smile,5,SNOW,FROST,n=6)
    for p in (smile[0],smile[-1]):
        head.bead(p,5.5,SNOW,FROST)
    for s,side in SIDES:
        arm = Mesh()
        joint = (s*73,257,0)
        wrist = (s*164,283+s*22,0)
        u = unit(sub(wrist,joint))
        path = [add(joint,mul(u,d)) for d in (-26,-18,0,33)]
        path.extend(add(wrist,mul(u,d)) for d in (-30,0,19,33,39))
        arm.pipe(path,[0,29,41,40,37,40,35,21,0],COOKIE,warm,n=10)
        icing_wave(arm,add(wrist,mul(u,-30)),cross(u,Z),u,37,38)
        parts.append(("arm_"+side,arm,joint))
    for s,side in SIDES:
        leg = Mesh()
        joint = (s*46,148,0)
        leg.lathe(O,[(0,25,s*74),(7,35,s*74),(24,42,s*73),(45,42,s*69),
                     (64,38,s*65),(92,38,s*65),(119,40,s*54),(148,41,s*46),
                     (166,30,s*46),(175,0,s*46)],COOKIE,warm,12,aspect=.9)
        icing_wave(leg,(s*65,78,0),X,Y,38,35)
        parts.append(("leg_"+side,leg,joint))
    return parts


def lantern(m, x, z):
    # The arc passes through the mitten at its apex and the cap at its foot.
    m.ring((x,194,z),32,4.5,GOLD,SHIMMER,14,5,True)
    m.lathe((x,0,z),[(78,39),(87,44),(96,34),(144,34),(148,45),(169,10),(175,8)],
            GOLD,SHIMMER,6,False,bands=[(BRASS,SHIMMER),(GOLD,SHIMMER),(HONEY,"elf_lantern"),
                                        (BRASS,SHIMMER),(GOLD,SHIMMER),(BRASS,SHIMMER)])
    for a in angles(6):
        m.pipe([add((x,y,z),polar(34,a)) for y in (90,149)],3.6,BRASS,SHIMMER,4)


def christmas_elf():
    body, head = Mesh(), Mesh()
    parts = [("body",body,(0,193,0)), ("head",head,(0,268,0))]
    skin = "FFC299"
    body.lathe(O,[(105,99),(125,103),(193,72),(244,87),(285,50)],
               [PINE,FIR,JADE,FIR,PINE],GREEN,14,aspect=.86)
    for y,r,h,c in [(113,104,20,RED),(181,83,30,BARK)]:
        body.lathe((0,y,0),[(-h/2,r),(h/2,r-2)],c,VELVET if c==RED else MAT,14,aspect=.86)
    body.box((0,181,74),(46,35,9),GOLD,SHIMMER)
    body.box((0,181,80),(26,18,5),BARK)
    body.lathe((0,264,0),[(-10,83),(9,72),(18,59)],RED,VELVET,14,aspect=.9)
    for i in range(-3,4):
        a = pi/2+i*.42
        leaf(body,polar(60,a,273),polar(87,a,232+i%2*9),21,RED,polar(1,a),mat=VELVET)
    head.ball((0,352,0),(113,105,98),skin,MAT,16,8)
    for s,_ in SIDES:
        head.pipe([(s*80,344,0),(s*124,354,0),(s*166,399,-7)],[27,23,0],skin,n=8)
        head.ball((s*92,386,27),(24,46,33),WOOD)
        head.ball((s*74,397,58),(25,28,24),"923C25",MAT,7,3)
    eyes(head,42,353,90,10,False)
    for s,_ in SIDES:
        head.ball((s*60,337,79),(13,7,6),PINK,MAT,8,4)
    head.bead((0,334,99),(12,9,9),"F7A37C",MAT)
    head.pipe([(i*9,311+2*i*i,90) for i in range(-2,3)],3.5,WINE,n=5)
    head.lathe((0,407,0),[(0,117),(44,95,-10),(86,70,11),(111,38,66),(90,18,113),(59,0,131)],
               [PINE,FIR,JADE,JADE,FIR,PINE],GREEN,14,aspect=.93)
    head.ring((0,409,0),106,18,RED,VELVET,18,6,aspect=.94)
    head.ball((132,455,0),28,SNOW,FROST,9,5)
    head.star((-30,433,95),24,5,GOLD,SHIMMER)
    for s,side in SIDES:
        leg = Mesh()
        joint = (s*48,129,0)
        leg.lathe((s*48,0,0),[(22,23),(47,23),(69,23),(91,23),(113,23),(130,26),(146,20),(153,0)],
                  RED,VELVET,8,bands=[(SNOW,FROST) if i in (1,3) else (RED,VELVET) for i in range(7)])
        leg.lathe((s*48,0,13),[(0,32),(7,39),(24,41),(41,35,0,-7),(54,26,0,-12)],
                  [PINE,PINE,FIR,JADE,FIR],GREEN,10,aspect=1.46)
        leg.pipe([(s*48,26,45),(s*51,31,80),(s*55,57,93)],[23,18,0],JADE,GREEN,n=8)
        leg.bead((s*55,57,93),10,GOLD,SHIMMER)
        parts.append(("leg_"+side,leg,joint))
    for s,side in SIDES:
        arm = Mesh()
        joint = (s*61,244,0)
        if side=="l":
            elbow,cuff,hand = (117,211,-20),(141,178,-32),(154,153,-33)
        else:
            elbow,cuff,hand = (-121,210,34),(-156,213,80),(-178,220,106)
            lantern(arm,-178,109)
        arm.pipe([(s*36,254,0),(s*44,251,0),joint,(s*90,234,0),elbow,cuff],
                 [0,21,34,36,31,25],FIR,GREEN,n=9)
        u = unit(sub(hand,cuff))
        arm.pipe([add(cuff,mul(u,d)) for d in (-12,-5,9,15)],[27,32,32,26],SNOW,FROST,n=8)
        arm.ball(hand,(27,27,26),RED,VELVET,9)
        arm.bead(add(hand,(-s*16,1,17)),13,RUBY,VELVET)
        parts.append(("arm_"+side,arm,joint))
    return parts


# ---- Room-scale landmarks
def tree_base(m, lit):
    # Velvet flutes flatten under the parcels before turning up into the piping.
    rows = []
    for r,y,wave in [(550,0,0),(552,14,4),(536,30,5),(521,23,8),(455,34,4),
                     (445,35,4),(150,49,4)]:
        rows.append([polar(r+wave*.66*sin(7*a),a,y+wave*cos(7*a+.003*r)) for a in angles(20)])
    m.skin([[(0,0,0)]]+rows+[[(0,53,0)]],[WINE]*9,VELVET,
           bands=[(WINE,VELVET),(RUBY,VELVET),(GOLD,SHIMMER),(HONEY,SHIMMER),
                  (RED,VELVET),(GOLD,SHIMMER),(RUBY,VELVET),(WINE,VELVET)])
    bark = [[polar(r*(1+.09*(-1)**i),a+y*.0005,y) for i,a in enumerate(angles(12))]
            for r,y in [(100,44),(81,165),(67,581)]]
    g = m.group()
    grain = [tint("B06439" if i%2==0 else BARK,.94+.16*sin(i*4)) for i in range(12)]
    for lo,hi in zip(bark,bark[1:]):
        for i in range(12):
            m.quad(lo[i-1],hi[i-1],hi[i],lo[i],[grain[i-1],grain[i-1],grain[i],grain[i]],MAT,g)
    m.cap(bark[0],BARK,MAT)
    m.cap(bark[-1][::-1],BARK,MAT)
    if not lit:
        return
    for i,(x,z,s,h,a,c) in enumerate([(-304,245,161,128,-.32,BLUE),(-95,349,184,158,.14,RED),
                                      (138,338,164,109,-.27,JADE),(330,181,145,143,.46,GOLD)]):
        band = RED if i == 3 else GOLD
        wrap = ("sapphire",VELVET,GREEN,SHIMMER)[i]
        ribbon = LACQUER if i==3 else SHIMMER
        u,v = polar(1,a),polar(1,a+pi/2)
        def local(dx,y,dz):
            return add((x,32+y,z),add(mul(u,dx),mul(v,dz)))
        m.box(local(0,h*.46,0),(.94*s,h*.92,.94*s),c,wrap,yaw=a)
        m.box(local(0,h*.92,0),(s,h*.17,s),tint(c,1.26),wrap,yaw=a)
        for w,d in [(.17,1.016),(1.016,.17)]:
            m.box(local(0,h*.515,0),(w*s,1.026*h,d*s),band,ribbon,yaw=a)
        for sign in (-1,1):
            loop = [local(sign*s*b,h+s*k,s*zoff) for b,k,zoff in
                    [(0,.085,0),(.21,.23,-.045),(.34,.21,0),(.35,.09,.045),(.21,.06,.06),(0,.085,.02)]]
            m.pipe(loop,s*.047,band,ribbon,3)
        m.gem(local(0,h+.1*s,0),s*.104,band,ribbon)


def bough(m, a, radius, y, width, height, seed):
    """A bent, feathered spray with a pair of pendant lateral shoots.
    The cushion of fresh snow replaces a strip of the upper skin, sharing
    positions and normals with the displaced needles at its exact boundary.
    """
    u, v = polar(1,a), polar(1,a+pi/2)
    lean = .26*sin(seed*2)
    def pt(r, h, w=0):
        return add(mul(u,r*radius),add((0,y+height*h,0),mul(v,width*(w+lean*r*r))))
    rows = [[pt(.15,.92)]]
    # Rise out of the trunk, then bend progressively down toward the terminal bud.
    # Vary the deposit length, width and off-axis drift on each individual spray.
    snow = .29+.08*cos(seed*2.8)
    deposit = 1 if sin(seed*3.8)>.31 else 2
    for i,(r,h,w,t,f) in enumerate([(.48,.805,.96,.31,.21),(.697,.526,.78,.235,snow),
                                    (.926,.238,.36,.125,.67+.08*sin(seed))]):
        drift = .083*cos(seed+i*1.7)
        shift = t*(.10+.075*i)
        row = []
        for sign in (1,-1):
            row.extend([pt(r+.048,h-t*(.57+sign*drift),sign*w),
                        pt(r+shift*.8,h+t*(.62+sign*drift),sign*w*(f+sign*drift))])
        curl = .054 if i+1==deposit else .028 if i+1>deposit else 0
        crest = pt(r+shift+(.012 if i==2 else -curl*.46),h+t+curl,.047*sin(seed+i))
        rows.append([row[0],row[1],crest,row[3],row[2],pt(r-shift,h-t)])
    tip = pt(1.018,0,lean*.4)
    # Roll the snow over the end of the spray. The cheeks and the low,
    # off-centre lip taper back into the same green bud on the underside.
    drop = .152+.029*sin(seed*1.3)
    offset = lean*.24
    lip = [tip, pt(1.006,drop+.009*cos(seed),offset+.16),
           pt(1.023,drop+.048,offset), pt(1.006,drop-.009*cos(seed),offset-.16), tip, tip]
    nose = pt(1.017,drop-.022,offset+.018*sin(seed))
    rows.append(lip)
    for sign in (-1,1):
        d = .063*sin(seed*1.86+sign)
        # A triangular section broadens at the shoulder and tapers into a
        # down-swept secondary tip. The dark attachment stays inside the spray.
        shoot = [pt(.42,.84,sign*.22),pt(.744,.49+d,sign*.68),pt(.94+d,.105+d,sign*.88)]
        m.pipe(shoot,[0,width*(.335+d),0],[PINE,JADE if sign>0 else FIR,FIR],GREEN,3)
    g = m.group()
    green = [PINE,FIR,"1FBF72",JADE,"18AB68"]
    def shade(i,j,white):
        if white:
            return SNOW if j==2 else ("DAF2FF" if i<3 else "C7E6F6")
        if j==5:
            return PINE
        if j in (0,4):
            return tint(green[i],.79+.17*cos(seed+j))
        return tint(green[i],1+.22*sin(seed))
    for i,(lo,hi) in enumerate(zip(rows,rows[1:])):
        if i==deposit:
            # Bow out the two sides of the deposit. Retriangulate the green
            # flanks against these same points so no overlay or T-junction forms.
            shoulders = {}
            for edge,sign in [(1,1),(3,-1)]:
                t = .51+.14*sin(seed+sign)
                q = add(mul(lo[edge],1-t),mul(hi[edge],t))
                width_at_edge = width*(.30 if i==1 else .16)*(.87+.22*cos(seed+sign))
                shoulders[edge] = add(q,add(mul(v,sign*width_at_edge),mul(u,.014*radius)))
        for j in range(6):
            k = (j+1)%6
            white = j in (1,2) and i>=deposit
            corners = [(lo[j%len(lo)],shade(i,j,white)),(hi[j%len(hi)],shade(i+1,j,white)),
                       (hi[k%len(hi)],shade(i+1,k,white)),(lo[k%len(lo)],shade(i,k,white))]
            if i==deposit and j<4:
                edge = j if j%2 else k
                split = 1 if j%2 else 3
                chain = corners[split:]+corners[:split]
                for (p,cp),(q,cq) in zip(chain,chain[1:]):
                    m.tri(shoulders[edge],p,q,[shade(i,edge,white),cp,cq],ICING if white else GREEN,g)
                continue
            if len(lo)==1:
                corners.pop()
            if hi[j]==hi[k]:
                corners.pop(2)
            points,colors = zip(*corners)
            emit = m.tri if len(points)==3 else m.quad
            emit(*points,list(colors),ICING if white else GREEN,g)
    for j in range(4):
        white = j in (1,2)
        m.tri(lip[j],nose,lip[j+1],[shade(4,j,white), "D3EBFB" if white else FIR,
              shade(4,j+1,white)],ICING if white else GREEN,g)
    return tip


def bethlehem(m, lit):
    center = (0,1874,0)
    m.lathe(O,[(1664,33),(1706,56),(1721,43),(1746,21),(1794,14)],
            [BRASS,GOLD,HONEY,BRASS,GOLD],SHIMMER,6)
    # One stellated shell. Each octant contributes a facet to three long
    # axial rays and half of each intervening diagonal. Adjacent octants
    # share the entire star outline in each of the three principal planes.
    rim, core = (SHIMMER,"bulb_gold") if lit else (SHIMMER,SHIMMER)
    for sx in (-1,1):
        for sy in (-1,1):
            for sz in (-1,1):
                axes = [mul(X,sx),mul(Y,sy),mul(Z,sz)]
                if sx*sy*sz<0:
                    axes.reverse()
                hub = add(center,(31*sx,31*sy,31*sz))
                for i,u in enumerate(axes):
                    v,w = axes[(i+1)%3],axes[i-1]
                    tip = add(center,mul(u,176 if u[1] else 155))
                    ridge = add(center,add(mul(u,77),mul(add(v,w),23)))
                    left = add(center,add(mul(u,44),mul(w,18)))
                    right = add(center,add(mul(u,44),mul(v,18)))
                    diagonal = add(center,mul(add(u,v),74))
                    far = add(center,add(mul(u,18),mul(v,44)))
                    m.tri(left,tip,ridge,GOLD,rim)
                    m.tri(tip,right,ridge,HONEY,core)
                    m.tri(left,ridge,hub,HONEY,core)
                    m.tri(ridge,right,hub,GOLD,core)
                    m.tri(right,diagonal,hub,GOLD,rim)
                    m.tri(diagonal,far,hub,HONEY,core)


def festoons(m, lit, shells):
    """Drape one continuous strand on the *actual* branch envelope. Slice the
    canopy at each sample height, then intersect those segments with a radial ray.
    """
    def surface(a,y):
        u,v = polar(1,a), polar(1,a+pi/2)
        radius = 0
        for bottom,top,tri in shells:
            if bottom<=y<top:
                line = []
                for j,q in enumerate(tri):
                    p = tri[j-1]
                    if (p[1]<=y) != (q[1]<=y):
                        b = add(p,mul(sub(q,p),(y-p[1])/(q[1]-p[1])))
                        line.append((dot(b,u),dot(b,v)))
                (x,b),(z,d) = line
                if (b<0)!=(d<0):
                    radius = max(radius,x+(z-x)*b/(b-d))
        return radius
    count = 162 if lit else 108
    samples = []
    for i in range(count+1):
        t = i/count
        a = .77+tau*5.12*t
        phase = 3.6*a+.5
        drape = 39*cos(phase)
        if lit:
            # A shallow catenary between supports, eased into each crest.
            span = (phase/tau)%1-.5
            drape = .4*drape+.6*(128*(math.cosh(2.1*span)-1)-30)
        y = 409+1164*t+drape+12*sin(1.6*a)
        samples.append((a,y))
    # Tension the strand over the needles. Sample the intervening arcs, too:
    # a straight chord between two clear endpoints can still cut a bough.
    radii = [max(surface(a,y),593-.397*(y-329)) for a,y in samples]
    for i in range(count):
        a,y = samples[i]
        b,h = samples[i+1]
        limit = max(surface(a+t*(b-a),y+t*(h-y)) for t in (.2,.4,.6,.8))/cos((b-a)/2)
        radii[i] = max(radii[i],limit)
        radii[i+1] = max(radii[i+1],limit)
    for _ in range(14 if lit else 5):
        radii = [radii[0]]+[max(b,(a+c)*.5) for a,b,c in zip(radii,radii[1:],radii[2:])]+[radii[-1]]
    path = [polar(r+10,a,y) for (a,y),r in zip(samples,radii)]
    # Pin each terminal bead or ribbon end into the closest spray. The free
    # spans still clear the needles, even when the tips are unevenly spaced.
    for end in (0,-1):
        p = path[end]
        anchor = min((q for _,_,tri in shells for q in tri),key=lambda q: math.dist(p,q))
        path[end] = add(anchor,mul(sub(p,anchor),.12))
    if lit:
        m.pipe(path,6,GOLD,SHIMMER,3)
        for p in path[::21]:
            m.gem(p,15,GOLD,SHIMMER)
        bulbs = LIGHTS+((ORANGE,"bulb_amber"),)
        for i in range(0,count,3):
            p = mul(add(path[i+1],path[i+2]),.5)
            c,mat = bulbs[(i//3)%len(bulbs)]
            m.ball(p,(28,32,28),c,mat,6,3)
    else:
        # A convex velvet sash with gold selvages on both edges.
        rows = []
        for p,(a,y) in zip(path,samples):
            rows.append([add(p,polar(r,a,h)) for r,h in
                         [(-6,21),(5,21),(7,15),(10,0),(7,-15),(5,-21),(-6,-21)]])
        g = m.group()
        for lo,hi in zip(rows,rows[1:]):
            for j in range(7):
                trim = j in (1,2,5,6)
                m.quad(lo[j-1],hi[j-1],hi[j],lo[j],HONEY if trim else RED,SHIMMER if trim else VELVET,g)
        m.cap(rows[0],GOLD,SHIMMER)
        m.cap(rows[-1][::-1],GOLD,SHIMMER)


def bauble(m, p, r, c, a, rounded=False):
    # Offset the latitudes by a half-step so the ornament has a round outline
    # from every azimuth, even with only twelve vertices around its equator.
    mat = LACQUER if c in (RED,RUBY) else SHIMMER if c==GOLD else "sapphire"
    if rounded:
        m.ball(p,r,c,mat,9,5)
    else:
        rows = [[add(p,(0,-r,0))]]
        for sign in (-1,1):
            rows.append([add(p,polar(.914*r,t,sign*.447*r)) for t in angles(6,a-sign*pi/12)])
        rows.append([add(p,(0,r,0))])
        m.skin(rows,[tint(c,.52),tint(c,.83),tint(c,1.23),c],mat)
    # Seat the short gold crimp inside the ball and seal its visible top.
    rings = [[add(p,polar(w*r,t,h*r)) for t in angles(4,a)] for h,w in [(.75,.32),(1.19,.21)]]
    m.skin(rings,[GOLD,HONEY],SHIMMER)


def tree(lit):
    m = Mesh()
    # Continuous recessed heartwood and needles behind six interleaved whorls.
    m.lathe(O,[(325,0),(402,442),(565,393),(882,300),(1186,207),(1495,87),(1724,0)],
            [PINE,PINE,FIR,PINE,FIR,PINE,JADE],GREEN,11)
    ornaments = []
    for j,n in enumerate((16,14,13,12,12,12)):
        r,y = 631-88*j,329+218*j
        count = ([7,7,6,5,5,4] if lit else [5,5,4,4,3,3])[j]
        decorated = {int(k*n/count+j*.87)%n for k in range(count)}
        for i,a in enumerate(angles(n,pi/2+j*.259)):
            seed = i*7.37+j*13.29
            a += .035*sin(seed*3.3)
            reach = r*(1+.053*sin(seed*2.08)+.019*cos(seed*.7))
            fall = 254-5*j+24*cos(seed*1.88)
            tip = bough(m,a,reach,y+36*sin(seed*.81),r*pi/n*1.29,fall,seed)
            if i in decorated:
                ornaments.append((j,i,a,tip))
    for i,a in enumerate(angles(6)):
        m.lathe(O,[(1505,0),(1615,57,42*cos(a),42*sin(a)),(1724,0,19*cos(a),19*sin(a))],
                [PINE,JADE,FIR],GREEN,4)
    shells = [(min(p[1] for p in tri),max(p[1] for p in tri),tri)
              for faces in m.faces.values() for tri,_,_ in faces]
    festoons(m,lit,shells)
    for k,(j,i,a,tip) in enumerate(ornaments):
        r = 46-2.3*j
        center = add(tip,polar(9,a,-r*.96))
        bauble(m,center,r,[RED,GOLD,"48DDFF",RUBY,GOLD,"3276FF",RED][k%7],a)
    tree_base(m,lit)
    bethlehem(m,lit)
    return m


def hearth_slab(m, p, dims, cut, c, mat):
    """Chamfer the long edges of a course without clipping every corner."""
    x,y,z = mul(dims,.5)
    rows = []
    for h,d in [(-y,cut),(cut-y,0),(y-cut,0),(y,cut)]:
        rows.append([add(p,(sx*(x-d),h,sz*(z-d))) for sx,sz in [(1,1),(-1,1),(-1,-1),(1,-1)]])
    m.skin(rows,[tint(c,k) for k in (.61,.83,1.05,1.24)],mat,smooth=False)


def masonry(m):
    cream, stone = "FFEBBE", "D29575"
    # Bullnose plinth and jointed flagstones, warmed by the hearth.
    bevel(m,(0,21,0),(1050,42,420),8,"BB6442","terracotta")
    hearth_slab(m,(0,49,0),(1022,20,408),4,cream,"cream_stone")
    for j in range(5):
        hearth_slab(m,((j-2)*201,72,0),(198,26,402),5,["EFA476","FFCA87","FFAC63"][j%3],"cream_stone")
    m.box((0,359,-164),(915,548,51),"C85134","terracotta")
    m.box((0,617,-30),(915,144,281),"BB4932","terracotta")

    # Recessed dark mortar behind a running bond. Only the bottom two
    # courses catch light from the coals, including on the deep returns.
    soot = ("1B1513","251C18","201815","281E1A")
    m.box((0,317,-129),(586,464,26),"100D0C")
    for s in (-1,1):
        m.box((s*282,278,-6),(24,386,264),"100D0C")
    for i in range(7):
        y = 118+66*i
        mat = "soot_bounce" if i<2 else "soot_brick"
        joints = (-270,-180,0,180,270) if i%2 else (-270,-90,90,270)
        for j,(left,right) in enumerate(zip(joints,joints[1:])):
            c = "3D1C12" if i<2 else soot[(i+3*j)%4]
            m.box(((left+right)/2,y,-114),(right-left-5,61,12),c,mat)
        if i<6:
            for s in (-1,1):
                for z,d in ([(5,237)] if i%2 else [(-56,115),(66,116)]):
                    c = "3D1C12" if i<2 else soot[(i+s)%4]
                    m.box((s*268,y,z),(14,61,d),c,mat)
    # The soffit follows the cream arch all the way back to the firebrick.
    arc = [(-262*cos(i*pi/11),458+83*sin(i*pi/11)) for i in range(12)]
    rows = [[(x,y,107),(x,560,107),(x,560,-121),(x,y,-121)]
            for x,y in [(-294,458),*arc,(294,458)]]
    m.skin(rows,[soot[i%4] for i in range(len(rows))],"soot_brick",smooth=False)
    bricks = ["D94726","FF8350","CF462E","ED5330","FA9656"]
    for s in (-1,1):
        x = s*378
        m.box((x,326,-29),(175,476,269),stone,"terracotta")
        for i in range(7):
            y = 148+i*56
            # Wrap the stretcher bond around the exposed returns.
            for j,(dx,w) in enumerate([(-45,84),(44,84)] if i%2 else [(0,174)]):
                m.box((x+s*dx,y,108+(i+j)%3),(w,51,28),bricks[(i*3+j+s)%5],"terracotta")
            for j,(z,d) in enumerate([(-73,171),(61,87)] if i%2 else [(-115,87),(19,171)]):
                m.box((s*468,y,z),(19,51,d),bricks[(i+2*j+s)%5],"terracotta")
        for y,w,h,d,c in [(102,206,35,302,cream),(125,187,13,287,IVORY),
                          (511,189,25,292,cream),(546,209,42,307,IVORY)]:
            hearth_slab(m,(x,y,-18),(w,h,d),min(5,h/4),c,"cream_stone")
        m.box((s*283,320,130),(24,377,18),cream,"cream_stone")
        m.box((s*269,320,131),(7,377,15),GOLD,SHIMMER)
        # S-curved console brackets, extruded from the side profile along +X.
        side = [(-58,560),(91,560),(104,581),(110,609),(139,636),
                (151,658),(151,690),(-58,690)]
        for sign in (-1,1):
            cap = [(x+sign*49,y,z) for z,y in side]
            pivot = (x+sign*49,653,54)
            for j,b in enumerate(cap):
                a = cap[j-1]
                m.tri(pivot,*((b,a) if sign>0 else (a,b)),cream,"cream_stone")
        for j,(z,y) in enumerate(side):
            d,h = side[j-1]
            m.quad((x+49,h,d),(x+49,y,z),(x-49,y,z),(x-49,h,d),IVORY,"cream_stone")
        m.pipe([(x,y,z+2) for z,y in side[1:7]],5,GOLD,SHIMMER,4)
        m.box((x,685,11),(134,26,309),cream,"cream_stone")
        # Raised field bordered in cream on the two frieze returns.
        m.box((s*462,623,-31),(14,99,238),cream,"cream_stone")
        m.box((s*470,623,-31),(7,79,215),"C8865C")
        for h in (591,655):
            m.box((s*474,h,-31),(5,4,204),GOLD,SHIMMER)
        m.gem((s*477,623,-31),(7,22,39),GOLD,SHIMMER)
    # Recessed arch with individual splayed voussoirs and a projecting keystone.
    for i in range(11):
        a,b = (i+.025)*pi/11,(i+.975)*pi/11
        def stone_point(t, outer):
            rx,ry = (325,148) if outer else (268,87)
            if i==5:
                ry += 18 if outer else -17
            return (rx*cos(t),460+ry*sin(t))
        outline = [stone_point(a,False),stone_point(a,True),stone_point(b,True),stone_point(b,False)]
        if i==5:
            m.plaque(outline,133,54,IVORY,"cream_stone")
        else:
            m.plaque(outline,124,48,["F3B981",cream,"FFD699"][i%3],"cream_stone")
    m.star((0,572,162),24,4,GOLD,SHIMMER)
    # The shelf has a recessed central field and a full mitred perimeter.
    for y,w,h,d,z,c,mat in [(697,938,32,321,-17,cream,"cream_stone"),(718,965,16,348,-13,GOLD,SHIMMER),
                             (732,988,20,361,-11,IVORY,"cream_stone"),(757,1040,34,386,-10,cream,"cream_stone")]:
        hearth_slab(m,(0,y,z),(w,h,d),min(h*.3,7),c,mat)
    hearth_slab(m,(0,775,-10),(970,6,319),1.8,"FFCF98","cream_stone")
    for s in (-1,1):
        m.box((0,776,-10+s*167),(994,5,6),GOLD,SHIMMER)
        m.box((s*494,776,-10),(6,5,330),GOLD,SHIMMER)
        m.box((0,761,-10+s*193),(1008,4,3),GOLD,SHIMMER)
        m.box((s*520,761,-10),(3,4,354),GOLD,SHIMMER)
    # Low-relief star and matched gilt laurel sprays on the shelf.
    m.star((0,779,-10),78,8,GOLD,SHIMMER,.30,True,relief=.20)
    m.ring((0,779,-10),59,2.5,BRASS,SHIMMER,16,3)
    for s in (-1,1):
        path = [(s*x,779,z) for x,z in [(78,-10),(115,-15),(149,-11),(186,1),(231,3)]]
        m.pipe(path,2.9,BRASS,SHIMMER,4)
        for j,p in enumerate(path[:3]):
            for sign in (-1,1):
                leaf(m,p,add(p,(s*55,0,sign*(23+j*7))),10,HONEY if sign>0 else GOLD,Y,mat=SHIMMER)


def split_billet(m, a, b, r, seed):
    """A single shell from the bark rim to the split grain and hot fissure."""
    axis = unit(sub(b,a))
    front = unit(cross(axis,Y))
    up = cross(front,axis)
    def point(t, z, y):
        return add(add(a,mul(sub(b,a),t)),add(mul(front,z*r),mul(up,y*r)))

    # The crack wanders along the front facet, thinning at the cut ends.
    # Its banks are edges of the bark itself, so no floating seam geometry.
    rows = []
    for i,t in enumerate((0,.19,.30,.47,.61,.87,1)):
        k = seed*2.3+i*2.6
        h = .10+.21*sin(k)+.08*cos(3*k)
        w = .014 if i in (0,6) else .053+.037*cos(k*1.7)
        section = [(.96,-.31),(.93-.14*h,h-w),(.93-.14*h,h+w),(.80,.56),
                   (.29,.95),(-.46,.83),(-.97,.31),(-.82,-.55),(-.32,-.72),(.72,-.69)]
        row = []
        for j,(z,y) in enumerate(section):
            scale = (.92 if i in (0,6) else 1)+.045*sin(k+.7*j)
            row.append(point(t,z*scale,y*scale))
        rows.append(row)
    grain = ["3B211F","FF4B0B","24181A","603123","482219",
             "28191A","321C1A","F3420B","FF6417","743019"]
    for i,(lo,hi) in enumerate(zip(rows,rows[1:])):
        for j,c in enumerate(grain):
            k = (j+1)%len(grain)
            hot = j in (7,8) or (j==1 and i!=(seed+3)%6)
            if j==1 and not hot:
                c = "3B1E16"
            mat = "coal_ember" if hot else "charred_bark"
            color = tint(c,.81+.28*cos(i+seed+j))
            if j==2 and i in (1,3+seed%2):
                # Fork a fine glowing sliver up the shoulder. Split one
                # triangle internally to preserve all four boundary edges.
                a0,b0,c0,d0 = lo[j],hi[j],hi[k],lo[k]
                fork = add(mul(a0,.42),add(mul(c0,.42),mul(d0,.16)))
                m.tri(a0,b0,c0,color,mat)
                m.tri(a0,c0,fork,"FF4808","coal_ember")
                m.tri(c0,d0,fork,color,mat)
                m.tri(d0,a0,fork,color,mat)
            else:
                m.quad(lo[j],hi[j],hi[k],lo[k],color,mat)
    for t,outer in [(0,rows[0]),(1,rows[-1])]:
        heart = point(t,.09*sin(seed),-.12)
        inner = [add(heart,mul(sub(p,heart),.75)) for p in outer]
        for j in range(len(outer)):
            k = (j+1)%len(outer)
            edge = (outer[j],outer[k],inner[k],inner[j])
            fan = (inner[j],inner[k],heart)
            m.quad(*(edge[::-1] if t else edge),"301A16","charred_bark")
            if j==1:
                m.tri(*(fan[::-1] if t else fan),"311612","charred_bark")
            else:
                c = tint("E88743",.81+.16*sin(j*1.8+seed))
                m.tri(*(fan[::-1] if t else fan),c,"terracotta")


def coal_bed(m):
    # The irregular, continuous incandescent surface shows through the gaps
    # between the dark chunks. Sink their bases into the hot crust.
    rows = []
    for y,w,d in [(85,212,110),(106,230,124),(124,212,116)]:
        row = []
        for a in angles(16):
            rise = 0 if y==85 else 9*sin(5*a)+5*cos(7*a)
            row.append((w*cos(a),y+rise,49+d*sin(a)*(1+.38*cos(a)**2)))
        rows.append(row)
    m.skin([*rows,[(0,137,49)]],["AD2310","FF4808","FF6615","FF9621"],"hearth_ember",smooth=False)
    for row,(count,step,y,z,r) in enumerate([(10,43,116,158,26),(8,55,122,108,34),
                                            (6,68,123,43,39),(5,79,117,-19,40)]):
        for i in range(count):
            k = 5.3*row+2.4*i
            x = (i-(count-1)*.5)*step+4*sin(k)
            p = (x,y+6*cos(k),z+6*sin(2*k)-.0008*x*x)
            w,h = r+4*cos(k),22+7*sin(1.4*k)
            m.lathe(p,[(-h,0),(-.35*h,w,-.13*w),(.53*h,.87*w,.15*w),(h,0,.29*w*sin(k))],
                    ["92351D","301917","171416","393435"],MAT,4,smooth=False,aspect=.82)
    for x,y,z,w in [(-103,114,159,17),(-6,125,165,21),(79,121,161,15)]:
        m.lathe((x,y,z),[(-17,0),(0,w),(12,0,-6)],["4B1C17","141116","312B2C"],
                MAT,5,smooth=False,aspect=.68)


def fire_irons(m):
    # Reeded curb and squat turned corner finials. The hearth slab is at
    # 85 mm and the very tops of the finials at 132 mm.
    bronze,iron = "antique_bronze","wrought_iron"
    hearth_slab(m,(0,93,185),(686,16,21),3,"89502A",bronze)
    m.pipe([(-343,101,186),(343,101,186)],5,"DA9953",bronze,6)
    for x in (-303,-152,0,152,303):
        m.gem((x,93,195),(17,7,4),"F2B568",bronze)
    for s in (-1,1):
        m.lathe((s*343,85,185),[(0,17),(7,18),(17,10),(26,9),(34,15),(42,11),(47,0)],
                ["874A28","E3A65D","92512C","AA6532","DB9450","F3BD72","D28A3B"],bronze,6)
        # Each forged cradle runs front to back beneath the two lower logs.
        # Curl the front foot outwards, below the open sightline at 160 mm.
        m.pipe([(s*240,y,z) for y,z in [(85,-71),(113,-61),(120,-36),(120,117),(112,141),(85,150)]],
               [14,11,10,10,11,14],"433A39",iron,4)
        scroll = [(217,88),(229,94),(240,119),(250,140),(267,149),
                  (282,143),(286,129),(278,119),(267,122),(265,131)]
        m.pipe([(s*x,y,151) for x,y in scroll],[10,8,9,9,8,7,7,6,5,4],
               "5A4A43",iron,4)
        m.bead((s*265,131,151),9,"786358",iron)


def hearth(m):
    coal_bed(m)
    fire_irons(m)
    # Two long billets bridge the irons. A pair of crosspieces support the
    # split top log at the flame socket (authored Z = 60.17 mm).
    logs = [((-249,150,-36),(248,151,-6),35),
            ((-251,149,80),(249,148,109),34),
            ((-192,205,-66),(-87,195,139),38),
            ((95,196,149),(186,209,-58),38),
            ((-176,232,105),(181,252,15),33)]
    for i,(a,b,r) in enumerate(logs):
        split_billet(m,a,b,r,i)


def mantel_candle(m, x, z, tip, r, c):
    # A dished brass saucer, pooled wax and a windward lip. The tallest lip
    # reaches 980 mm, so fitting the model never moves the four wick tips.
    m.lathe((x,778,z),[(0,r*1.18),(6,r*1.45),(16,r*1.53),(9,0)],
            [BRASS,GOLD,HONEY,BRASS],SHIMMER,8)
    wax = "candle_ivory" if c==IVORY else VELVET
    rim = []
    lip = 15 if tip==974 else 4
    for a in angles(8):
        h = tip-9+lip*max(0,-sin(a))**.55+2*cos(a)*sin(3*a)
        rim.append(add((x,h,z),polar(.95*r,a)))
    rows = [[add((x,y,z),polar(w*r,a)) for a in angles(8)] for y,w in [(787,.95),(tip-17,1)]]
    m.skin([*rows,rim,[(x,tip-15,z)]],[tint(c,.68),c,IVORY,HONEY],wax)
    for i,a in enumerate((pi/4,pi/2,3*pi/4)):
        p = rim[i+1]
        m.pipe([add(p,(0,-r*(.42+.21*((i+x)%3)),0)),add(p,polar(.07*r,a,-6)),p],
               [0,r*.14,0],IVORY,"candle_ivory",4)
    # Flat ember end cap with a real centre vertex at the animation socket.
    m.lathe((x,tip,z),[(-18,2.3),(0,2.1),(0,0)],DARK,MAT,4,smooth=False,
            bands=[(DARK,MAT),(ORANGE,"coal_ember")])


def mantel_swag(m):
    def swag(t):
        return (463*t,702-68*sin(t*pi)**2+5*sin(5*pi*t),162+4*cos(t*tau))
    strand = [swag(i/9) for i in range(-9,10)]
    m.pipe(strand,24,FIR,GREEN,n=4)
    for i,p in enumerate(strand):
        sign = 1 if i<9 else -1
        # Interleaved broad shoulders carry the silhouette between the berries.
        for j,(dx,dy,dz) in enumerate([(85,37,18),(102,-11,28),(51,-63,20)]):
            end = add(p,(dx*sign,dy+11*cos(i*1.8+j),dz))
            mid = add(add(p,mul(sub(end,p),.49)),(0,7,10))
            m.pipe([p,mid,end],[0,24 if j<2 else 21,0],
                   [PINE,FIR,JADE if (j+i)%3 else "49E18C"],GREEN,4)
        if i==9:
            continue
        if i%3==0:
            if i in (0,18):
                leaf(m,p,add(p,(-sign*15,7,45)),17,FIR,Y)
            for u,v in [(-11,4),(10,6),(1,-10)]:
                m.ball(add(p,(u,v,40)),14,RED,BERRY,4,3)
        elif i%3==1:
            m.bead(add(p,(0,-18,38)),19,GOLD,SHIMMER)
        c,mat = ((HONEY,"bulb_gold"),(RED,"bulb_ruby"),(ORANGE,"bulb_amber"))[i%3]
        m.gem(add(p,(16,16*(-1)**i,39)),13,c,mat)
    m.star((0,687,211),65,5,HONEY,SHIMMER)
    m.star((0,687,229),48,5,HONEY,"bulb_gold")
    for x,z,tip,r,c in [(-398,-48,968,35,IVORY),(-303,30,880,29,RUBY),
                        (393,-27,974,32,RED),(302,37,890,30,IVORY)]:
        mantel_candle(m,x,z,tip,r,c)


def fireplace():
    m = Mesh()
    masonry(m)
    hearth(m)
    mantel_swag(m)
    return m


def santa_sleigh():
    m = Mesh()
    # The nose of the sleigh and the curls of both runners point toward +Z.
    for s in (-1,1):
        x = s*257
        path = [(x,y,z) for z,y in [(-586,111),(-538,48),(-460,24),(385,24),(490,44),
                (563,100),(594,173),(575,239),(524,263),(486,241),(485,201),(516,185)]]
        m.pipe(path,22,GOLD,SHIMMER,8)
        m.bead(path[-1],28,GOLD,SHIMMER)
        for z in (-350,295):
            m.pipe([(x,30,z),(x,104,z*.77),(x,202,z*.86)],22,BRASS,SHIMMER,7)
            m.pipe([(x,94,z*.8),(x,160,z*1.24)],13,GOLD,SHIMMER)
        # Build the side panel flat. Rotating XY into ZY preserves handedness via -X.
        panel = Mesh()
        panel.plaque([(-441,168),(313,168),(433,248),(471,382),(-477,501)],0,44,RED,VELVET)
        for mat,faces in panel.faces.items():
            for pts,colors,_ in faces:
                m.tri(*[(s*297-z,y,u) for u,y,z in pts],colors,mat)
        m.pipe([(s*299,y,z) for z,y in [(-487,521),(-442,501),(-212,472),(70,436),
                (328,406),(461,396),(484,425),(477,452),(445,460)]],19,GOLD,SHIMMER,7)
        m.pipe([(s*321,y,z) for z,y in [(-424,243),(-328,312),(-209,319),(0,257),
                (192,247),(327,296),(370,354)]],10,GOLD,SHIMMER,5)
        for i in (-1,0,1):
            m.gem((s*326,371-i*21,i*192),27,GOLD,SHIMMER)
    m.box((0,186,0),(570,64,841),WINE,VELVET)
    m.box((0,275,371),(563,198,76),RED,VELVET)
    m.box((0,358,-428),(580,285,64),RED,VELVET)
    m.box((0,272,98),(545,115,364),RUBY,VELVET)
    m.box((0,414,-87),(542,269,80),WINE,VELVET)
    m.pipe([(-262,542,-90),(262,542,-90)],29,GOLD,SHIMMER,8)
    m.lathe((0,237,-287),[(0,154),(181,266),(306,242),(366,112),(434,175)],
            [RUBY,RED,RED,RUBY,RED],VELVET,14,aspect=.79)
    m.ring((0,601,-287),123,17,GOLD,SHIMMER,14,5,aspect=.79)
    for x,y,z,c in [(-115,627,-306,JADE),(14,655,-233,RED),(118,610,-331,BLUE)]:
        parcel(m,(x,y,z),135,c)
    for s in (-1,1):
        cane(m,(s*113,540,-298),228,.3 if s==1 else 3,5)
    m.lathe((0,0,450),[(289,63),(311,72),(322,47),(422,47),(428,65),(473,9)],
            GOLD,SHIMMER,8,False,bands=[(BRASS,SHIMMER),(GOLD,SHIMMER),(HONEY,"bulb_gold"),(GOLD,SHIMMER),(BRASS,SHIMMER)])
    m.star((0,361,501),30,5,HONEY,"bulb_gold")
    # Raised piping and a pair of gilt fiddleheads on the front splash board.
    m.pipe([(-280,373,407),(280,373,407)],10,GOLD,SHIMMER,7)
    for side in (-1,1):
        m.pipe([(side*x,y,413) for x,y in [(30,260),(109,247),(192,252),(238,280),
                (237,316),(212,332),(181,320),(180,297),(195,288)]],8,GOLD,SHIMMER,6)
        m.star((side*116,304,417),33,4,HONEY,SHIMMER)
        m.bead((side*195,288,418),10,RED,LACQUER)
    for x in (-155,0,155):
        m.bead((x,436,-42),13,RED,LACQUER)
    return m


# ---- Wall reliefs and the workbench
def wreath():
    m = Mesh()
    m.ring(O,218,51,PINE,GREEN,16,5,True)
    for i,a in enumerate(angles(18)):
        for j,r in enumerate((178,227)):
            leaf(m,xy(r,a,46),xy(r+(-24 if not j else 54),a+.46,65),44,
                 [FIR,JADE,"1DBC70"][(i+j)%3])
        for s in (-1,1):
            leaf(m,xy(210,a,42),xy(215+s*36,a+.37,74),24,JADE if s==1 else FIR,Z,True)
        if i%3==0:
            for k in range(3):
                m.gem(xy(216+20*(k%2),a+.085*k,66),17,RED,BERRY)
        elif i%2:
            m.gem(xy(216,a,76),13,HONEY,"bulb_gold")
    for s in (-1,1):
        bell(m,(s*95,-213,87),32,6)
    bow(m,(0,-201,90),85,trim=True)
    return m


def stockings():
    m = Mesh()
    m.box((0,22,12),(714,60,24),WOOD)
    m.box((0,49,29),(717,8,11),BRASS,SHIMMER)
    for i in range(12):
        for s in (-1,1):
            leaf(m,(-349+55*i,22,34),(-281+55*i,22+s*38,53),20,JADE if s==1 else FIR)
    for i,c in enumerate([RED,JADE,GOLD]):
        x = (i-1)*222-27
        m.bead((x,17,66),14,GOLD,SHIMMER)
        m.pipe([(x,15,67),(x-14,-20,61),(x,-52,59)],7,RED,VELVET,n=4)
        m.pipe([(x,-45,55),(x,-154,55),(x+9,-215,55),(x+67,-232,57),(x+117,-215,57)],
               [55,50,54,48,24],c,(VELVET,GREEN,SHIMMER)[i],n=7)
        m.ball((x+116,-214,57),(31,39,41),SNOW,FROST,7,3)
        m.lathe((x,-83,55),[(0,60),(11,68),(49,66),(57,59)],SNOW,FROST,8,aspect=.95)
        m.star((x,-126,108),31,6,SNOW,FROST,.32)
        if i==1:
            parcel(m,(x+49,-87,101),42,RUBY)
        else:
            m.pipe([(x+48,-36,110),(x+65,-85,116),(x+75,-94,116),(x+84,-84,116)],
                   7,RED,VELVET,n=4,bands=[(RED,VELVET),(SNOW,FROST),(RED,VELVET)])
    return m


def ice_window():
    m = Mesh()
    def arch(r):
        return [(-r,0),(r,0)]+[(r*cos(pi*i/12),637+r*sin(pi*i/12)) for i in range(13)]
    m.plaque(arch(399),9,18,"1B275D","night")
    for r,z,d,c,mat in [(382,21,24,BARK,MAT),(348,32,7,GOLD,SHIMMER),(366,42,6,WOOD,MAT)]:
        path = [(x,y,z) for x,y in arch(r)[1:]+[(-r,0)]]
        m.pipe(path,d,c,mat,4)
    m.box((0,19,32),(820,55,52),WOOD)
    m.box((0,46,48),(788,12,18),GOLD,SHIMMER)
    for x in (-154,154):
        m.box((x,476,33),(21,897,27),WOOD)
    for y in (357,637):
        m.box((0,y,33),(739,26,27),WOOD)
    path = [add((39,785,31),xy(113,1.04+i*.32)) for i in range(14)]
    m.pipe(path,[0]+[36*sin(i*pi/13) for i in range(1,13)]+[0],GOLD,"bulb_gold",6)
    for i in range(25):
        x,y = (i*149%632)-316,107+i*181%738
        if (x-10)**2+(y-786)**2 > 148**2:
            m.gem((x,y,23),6+i%3*3,SNOW,"snow_crystal")
    for s in (-1,1):
        p = (s*302,112,52)
        m.star(p,69,6,SNOW,"snow_crystal",.27)
        for j in range(5):
            leaf(m,p,add(p,(-s*(j*32),172-j*32,0)),12,ICE,mat=ICING)
    return m


def fairy_lights():
    m = Mesh()
    def sag(t):
        return (t*2200-1100,105*(math.cosh(2*((t*3)%1)-1)-1.54)*2.8,9*sin(t*22))
    m.pipe([sag(i/24) for i in range(25)],7,PINE,GREEN,n=4)
    for i in range(18):
        p = sag((i+.5)/18)
        m.pipe([p,add(p,(0,-35,0))],[0,10],BRASS,SHIMMER,4)
        m.bead(add(p,(0,-54,0)),(21,30,21),*LIGHTS[i%4])
        if i%3==1:
            m.pipe([p,add(p,(0,-139,0))],3,GOLD,SHIMMER,3)
            m.star(add(p,(0,-148,0)),40,5,GOLD,SHIMMER)
    for i in range(4):
        for s in (-1,1):
            leaf(m,sag(i/3),add(sag(i/3),(s*78,29,15)),21,JADE)
    return m


def holly_ring():
    m = Mesh()
    m.ring(O,232,15,"865927",METAL,48,6)
    m.ring((0,4,0),254,5,GOLD,SHIMMER,48,4)
    m.ring((0,3,0),205,4,HONEY,"rune",48,4)
    m.ring((0,14,0),232,2,GOLD,SHIMMER,36,3)
    for i,a in enumerate(angles(24)):
        if i%6:
            m.star(polar(232,a,16),10 if i%3 else 15,4,HONEY,SHIMMER,.36,True,a)
        else:
            for side in (-1,1):
                for j in range(2):
                    leaf(m,polar(235,a,17),polar(218+41*j,a+side*.265,19),12,
                         FIR if j else JADE,Y,True)
            for j in range(3):
                m.bead(polar(232+13*(j%2),a+(j-1)*.051,23),8,RED,BERRY)
    return m


def snow_patch(m, top, mat, underside):
    """Stitch concentric samples from the contact skirt to a single pole."""
    n = len(top[0])
    g = m.group()
    for j in range(n):
        m.tri(O,top[0][j-1][0],top[0][j][0],underside,mat)
        for outer,inner in zip(top,top[1:]):
            corners = [outer[j-1],inner[(j-1)%len(inner)],outer[j]]
            if len(inner)>1:
                corners.insert(2,inner[j])
            points,colors = zip(*corners)
            emit = m.tri if len(points)==3 else m.quad
            emit(*points,list(colors),mat,g)


def crystal(m, p, u, normal, r, phase, star=True):
    """A cut glint set through a surface sample, aligned with its tangent."""
    v = cross(normal,u)
    rim = []
    for l,a in enumerate(angles(8 if star else 5,phase)):
        d = r*(.26 if star and l%2 else 1)
        rim.append(add(add(p,mul(normal,1)),add(mul(u,d*cos(a)),mul(v,d*.76*sin(a)))))
    for l,b in enumerate(rim):
        m.tri(rim[l-1],b,add(p,mul(normal,4.3)),SNOW if l%2 else ICE,"snow_crystal")
        m.tri(b,rim[l-1],sub(p,mul(normal,3)),ICE,"snow_crystal")


def snow_drift():
    """A single continuous surface. Cross-wind hollows collect blue shadow
    between four overlapping pillows, with a shallow skirt at the perimeter.
    """
    m = Mesh()
    def drift(a, t):
        r = t*(1+.092*sin(3*a-.6)+.057*cos(5*a+.31)+.038*sin(7*a+1))
        x,z = 343*r*cos(a),260*r*sin(a)
        s = z+50*sin(.016*x)-.12*x
        def lobe(u,v,w,d):
            return math.exp(-((u/w)**2+(v/d)**2))
        crests = [88*lobe(x+54,s+71,171,95),72*lobe(x-151,z-23,117,114),
                  51*lobe(x+188,z-66,121,100),57*lobe(x-4,z-137,139,86)]
        # Smooth maximum preserves each wind lip without an intersection seam.
        h = sum(v**4 for v in crests)**.25
        # Ease the toe down to a tangent contact plane without an upright lip.
        b = min(1,(1-t)*3.1)
        y = (h+11+7*(1-t))*b*b*(3-2*b)
        hollow = sorted(crests)[-2]/max(1,max(crests))
        v = min(1,y/87)**.78*(1-.37*hollow**2)
        color = tuple(l+(u-l)*v for l,u in zip(tint("6BB1DD"),tint(SNOW)))
        return (x,y,z),color

    n = 68
    top = [[drift(a,j/30) for a in angles(n)] for j in range(30,0,-1)]
    top.append([drift(0,0)])
    snow_patch(m,top,"snow_drift","83BAD9")

    # Anchor each glint at a real mesh vertex, tilting it with both local slopes.
    for i in range(37):
        j = (i*19+3)%n
        k = 6+(i*11+i//3)%19
        p = top[k][j][0]
        if p[1]<19:
            continue
        u = unit(sub(top[k+1][j][0],top[k-1][j][0]))
        normal = unit(cross(u,sub(top[k][(j+1)%n][0],top[k][j-1][0])))
        star = i%3==0
        r = (12+i%7 if star else 3+i%4)
        crystal(m,p,u,normal,r,i*2.7,star)
    return m


def ease(t):
    t = min(1,max(0,t))
    return t*t*(3-2*t)


def snow_tint(t):
    return add(mul(tint("84C1EB"),1-t),mul(tint(SNOW),t))


def floor_snow_blanket():
    m = Mesh()
    # Interleave long wind lips and shorter pillows. A smooth envelope keeps
    # valleys continuous where the individual deposits would cross.
    pillows = [(-488,-85,204,132,38),(-289,-235,213,145,59),(11,-352,187,113,42),
               (294,-182,276,135,52),(468,58,200,146,39),(-78,-42,305,137,67),
               (-319,176,248,126,46),(106,213,207,132,55),(324,329,185,111,31),
               (-169,365,212,111,35)]
    def sample(a,t):
        r = t*(1+.078*sin(3*a-.68)+.060*cos(5*a+.8)+.041*sin(8*a-1)+.023*cos(13*a))
        x,z = 730*r*cos(a),542*r*sin(a)
        wind = z+.16*x+42*sin(.011*x+.002*z)
        deposits = [h*math.exp(-((x-u)/w)**2-((wind-v)/d)**2) for u,v,w,d,h in pillows]
        peak,second = sorted(deposits,reverse=True)[:2]
        height = sum(h**5 for h in deposits)**.2
        y = (height+9+4*sin(.019*wind+.007*x))*ease((1-t)/.29)
        value = ease(y/64)*(1-.52*(second/max(1,peak))**2)
        return (x,y,z),snow_tint(value)

    n = 80
    top = [[sample(a,j/30) for a in angles(n)] for j in range(30,0,-1)]+[[sample(0,0)]]
    snow_patch(m,top,"floor_snow","C6E6FA")
    # Greedily spread the glints over the higher samples. All contact points
    # and slopes come from the triangulated grid, never an analytic estimate.
    candidates = [(k,j) for k in range(5,28) for j in range(n) if top[k][j][0][1]>28]
    distance = {ij:1e6 for ij in candidates}
    for i in range(42):
        k,j = max(candidates,key=lambda ij:distance[ij]*top[ij[0]][ij[1]][0][1]**1.4)
        p = top[k][j][0]
        u = unit(sub(top[k+1][j][0],top[k-1][j][0]))
        normal = unit(cross(u,sub(top[k][(j+1)%n][0],top[k][j-1][0])))
        crystal(m,p,u,normal,18+i%8 if i%3==0 else 6+i%6,i*2.399)
        for a,b in candidates:
            q = top[a][b][0]
            distance[a,b] = min(distance[a,b],(p[0]-q[0])**2+(p[2]-q[2])**2)
    return m


def icicle(m, x, z, length, seed):
    # Alternately raised and recessed flutes break the highlight. Each ring
    # turns slightly as it narrows away from the broad frozen collar.
    w = 12+.087*length
    rows = [[(x,-length,z)]]
    for i,(y,r) in enumerate([(-.78*length,.24),(-.51*length,.44),(-.36*length,.51),
                              (-.29*length,.65),(-12,.82),(-1,1.0)]):
        row = []
        for j,a in enumerate(angles(8,seed+.065*(i-5))):
            radius = w*r*(.84 if j%2 else 1)
            row.append((x+radius*cos(a),y,z+.41*radius*sin(a)))
        rows.append(row)
    rows.append([(x,10,z)])
    m.skin(rows,[SNOW,"88E2FF","C7F6FF","7ACDFF","CEF7FF",ICE,"E4FAFF",SNOW],
           "icicle_crystal",smooth=False)


def ledge_snow():
    m = Mesh()
    # Sections run from the back contact up and over the crest, then around
    # the scalloped eave to the front contact. The closing chord is the table.
    rows = [[(-940,0,105)]]
    for i in range(1,100):
        x = (i-50)*18.8
        edge = ease((940-abs(x))/110)
        curl = 10+8*(.5+.5*cos(x*.068+.82*sin(.017*x)))+4*(.5+.5*sin(.033*x))
        front = 140-1.6*(1-cos(.064*x))
        profile = []
        for z in (-140,-131,-113,-90,-61,-28,5,33,61,84,104,119,130):
            v = z+31*sin(.012*x)+17*cos(.021*x)
            wind = 17*sin(.013*x-.011*z)+8*cos(.027*x+.014*z)
            ridge = 19*math.exp(-((v-45)/48)**2)+15*math.exp(-((v+54)/58)**2)
            h = (51+wind+ridge)*ease((z+140)/101)*(1-.72*ease((z-78)/64))
            profile.append((z,h))
        profile += [(front-2,12),(front,1),(front-3,-curl*.69),(125,-curl),
                    (116,-curl*.72),(110,-curl*.23),(105,0)]
        # Round the back corners more gradually than the overhanging lip.
        # Keep the full ledge depth over the outermost embedded ice roots.
        rows.append([(x,y*edge,105+(z-105)*math.sqrt(edge if z<105 else ease((940-abs(x))/56)))
                     for z,y in profile])
    rows.append([(940,0,105)])
    scale = 90/max(y for row in rows for x,y,z in row)
    rows = [[(x,y*scale if y>0 else y,z) for x,y,z in row] for row in rows]
    g = m.group()
    section_size = len(rows[1])
    for a,b in zip(rows,rows[1:]):
        for j in range(section_size):
            points = [a[j%len(a)],b[j%len(b)]]
            if len(b)>1:
                points.append(b[j-1])
            if len(a)>1:
                points.append(a[j-1])
            colors = [snow_tint(.17+.83*ease((y+16)/89)) for _,y,_ in points]
            emit = m.tri if len(points)==3 else m.quad
            emit(*points,colors,"ledge_snow",g if j else 0)
    for i in range(18):
        k = 7+5*i
        j = max(range(3,11),key=lambda j:rows[k][j][1] if rows[k][j][1]<85 else -1)
        p = rows[k][j]
        u = unit(sub(rows[k+1][j],rows[k-1][j]))
        normal = unit(cross(sub(rows[k][j+1],rows[k][j-1]),u))
        crystal(m,p,u,normal,8+5*(i%3),i*2.399)
    lengths = (61,111,83,52,133,96,68,48,117,76,140,87,56,105,124,65,79,137,94,54)
    for i,length in enumerate(lengths):
        x = -857+1714*i/19+17*sin(i*2.42)
        if i in (0,19):
            x = (-1 if i==0 else 1)*(875-12-.087*length)
        icicle(m,x,125.5+.45*sin(i*3.74),length,0 if i in (0,19) else 1.71*i)
    return m


def garland_bow(m, x):
    """Roll wide velvet over the shoulder of each loop, then tuck it under
    the knot. The two lower ribbons turn forward again at their forked ends.
    """
    def ribbon(path, across, widths, fork=False):
        # A narrow gilt selvage shares its edges with the velvet. Only the
        # tails need the two midline vertices that define the V-shaped cut.
        profile = [(1,0),(.84,8),(0,10),(-1,0),(0,-10),(.84,-8)] if fork else [
            (1,0),(.85,12),(-1,0),(.85,-12)]
        rows = []
        for i,p in enumerate(path):
            t = unit(sub(path[min(i+1,len(path)-1)],path[max(0,i-1)]))
            v = unit(cross(across,t))
            u = cross(t,v)
            row = []
            for a,b in profile:
                inset = 39*(1-abs(a)) if fork and i==len(path)-1 else 0
                row.append(add(sub(p,mul(t,inset)),add(mul(u,widths[i]*a),mul(v,b))))
            rows.append(row)
        g = m.group()
        for lo,hi in zip(rows,rows[1:]):
            for j in range(len(profile)):
                trim = j in (0,1)
                c = HONEY if trim else RED if j<=len(profile)//2 else RUBY
                m.quad(lo[j-1],hi[j-1],hi[j],lo[j],c,SHIMMER if trim else VELVET,g)
        m.cap(rows[0],BRASS,SHIMMER)
        if fork:
            for half in ((2,3,4),(4,5,0,1,2)):
                m.cap([rows[-1][j] for j in reversed(half)],GOLD,SHIMMER)
        else:
            m.cap(rows[-1][::-1],GOLD,SHIMMER)

    for s in (-1,1):
        def at(u,v,w):
            return x+s*u,v,80+w
        loop = [at(9,0,-21),at(115,45,-40),at(156,33,2),at(135,14,46),
                at(82,4,56),at(8,-3,25)]
        ribbon(loop,(0,1,.34),[20,62,68,63,46,20])
        ribbon([at(8,-8,1),at(62,-110,18),at(118,-212+s*13,42)],
               mul(X,s),[23,40,49],fork=True)
    m.ball((x,0,106),(45,47,46),GOLD,SHIMMER,5,3)


def garland_star(m, p):
    # Alternating luminous and burnished facets meet on the five ridges.
    rim = [add(p,xy(36 if i%2 else 76,a)) for i,a in enumerate(angles(10,pi/2))]
    for j,q in enumerate(rim):
        c,mat = (HONEY,"bulb_gold") if j%2 else (GOLD,SHIMMER)
        m.tri(rim[j-1],q,add(p,(0,0,38)),c,mat)
        m.tri(q,rim[j-1],sub(p,(0,0,38)),c,mat)


def ceiling_garland():
    m = Mesh()
    knots = (-2050,-683,683,2050)
    for arch,(left,right) in enumerate(zip(knots,knots[1:])):
        # The arc length and the local tangent come from the same catenary.
        # Space the coils and sprays uniformly by *length*, even on the slopes.
        span = right-left
        a = 815
        half = span/(2*a)
        def frame(t):
            u = math.asinh((2*t-1)*math.sinh(half))
            p = ((left+right)*.5+a*u,a*(math.cosh(u)-math.cosh(half)),0)
            tangent = unit((1,math.sinh(u),0))
            return p,tangent,cross(Z,tangent)
        def radial(up,angle):
            return add(mul(up,cos(angle)),mul(Z,sin(angle)))
        core = [frame(i/8)[0] for i in range(9)]
        # The tips tuck under the bows. The core fills the spaces between
        # staggered fans of four shoots, including from below.
        core[0] = add(core[0],(-61,26,0))
        core[-1] = add(core[-1],(61,26,0))
        m.pipe(core,[0]+[72]*7+[0],PINE,GREEN,5)
        for i in range(12):
            p,tangent,up = frame((i+.5)/12)
            for j in range(4):
                seed = 2.39*i+4.77*j+arch
                angle = j*tau/4+.76*(i%2)+.26*sin(seed)+arch*.23
                out = radial(up,angle)
                along = mul(tangent,(1 if i<6 else -1)*(171+27*cos(seed)))
                root = add(sub(p,mul(along,.16)),mul(out,21))
                shoulder = add(add(p,mul(along,.36)),mul(out,60))
                tip = add(add(p,along),mul(radial(up,angle+.19*sin(seed)),114+14*sin(seed*3)))
                m.pipe([root,shoulder,tip],[0,58+7*cos(seed),0],
                       [PINE,FIR if (j+i)%2 else JADE,JADE if j%3 else "52ED9A"],GREEN,3)
        # Fill the saddle where the two banks of needles change direction.
        p,tangent,up = frame(.5)
        for j in range(4):
            out = radial(up,.36+j*pi/2)
            m.pipe([add(p,mul(tangent,-68)),add(p,mul(out,64)),
                    add(add(p,mul(out,116)),mul(tangent,74))],
                   [0,52,0],[PINE,FIR,JADE],GREEN,3)
        for phase,c,mat in [(0,GOLD,SHIMMER),(pi,RED,LACQUER)]:
            coil = []
            for i in range(17):
                p,_,up = frame(i/16)
                radius = 35 if i in (0,16) else 84 if i in (1,15) else 103
                coil.append(add(p,mul(radial(up,phase+3*tau*i/16),radius)))
            m.pipe(coil,[0]+[17]*15+[0],c,mat,3)

        for i in range(12):
            p,_,up = frame(.10+.80*i/11)
            out = radial(up,(1.08,2.28,1.42,2.56,1.31,2.02)[i%6])
            c,mat = LIGHTS[i%4]
            # The rear point of each jewel seats directly in the pine.
            m.pipe([add(p,mul(out,d)) for d in (40,124,147)],[0,29,0],c,mat,4)
        for i in range(4):
            # Hang in world Y at equal X intervals, independently of the slope.
            u = (2*(i+.5)/4-1)*half
            p = (left+span*(i+.5)/4,a*(math.cosh(u)-math.cosh(half)),24)
            k = (4*arch+i)%3
            q = add(p,(0,-(195,168,207,174)[i],0))
            m.pipe([p,add(q,(0,(44,56,29)[k],0))],5,GOLD,SHIMMER,3)
            if k==0:
                garland_star(m,q)
            elif k==1:
                bauble(m,q,55,RUBY,arch*.37,rounded=False)
            else:
                lip = add(q,(0,-34,0))
                m.lathe(lip,[(0,59),(11,56),(23,43),(72,32),(86,0)],
                        [BRASS,HONEY,GOLD,GOLD,HONEY],SHIMMER,6)
                m.gem(add(lip,(0,-5,0)),18,BRASS,SHIMMER)
    for x in knots:
        garland_bow(m,x)
    return m


# ---- Wearable miniatures
def plush_panels(m, rows, mat, start=None, end=None):
    """Stitch rings of (point, dye) pairs, optionally gathering the cloth to poles."""
    g = m.group()
    for lo,hi in zip(rows,rows[1:]):
        for j in range(len(lo)):
            corners,colors = zip(lo[j-1],hi[j-1],hi[j],lo[j])
            m.quad(*corners,list(colors),mat,g)
    for pole,ring in [(start,rows[0]),(end,rows[-1][::-1])]:
        if pole:
            for j,vertex in enumerate(ring):
                corners,colors = zip(pole,ring[j-1],vertex)
                m.tri(*corners,list(colors),mat,g)


def santa_hat():
    m = Mesh()
    # Walk the cuff section clockwise, with two flat contact rings. The
    # scallops grow towards the top, leaving the seat perfectly level.
    section = [(18.5,20,"F8FAFF"), (14,6,"F2ECE4"), (6,0,"F2ECE4"), (-8,0,"F2ECE4"),
               (-18,13,"ECEFF6"), (-16,30,"EEF2FA"), (-2,41,"FAFCFF"), (13,36,"F8FAFF")]
    rows = []
    for a in angles(28,pi/28):
        puff = sin(14*a)
        wave = 1.7*puff+.9*sin(4*a)
        rows.append([(polar(91+r*(1+.08*puff),a,y+wave*y/41),tint(c,.94+.06*puff))
                     for r,y,c in section])
    plush_panels(m,rows+[rows[0]],"plush_fur")
    m.lathe(O, [(6,0),(12,81),(18,0)], ["961020","C9182B","961020"], "plush_velvet", 16)

    # Paired outer/inner contour samples in the plane of the fold, plus
    # transverse radius. The inside gathers tightly as the outside rolls over.
    bend = unit((84,0,-68))
    across = cross(bend,Y)
    crown = [(-88,26, 88,26,88), (-89,44, 85,43,86), (-83,76, 75,75,77),
             (-74,109, 62,107,68), (-61,144, 51,134,57), (-44,179, 44,154,47),
             (-24,210, 42,167,40), (-2,231, 46,175,34), (24,242, 52,179,30),
             (56,236, 61,178,27), (85,220, 72,173,24), (105,198, 82,163,21),
             (115,172, 92,150,16), (119,146, 100,140,10)]
    rows = []
    for i,(x0,y0,x1,y1,r) in enumerate(crown):
        outer,inner = add(mul(bend,x0),mul(Y,y0)), add(mul(bend,x1),mul(Y,y1))
        centre,axis = mul(add(inner,outer),.5),mul(sub(inner,outer),.5)
        row = []
        for a in angles(16):
            # Four winding pleats, deepest in the crook. Dye follows the
            # displaced vertices so the valleys stay rich in diffuse lighting.
            fold = cos(4*a-.41*i+.45*sin(2*a+.38*i))
            gather = (.42+.58*sin(pi*i/(len(crown)-1)))*(.80+.20*cos(a))
            tuck = math.exp(-((i-3.5-1.3*cos(a-.25))/.8)**2)
            offset = add(mul(axis,cos(a)),mul(across,r*sin(a)))
            p = add(centre,mul(offset,1+.111*gather*fold-.084*tuck))
            shade = max(-1,(.35+.65*gather)*fold-.45*tuck)
            dye = "E0253A" if shade>0 else "961020"
            color = add(tint("C9182B",1-abs(shade)),tint(dye,abs(shade)))
            row.append((p,color))
        rows.append(row)
    plush_panels(m,rows,"plush_velvet",end=((86,135,-71),"961020"))
    m.cap([p for p,_ in rows[0]],"961020","plush_velvet")

    # Fade the lobes into shared poles to close the snow puff cleanly.
    pom = (83,124,-78)
    rows = [[add(pom,(0,-27,0))]]
    for i in range(1,7):
        t = pi*i/7
        row = []
        for a in angles(14,.08*(i%2)):
            r = 27.5*(1+sin(t)*(.12*sin(3*a+.9*t)*cos(4*t)+.076*cos(5*a+2*t)))
            row.append(add(pom,polar(r*sin(t),a,-r*cos(t))))
        rows.append(row)
    rows.append([add(pom,(0,27,0))])
    m.skin(rows,["F2ECE4","F2ECE4","EEF2FA","EEF2FA","F8FAFF","F8FAFF","FAFCFF","FAFCFF"],
           "plush_fur")

    # The sprig follows the tangent of the front-left pillow.
    leaf(m,(-66,26,90),(-109,55,48),13,JADE,(-.8,0,.6),holly=True,mat=GREEN)
    leaf(m,(-68,27,89),(-25,14,109),12,FIR,(-.4,0,.9),holly=True,mat=GREEN)
    m.ball((-74,30,87),9.5,RED,BERRY,7,4)
    m.ball((-59,32,95),9,RUBY,BERRY,7,4)
    m.ball((-65,18,92),(9,8,7),[BRASS,GOLD,GOLD,HONEY,HONEY],SHIMMER,8,4)
    return m


def mini_stocking():
    m = Mesh()
    # Start at twelve o'clock so the outer strand has a sample exactly at O.
    rows = []
    for a in angles(14):
        row = []
        for b in angles(5):
            wire = 2.2+.2*sin(6*a+2*b)
            r = 9+wire*cos(b)
            row.append((-r*sin(a),r*cos(a)-11.2,wire*sin(b)))
        rows.append(row)
    m.skin(rows,[GOLD,HONEY]*7,SHIMMER,closed=True)
    m.bead((0,-17,0),(5,5.5,4),GOLD,SHIMMER)

    # Ribbed fleece rolls over into a recessed opening around the candy.
    rows = []
    cuff = [(-54,35,31,.012,"ECEFF6"), (-48,42,37,.035,"F2ECE4"), (-34,44,40/1.045,.045,"F8FAFF"),
            (-20,42,37,.035,"FAFCFF"), (-14,34,29,.02,"F8FAFF")]
    for y,rx,rz,rib,c in cuff:
        row = []
        for a in angles(24):
            knit = cos(12*a)
            r = 1+rib*knit
            dip = .26*max(0,y+37)*min(0,cos(a))**2  # Expose the peppermint hook.
            p = (-20+rx*r*cos(a),y+.85*knit-dip,rz*r*sin(a))
            row.append((p,tint(c,.88+.12*knit)))
        rows.append(row)
    plush_panels(m,rows,"plush_fur",start=((-20,-50,0),"ECEFF6"),end=((-20,-25,0),"ECEFF6"))
    rows = []
    for a in angles(16):
        y = -53.4+.5*cos(6*a)
        rows.append([(-20+(37.6+2.85*cos(b))*cos(a), y-2.85*sin(b), (33.2+2.85*cos(b))*sin(a))
                     for b in angles(3)])
    m.skin(rows,[GOLD,HONEY]*8,SHIMMER,closed=True)

    # Each station pairs the heel/sole with the instep, then gives the depth
    # radius and angular taper. Bias more samples towards the heel seam.
    boot = [(-55,-48, 15,-48,30,.05), (-56,-71, 16,-71,31,.16), (-57,-104, 13,-104,30,.27),
            (-60,-141, 10,-130,29,.46), (-66,-156, 10,-139,30,.23), (-70,-172, 12,-146,32,.09),
            (-65,-193, 16,-151,34,.10), (-51,-208, 22,-153,34,.27), (-32,-217, 29,-151,33,.49),
            (12,-220, 34,-148,32,.28), (34,-216, 47,-145,31,.16), (55,-204, 59,-149,26,.08),
            (67,-190, 67,-161,16,.02)]
    rows,heel = [[(-20,-45,0)]],set()
    for i,(x0,y0,x1,y1,rz,taper) in enumerate(boot):
        row = []
        for j,a in enumerate(angles(14)):
            a += taper*sin(a)
            t = .5+.5*cos(a)
            crease = math.exp(-((i-5)/2)**2)*t
            nap = 1+.085*crease*cos(3*a+.9*i)
            x = x0+(x1-x0)*t
            y = y0+(y1-y0)*t
            # Bow the toe seam and roll both ends of the heel patch inwards.
            if i==10:
                x -= 7*sin(a)**2
            if i==3:
                y -= 11*sin(a)**2*(1-t)
            if i==8:
                x -= 16*sin(a)**2*(1-t)
            p = (x,y,-rz*nap*sin(a))
            if 3<=i<=8 and abs(j-7)<=3:
                heel.add(p)
            row.append(p)
        rows.append(row)
    rows.append([(70,-176,0)])
    crimson,white = ("C9182B","plush_velvet"), ("F8FAFF","plush_fur")
    m.skin(rows,["C9182B"]*len(rows),"plush_velvet",bands=[crimson]*11+[white]*3)
    # Refinish the 60 heel triangles in place, retaining the boot's smoothing
    # group across both seams. Darken the ankle crook on the remaining velvet.
    for tri,colors,g in m.faces.pop("plush_velvet"):
        if heel.issuperset(tri):
            m.tri(*tri,*white,g)
            continue
        for j,(x,y,_) in enumerate(tri):
            crook = math.exp(-((x-14)/25)**2-((y+146)/24)**2)
            ridge = .85*math.exp(-((y+87)/35)**2)*(1-crook)
            colors[j] = add(tint("C9182B",1-crook-ridge),
                            add(tint("981122",crook),tint("E0253A",ridge)))
        m.tri(*tri,colors,"plush_velvet",g)

    hook = [(-32,-26,4),(-32,-19,5),(-33,-14.5,6),(-35.5,-11,7),(-39,-9,8),
            (-43,-8.2,9),(-47,-8.7,10),(-51,-10.5,11),(-54,-13,12),
            (-55.6,-16,12.5),(-55.8,-18.5,13)]
    m.pipe(hook,[0]+[3.8]*9+[0],SNOW,ICING,6,bands=[(SNOW,ICING),(RED,VELVET)]*5)
    leaf(m,(6,-36,32),(-13,-20.5,38.8),7,JADE,(.55,0,.85),holly=True,mat=GREEN)
    m.bead((3,-36,35),5,RED,BERRY)
    m.bead((10,-32,30),4.8,RUBY,BERRY)
    return m


# ---- Asset contract. Dimensions are X/Y/Z millimetres. None preserves aspect.
TOKENS = ("snow pine flame starlight magic_dust ice_crystal bell sugar gingerbread "
          "ribbon frost snowfall wonderland aurora santa_miracle").split()
PROPS = {
    "table": {
        cocoa: (None,130,None), candle: (None,180,None), gift_box: (240,235,240),
        candy_cane: (None,200,None), snow_globe: (None,210,None),
        gingerbread_house: (300,280,240), music_box: (None,220,None),
    },
    "creature": {
        snowman: (None,580,None), penguin: (None,460,None), reindeer: (None,680,640),
        arctic_fox: (None,440,580), gingerbread_man: (None,460,None), christmas_elf: (None,540,None),
    },
    "landmark": {fireplace: (1050,980,420), santa_sleigh: (680,720,1200)},
    "wall": {wreath: (580,580,None), stockings: (720,None,None),
             ice_window: (820,1050,60), fairy_lights: (2200,None,None)},
}
HEROES = {"prop_glowing_tree", "prop_xmas_tree", "decor_snow_drift", "prop_fireplace",
          "prop_gift_box", "prop_gingerbread_house", "decor_ceiling_garland",
          "decor_ledge_snow", "decor_floor_snow_blanket"}
DETAILED = {"prop_santa_sleigh", "prop_wreath", "workbench_holly_ring"}
QUADRUPED = ("body", "head", "leg_fl", "leg_fr", "leg_bl", "leg_br", "tail")
ARTICULATED = {
    "prop_reindeer": QUADRUPED,
    "prop_arctic_fox": QUADRUPED,
    "prop_penguin": ("body", "head", "wing_l", "wing_r", "foot_l", "foot_r"),
    "prop_snowman": ("body", "head", "arm_l", "arm_r"),
    "prop_christmas_elf": ("body", "head", "leg_l", "leg_r", "arm_l", "arm_r"),
    "prop_gingerbread_man": ("body", "head", "arm_l", "arm_r", "leg_l", "leg_r"),
}
MOVING_LIGHTS = {
    "prop_reindeer": ("rudolph_nose", "head"),
    "prop_arctic_fox": ("fox_tail_ice", "tail"),
    "prop_christmas_elf": ("elf_lantern", "arm_r"),
}
FLAME_ORIGIN = (0.0, 0.24, 0.04)


def assets():
    for key in TOKENS:
        yield "elem_"+key, element(key), "center", None, "element"
    for role, items in PROPS.items():
        for factory, size in items.items():
            pivot = "back_center" if role=="wall" else "bottom_center"
            yield "prop_"+factory.__name__, factory(), pivot, size, role
    yield "prop_xmas_tree", tree(False), "bottom_center", (1160,1750,1160), "landmark"
    yield "prop_glowing_tree", tree(True), "bottom_center", (1360,2050,1360), "landmark"
    yield "workbench_holly_ring", holly_ring(), "center", (540,34,540), "workbench"
    yield "decor_snow_drift", snow_drift(), "bottom_center", (700,100,550), "environment"
    yield "decor_ceiling_garland", ceiling_garland(), "center", (4200,680,260), "environment"
    yield "decor_ledge_snow", ledge_snow(), "ledge_top", (1880,230,280), "environment"
    yield "decor_floor_snow_blanket", floor_snow_blanket(), "bottom_center", (1500,75,1150), "environment"
    yield "prop_santa_hat", santa_hat(), "bottom_center", (None, 240, None), "accessory"
    yield "prop_mini_stocking", mini_stocking(), "top_center", (None, 220, None), "accessory"


def inside(p, faces):
    """Solid-angle winding of closed outward shells. Overlapping solids add."""
    angle = 0.0
    for v0,v1,v2 in faces:
        a,b,c = sub(v0,p),sub(v1,p),sub(v2,p)
        x,y,z = math.hypot(*a),math.hypot(*b),math.hypot(*c)
        angle += 2*math.atan2(dot(a,cross(b,c)), x*y*z+dot(a,b)*z+dot(b,c)*x+dot(c,a)*y)
    return angle > tau


def validate_socket(key, t, local, faces, torso, require):
    # A shared interior point at the fixed rotation centre survives any pose.
    # Also require actual proximal vertices inside the body, not just its AABB.
    require(inside(t,torso) and inside(O,faces), key+" hinge outside socket")
    proximal = sorted(set(local), key=lambda p:dot(p,p))
    require(any(inside(add(p,t),torso) for p in proximal if dot(p,p)<.075**2),
            key+" missing joint overlap")
    if key.startswith(("leg_", "foot_")):
        require(min(p[1] for p in local)+t[1]==0.0, key+" sole off floor")
    if key.endswith(("_l","_fl","_bl")):
        require(t[0]>0, key+" must be on +X")
    if key.endswith(("_r","_fr","_br")):
        require(t[0]<0, key+" must be on -X")
    if key.startswith(("leg_f","leg_b")):
        require(t[2]>0 if key.startswith("leg_f") else t[2]<0, key+" fore/hind axis")


def validate_mesh(mesh, doc, read, require, pivot):
    """Weld by position across finishes and hard creases, only within this mesh."""
    points, faces = [], []
    seen, edges, volumes, finishes = set(), {}, [], []
    for prim in mesh["primitives"]:
        require(prim["mode"]==4 and 0<=prim["material"]<len(doc["materials"]), "primitive")
        finish = doc["materials"][prim["material"]]["name"]
        pos, normals, colors = [read(prim["attributes"][k]) for k in ("POSITION","NORMAL","COLOR_0")]
        ids = [i for i, in read(prim["indices"], True)]
        require(len(pos)==len(normals)==len(colors) and len(ids)%3==0 and max(ids)<len(pos), "index range")
        require(len(set(ids))==len(pos), "unreferenced vertex")
        require(all(abs(dot(n,n)-1)<2e-6 for n in normals), "non-unit normal")
        require(all(0<=v<=1 for c in colors for v in c), "color range")
        if pivot=="ledge_top" and finish=="icicle_crystal":
            require(all(abs(x)<=.8750001 and .115<=z<=.136 for x,_,z in pos),"ice outside front lip")
        finishes.extend([finish]*(len(ids)//3))
        for i in range(0,len(ids),3):
            indices = ids[i:i+3]
            a,b,c = [pos[k] for k in indices]
            face = cross(sub(b,a),sub(c,a))
            require(dot(face,face)>1e-24,"degenerate triangle")
            require(all(dot(face,normals[k])>0 for k in indices),"inverted normal")
            key = tuple(sorted((a,b,c)))
            require(key not in seen,"duplicate face")
            seen.add(key)
            index = len(volumes)
            faces.append((a,b,c))
            volumes.append(dot(a,face))
            for u,v in ((a,b),(b,c),(c,a)):
                edges.setdefault((min(u,v),max(u,v)),[]).append((u<v,index))
        points.extend(pos)
    # Check every shell separately so a large body cannot mask an inward
    # ornament, socket, crystal or end cap in the signed volume sum.
    require(all(len(pair)==2 for pair in edges.values()), "open or non-manifold edge")
    require(all(a[0]!=b[0] for a,b in edges.values()),"inconsistent winding")
    adjacent = [[] for _ in volumes]
    for (_,a),(_,b) in edges.values():
        adjacent[a].append(b)
        adjacent[b].append(a)
    counts = Counter()
    remaining = set(range(len(faces)))
    while remaining:
        stack = [remaining.pop()]
        volume = 0
        surfaces = set()
        while stack:
            i = stack.pop()
            volume += volumes[i]
            surfaces.add(finishes[i])
            for neighbor in adjacent[i]:
                if neighbor in remaining:
                    remaining.remove(neighbor)
                    stack.append(neighbor)
        require(volume>0, "inward or zero-volume shell")
        counts[tuple(sorted(surfaces))] += 1
    return points, faces, counts


def validate(raw, name, pivot, size, role):
    """Read the binary just as a client would. Check actual float32 data and indices."""
    def require(ok, what):
        check(ok, name+": "+what)
    magic, version, length, jlen, tag = struct.unpack_from("<4sIII4s",raw)
    require((magic,version,length,tag)==(b"glTF",2,len(raw),b"JSON") and jlen%4==0,"header")
    doc = json.loads(raw[20:20+jlen])
    blen, tag = struct.unpack_from("<I4s",raw,20+jlen)
    blob = raw[28+jlen:]
    require(tag==b"BIN\0" and blen==len(blob) and blen%4==0 and
            doc["buffers"]==[{"byteLength":blen}], "embedded BIN")
    require(doc["asset"]["version"]=="2.0" and doc["scene"]==0 and
            doc["scenes"]==[{"nodes":[0]}],"scene")
    articulated = ARTICULATED.get(name)
    require(bool(articulated)==(role=="creature"), "missing articulation contract")
    if articulated:
        children = doc["nodes"][1:]
        require(doc["nodes"][0]==dict(name="root",children=list(range(1,len(articulated)+1))) and
                len(children)==len(articulated) and pivot=="bottom_center", "root hierarchy")
        for i,(node,key) in enumerate(zip(children,articulated)):
            t = node.get("translation")
            require(isinstance(t,list) and len(t)==3 and
                    all(type(v) is float and math.isfinite(v) for v in t) and
                    tuple(t)==float3(t), key+" float32 translation")
            require(node==dict(name=key,mesh=i,translation=t) and type(node["mesh"]) is int and
                    re.fullmatch(r"[a-z][a-z0-9_]*",key), key+" node")
    else:
        children = doc["nodes"]
        require(children==[dict(name=name,mesh=0)],"node")
    require(len(doc["meshes"])==len(children), "mesh count")
    names = [mat["name"] for mat in doc["materials"]]
    require(len(names)==len(set(names)), "duplicate material")
    if name=="prop_fireplace":
        require(not any(key.startswith("flame_") for key in names), "static flame")
    for mat in doc["materials"]:
        require(mat==material(mat["name"]), "material readback")
    def read(index, indices=False):
        require(0<=index<len(doc["accessors"]), "accessor index")
        a = doc["accessors"][index]
        require(0<=a["bufferView"]<len(doc["bufferViews"]), "view index")
        v = doc["bufferViews"][a["bufferView"]]
        start, count = v["byteOffset"], a["count"]
        fmt = "<H" if indices else "<3f"
        end = start+v["byteLength"]
        require(start%4==0 and 0<=start<end<=blen and v["buffer"]==0 and
                a.get("byteOffset",0)==0 and "sparse" not in a and "byteStride" not in v and
                v["target"]==(34963 if indices else 34962) and
                a["componentType"]==(5123 if indices else 5126) and
                a["type"]==("SCALAR" if indices else "VEC3") and
                count*struct.calcsize(fmt)==end-start, "accessor layout")
        values = list(struct.iter_unpack(fmt,blob[start:end]))
        require(all(math.isfinite(x) for row in values for x in row),"NaN/Inf")
        require(bounds(values)==(a["min"],a["max"]), "accessor bounds")
        return values
    points, triangles, shells = [], 0, Counter()
    for node,mesh in zip(children,doc["meshes"]):
        require(mesh["name"]==node["name"] and mesh["primitives"] and
                mesh["extras"]==dict(units="m", front="+Z", pivot=pivot), "mesh name/axes/pivot")
        local, faces, counts = validate_mesh(mesh, doc, read, require, pivot)
        t = node.get("translation",O)
        points.extend(add(p,t) for p in local)
        triangles += len(faces)
        shells.update(counts)
        if name=="prop_fireplace":
            require(shells["charred_bark","coal_ember","terracotta"]==5, "expected five split logs")
            require(inside(FLAME_ORIGIN,faces), "flame origin above or outside the log pile")
        if articulated:
            key = node["name"]
            if name in MOVING_LIGHTS:
                light,owner = MOVING_LIGHTS[name]
                attached = any(names[p["material"]]==light for p in mesh["primitives"])
                require(attached==(key==owner), light+" must move with "+owner)
            if key=="body":
                torso = [(add(a,t),add(b,t),add(c,t)) for a,b,c in faces]
            else:
                validate_socket(key,t,local,faces,torso,require)
    # Count connected surfaces, independent of tessellation. Inset star
    # facets share the bulb material but belong to two-finish shells.
    if name=="decor_ceiling_garland":
        for _,light in LIGHTS:
            require(shells[light,]==9, "expected nine "+light+" lamps")
        require(shells["bulb_gold",SHIMMER]==4,"expected four gilt stars")
        require(shells[VELVET,SHIMMER]==16,"expected eight loops and eight tails")
    elif name=="decor_ledge_snow":
        require(shells["icicle_crystal",]==20,"expected twenty icicles")
    elif name=="decor_floor_snow_blanket":
        require(shells["snow_crystal",]==42,"expected 42 frost glints")
    accessory_budgets = {"prop_santa_hat": (900, 1400), "prop_mini_stocking": (700, 1100)}
    if name in accessory_budgets:
        budget = accessory_budgets[name]
    elif name in HEROES:
        limit = {"prop_glowing_tree":9500, "prop_xmas_tree":9500, "prop_fireplace":6500,
                 "prop_gingerbread_house":8500, "decor_ceiling_garland":3200,
                 "decor_ledge_snow":6500, "decor_floor_snow_blanket":5500}
        minimum = {"prop_fireplace":4500, "decor_ceiling_garland":2400}
        budget = (minimum.get(name,600),limit.get(name,8000))
    elif articulated:
        budget = (600,3000)
    else:
        budget = (600,2600) if name in DETAILED else (250,1000)
    require(budget[0]<=triangles<=budget[1], f"{triangles} triangles outside {budget}")
    lo,hi = bounds(points)
    dims = sub(hi,lo)
    if name=="prop_santa_hat":
        require(.210<=dims[0]<=.230 and .210<=dims[2]<=.230, "brim dimensions")
        seat = [p for p in points if p[1]==0]
        require(seat and all(abs(v)<1e-7 for v in add(*bounds(seat))), "off-centre brim")
    elif name=="prop_mini_stocking":
        require(.132<=dims[0]<=.148 and .074<=dims[2]<=.086, "stocking dimensions")
        require(O in points and all(abs(x)<=.015 and abs(z)<=.015
                                    for x,y,z in points if y>=-.002), "hanging loop apex")
        for prim in doc["meshes"][0]["primitives"]:
            if names[prim["material"]]!=SHIMMER:
                top = doc["accessors"][prim["attributes"]["POSITION"]]["max"][1]
                require(top<=(-.004 if names[prim["material"]] in (VELVET,ICING) else -.003),
                        "hanging loop clearance")
    if pivot=="ledge_top":
        require(abs(lo[0]+hi[0])<1e-7 and abs(lo[2]+hi[2])<1e-7,"off-centre ledge")
        require(-.145<=lo[1]<=-.135 and .085<=hi[1]<=.095,"ledge overhang")
        require(abs(lo[1]+.140)<1e-7 and abs(hi[1]-.090)<1e-7,"ledge height")
        require(min(y for x,y,z in points if z<.105)==0, "tabletop penetration")
    for axis in range(3):
        if (pivot=="bottom_center" and axis==1) or (pivot=="back_center" and axis==2):
            require(lo[axis]==0, "contact plane")
        elif pivot=="top_center" and axis==1:
            require(hi[axis]==0, "top anchor plane")
        elif pivot!="ledge_top":
            require(abs(lo[axis]+hi[axis])<1e-7, "off-centre pivot")
        if size and size[axis]:
            require(abs(dims[axis]-size[axis]*.001)<1e-6, "size")
    radius = max(math.hypot(*p) for p in points)
    if not size:
        require(abs(radius-.048)<1e-7, "orb radius")
    if role=="workbench":
        require(min(math.hypot(x,z) for x,y,z in points)>.195,"blocked ring")
    mats = doc["materials"]
    record = dict(file=name+".glb", role=role, pivot=pivot, min=lo, max=hi,
                  dimensions=[round(d,6) for d in dims], triangles=triangles,
                  vertices=len(points), bytes=len(raw), materials=[m["name"] for m in mats],
                  emissive={m["name"]:m["emissiveFactor"] for m in mats if "emissiveFactor" in m})
    if not size:
        record["radius"] = round(radius,6)
    if articulated:
        record["articulatedNodes"] = [node["name"] for node in children]
    if name=="prop_fireplace":
        record["dynamicFlameOrigin"] = list(FLAME_ORIGIN)
    return record


def main():
    OUT.mkdir(parents=True,exist_ok=True)
    records = {}
    for name,mesh,pivot,size,role in assets():
        path = OUT/(name+".glb")
        raw = encode(name,mesh,pivot,size)
        validate(raw,name,pivot,size,role)
        if not path.exists() or path.read_bytes()!=raw:
            path.write_bytes(raw)
        record = validate(path.read_bytes(),name,pivot,size,role)
        records[name] = record
        print(f"{name:27} {record['triangles']:4} tris {record['bytes']:7} bytes  {record['dimensions']}")
    check(len(records)==43 and {p.stem for p in OUT.glob("*.glb")}==set(records),"unexpected model set")
    total = sum(v["bytes"] for v in records.values())
    triangles = sum(v["triangles"] for v in records.values())
    manifest = dict(version=1, units="m", handedness="right", up="+Y", stageForward="-Z",
                    front="+Z", dimensionsOrder=["widthX","heightY","depthZ"],
                    count=len(records), triangles=triangles, glbBytes=total, models=records)
    path = OUT/"manifest.json"
    path.write_text(json.dumps(manifest,indent=2,allow_nan=False)+"\n",encoding="utf-8")
    check(json.loads(path.read_bytes())==manifest,"manifest readback")
    directory_bytes = sum(p.stat().st_size for p in OUT.rglob("*") if p.is_file())
    check(directory_bytes<=5_500_000,"asset size")
    print(f"Validated {len(records)} GLBs, {triangles:,} triangles, {total:,} GLB bytes, "
          f"{path.stat().st_size:,} manifest bytes, {directory_bytes:,} bytes total.")


if __name__ == "__main__":
    main()

