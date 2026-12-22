"""Christmas Genesis Lab • EEVEE stage, practical lights, puppets and effects.

Scene units are metres. +Z is up, the audience is at -Y. Animation is sampled
explicitly (seconds unless noted) so shots can be scrubbed in any order.
All scene handles, including materials, expire at reset_scene().
"""
import math
import random
import re
from math import cos, sin, pi, tau, radians
from pathlib import Path
from types import SimpleNamespace

import bmesh
import bpy
import numpy as np
from mathutils import Euler, Matrix, Quaternion, Vector

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets"
_MODELS = ASSETS / "models"
_TEXTURES = ASSETS / "textures"
_ZERO = (0., 0., 0.)
_Z = (0., 0., 1.)


def _rgb(value):
    """Decode display swatches once, before assigning linear sockets or lights."""
    if not isinstance(value, str):
        return tuple(value[:3])
    def linear(c):
        v = int(c, 16) / 255.
        return v / 12.92 if v <= .04045 else ((v + .055) / 1.055) ** 2.4
    s = value.lstrip("#")
    return tuple(linear(s[i:i+2]) for i in (0, 2, 4))


def _rgba(color):
    return (*_rgb(color), 1.)


def reset_scene(samples=24, width=1920, height=1080, exposure=0.15,
                bloom_threshold=0.85, bloom_strength=0.42, bloom_size=0.65):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.name = "Christmas Genesis Lab"
    scene.unit_settings.system = 'METRIC'
    r = scene.render
    r.engine = "BLENDER_EEVEE"  # Metal on macOS
    r.resolution_x, r.resolution_y, r.resolution_percentage = width, height, 100
    r.fps = 24
    r.image_settings.file_format = 'PNG'
    r.image_settings.color_mode = 'RGB'
    r.image_settings.color_depth = '8'
    r.image_settings.compression = 18
    r.film_transparent = False
    r.use_compositing = True
    scene.display_settings.display_device = "sRGB"
    scene.view_settings.view_transform = "AgX"
    for look in ("AgX - Punchy", "AgX - Medium High Contrast", "None"):
        try:
            scene.view_settings.look = look
            break
        except TypeError:
            continue
    scene.view_settings.exposure = exposure
    ee = scene.eevee
    ee.use_raytracing = True
    ee.taa_render_samples = samples
    ee.use_shadows = True
    ee.shadow_resolution_scale = 1.
    ee.shadow_pool_size = "1024"
    ee.use_fast_gi = True
    ee.volumetric_samples, ee.volumetric_tile_size = 32, "8"
    ee.volumetric_start, ee.volumetric_end = .2, 10.
    ee.use_volume_custom_range = True
    scene.world = bpy.data.worlds.new("Blue hour")
    scene.world.color = _rgb("#25354B")
    ng = bpy.data.node_groups.new("StudioComp", "CompositorNodeTree")
    ng.interface.new_socket(name="Image", in_out="OUTPUT", socket_type="NodeSocketColor")
    scene.compositing_node_group = ng
    rl = ng.nodes.new("CompositorNodeRLayers")
    gl = ng.nodes.new("CompositorNodeGlare")
    out = ng.nodes.new("NodeGroupOutput")
    rl.location, gl.location, out.location = (-360, 0), (-50, 0), (280, 0)
    for k, v in {"Type": "Bloom", "Quality": "High", "Threshold": bloom_threshold,
                 "Strength": bloom_strength, "Size": bloom_size, "Smoothness": .15,
                 "Saturation": 1.05}.items():
        gl.inputs[k].default_value = v
    ng.links.new(rl.outputs["Image"], gl.inputs["Image"])
    ng.links.new(gl.outputs["Image"], out.inputs["Image"])
    return scene


def _move_to_collection(scene, name, objects):
    group = bpy.data.collections.new(name)
    scene.collection.children.link(group)
    for obj in list(objects):
        group.objects.link(obj)
        scene.collection.objects.unlink(obj)


def enable_rack_focus_split(scene, bg_collection="Apartment", fg_collection="Hero",
                            bg_exposure=-1.34, saturation=1.13):
    """Split a reset_scene() setup once, after staging the shot.

    Put the room in a top-level background collection. If the foreground
    collection doesn't exist, gather all loose objects except cameras there.
    EEVEE can then keep the room's bokeh behind translucent hands. Both layers
    share the lens and are combined in scene linear before a single bloom.
    """
    groups = scene.collection.children
    if bg_collection == fg_collection or bg_collection not in groups:
        raise ValueError("Use a separate top-level background collection named " + bg_collection)
    if fg_collection not in groups:
        _move_to_collection(scene, fg_collection,
                            (o for o in scene.collection.objects if o.type != 'CAMERA'))
    scene.render.film_transparent = True
    room = scene.view_layers[0]
    room.name = "Room"
    room.layer_collection.children[fg_collection].exclude = True
    hero = scene.view_layers.new("Close-up")
    hero.layer_collection.children[bg_collection].exclude = True
    comp = scene.compositing_node_group
    bg = next(n for n in comp.nodes if n.type == 'R_LAYERS')
    bg.layer = room.name
    fg = comp.nodes.new("CompositorNodeRLayers")
    fg.layer = hero.name
    grade = comp.nodes.new("CompositorNodeExposure")
    grade.inputs["Exposure"].default_value = bg_exposure
    chroma = comp.nodes.new("CompositorNodeHueSat")
    chroma.inputs["Saturation"].default_value = saturation
    over = comp.nodes.new("CompositorNodeAlphaOver")
    glare = next(n for n in comp.nodes if n.type == 'GLARE')
    bg.location, fg.location = (-970, 220), (-730, -190)
    grade.location, over.location = (-730, 220), (-410, 0)
    comp.links.new(bg.outputs["Image"], grade.inputs["Image"])
    comp.links.new(grade.outputs["Image"], over.inputs["Background"])
    comp.links.new(fg.outputs["Image"], over.inputs["Foreground"])
    chroma.location = (-200, 0)
    glare.location = (25, 0)
    comp.links.new(over.outputs["Image"], chroma.inputs["Image"])
    comp.links.new(chroma.outputs["Image"], glare.inputs["Image"])
    return room, hero


def _object(name, data=None, loc=_ZERO, parent=None):
    ob = bpy.data.objects.new(name, data)
    bpy.context.scene.collection.objects.link(ob)
    ob.parent = parent
    ob.location = loc
    if data is None:
        ob.empty_display_size = .035
    return ob


def _mesh(name, verts, faces, mat=None, loc=_ZERO, parent=None, smooth=True):
    data = bpy.data.meshes.new(name)
    data.from_pydata(verts, [], faces)
    data.update()
    if smooth:
        data.shade_smooth()
    if mat:
        data.materials.append(mat)
    return _object(name, data, loc, parent)


def _box(name, loc, dims, mat, bevel=0., parent=None):
    x, y, z = (v * .5 for v in dims)
    verts = [(a, b, c) for c in (-z, z) for a, b in ((-x, -y), (x, -y), (x, y), (-x, y))]
    faces = [(3, 2, 1, 0), (4, 5, 6, 7)] + [
        (i, (i+1) % 4, 4+(i+1) % 4, i+4) for i in range(4)]
    ob = _mesh(name, verts, faces, mat, loc, parent, smooth=False)
    if bevel:
        mod = ob.modifiers.new("Soft machined edge", 'BEVEL')
        mod.width, mod.segments, mod.harden_normals = bevel, 4, True
        ob.modifiers.new("Planar normals", 'WEIGHTED_NORMAL')
    return ob


def _ball(name, loc, radius, mat, parent=None, segments=12):
    key = f"Sphere {mat.name} {segments}"
    mesh = bpy.data.meshes.get(key)
    if mesh is None:
        mesh = bpy.data.meshes.new(key)
        bm = bmesh.new()
        bmesh.ops.create_uvsphere(bm, u_segments=segments, v_segments=max(6, segments//2),
                                  radius=1.)
        bm.to_mesh(mesh)
        bm.free()
        mesh.shade_smooth()
        mesh.materials.append(mat)
    ob = _object(name, mesh, loc, parent)
    ob.scale = (radius,)*3 if isinstance(radius, (int, float)) else radius
    ob.visible_shadow = False
    return ob


def _path(name, points, width, mat, parent=None, closed=False):
    curve = bpy.data.curves.new(name, 'CURVE')
    curve.dimensions = '3D'
    curve.bevel_depth, curve.bevel_resolution = width, 3
    spline = curve.splines.new('POLY')
    spline.points.add(len(points)-1)
    for p, co in zip(spline.points, points):
        p.co = (*co, 1.)
    spline.use_cyclic_u = closed
    curve.materials.append(mat)
    ob = _object(name, curve, parent=parent)
    ob.visible_shadow = False
    return ob


def _ring(name, radius, tube, mat, parent, z=0., start=0., sweep=tau):
    count = max(10, round(144*sweep/tau))
    return _path(name, [(radius*cos(a), radius*sin(a), z)
                        for a in (start+sweep*i/count for i in range(count+(sweep < tau)))],
                 tube, mat, parent, sweep == tau)


def _light(name, pos, color, watts, size, parent=None, target=None, height=None,
           shadow=True, exposure=0.):
    light = bpy.data.lights.new(name, 'AREA' if target is not None else 'POINT')
    light.color, light.energy = _rgb(color), watts
    light.use_shadow = shadow
    light.exposure = exposure
    ob = _object(name, light, pos, parent)
    if target is None:
        light.shadow_soft_size = size
    else:
        light.shape = 'DISK' if height is None else 'RECTANGLE'
        light.size = size
        if height is not None:
            light.size_y = height
        ob.rotation_euler = (Vector(target)-Vector(pos)).to_track_quat('-Z', 'Y').to_euler()
    return ob


# A small socket vocabulary for procedural shaders. Values can be either
# constants or upstream sockets. No drivers or OSL are required.
def _plug(tree, socket, value):
    if isinstance(value, bpy.types.NodeSocket):
        tree.links.new(value, socket)
    else:
        socket.default_value = _rgba(value) if isinstance(value, str) else value


def _node(tree, kind, **values):
    n = tree.nodes.new("ShaderNode" + kind)
    for k, v in values.items():
        _plug(tree, n.inputs[k], v)
    return n


def _math(tree, op, *args):
    n = _node(tree, 'Math')
    n.operation = op
    for i, v in enumerate(args):
        _plug(tree, n.inputs[i], v)
    return n.outputs[0]


def _mul(t, a, b):
    return _math(t, 'MULTIPLY', a, b)


def _add(t, a, b):
    return _math(t, 'ADD', a, b)


def _mix(t, factor, a, b, mode='MIX'):
    n = _node(t, 'MixRGB', Fac=factor, Color1=a, Color2=b)
    n.blend_type = mode
    return n.outputs[0]


def _ramp(tree, factor, stops):
    n = _node(tree, 'ValToRGB', Fac=factor)
    ramp = n.color_ramp
    ramp.elements.remove(ramp.elements[1])
    for i, (position, color) in enumerate(stops):
        element = ramp.elements.new(position) if i else ramp.elements[0]
        element.position = position
        element.color = _rgba(color)
    return n.outputs[0]


def _material(name, blended=False):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    if blended:
        mat.surface_render_method = "BLENDED"
        mat.use_backface_culling = True
        mat.use_transparency_overlap = False
    tree = mat.node_tree
    tree.nodes.clear()
    out = _node(tree, 'OutputMaterial')
    return mat, tree, out


def _pbr(name, color, rough=.5, metal=0., coat=0., coat_rough=.1, blended=False):
    mat, t, out = _material(name, blended)
    bs = _node(t, 'BsdfPrincipled', **{"Base Color": color, "Roughness": rough,
               "Metallic": metal, "Coat Weight": coat, "Coat Roughness": coat_rough})
    t.links.new(bs.outputs[0], out.inputs['Surface'])
    return mat, t, bs


def _emission(name, color, strength):
    mat, t, out = _material(name)
    emit = _node(t, "Emission", Color=color, Strength=strength)
    t.links.new(emit.outputs[0], out.inputs['Surface'])
    return mat


def _transparent(t, out, shader, alpha):
    mix = _node(t, 'MixShader', Fac=alpha)
    t.links.new(_node(t, 'BsdfTransparent').outputs[0], mix.inputs[1])
    t.links.new(shader, mix.inputs[2])
    t.links.new(mix.outputs[0], out.inputs['Surface'])


def _noise(t, coords, scale, detail=3., distortion=0.):
    return _node(t, 'TexNoise', Vector=coords, Scale=scale, Detail=detail,
                 Distortion=distortion).outputs['Fac']


def _bump(t, bs, height, strength, distance):
    n = _node(t, 'Bump', Height=height, Strength=strength, Distance=distance)
    t.links.new(n.outputs[0], bs.inputs["Normal"])


def _oak():
    mat, t, bs = _pbr("Smoked oak | bookmatched herringbone", "#784D2C", .25, 0., .38, .10)
    xyz = _node(t, 'SeparateXYZ', Vector=_node(t, 'TexCoord').outputs['Object']).outputs
    x, y = xyz[0], xyz[1]
    # A five-cell domino lattice. (i-j) mod 10 alternates horizontal runs
    # with vertical ones. Swapping the grain axes at every elbow keeps all
    # joints, knots, end grain and varnish in the same board coordinate frame.
    inv = 1 / (.096 * math.sqrt(2))
    u = _mul(t, _add(t, x, y), inv)
    v = _mul(t, _math(t, 'SUBTRACT', y, x), inv)
    i, j = (_math(t, 'FLOOR', p) for p in (u, v))
    fu, fv = (_math(t, 'FRACT', p) for p in (u, v))
    diagonal = _math(t, 'SUBTRACT', i, j)
    k = _math(t, 'FLOORED_MODULO', diagonal, 10.)
    vertical = _math(t, 'GREATER_THAN', k, 4.5)
    def switch(a, b):
        return _add(t, a, _mul(t, vertical, _math(t, 'SUBTRACT', b, a)))
    along = switch(_add(t, k, fu), _add(t, _math(t, 'SUBTRACT', 9., k), fv))
    across = switch(fv, fu)
    board = _node(t, 'CombineXYZ', X=switch(j, i),
                  Y=_math(t, 'FLOOR', _mul(t, diagonal, .1)), Z=vertical).outputs[0]
    seed = _node(t, 'TexWhiteNoise', Vector=board).outputs[0]
    base = _ramp(t, seed, [(0., "#5B381E"), (.32, "#784D2C"), (.72, "#926139"), (1., "#6B4223")])
    grain_uv = _node(t, 'CombineXYZ', X=_mul(t, along, .55), Y=_mul(t, across, 7.),
                     Z=_mul(t, seed, 90.)).outputs[0]
    grain = _noise(t, grain_uv, 3., 5., .23)
    pores = _noise(t, grain_uv, 22., 2., .12)
    def edge(p, length):
        return _math(t, 'MINIMUM', p, _math(t, 'SUBTRACT', length, p))
    seam = _math(t, 'MINIMUM', edge(along, 5.), edge(across, 1.))
    bevel = _math(t, 'MINIMUM', _mul(t, seam, 65.), 1.)
    stain = _add(t, .52, _mul(t, grain, .97))
    shade = _mul(t, stain, _add(t, .28, _mul(t, .72, bevel)))
    _plug(t, bs.inputs['Base Color'], _mix(t, 1., base, shade, 'MULTIPLY'))
    _plug(t, bs.inputs['Roughness'], _add(t, .20, _mul(t, .12, _add(t, _mul(t, grain, .6), _mul(t, seed, .4)))))
    _bump(t, bs, _add(t, bevel, _mul(t, pores, .15)), .32, .0014)
    return mat


def _textile(name, color, roughness, fabric=False):
    mat, t, bs = _pbr(name, color, roughness)
    coords = _node(t, 'TexCoord').outputs['Object']
    height = _noise(t, coords, 260. if fabric else 125., 3.)
    if fabric:
        bs.inputs['Sheen Weight'].default_value = .48
        axes = _node(t, 'SeparateXYZ', Vector=coords).outputs
        loops = [_math(t, 'SINE', _mul(t, v, 1450.)) for v in (axes[0], axes[1])]
        height = _add(t, height, _mul(t, .35, _mul(t, *loops)))
    _bump(t, bs, height, .34 if fabric else .17, .0017 if fabric else .00065)
    return mat


def _walnut():
    mat, t, bs = _pbr("Oiled American walnut", "#472816", .44)
    n = _node(t, 'VectorMath')
    n.operation = 'MULTIPLY'
    t.links.new(_node(t, 'TexCoord').outputs['Object'], n.inputs[0])
    n.inputs[1].default_value = (4., 46., 82.)
    grain = _noise(t, n.outputs[0], 1., 4., .5)
    _plug(t, bs.inputs['Base Color'], _ramp(t, grain, [(.2, "#321B12"), (.7, "#794934"), (1., "#3B241C")]))
    _bump(t, bs, grain, .22, .001)
    return mat


def _enhance(mat, asset):
    if mat.get("studio_enhanced") or not mat.node_tree:
        return
    key = re.sub(r"\.\d+$", "", mat.name).lower()
    bright = (key.startswith(("bulb_", "star", "glow", "rune")) or
              key in {"coal_ember", "hearth_ember", "fire", "ice"} or
              (asset.startswith("elem_") and "gold" in key))
    for bs in mat.node_tree.nodes:
        if bs.type != 'BSDF_PRINCIPLED':
            continue
        s = bs.inputs
        # Leave Base Color (including COLOR_0) and all glTF links untouched.
        if bright:
            power = 5.5 if key.startswith(("bulb_", "star")) else 3.6
            s['Emission Strength'].default_value = 2.6 if key in {"fire", "ice"} else power
            if not s['Emission Color'].is_linked and max(s['Emission Color'].default_value[:3]) < .01:
                base = s['Base Color']
                if base.is_linked:
                    mat.node_tree.links.new(base.links[0].from_socket, s['Emission Color'])
                else:
                    s['Emission Color'].default_value = base.default_value
        else:
            s['Emission Strength'].default_value = .24 if "snow" in key else .17
        if key in {"plush_fur", "plush_velvet", "fox_snow", "fox_tail_ice"}:
            s['Sheen Weight'].default_value = .55
        if key == "velvet" and asset == "prop_arctic_fox":
            # In this GLB the dark 'velvet' primitives are the eyes and nose.
            s['Roughness'].default_value = .22
            s['Coat Weight'].default_value = .46
        if key in {"plush_fur", "candle_ivory", "snow_tip", "fox_snow"}:
            s['Subsurface Weight'].default_value = .14
            s['Subsurface Scale'].default_value = .004
        if key in {"gold_shimmer", "antique_bronze", "polished"}:
            s['Metallic'].default_value = .84
            s['Roughness'].default_value = .21 if key != "antique_bronze" else .33
            s['Coat Weight'].default_value = .28
    mat["studio_enhanced"] = True


def load_glb(name, location=(0, 0, 0), rot_z_deg=0.0, scale=1.0, parent=None, enhance_materials=True):
    stem = Path(name).stem
    path = _MODELS / (stem + ".glb")
    if not path.is_file():
        raise FileNotFoundError(path)
    existing = set(bpy.data.objects)
    if 'FINISHED' not in bpy.ops.import_scene.gltf(filepath=str(path), import_pack_images=False):
        raise RuntimeError(f"Failed to import {path}")
    imported = [o for o in bpy.data.objects if o not in existing]
    root = _object("glb_" + stem, loc=location, parent=parent)
    root.rotation_euler.z = radians(rot_z_deg)
    root.scale = (scale,)*3 if isinstance(scale, (float, int)) else scale
    for ob in imported:
        if ob.parent is None:
            ob.parent = root
        if enhance_materials and ob.type == 'MESH':
            for mat in ob.data.materials:
                if mat:
                    _enhance(mat, stem)
    return root


def _window(room):
    frame = _pbr("Graphite window reveal", "#212735", .31, .64)[0]
    for y in (.30, 1.29, 2.31, 3.30):
        _box("Window mullion", (-3.15, y, 1.41), (.084, .036, 2.62), frame, .006, room)
    for z in (.12, 2.70):
        _box("Window rail", (-3.15, 1.8, z), (.12, 3.06, .042), frame, .006, room)
    sky, t, out = _material("Winter dusk | sky gradient")
    uvw = _node(t, 'TexCoord').outputs['Generated']
    h = _node(t, 'SeparateXYZ', Vector=uvw).outputs['Z']
    color = _ramp(t, h, [(0., "#386DB5"), (1., "#1B427D")])
    t.links.new(_node(t, 'Emission', Color=color, Strength=2.6).outputs[0], out.inputs[0])
    _box("Blue hour", (-3.45, 1.8, 1.44), (.01, 4.6, 3.8), sky, parent=room)
    rng = random.Random(291)
    stars = _emission("Falling snow outside", "#BCE3FF", 4.6)
    for _ in range(72):
        _ball("Distant glint", (-3.40, rng.uniform(-.15, 3.65), rng.uniform(.05, 2.9)),
              rng.uniform(.002, .010), stars, room, 8)
    linen, t, bs = _pbr("Voile | pearl linen", "#EAE3D3", .76, blended=True)
    linen.use_backface_culling = False
    bs.inputs["Sheen Weight"].default_value = .45
    bs.inputs["Alpha"].default_value = .45
    _bump(t, bs, _noise(t, _node(t, 'TexCoord').outputs['Object'], 460.), .17, .001)
    panels = []
    for side in (-1, 1):
        verts, faces = [], []
        for row in range(17):
            f = row/16
            for col in range(121):
                u = col/120
                a = tau*(7.*u + .045*sin(5*u+4*f))
                x = -3.008 + (.055+.018*f)*cos(a) + .009*cos(2*a)
                y = 1.8 + side*(1.76-u*(.91+.18*f)+.085*sin(f*pi))
                z = 2.78-2.752*f+.009*f**6*cos(a)
                verts.append((x, y, z))
                if col and row:
                    i = len(verts)-1
                    faces.append((i-122, i-121, i, i-1))
        curtain = _mesh("Gathered linen", verts, faces, linen, parent=room)
        curtain.visible_shadow = False
        panels.append(curtain)
    return panels, _light("Blue hour | window", (-2.92, 1.7, 1.59), "#6FA8FF", 110, 2.5,
                          room, (0., 1., .87), 2.32)


def build_nordic_room(include_snow=True, include_garlands=True, include_volume=True):
    room = _object("Nordic apartment")
    handles = {"root": room}
    plaster = _textile("Limewash | warm greige", "#6C6054", .76)
    walnut = _walnut()
    bronze = _pbr("Recessed bronze", "#3F3026", .34, .61)[0]
    handles["floor"] = _box("Herringbone parquet", (0, .85, -.025), (6.4, 6.7, .05),
                            _oak(), parent=room)
    walls = [
        ((0, .85, 2.9), (6.5, 6.8, .1)), ((0, 4.25, 1.425), (6.5, .1, 2.85)),
        ((0, -2.55, 1.425), (6.5, .1, 2.85)), ((3.25, .85, 1.425), (.1, 6.7, 2.85)),
        ((-3.25, -1.10, 1.425), (.1, 2.8, 2.85)), ((-3.25, 3.75, 1.425), (.1, .9, 2.85)),
        ((-3.25, 1.8, .06), (.1, 3., .12)), ((-3.25, 1.8, 2.775), (.1, 3., .15))]
    handles["walls"] = [_box("Limewash", co, d, plaster, parent=room) for co, d in walls]
    for x, y, w, d in [(0., 4.18, 6.4, .04), (0., -2.48, 6.4, .04),
                       (3.18, .85, .04, 6.7), (-3.18, .85, .04, 6.7)]:
        _box("Shadow gap", (x, y, .101), (w, d, .012), bronze, parent=room)
        _box("Walnut skirting", (x, y, .063), (w, d, .070), walnut, .003, room)
    _box("Toe kick", (0., 4.166, .028), (6.38, .009, .009),
         _emission("Baseboard 2400K", "#FFAD57", 3.), parent=room)
    _light("Skirting wash", (0., 4.12, .062), "#FFA54C", 8., 6.1, room, (0., 4., 0.), .025)
    _box("Ceiling soffit", (0., 3.97, 2.79), (6.4, .46, .12), plaster, .009, room)
    _box("Cove lip", (0., 3.754, 2.721), (6.4, .028, .039), bronze, .003, room)
    _box("Concealed linear LED", (0., 3.795, 2.724), (6.36, .023, .01),
         _emission("Cove 2700K", "#FFB860", 5.5), parent=room)
    handles["cove"] = _light("Indirect cove wash", (0., 3.82, 2.69), "#FFB860",
                             85, 6.18, room, (0., 4.2, 2.32), .1)
    console = _object("Cantilever credenza", loc=(0, 3.65, .46), parent=room)
    handles["console"] = console
    _box("Solid walnut", _ZERO, (2.60, .43, .16), walnut, .017, console)
    for i in range(108):
        x = (i-53.5)*.0238
        _box("Tambour flute", (x, -.216, 0.), (.019, .018, .136), walnut, .006, console)
    _box("Console underglow", (0, -.159, -.085), (2.51, .022, .009),
         _emission("Cabinet 2600K", "#FFB860", 5.), parent=console)
    _light("Floating cabinet | pool", (0, -.157, -.093), "#FFAD57", 21., 2.48,
           console, (0., -.18, -.46), .1)
    tv = _object("75 inch frame", loc=(0, 3.92, 1.5), parent=room)
    handles["tv"] = tv
    _box("Anodized bezel", _ZERO, (1.80, .046, 1.02),
         _pbr("Black aluminium", "#191A1C", .35, .86)[0], .009, tv)
    _box("Smoked glass", (0, -.024, 0), (1.775, .004, .995),
         _pbr("Display glass", "#0B0E14", .06, 0., .6)[0], .0018, tv)
    amber = _emission("Ambilight", "#FF9C38", 7.)
    for side in (-1, 1):
        _box("Vertical halo", (side*.865, .05, 0.), (.014, .009, .955), amber, parent=tv)
        _box("Horizontal halo", (0., .05, side*.475), (1.73, .009, .014), amber, parent=tv)
    handles["ambilight"] = _light("Ambilight | wall graze", (0, .062, 0), "#FFA448", 55.,
                                  1.82, tv, (0, 1., 0), 1.03)
    handles["curtains"], handles["moon"] = _window(room)
    # Rounded plan outline with a small, separately bevelled bound edge.
    verts = []
    for i, (x, y) in enumerate(((1.45, .9), (-1.45, .9), (-1.45, -.9), (1.45, -.9))):
        for j in range(13):
            a = .5*pi*(i+j/12.)
            verts.append((x+.1*cos(a), y+.1*sin(a), 0.))
    rug = _mesh("Hand-bound wool", verts, [tuple(range(len(verts)))],
                _textile("Bouclé | oatmeal", "#D9C7AC", .88, True), (0., 1.55, .008), room, False)
    rug.modifiers.new("Pile", 'SOLIDIFY').thickness = .008
    edge = rug.modifiers.new("Welt", 'BEVEL')
    edge.width, edge.segments = .003, 3
    handles["rug"] = rug
    if include_snow:
        handles["snow"] = [
            load_glb("decor_floor_snow_blanket", (-1.55, 3.02, .001), -16, 1.08, room),
            load_glb("decor_floor_snow_blanket", (1.47, 3.19, .001), 9, .73, room),
            load_glb("decor_ledge_snow", (-.08, 3.55, .54), 0, 1.15, room)]
    if include_garlands:
        handles["garland"] = load_glb("decor_ceiling_garland", (0, 3.68, 2.58),
                                      scale=(1.34, 1., .77), parent=room)
        _light("Garland | gold spill", (0., 3.46, 2.59), "#FFCA78", 19., 5.35, room,
               (0., 3.81, 2.38), .09)
    if include_volume:
        fog, t, out = _material("Suspended dust")
        volume = _node(t, 'VolumePrincipled', Density=.0045, Anisotropy=.52, Color="#FFF0DE")
        t.links.new(volume.outputs[0], out.inputs['Volume'])
        box = _box("Atmosphere", (0., .85, 1.425), (6.4, 6.7, 2.85), fog, parent=room)
        box.display_type = 'WIRE'
        handles["volume"] = box
    return handles


class _TreeFairyLights:
    def __init__(self, tree_root, count, seed):
        rng = random.Random(seed)
        gold = _emission("Fairy lights | honey", "#FFBA51", 15.)
        pearl = _emission("Fairy lights | white", "#FFE5A4", 11.)
        self.bulbs = []
        for i in range(count):
            a = .37*i
            z = .33 + 1.51*i/count + rng.uniform(-.037, .037)
            r = .682-.334*(z-.33)+rng.uniform(-.018, .018)
            radius = rng.uniform(.0055, .014)
            bulb = _ball("Twinkle", (r*cos(a), r*sin(a), z), radius,
                         pearl if i % 4 == 0 else gold, tree_root, 8)
            self.bulbs.append((bulb, radius))
        # Start on the audience side regardless of the tree's dressing angle,
        # then travel with the tree, including any animated lift or scale.
        offset = tree_root.matrix_basis.to_quaternion().inverted() @ Vector((0., -.47, 1.1))
        self.light = _light("Tree lights", offset, "#FFB654", 12., .5, tree_root, shadow=False)
        self.update(0.)

    def update(self, t):
        for i, (bulb, radius) in enumerate(self.bulbs):
            bulb.scale = (radius*(1.+.16*sin(i+3.*t)),)*3
        return self


def add_tree_fairy_lights(tree_root, count=165, seed=221):
    """Dress prop_glowing_tree with practical bulbs. Sample update(t) in seconds."""
    return _TreeFairyLights(tree_root, count, seed)


# Offsets are already in Blender space. Each tongue has its own phase and rate.
_HEARTH = (
    (-.115, -.024, .000, -18, .26, .30, 19.5, 0),
    (-.035, -.052, .008,  -5, .34, .38, 21.5, 4),
    ( .042, -.046, .012,   8, .32, .35, 18.5, 8),
    ( .118, -.018, .004,  22, .24, .27, 20.5, 12),
    (-.042, -.062, .006, -10, .24, .29, 20.5, 2),
    ( .046, -.056, .004,  12, .22, .26, 22.0, 10))
_WICKS = ((-.398, .060, .968), (-.303, -.012, .880),
          (.302, -.0185, .890), (.393, .0405, .974))


def _card(name, parent, loc, images, strength, opacity=1., crossed=False):
    mat, t, out = _material(name, True)
    mat.use_backface_culling = False
    mat.use_transparency_overlap = True
    tex = _node(t, 'TexImage')
    tex.image, tex.extension = images[0], 'CLIP'
    shader = _node(t, 'Emission', Color=tex.outputs["Color"], Strength=strength)
    _transparent(t, out, shader.outputs[0], _mul(t, tex.outputs["Alpha"], opacity))
    verts, faces, uvs = [], [], []
    for angle in ([0., pi/2] if crossed else [0.]):
        for row in range(5):
            v = row/4
            for col in range(9):
                u = col/8
                x, y = u-.5, .24*(u-.5)**2 + .025*v*v
                verts.append((x*cos(angle)-y*sin(angle), y*cos(angle)+x*sin(angle), v))
                uvs.append((u, v))
                if col and row:
                    k = len(verts)-1
                    faces.append((k-10, k-9, k, k-1))
    card = _mesh(name, verts, faces, mat, loc, parent)
    layer = card.data.uv_layers.new(name="Flame UV")
    for loop in card.data.loops:
        layer.data[loop.index].uv = uvs[loop.vertex_index]
    card.visible_shadow = False
    return card, tex


def attach_fireplace_fire(fireplace_root):
    # Blender's image datablocks are the cache, invalidated by a factory reset.
    def images(seq, n):
        return [bpy.data.images.load(str(_TEXTURES / f"fire_{seq}_{i:02d}.png"),
                                     check_existing=True) for i in range(n)]
    root = _object("fire_root", loc=(0., -.04, .20), parent=fireplace_root)
    fire = SimpleNamespace(root=root, hearth=images("hearth", 16), candle=images("candle", 12),
                           smoke=images("smoke", 4), flames=[], wisps=[], candles=[], sparks=[])
    for i, spec in enumerate(_HEARTH):
        fire.flames.append(_card(f"Flame {i}", root, spec[:3], fire.hearth, 6.2 if i < 4 else 8.5))
    for i in range(2):
        fire.wisps.append(_card("Woodsmoke", root, _ZERO, fire.smoke, .7, .16))
    for i, tip in enumerate(_WICKS):
        flame, tex = _card("Wick flame", fireplace_root, tip, fire.candle, 7.5, crossed=True)
        light = _light("Candlelight", (tip[0], tip[1], tip[2]+.024), "#FFB652", 6., .03,
                       fireplace_root, shadow=False)
        fire.candles.append((flame, tex, light))
    fire.light = _light("Firebox", (0, -.10, .28), "#FF7A28", 140., .14, fireplace_root)
    fire.bounce = _light("Hearth bounce", (0, -.34, .20), "#FF681E", 38., .28, fireplace_root)
    spark = _emission("Hot embers", "#FF952A", 12.)
    for _ in range(18):
        fire.sparks.append(_ball("Rising ember", _ZERO, .002, spark, root, 8))
    update_fireplace_fire(fire, 0)
    return fire


def update_fireplace_fire(fire_handle, frame_idx, fps=24.0):
    f, t = fire_handle, frame_idx/fps
    wave = .52*sin(9.4*t) + .31*sin(17.3*t+.65) + .17*sin(27.8*t+1.9)
    f.light.data.energy = 140. + 30.*wave
    for i, ((card, tex), spec) in enumerate(zip(f.flames, _HEARTH)):
        x, y, z, yaw, w, h, speed, phase = spec
        a = t*(6.1+.46*i) + i*1.82
        tex.image = f.hearth[(int(t*speed)+phase) % 16]
        card.location = (x+.005*sin(a), y, z)
        card.rotation_euler = (.037*cos(.54*a), .087*sin(a), radians(yaw))
        card.scale = (w*(1.+.035*cos(a)), w, h*(1.+.09*sin(a)+.055*wave))
    for i, (card, tex) in enumerate(f.wisps):
        q = (t*.33+i*.5) % 1.
        card.location = ((i-.5)*.14+.026*sin(t*2+i), -.036, .098+.135*q)
        card.scale = (.24, .23, .32*sin(pi*q)**.6)
        tex.image = f.smoke[(int(t*5)+2*i) % 4]
    for i, (card, tex, _) in enumerate(f.candles):
        tex.image = f.candle[(int(t*20)+i*3) % 12]
        card.rotation_euler = (0., .08*sin(t*8.9+2*i), .37)
        card.scale = (.031, .031, .057+.006*cos(t*11.+i))
    for i, spark in enumerate(f.sparks):
        q = (i*.618+t*(.72+.24*cos(5*i))) % 1.
        r = .0021*sin(pi*q)**.48
        spark.location = (.174*sin(5.3*i)+.016*sin(9*q+i), -.08+.026*cos(i), q*(.32+.064*sin(i)))
        spark.scale = (r, r, r*(1.5+q))


def setup_camera(focal_mm=34.0, fstop=2.2):
    data = bpy.data.cameras.new("Studio prime")
    data.lens, data.sensor_width = focal_mm, 36.
    data.clip_start, data.clip_end = .012, 50.
    data.dof.use_dof = True
    data.dof.aperture_fstop = fstop
    data.dof.aperture_blades = 9
    cam = _object("Hero camera", data)
    bpy.context.scene.camera = cam
    return cam


def set_camera_look_at(cam, pos, target, dof_target_dist=None, fstop=None, roll_deg=0.0):
    cam.location = pos
    axis = Vector(target)-Vector(pos)
    cam.rotation_euler = (axis.to_track_quat('-Z', 'Y') @ Quaternion(_Z, radians(roll_deg))).to_euler()
    cam.data.dof.focus_distance = axis.length if dof_target_dist is None else dof_target_dist
    if fstop is not None:
        cam.data.dof.aperture_fstop = fstop
    return cam


_HATS = {
    "arctic_fox": ((0., -.018, .140), (-6, -12, 0), .68),
    "reindeer": ((0., -.015, .138), (-8, -8, 0), .72),
    "penguin": ((0., -.005, .185), (-5, -10, 0), .78),
    "snowman": ((0., 0., .190), (-4, -10, 0), .80),
    "christmas_elf": ((0., 0., .205), (-5, -8, 0), .82),
    "gingerbread_man": ((0., 0., .140), (-4, -8, 0), .68),
}


class CreatureActor:
    """Direct joint posing. Animations and look offsets use seconds and degrees.

    The outer root belongs to the shot. Motion below it never overwrites a
    director's path, a parent constraint, or a keyed scale.
    """
    def __init__(self, species, location=(0, 0, 0), yaw_deg=0.0, scale=1.0, parent=None):
        self.species = species.removeprefix("prop_").removesuffix(".glb")
        self.root = load_glb("prop_"+self.species, location, yaw_deg, scale, parent)
        self.pivot = self.root.children[0]
        self.joints, self.rest = {}, {}
        for ob in self.root.children_recursive:
            key = ob.name.split('.')[0]
            if key in {"body", "head", "tail"} or key.startswith(("leg_", "arm_", "foot_", "wing_")):
                ob.rotation_mode = 'XYZ'
                self.joints[key] = ob
                self.rest[key] = (ob.location.copy(), ob.rotation_euler.copy())
        self.pivot.rotation_mode = 'XYZ'
        self.rest_pivot = self.pivot.location.copy()
        self.head, self.body = self.joints["head"], self.joints["body"]
        # Use the authored torso mesh (including the asymmetric fox bib).
        # Mesh bounds are joint-local, so this also works under moving parents.
        self.torso = sum((Vector(p) for p in self.body.bound_box), Vector()) / 8.
        self.hat = None

    def attach_santa_hat(self, scale_mult=1.0):
        pos, angles, size = _HATS[self.species]
        if self.hat is None:
            self.hat = load_glb("prop_santa_hat", pos, parent=self.head)
        self.hat.rotation_euler = tuple(map(radians, angles))
        self.hat.scale = (size*scale_mult,)*3
        return self.hat

    def get_grab_point_world(self):
        bpy.context.view_layer.update()
        return self.body.matrix_world @ self.torso

    def pose(self, t, mode="TROT", amp=1.0, look_yaw=0.0, look_pitch=0.0, squash=1.0):
        # cadence (Hz), step, lift (m), head nod, tail swing and body roll (degrees)
        rhythms = {
            "IDLE": (.48, 1., .003, 3., 12., 1.2),
            "TROT": (1.88, 28., .016, 5., 19., 3.),
            "BOUND": (1.40, 36., .084, 9., 24., 3.),
            "HELD_WIGGLE": (2.14, 31., .009, 5., 26., 5.5),
            "THROWN_ARC": (1., 30., .0, 11., 22., 12.),
            "SQUASH_BOUNCE": (1.54, 15., .11, 8., 14., 4.),
            "CHEER": (1.78, 30., .045, 9., 28., 5.),
        }
        speed, step, lift, nod, wag, roll = rhythms[mode]
        a = t*tau*speed
        gait = sin(a)
        hop = .5-.5*cos(a*2 if mode == "TROT" else a)
        z, pitch = lift*hop, 0.
        if mode == "THROWN_ARC":
            p = max(0., min(t, 1.))
            z, pitch = .42*4*p*(1-p), 43.*(2*p-1)
        elif mode == "SQUASH_BOUNCE":
            squash *= 1. + amp*(.10*sin(a)-.21*(1.-hop)**6)
        elif mode == "HELD_WIGGLE":
            pitch = 6.*cos(a*.5)
        elif mode == "BOUND":
            pitch = -14.*sin(a)
        squash = max(.45, squash)
        self.pivot.location = self.rest_pivot + Vector((0., 0., amp*z))
        self.pivot.rotation_euler = (radians(amp*pitch), radians(amp*roll*sin(a+.5)), 0.)
        self.pivot.scale = (squash**-.5, squash**-.5, squash)
        for key, ob in self.joints.items():
            loc, rest = self.rest[key]
            ob.location = loc
            x = y = z = 0.
            side = 1 if key.endswith('l') else -1
            if key == "head":
                x = look_pitch + amp*nod*cos(a-.32)
                y = amp*(9. if mode == "HELD_WIGGLE" else 3.)*sin(.54*a+.5)
                z = look_yaw+amp*4.*sin(a*.5+.2)
            elif key == "tail":
                z = amp*wag*sin(a+.76)
                x = amp*8.*cos(1.5*a)
            elif key == "body":
                ob.location.z += .002*amp*sin(3.2*t)
            elif key.startswith(("arm_", "wing_")):
                y = side*amp*((-56.+step*gait) if mode == "CHEER" else step*.52*gait)
                x = -side*amp*step*cos(a)
            else:
                hind = key.startswith("leg_b")
                phase = (.9 if hind else 0.) if mode == "BOUND" else (pi if hind else 0.)
                swing = sin(a+phase) * (1 if mode == "BOUND" else side)
                if mode == "HELD_WIGGLE":
                    # Stagger the two kicks. Pure diagonal gait opposition
                    # makes the far pair coincide in three-quarter views.
                    swing = .75*sin(a+(.58 if hind else 0.)+side*1.2) + (.36 if hind else -.36)
                    y = -side*8.*amp
                x = amp*step*swing
                if key.startswith("foot_"):
                    ob.location.z += amp*.016*max(swing, 0.)
            ob.rotation_euler = tuple(r+radians(d) for r, d in zip(rest, (x, y, z)))
        return self


def enhance_creature_closeup(actor, fur=True, fur_density=1.0):
    """Smooth a posed or unposed actor once, after attaching any Santa hat.

    Fleece is sampled on the subdivided surfaces in joint space. Half density
    halves the strand count. Disabling fur keeps the silhouette and fox face.
    """
    parts = list(actor.joints.values())
    if actor.hat:
        parts.extend(ob for ob in actor.hat.children_recursive if ob.type == 'MESH')
    for ob in parts:
        mesh = ob.data
        bm = bmesh.new()
        bm.from_mesh(mesh)
        bmesh.ops.remove_doubles(bm, verts=list(bm.verts), dist=.00001)
        for e in bm.edges:
            e.smooth = True
        bm.to_mesh(mesh)
        bm.free()
        mesh.shade_smooth()
        sub = ob.modifiers.new("Plush silhouette", 'SUBSURF')
        sub.levels = sub.render_levels = 2
    if fur and fur_density > 0.:
        _add_fleece(actor, parts, fur_density)
    if actor.species == "arctic_fox":
        _fox_details(actor.head)
    return actor


def _undercoat(color):
    wool, _, bs = _pbr("Frosted undercoat", color, .87)
    bs.inputs["Sheen Weight"].default_value = .22
    bs.inputs["Specular IOR Level"].default_value = .14
    bs.inputs["Emission Color"].default_value = _rgba("#C8DFFF" if color == "#D2E0EB" else color)
    bs.inputs["Emission Strength"].default_value = .055
    return wool


def _add_fleece(actor, parts, density):
    rng = np.random.default_rng(2412)
    bpy.context.scene.render.hair_type = 'STRIP'
    # Only coat and trim slots get hair. Keep eyes, hooves and accessories bare.
    colors = {"fox_snow": "#D2E0EB", "plush_fur": "#D2E0EB", "penguin_white": "#D2E0EB",
              "fur_warm": "#D47A42", "fur_cream": "#FFE4B5"}
    wool = {}
    bpy.context.view_layer.update()
    depsgraph = bpy.context.evaluated_depsgraph_get()
    for ob in parts:
        model = ob.evaluated_get(depsgraph).data
        for slot, mat in enumerate(model.materials):
            color = colors.get(mat.name.split('.')[0]) if mat else None
            if color is None:
                continue
            if color not in wool:
                wool[color] = _undercoat(color)
            length = .0026 if ob == actor.head else .0044
            if ob == actor.joints.get("tail") or (actor.hat and ob.parent == actor.hat):
                length = .008
            _grow_fleece(ob, model, slot, wool[color], length, density, rng)


def _grow_fleece(ob, model, slot, wool, length, density, rng):
    model.calc_loop_triangles()
    triangles = np.array([tri.vertices[:] for tri in model.loop_triangles
                          if tri.material_index == slot], dtype=np.int32)
    if not len(triangles):
        return
    coords = np.empty((len(model.vertices), 3), np.float32)
    normals = np.empty_like(coords)
    model.vertices.foreach_get("co", coords.ravel())
    model.vertices.foreach_get("normal", normals.ravel())
    a, b, c = coords[triangles].transpose(1, 0, 2)
    areas = np.linalg.norm(np.cross(b-a, c-a), axis=1).astype(float)*.5
    total = areas.sum()
    count = int(total*320000*density)
    if not count:
        return
    indices = triangles[rng.choice(len(areas), count, p=areas/total)]
    u, v = rng.random((2, count))
    u = np.sqrt(u)
    weights = np.stack([1.-u, u*(1.-v), u*v], axis=1)
    roots = np.einsum("ij,ijk->ik", weights, coords[indices])
    n = np.einsum("ij,ijk->ik", weights, normals[indices])
    n /= np.maximum(np.linalg.norm(n, axis=1, keepdims=True), 1.e-6)
    # Sweep the coat toward the haunches and down the cheeks.
    flow = rng.normal(0., .26, roots.shape) + np.array([0., .48, -.52])
    flow -= n*(flow*n).sum(axis=1, keepdims=True)
    h = rng.uniform(.52, 1.34, (count, 1))*length
    base = roots-.00033*n
    bend = roots+h*(.54*n+.31*flow)
    tips = roots+h*(.82*n+flow)
    fibers = bpy.data.hair_curves.new("Brushed fleece")
    fibers.add_curves([3]*count)
    fibers.attributes.new("radius", 'FLOAT', 'POINT')
    fibers.position_data.foreach_set("vector", np.stack((base, bend, tips), axis=1).astype('f').ravel())
    widths = rng.uniform(.78, 1.16, (count, 1))*np.array([.000168, .000121, .000009])
    fibers.attributes["radius"].data.foreach_set("value", widths.astype('f').ravel())
    fibers.materials.append(wool)
    _object("Fleece | "+ob.name, fibers, parent=ob)


def _fox_details(head):
    # Clear, domed toy eyes over the original GLB eye sockets. Keep the
    # tiny studio catchlights readable even under a moving, tilted head.
    bead, _, surface = _pbr("Smoky quartz eyes", "#110E1B", .19, .18, .48)
    surface.inputs["Specular IOR Level"].default_value = .22
    catch = _emission("Eye glint", "#F4FBFF", 2.7)
    thread = _pbr("Embroidered mouth", "#382034", .72)[0]
    for side in (-1, 1):
        x = side*.0505
        _ball("Glass eye", (x, -.125, .091), (.0146, .0106, .0173), bead, head, 40)
        _ball("Catchlight", (x-.0042, -.1346, .097), .00275, catch, head, 16)
        _ball("Pin glint", (x+.004, -.1351, .089), .00128, catch, head, 12)
        points = []
        for i in range(17):
            u = i/16
            z = .051-.006*sin(u*pi)+.001*u
            # Follow the rounded muzzle rather than a line in the image plane.
            d = math.sqrt(1.-(.019*u/.046)**2-((z-.0585)/.0357)**2)
            points.append((side*.019*u, -.1175-.0405*d, z))
        smile = _path("Tiny smile", points, .00115, thread, head)
        smile.data.splines[0].points[-1].radius = .12


# The bind sculpt lives in millimetres. +Y runs along the metacarpals, +Z is
# the palm normal, +X the radial (thumb) side of a supinated right hand.
# Each digit gives CMC/MCP, second joint, distal joint, pad and four radii.
_DIGITS = {
    "thumb": (((21, 25, 5), (44, 49, 19), (55, 70, 30), (59, 89, 37)), (15., 12., 10., 9.1)),
    "index": (((29, 94, 2), (31, 131, 1), (32, 154, 2), (32, 171, 4)), (10.9, 9.3, 8., 7.5)),
    "middle": (((8, 98, 0), (8, 138, -1), (8, 161, 0), (8, 178, 2)), (11., 9.6, 8.2, 7.7)),
    "ring": (((-13, 94, 1), (-14, 132, 0), (-15, 154, 2), (-15, 170, 5)), (10.5, 9., 7.8, 7.2)),
    "pinky": (((-31, 85, 4), (-35, 115, 5), (-37, 133, 7), (-38, 147, 10)), (9.7, 8.1, 7., 6.6)),
}
_BIND = None


def _smoothstep(x):
    x = np.clip(x, 0., 1.)
    return x*x*(3.-2.*x)


def _surface_nets(field, origin, step):
    """Dual surface nets: one averaged zero crossing per cut cell, shared quads.

    Every face circles a sign-changing grid edge. This keeps the thumb web,
    pads, knuckles and forearm on a single closed surface with no overlapping
    pieces in the transparency pass.
    """
    inside = field < 0.
    keys = np.full(tuple(n-1 for n in field.shape), -1, dtype=np.int32)
    crossings = []
    for axis in range(3):
        a, b = (axis+1) % 3, (axis+2) % 3
        p = np.argwhere(np.diff(inside, axis=axis))
        q = p.copy()
        q[:, axis] += 1
        l, r = field[tuple(p.T)], field[tuple(q.T)]
        points = p.astype(np.float32)
        points[:, axis] += l/(l-r)
        cells = np.repeat(p[:, None, :], 4, axis=1)
        cells[:, (0, 3), a] -= 1
        cells[:, (0, 1), b] -= 1
        # Zero is outside, including exactly coplanar samples at the cuff.
        cells[l >= 0] = cells[l >= 0, ::-1]
        keys[tuple(cells.reshape(-1, 3).T)] = 0
        crossings.append((cells, points))
    active = keys == 0
    keys[active] = np.arange(active.sum())
    sums = np.zeros((active.sum(), 3), dtype=np.float64)
    counts = np.zeros(active.sum(), dtype=np.float64)
    faces = []
    for cells, points in crossings:
        indices = keys[tuple(cells.transpose(2, 0, 1))]
        faces.append(indices)
        np.add.at(sums, indices, points[:, None, :])
        np.add.at(counts, indices, 1.)
    return origin+step*sums/counts[:, None], np.concatenate(faces)


def _hand_sculpt():
    global _BIND
    if _BIND is not None:
        return _BIND
    step = 1.5
    origin = np.array((-54., -167., -44.))
    axes = [np.arange(lo, hi, step, dtype=np.float32)
            for lo, hi in zip(origin, (81., 193., 58.))]
    x, y, z = np.ix_(*axes)
    # Cross sections through the flexor cuff, carpal tunnel, metacarpal
    # plateau and knuckle arch. The concave bowl is shallower dorsally.
    stations = [-164, -160, -130, -70, -24, -5, 12, 35, 58, 75, 87, 93, 98, 103]
    def profile(values):
        return np.interp(y, stations, values).astype(np.float32)
    rx = profile([4, 42, 39, 34, 29, 28, 30, 35, 39, 41, 40, 35, 24, 2])
    rz = profile([4, 32, 30, 24, 19, 17, 16, 15, 13, 12, 11, 9, 5, 2])
    xc = profile([-5, -5, -5, -3, -1, 0, 0, 0, 0, 0, 0, 2, 5, 8])
    arch = _smoothstep((y-15.)/50.)
    mid = 3.8*arch*((x-3.)/39.)**2 - 2.*arch
    shape = (np.abs((x-xc)/rx)**2.45 + np.abs((z-mid)/rz)**2.45)**(1/2.45)
    field = np.maximum((shape-1.)*rz, np.maximum(-164.-y, y-103.))
    def union(sdf, softness):
        nonlocal field
        blend = np.maximum(softness-np.abs(field-sdf), 0.)
        field = np.minimum(field, sdf)-blend*blend/(4.*softness)
    def cushion(center, radii, softness, tilt=0.):
        a, b, c = center
        u = (x-a)*cos(tilt)-(y-b)*sin(tilt)
        v = (x-a)*sin(tilt)+(y-b)*cos(tilt)
        dist = np.sqrt((u/radii[0])**2+(v/radii[1])**2+((z-c)/radii[2])**2)
        union((dist-1.)*min(radii), softness)
    cushion((18, 39, 8), (19, 34, 14), 9., .42)    # thenar eminence
    cushion((-22, 47, 6), (14, 36, 11), 7., -.17)  # hypothenar
    cushion((30, 61, 10), (12, 27, 8), 7., -.23)
    for name, (chain, radii) in _DIGITS.items():
        for i, (p, q) in enumerate(zip(chain, chain[1:])):
            dx, dy, dz = np.subtract(q, p)
            u, v, w = x-p[0], y-p[1], z-p[2]
            f = np.clip((u*dx+v*dy+w*dz)/(dx*dx+dy*dy+dz*dz), 0., 1.)
            radius = radii[i]*(1.-f)+radii[i+1]*f-.25*np.sin(f*pi)**2
            dist = np.sqrt((u-f*dx)**2+(v-f*dy)**2+((w-f*dz)*1.045)**2)
            union(dist-radius, (9. if name == "thumb" else 5.) if i == 0 else .72)
        # Volar pad and subtle dorsal knuckle.
        a, b, c = chain[-1]
        r = radii[-1]
        cushion((a, b-3, c+2), (.87*r, r*1.22, r*.83), 1.65)
        a, b, c = chain[0]
        if name != "thumb":
            cushion((a, b-4, c-5), (9., 13., 7.), 4.)
    verts, faces = _surface_nets(field, origin, step)
    weights, attrs = _skin_weights(verts)
    _BIND = verts, faces, weights, attrs
    return _BIND


def _skin_weights(verts):
    """Blend along each phalanx, with a radial mask at the webbing."""
    x, y, z = verts.T
    weights = {}
    glow = np.zeros(len(x))
    accent = .50*np.exp(-((y+3.)/1.45)**2) + .16*np.exp(-((y+8.)/1.1)**2)
    for name, (chain, radii) in _DIGITS.items():
        pts = np.asarray(chain, dtype=float)
        bones = np.diff(pts, axis=0)
        lengths = np.linalg.norm(bones, axis=1)
        axis = bones/lengths[:, None]
        projection = np.sum((verts[:, None, :]-pts[:-1])*axis, axis=2)
        closest = pts[:-1] + axis*np.clip(projection, 0., lengths)[:, :, None]
        distances = np.linalg.norm(verts[:, None, :]-closest, axis=2)
        nearest = distances.argmin(axis=1)
        arc = np.r_[0., lengths.cumsum()[:-1]] + projection
        d = arc[np.arange(len(x)), nearest]
        radial = distances.min(axis=1)
        thumb = name == "thumb"
        influence = _smoothstep((d+13.)/28.) * _smoothstep((radii[0]+6.-radial)/6.)
        if thumb:
            influence *= _smoothstep((x+z-19.)/24.)
        q1 = _smoothstep((d-lengths[0]+8.)/16.)
        q2 = _smoothstep((d-lengths[0]-lengths[1]+6.)/12.)
        for k, w in enumerate((1.-q1, q1-q2, q2)):
            weights[f"{name}_{k+1}"] = influence*w
        if name in {"thumb", "index", "middle"}:
            pad = _smoothstep((d-lengths.sum()+24.)/21.)
            glow = np.maximum(glow, pad*influence*(.84+.16*_smoothstep((z-pts[-1, 2]+4.)/8.)))
        accent += influence*(.39*np.exp(-((d-lengths[0])/1.32)**2)
                             + .22*np.exp(-((d-lengths[:2].sum())/1.1)**2))
    finger_sum = sum(weights.values())
    for key in weights:
        weights[key] /= np.maximum(1., finger_sum)
    rest = np.maximum(0., 1.-finger_sum)
    forearm = rest*(1.-_smoothstep((y+15.)/31.))
    metacarpals = rest*_smoothstep((y-20.)/48.)*_smoothstep((-x-2.)/14.)
    little = _smoothstep((-x-16.)/14.)
    weights.update(forearm=forearm, palm=rest-forearm-metacarpals,
                   metacarpal_ring=metacarpals*(1.-little), metacarpal_pinky=metacarpals*little)
    fade = .5-.5*np.cos(pi*np.clip((y+156.)/154., 0., 1.))
    return weights, {"wrist_fade": fade, "tip_glow": glow, "joint_accent": np.clip(accent, 0., 1.)}


def _facing(t, power):
    # Layer Weight's Facing output is zero face-on and one at grazing angles.
    layer = _node(t, "LayerWeight", Blend=.5)
    return _math(t, 'POWER', layer.outputs["Facing"], power)


def _hand_glass(side):
    mat, t, out = _material(f"Ice pearl | {side}", True)
    def attribute(name):
        n = _node(t, "Attribute")
        n.attribute_name = name
        return n.outputs["Fac"]
    grip = _node(t, 'Value')
    grip.name = grip.label = "Grip"
    fade, tips, bands = (attribute(k) for k in ("wrist_fade", "tip_glow", "joint_accent"))
    rim = _facing(t, 1.62)
    pearl = _ramp(t, rim, [(0., "#67C6F9"), (.38, "#A8F0FF"), (.89, "#FFFFFF")])
    contact = _mul(t, tips, _math(t, 'POWER', grip.outputs[0], .62))
    edge = _add(t, _add(t, .63, _mul(t, rim, 1.77)), _mul(t, bands, 1.18))
    radiance = _add(t, edge, _mul(t, contact, 5.4))
    emission = _mix(t, _math(t, 'MINIMUM', _mul(t, contact, 3.8), 1.), pearl, "#FFD074")
    bs = _node(t, 'BsdfPrincipled', **{"Base Color": "#427590", "Metallic": .32,
               "Roughness": .14, "Specular IOR Level": .32,
               "Emission Color": emission, "Emission Strength": radiance})
    alpha = _add(t, .32, _add(t, _mul(t, rim, .56), _mul(t, contact, .55)))
    _transparent(t, out, bs.outputs[0], _mul(t, fade, _math(t, 'MINIMUM', alpha, .91)))
    return mat, grip


def _armature(side, parent, sign):
    data = bpy.data.armatures.new("Anatomy | " + side)
    rig = _object("Carpus | " + side, data, parent=parent)
    bpy.context.view_layer.objects.active = rig
    rig.select_set(True)
    bpy.ops.object.mode_set(mode='EDIT')
    def bone(name, start, end, parent_name=None):
        b = data.edit_bones.new(name)
        b.head, b.tail = [(sign*x*.001, y*.001, z*.001) for x, y, z in (start, end)]
        b.align_roll(Vector(_Z))
        if parent_name:
            b.parent = data.edit_bones[parent_name]
    try:
        bone("forearm", (0, -160, 0), _ZERO)
        bone("palm", _ZERO, (0, 94, 0), "forearm")
        # Two mobile metacarpals cup the ulnar edge, bringing the total to 19.
        for name in ("ring", "pinky"):
            bone("metacarpal_"+name, (-6, 12, 0), _DIGITS[name][0][0], "palm")
        for name, (pts, _) in _DIGITS.items():
            up = "metacarpal_"+name if name in ("ring", "pinky") else "palm"
            for i in range(3):
                key = f"{name}_{i+1}"
                bone(key, pts[i], pts[i+1], up)
                up = key
    finally:
        bpy.ops.object.mode_set(mode='OBJECT')
        rig.select_set(False)
    return rig


def _bind_hand(side, sign, rig, mat):
    verts, faces, weights, attrs = _hand_sculpt()
    mirrored = verts*np.array([sign, 1., 1.])*.001
    winding = faces if sign > 0 else faces[:, ::-1]
    skin = _mesh("Continuous skin | "+side, mirrored.tolist(), winding.tolist(), mat, parent=rig)
    skin.visible_shadow = False
    for name, values in attrs.items():
        attr = skin.data.attributes.new(name, 'FLOAT', 'POINT')
        attr.data.foreach_set('value', np.ascontiguousarray(values, dtype=np.float32))
    for name, values in weights.items():
        group = skin.vertex_groups.new(name=name)
        whole = np.flatnonzero(values >= .99999).tolist()
        if whole:
            group.add(whole, 1., 'REPLACE')
        for idx in np.flatnonzero((values > .00001) & (values < .99999)):
            group.add([int(idx)], float(values[idx]), 'REPLACE')
    soften = skin.modifiers.new("Relax surface net", 'SMOOTH')
    soften.factor, soften.iterations = .65, 3
    skinner = skin.modifiers.new("Dual quaternion skin", 'ARMATURE')
    skinner.object, skinner.use_deform_preserve_volume = rig, True
    sub = skin.modifiers.new("Porcelain finish", 'SUBSURF')
    sub.levels = sub.render_levels = 2
    return skin


class MRHandRig:
    """A continuous, mirrored, 19-bone hand. Rotations are in radians.

    +Y is the forearm direction, +Z faces out of the palm. finger_curls is
    either a mapping by digit or a thumb-to-pinky sequence of five 0..1 curls.
    Use pose_toward with an inward/upward palm normal for a cupping gesture.
    """
    # Flexion per unit grip and individual finger offsets for a knuckle cascade.
    _PRESETS = {
        "pinch_orb": ((.81, .86, .80, .79, .87), (.02, .02, .05, .12, .15)),
        "cradle_pet": ((.64, .62, .69, .79, .85), (.00, .04, .05, .08, .10)),
        "open_reach": ((.37, .32, .38, .42, .49), (.00, .00, .02, .04, .06)),
        "grab_wide": ((.76, .68, .73, .78, .81), (.00, .00, .01, .03, .05)),
        "point_tap": ((.85, .00, .78, .86, .91), (.19, .00, .38, .39, .40)),
    }

    def __init__(self, side="right", scale=1.0):
        if side not in ("right", "left") or scale <= 0:
            raise ValueError("Use left or right and a positive hand scale")
        self.side, self.sign = side, 1 if side == "right" else -1
        self.root = _object("MR hand | "+side)
        self.root.scale = (scale,)*3
        self.root.rotation_mode = 'QUATERNION'
        self.material, self.grip_value = _hand_glass(side)
        self.armature = _armature(side, self.root, self.sign)
        self.skin = _bind_hand(side, self.sign, self.armature, self.material)
        self.grip_light = _light("grip_light", _ZERO, "#FFD080", 6., .052, self.root,
                                 shadow=False, exposure=-3.5)
        self.grip_light.data.specular_factor = .08
        self._mirror = Matrix.Diagonal((self.sign, 1., 1.))
        self._rest = {b.name: b.matrix_local.to_3x3() for b in self.armature.data.bones}
        self.grip_center = Vector()

    def _rotate(self, name, x=0., y=0., z=0.):
        # Convert a palm-space delta to this bone's roll frame, reflecting
        # the *rotation* on the left hand without a negative object scale.
        basis = self._mirror @ self._rest[name]
        delta = Euler(tuple(map(radians, (x, y, z))), 'XYZ').to_matrix()
        self.armature.pose.bones[name].rotation_quaternion = (
            basis.transposed() @ delta @ basis).to_quaternion()

    def _grasp(self, preset):
        bpy.context.view_layer.update()
        bones = self.armature.evaluated_get(bpy.context.evaluated_depsgraph_get()).pose.bones
        def pad(digit):
            bone = bones[digit+"_3"]
            return bone.tail + bone.matrix.to_3x3() @ Vector((0., -.002, .005))
        if preset == "point_tap":
            tip = bones["index_3"]
            return tip.tail + tip.vector.normalized()*.0075
        if preset == "cradle_pet":
            # The bowl centre is halfway between the inside of the palm
            # and the curved finger pads, lifted by the pet's belly radius.
            palm = bones["palm"]
            floor = palm.head + .68*palm.vector + palm.matrix.to_3x3() @ Vector((0., 0., .013))
            fingers = (pad("middle")+pad("ring"))*.5
            return floor.lerp(fingers, .40) + palm.matrix.to_3x3() @ Vector((0., 0., .038))
        # The opposed thumb's pad faces across the gap, not along the
        # dorsal normal of its distal phalanx. Sample the two facing skins.
        thumb = bones["thumb_3"].tail
        pair = .5*(bones["index_3"].tail+bones["middle_3"].tail)
        axis = (pair-thumb).normalized()
        return (thumb+.0084*axis).lerp(pair-.0073*axis, .5)

    def pose(self, grip_loc, aim_rot=(0, 0, 0), grip=0.5, spread=0.25, wrist_roll=0.0,
             preset="pinch_orb", finger_curls=None):
        gain, bias = self._PRESETS[preset]
        grip = min(1., max(0., grip))
        spread = min(1., max(0., spread))
        curls = {key: a*grip+b for key, a, b in zip(_DIGITS, gain, bias)}
        if finger_curls is not None:
            custom = finger_curls if hasattr(finger_curls, "items") else dict(zip(_DIGITS, finger_curls))
            curls.update(custom)
        curls = {k: min(1., max(0., v)) for k, v in curls.items()}
        cup = .5*(curls["ring"]+curls["pinky"])
        self._rotate("metacarpal_ring", 4*cup, 4.*cup)
        self._rotate("metacarpal_pinky", 7*cup, 9.*cup)
        thumb = curls["thumb"]
        opposition = 10. if preset in ("pinch_orb", "grab_wide") else 0.
        self._rotate("thumb_1", 8.+32.*thumb+opposition, -9.-54.*thumb, -17.*spread)
        self._rotate("thumb_2", -10.*thumb, -36.*thumb, 18.*thumb)
        self._rotate("thumb_3", -19.*thumb, -25.*thumb, 15.*thumb)
        for digit, fan in zip(("index", "middle", "ring", "pinky"), (-14., -3., 7., 17.)):
            c = curls[digit]
            self._rotate(digit+"_1", 49.*c, .26*fan*c, fan*spread*(1.-.7*c))
            self._rotate(digit+"_2", 75.*c)
            self._rotate(digit+"_3", 46.*c)
        self.grip_value.outputs[0].default_value = grip
        self.grip_light.data.energy = 6. + 16.*grip
        orientation = aim_rot if isinstance(aim_rot, Quaternion) else Euler(aim_rot, 'XYZ').to_quaternion()
        self.root.rotation_quaternion = orientation @ Quaternion((0, 1, 0), wrist_roll)
        self.grip_center = self._grasp(preset)
        self.grip_light.location = self.grip_center
        self.root.location = Vector(grip_loc) - self.root.rotation_quaternion @ (
            self.grip_center*self.root.scale.x)
        bpy.context.view_layer.update()
        return self

    def pose_toward(self, grip_loc, approach_dir, up_hint=(0, 0, 1), grip=0.5, spread=0.25,
                    wrist_roll=0.0, preset="pinch_orb", finger_curls=None):
        forward = Vector(approach_dir).normalized()
        if forward.length_squared < .5:
            raise ValueError("approach_dir must be a non-zero vector")
        right = forward.cross(Vector(up_hint))
        if right.length_squared < 1e-8:
            right = forward.cross(Vector((0., 1., 0.) if abs(forward.y) < .9 else _Z))
        right.normalize()
        up = right.cross(forward)
        rotation = Matrix((right, forward, up)).transposed().to_quaternion()
        return self.pose(grip_loc, rotation, grip, spread, wrist_roll, preset, finger_curls=finger_curls)


def _crystal(color):
    mat, t, out = _material("Optical crystal | "+color, True)
    rim = _facing(t, 1.75)
    caustic = _ramp(t, rim, [(0., color), (.65, color), (.96, "#FFFDF4")])
    # Two fine highlight shoulders around a softer, coloured edge.
    shoulder = _math(t, 'POWER', rim, 3.4)
    glow = _add(t, .22, _add(t, _mul(t, rim, 2.4), _mul(t, shoulder, 5.)))
    bs = _node(t, 'BsdfPrincipled', **{"Base Color": color, "Roughness": .085,
               "Metallic": .38, "Coat Weight": .7, "Coat Roughness": .055,
               "Emission Color": caustic, "Emission Strength": glow})
    _transparent(t, out, bs.outputs[0], _add(t, .23, _mul(t, .76, rim)))
    return mat


def _stardust(parent, radius, color, count, seed):
    rng = random.Random(seed)
    gold = _emission("Champagne pin lights", "#FFE398", 7.5)
    tint = _emission("Prismatic dust", color, 5.)
    for i in range(count):
        a, d = i*tau/count, radius*rng.uniform(.97, 1.07)
        r = radius*rng.uniform(.005, .018)*(1.55 if i % 11 == 0 else 1.)
        _ball("Orbit spark", (cos(a)*d, sin(a)*d, rng.gauss(0., .028*radius)),
              r, tint if i % 3 == 0 else gold, parent, 8)


class _Orb:
    def __init__(self, element, color, location, radius, parent):
        self.root = _object("Crystal | "+element, loc=location, parent=parent)
        self.shell = _ball("Hand-blown shell", _ZERO, radius, _crystal(color), self.root, 96)
        self.core = _object("Suspended glyph", parent=self.root)
        self.element = load_glb("elem_"+element, parent=self.core)
        bpy.context.view_layer.update()
        inv = self.element.matrix_world.inverted()
        corners = [inv @ ob.matrix_world @ Vector(p) for ob in self.element.children_recursive
                   if ob.type == 'MESH' for p in ob.bound_box]
        lo, hi = (Vector(f(c[i] for c in corners) for i in range(3)) for f in (min, max))
        fit = 1.46*radius/max(hi-lo)
        self.element.scale = (fit,)*3
        self.element.location = -(lo+hi)*(.5*fit)
        self.light = _light("Alchemical radiance", _ZERO, color, 14., radius*.88, self.root,
                            shadow=False, exposure=-3.5)
        self.light.data.specular_factor = .14
        self.orbit = _object("Orbital plane", parent=self.root)
        _stardust(self.orbit, radius*1.095, color, 43, 291)
        filament = _emission("Orbital filament", color, 3.2)
        for a in (.12, pi+.12):
            _ring("Spun glass", radius*1.086, radius*.0033, filament, self.orbit, start=a, sweep=2.03)
        self.radius = radius
        self.animate(0.)

    def animate(self, t):
        self.core.rotation_euler = (.06*sin(2.*t), .085*cos(1.7*t), .19*sin(1.55*t))
        self.core.location.z = .037*self.radius*sin(3.*t)
        self.orbit.rotation_euler = (.32+.13*sin(t), .34*cos(1.4*t), .84*t)
        return self


def create_alchemy_orb(element_name, color_hex, location=(0, 0, 0), radius=0.068, parent=None):
    return _Orb(element_name, color_hex, location, radius, parent)


class _FusionArc:
    def __init__(self, left_pos, right_pos, parent, seed):
        self.root = _object("Conjunction", parent=parent)
        gold = _emission("Filament gold", "#FFB638", 8.)
        white = _emission("Spark core", "#FFE19A", 16.)
        self.strands = []
        for n in range(3):
            width = .00049 if n == 0 else .00026
            strand = _path("Magnetic arc", [_ZERO]*101, width, white if n == 0 else gold, self.root)
            for i, pt in enumerate(strand.data.splines[0].points):
                pt.radius = .12+.88*sin(pi*i/100)**.65
            self.strands.append((strand, width))

        # Keep the same dust grains anchored to the moving filaments on every sample.
        rng = random.Random(seed)
        self.dust = []
        for i in range(98):
            u = rng.random()
            offset = Vector((rng.gauss(0., .009), rng.gauss(0., .008), rng.gauss(0., .014)))
            radius = rng.uniform(.00024, .00136)
            grain = _ball("Solar dust", _ZERO, radius, gold if i % 3 else white, self.root, 8)
            self.dust.append((grain, u, offset, radius))

        self.flash = _object("Solar flash", parent=self.root)
        _ball("Seed", _ZERO, .0042, white, self.flash, 20)
        for a, length in ((0., .023), (pi*.5, .032), (.785, .011), (-.785, .011)):
            axis = Vector((cos(a), 0., sin(a)))
            ray = _path("Diffraction", [-length*axis, _ZERO, length*axis], .00166, white, self.flash)
            ray.data.splines[0].points[0].radius = ray.data.splines[0].points[2].radius = .001
        self.light = _light("Contact flash", _ZERO, "#FFC453", 1.5, .045, self.root, shadow=False)
        self.light.data.specular_factor = .06
        self.set_endpoints(left_pos, right_pos)

    def set_endpoints(self, left_pos, right_pos, t=0.0, intensity=1.0):
        """Sample moving orb centers in the parent's space, including exact contact."""
        left, right = Vector(left_pos), Vector(right_pos)
        self.root.location = (left+right)*.5
        self._span = right-left
        return self.update(t, intensity)

    def update(self, t, intensity=1.0):
        """Pulse in place at time t in seconds. Zero intensity extinguishes the effect."""
        power = max(0., intensity)*(1.+.12*sin(13.*t)+.06*sin(29.*t))
        size = math.sqrt(power)
        self.light.data.energy = 1.5*power
        self.flash.scale = (size,)*3
        # Collapse the helix as the orbs meet while leaving the central flash intact.
        span = self._span
        radius = min(.018, .09*span.length)
        rotation = Vector((1., 0., 0.)).rotation_difference(span) if radius else Quaternion()

        def point(u, strand):
            a = tau*(1.35*u+strand/3)+4.*t
            r = radius*sin(tau*u)
            ripple = sin(a)+sin(7.*a+9.*t)/9.
            return span*(.57*(u-.5)) + rotation @ Vector((0., r*cos(a), r*ripple))

        for n, (strand, width) in enumerate(self.strands):
            strand.data.bevel_depth = width*size
            for i, pt in enumerate(strand.data.splines[0].points):
                pt.co = (*point(i/100, n), 1.)
        for i, (grain, u, offset, base) in enumerate(self.dust):
            grain.location = point(u, i % 3) + offset
            grain.scale = (base*size,)*3
        return self


def create_fusion_arc(left_pos, right_pos, parent=None, seed=614):
    """Create a magnetic bridge with root and light handles. Use update(t, intensity)
    for a pulse or set_endpoints(left_pos, right_pos, t, intensity) during fusion.
    """
    return _FusionArc(left_pos, right_pos, parent, seed)


def _veil(parent, radius, color):
    mat, t, out = _material("Fading column", True)
    h = _node(t, 'SeparateXYZ', Vector=_node(t, 'TexCoord').outputs["Generated"]).outputs[2]
    a = _math(t, 'POWER', _math(t, 'SUBTRACT', 1., h), 3.)
    _transparent(t, out, _node(t, "Emission", Color=color, Strength=1.8).outputs[0], _mul(t, .19, a))
    n = 128
    verts = [(radius*cos(tau*i/n), radius*sin(tau*i/n), z) for z in (0., radius*.48) for i in range(n)]
    faces = [(i, (i+1) % n, n+(i+1) % n, n+i) for i in range(n)]
    ob = _mesh("Light veil", verts, faces, mat, parent=parent)
    ob.visible_shadow = False
    return ob


class _Halo:
    def __init__(self, radius, location, color, floor):
        self.root = _object("Placement" if floor else "Snap", loc=location)
        self.orbit = _object("Magnetic field", parent=self.root)
        self.floor = floor
        edge = _emission("Gilt inlay", color, 5.4)
        _ring("Contour", radius, radius*.0046, edge, self.root)
        if floor:
            _ring("Inner contour", radius*.94, radius*.0023, edge, self.root)
            for i in range(4):
                _ring("Compass bracket", radius*1.055, radius*.008, edge, self.orbit,
                      start=pi*.5*i-.21, sweep=.42)
            self.veil = _veil(self.root, radius, color)
        else:
            _stardust(self.orbit, radius*1.02, color, 48, 622)
        self.light = _light("Golden spill", (0., 0., radius*.23 if floor else 0.), color,
                            10., radius*.48, self.root, shadow=False)
        self.animate(0.)

    def animate(self, t):
        self.orbit.rotation_euler.z = (.17 if self.floor else 1.45)*t
        self.orbit.scale = (1.+.012*sin(t*4.),)*3
        self.light.data.energy = 9.5+2.5*sin(t*4.)
        return self


def create_floor_reticle(radius=0.68, location=(0, 0, 0.006), color_hex="#FFD36B"):
    return _Halo(radius, location, color_hex, True)


def create_snap_halo(radius=0.35, location=(0, 0, 0), color_hex="#FFE07A"):
    return _Halo(radius, location, color_hex, False)


def _snow_mesh(mat):
    # A small extruded sixfold crystal. Instances share a single mesh.
    verts, faces = [], []
    for i in range(6):
        a = i*pi/3
        for y, angle, length, w in ((0., 0., 1., .083), (.55, .8, .39, .063),
                                     (.55, -.8, .39, .063)):
            k = len(verts)
            for z in (-.046, .046):
                for u, v in ((-w, 0.), (w, 0.), (w, length), (-w, length)):
                    x0, y0 = u*cos(angle)-v*sin(angle), y+u*sin(angle)+v*cos(angle)
                    verts.append((x0*cos(a)-y0*sin(a), x0*sin(a)+y0*cos(a), z))
            faces += [(k+3, k+2, k+1, k), (k+4, k+5, k+6, k+7)]
            for j in range(4):
                faces.append((k+j, k+(j+1) % 4, k+4+(j+1) % 4, k+4+j))
    mesh = bpy.data.meshes.new("Six-point ice crystal")
    mesh.from_pydata(verts, [], faces)
    mesh.materials.append(mat)
    return mesh


class _Flurry:
    def __init__(self, count, bounds):
        self.root = _object("Winter motes")
        self.bounds = bounds
        self.particles = []
        ice = _emission("Moonlit flake", "#CAE9FF", 2.55)
        gold = _emission("Fairy dust", "#FFC05C", 7.)
        flake = _snow_mesh(ice)
        rng = random.Random(7802)
        for i in range(count):
            snow = i % 3 != 0
            if snow and i % 5 == 1:
                ob = _object("Snow crystal", flake, parent=self.root)
                r = rng.uniform(.005, .011)
            else:
                ob = _ball("Bokeh", _ZERO, 1., ice if snow else gold, self.root, 8)
                r = rng.uniform(.0014, .0052)
            ob.visible_shadow = False
            xyz = tuple(rng.uniform(*a) for a in bounds)
            speed = rng.uniform(.08, .23)*(-1. if snow else .42)
            self.particles.append((ob, xyz, speed, r, rng.random()*tau))
        self.update(0.)

    def update(self, t):
        (x0, x1), (y0, y1), (z0, z1) = self.bounds
        for ob, (x, y, z), speed, r, a in self.particles:
            phase = t*(.62+abs(speed))+a
            ob.location = (x0+(x-x0+.079*cos(phase)) % (x1-x0),
                           y0+(y-y0+.047*sin(phase)) % (y1-y0),
                           z0+(z-z0+t*speed) % (z1-z0))
            ob.rotation_euler = (1.16+.42*sin(phase), a+t*.19, phase)
            ob.scale = (r*(.82+.18*cos(3.*phase)),)*3
        return self


def create_snow_and_sparkles(count=140, bounds=((-2.6, 2.6), (-0.8, 3.6), (0.2, 2.65))):
    return _Flurry(count, bounds)
