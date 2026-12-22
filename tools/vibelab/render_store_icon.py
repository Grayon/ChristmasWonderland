"""Render a vibrant, commercial-grade 100% full-bleed square 1024x1024 3D store icon
for 圣诞魔法屋 (Christmas Magic Room).

Zero circular border, zero rounded-rectangle frame, zero white margin, zero text.
Uses real project GLB hero assets inside Blender 5.3.1 Metal EEVEE (AgX Punchy + Bloom + DOF).
"""
from __future__ import annotations

import math
import os
import random
import sys

import bpy
from mathutils import Vector

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
TRAILER_CG = os.path.join(ROOT, "tools", "trailer_cg")
if TRAILER_CG not in sys.path:
    sys.path.insert(0, TRAILER_CG)

import studio_base as sb

OUT_PNG = os.environ.get("ICON_OUT_PNG", "/tmp/christmas_magic_room_icon_1024.png")


def build_sky_and_aurora() -> None:
    # Procedural sapphire-to-teal glowing aurora sky directly on a wide backdrop plane
    # so bands stay silky, luminous, and guaranteed visible edge-to-edge in Blender 5.3 EEVEE!
    mat = bpy.data.materials.new("Icon_Aurora_Sky")
    nt = mat.node_tree
    nt.nodes.clear()

    out = nt.nodes.new("ShaderNodeOutputMaterial")
    emit = nt.nodes.new("ShaderNodeEmission")
    emit.inputs["Strength"].default_value = 1.45

    tc = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    nt.links.new(tc.outputs["UV"], sep.inputs["Vector"])

    # Base vertical midnight-sapphire -> deep ocean-blue gradient
    sky_ramp = nt.nodes.new("ShaderNodeValToRGB")
    e0 = sky_ramp.color_ramp.elements[0]
    e0.position, e0.color = 0.0, (0.015, 0.075, 0.21, 1.0)
    e1 = sky_ramp.color_ramp.elements[1]
    e1.position, e1.color = 0.45, (0.008, 0.042, 0.14, 1.0)
    e2 = sky_ramp.color_ramp.elements.new(0.88)
    e2.color = (0.004, 0.018, 0.068, 1.0)
    nt.links.new(sep.outputs["Y"], sky_ramp.inputs["Fac"])

    # Flowing Aurora curtain mask: wavy Y band modulated by vertical curtain streaks
    wave_math = nt.nodes.new("ShaderNodeTexWave")
    wave_math.wave_type = "BANDS"
    wave_math.bands_direction = "DIAGONAL"
    wave_math.inputs["Scale"].default_value = 1.65
    wave_math.inputs["Distortion"].default_value = 3.8
    wave_math.inputs["Detail"].default_value = 2.0
    nt.links.new(tc.outputs["UV"], wave_math.inputs["Vector"])

    # Restrict aurora mainly to upper 65% of frame (Y >= 0.34)
    y_mask = nt.nodes.new("ShaderNodeValToRGB")
    y_mask.color_ramp.elements[0].position, y_mask.color_ramp.elements[0].color = 0.30, (0, 0, 0, 1)
    ym1 = y_mask.color_ramp.elements.new(0.56)
    ym1.color = (0.95, 0.95, 0.95, 1)
    ym2 = y_mask.color_ramp.elements.new(0.76)
    ym2.color = (0.68, 0.68, 0.68, 1)
    y_mask.color_ramp.elements[1].position, y_mask.color_ramp.elements[1].color = 0.96, (0.12, 0.12, 0.12, 1)
    nt.links.new(sep.outputs["Y"], y_mask.inputs["Fac"])

    # Soft stretched curtain noise along X
    mapping = nt.nodes.new("ShaderNodeMapping")
    mapping.inputs["Scale"].default_value = (14.0, 1.8, 1.0)
    nt.links.new(tc.outputs["UV"], mapping.inputs["Vector"])
    curtain = nt.nodes.new("ShaderNodeTexNoise")
    curtain.inputs["Scale"].default_value = 1.8
    curtain.inputs["Detail"].default_value = 2.5
    nt.links.new(mapping.outputs["Vector"], curtain.inputs["Vector"])

    # Combine wave * y_mask * curtain
    w_ramp = nt.nodes.new("ShaderNodeValToRGB")
    w_ramp.color_ramp.elements[0].position, w_ramp.color_ramp.elements[0].color = 0.25, (0, 0, 0, 1)
    w_ramp.color_ramp.elements[1].position, w_ramp.color_ramp.elements[1].color = 0.85, (1, 1, 1, 1)
    nt.links.new(wave_math.outputs["Fac"], w_ramp.inputs["Fac"])

    mul1 = nt.nodes.new("ShaderNodeMath")
    mul1.operation = "MULTIPLY"
    nt.links.new(w_ramp.outputs["Color"], mul1.inputs[0])
    nt.links.new(y_mask.outputs["Color"], mul1.inputs[1])

    c_ramp = nt.nodes.new("ShaderNodeValToRGB")
    c_ramp.color_ramp.elements[0].position, c_ramp.color_ramp.elements[0].color = 0.28, (0.28, 0.28, 0.28, 1)
    c_ramp.color_ramp.elements[1].position, c_ramp.color_ramp.elements[1].color = 0.72, (1.0, 1.0, 1.0, 1)
    nt.links.new(curtain.outputs["Fac"], c_ramp.inputs["Fac"])

    mul2 = nt.nodes.new("ShaderNodeMath")
    mul2.operation = "MULTIPLY"
    nt.links.new(mul1.outputs["Value"], mul2.inputs[0])
    nt.links.new(c_ramp.outputs["Color"], mul2.inputs[1])

    # Aurora emerald -> turquoise -> soft arctic blue gradient
    au_ramp = nt.nodes.new("ShaderNodeValToRGB")
    au_ramp.color_ramp.elements[0].position, au_ramp.color_ramp.elements[0].color = 0.15, (0.04, 0.90, 0.62, 1.0)
    am = au_ramp.color_ramp.elements.new(0.55)
    am.color = (0.08, 0.76, 0.96, 1.0)
    au_ramp.color_ramp.elements[1].position, au_ramp.color_ramp.elements[1].color = 0.90, (0.28, 0.42, 0.98, 1.0)
    nt.links.new(sep.outputs["X"], au_ramp.inputs["Fac"])

    mix = nt.nodes.new("ShaderNodeMix")
    mix.data_type = "RGBA"
    mix.blend_type = "ADD"
    nt.links.new(mul2.outputs["Value"], mix.inputs["Factor"])
    nt.links.new(sky_ramp.outputs["Color"], mix.inputs[6])
    nt.links.new(au_ramp.outputs["Color"], mix.inputs[7])

    nt.links.new(mix.outputs[2], emit.inputs["Color"])
    nt.links.new(emit.outputs["Emission"], out.inputs["Surface"])

    bpy.ops.mesh.primitive_plane_add(size=1.0, location=(0.0, 3.8, 1.45), rotation=(math.pi * 0.5, 0.0, 0.0))
    wall = bpy.context.active_object
    wall.name = "Icon_Sky_Backdrop"
    # Scale backdrop wider so aurora curtains flow cleanly across entire square frame
    wall.scale = (11.5, 9.2, 1.0)
    wall.location = (0.0, 4.2, 1.6)
    wall.data.materials.append(mat)


def build_snow_mound() -> None:
    mat = bpy.data.materials.new("Icon_Snow_Ground")
    nt = mat.node_tree
    bsdf = nt.nodes.get("Principled BSDF")
    bsdf.inputs["Base Color"].default_value = (0.78, 0.89, 1.0, 1.0)
    bsdf.inputs["Roughness"].default_value = 0.30
    if "Specular IOR Level" in bsdf.inputs:
        bsdf.inputs["Specular IOR Level"].default_value = 0.72
    if "Coat Weight" in bsdf.inputs:
        bsdf.inputs["Coat Weight"].default_value = 0.60
        bsdf.inputs["Coat Roughness"].default_value = 0.18
    if "Subsurface Weight" in bsdf.inputs:
        bsdf.inputs["Subsurface Weight"].default_value = 0.45

    tc = nt.nodes.new("ShaderNodeTexCoord")
    noise = nt.nodes.new("ShaderNodeTexNoise")
    noise.inputs["Scale"].default_value = 46.0
    noise.inputs["Detail"].default_value = 5.0
    bump = nt.nodes.new("ShaderNodeBump")
    bump.inputs["Strength"].default_value = 0.16
    bump.inputs["Distance"].default_value = 0.012
    nt.links.new(tc.outputs["Object"], noise.inputs["Vector"])
    nt.links.new(noise.outputs["Fac"], bump.inputs["Height"])
    nt.links.new(bump.outputs["Normal"], bsdf.inputs["Normal"])

    bpy.ops.mesh.primitive_grid_add(x_subdivisions=56, y_subdivisions=42, size=10.0, location=(0.0, 0.5, 0.0))
    ground = bpy.context.active_object
    ground.name = "Icon_Snow_Mound"
    for v in ground.data.vertices:
        x, y = v.co.x, v.co.y
        hill = 0.24 * math.exp(-((x - 0.0) ** 2 / 3.2 + (y - 0.15) ** 2 / 1.9))
        horizon_roll = 0.46 * math.exp(-((y - 2.9) ** 2) / 1.8) + 0.14 * math.sin(x * 0.9 + 0.7) * max(0.0, min(1.0, (y - 0.8) / 2.2))
        v.co.z = hill + horizon_roll - 0.23
    ground.data.update()
    for p in ground.data.polygons:
        p.use_smooth = True
    ground.data.materials.append(mat)


def build_soft_bg_pines() -> None:
    dark_pine, _, _ = sb._pbr("Icon_Bg_Pine", (0.025, 0.11, 0.16, 1.0), rough=0.88)
    snow_cap, _, _ = sb._pbr("Icon_Bg_Pine_Snow", (0.58, 0.78, 0.96, 1.0), rough=0.52)
    positions = [
        (-2.55, 2.55, 0.12, 1.18),
        (-1.75, 2.85, 0.22, 1.02),
        (1.65, 2.80, 0.20, 0.96),
        (2.45, 2.50, 0.14, 1.24),
    ]
    for idx, (x, y, z, s) in enumerate(positions):
        for tier in range(3):
            bpy.ops.mesh.primitive_cone_add(
                vertices=16,
                radius1=(0.48 - tier * 0.11) * s,
                radius2=0.025,
                depth=(0.64 - tier * 0.08) * s,
                location=(x, y, z + (0.28 + tier * 0.34) * s),
            )
            c = bpy.context.active_object
            c.name = f"Bg_Pine_{idx}_{tier}"
            for p in c.data.polygons:
                p.use_smooth = True
            c.data.materials.append(dark_pine)
            bpy.ops.mesh.primitive_cone_add(
                vertices=16,
                radius1=(0.24 - tier * 0.05) * s,
                radius2=0.02,
                depth=(0.22 - tier * 0.02) * s,
                location=(x, y, z + (0.50 + tier * 0.34) * s),
            )
            cap = bpy.context.active_object
            cap.name = f"Bg_Pine_Cap_{idx}_{tier}"
            for p in cap.data.polygons:
                p.use_smooth = True
            cap.data.materials.append(snow_cap)


def build_starlight_and_bokeh() -> None:
    rng = random.Random(2026)
    gold_mat = sb._emission("Icon_Star_Gold", (1.0, 0.84, 0.36, 1.0), 10.5)
    snow_mat = sb._emission("Icon_Snow_Spark", (0.88, 0.96, 1.0, 1.0), 5.2)
    cyan_mat = sb._emission("Icon_Aqua_Bokeh", (0.28, 0.98, 0.88, 1.0), 6.2)

    for i in range(72):
        x = rng.uniform(-3.6, 3.6)
        y = rng.uniform(2.6, 3.55)
        z = rng.uniform(0.95, 3.85)
        r = rng.uniform(0.012, 0.028)
        bpy.ops.mesh.primitive_uv_sphere_add(segments=10, ring_count=8, radius=r, location=(x, y, z))
        s = bpy.context.active_object
        s.name = f"Star_{i}"
        s.data.materials.append(gold_mat if i % 3 == 0 else (cyan_mat if i % 5 == 0 else snow_mat))

    for i in range(26):
        x = rng.uniform(-1.35, 1.35)
        y = rng.uniform(-0.75, 1.25)
        z = rng.uniform(0.24, 1.92)
        if abs(x) < 0.50 and 0.15 < z < 1.35 and y < 0.25:
            continue
        r = rng.uniform(0.008, 0.019)
        bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=2, radius=r, location=(x, y, z))
        fl = bpy.context.active_object
        fl.name = f"Snowflake_{i}"
        fl.data.materials.append(gold_mat if i % 3 == 0 else snow_mat)


def boost_gift_and_fox_materials(root_obj, mode: str) -> None:
    """Lift crimson gift richness & plush Santa hat warmth under AgX Punchy."""
    for ob in [root_obj, *root_obj.children_recursive]:
        if ob.type != "MESH" or not ob.data:
            continue
        for slot in ob.material_slots:
            mat = slot.material
            if not mat or not mat.node_tree:
                continue
            nt = mat.node_tree
            bsdf = next((n for n in nt.nodes if n.type == "BSDF_PRINCIPLED"), None)
            if bsdf is None:
                continue
            if mode == "gift":
                # Rich glossy ruby crimson (works even if BSDF input is unlinked or linked to Vertex Color!)
                inp = bsdf.inputs["Base Color"]
                if inp.is_linked:
                    src = inp.links[0].from_socket
                    hsv = nt.nodes.new("ShaderNodeHueSaturation")
                    hsv.inputs["Saturation"].default_value = 1.65
                    hsv.inputs["Value"].default_value = 0.42
                    nt.links.new(src, hsv.inputs["Color"])
                    nt.links.new(hsv.outputs["Color"], inp)
                elif inp.default_value[0] > 0.45 and inp.default_value[2] < 0.45:
                    inp.default_value = (0.58, 0.03, 0.05, 1.0)
                bsdf.inputs["Roughness"].default_value = 0.22
                if "Coat Weight" in bsdf.inputs:
                    bsdf.inputs["Coat Weight"].default_value = 0.85
                    bsdf.inputs["Coat Roughness"].default_value = 0.10
            elif mode == "hat":
                inp = bsdf.inputs["Base Color"]
                if inp.is_linked:
                    src = inp.links[0].from_socket
                    hsv = nt.nodes.new("ShaderNodeHueSaturation")
                    hsv.inputs["Saturation"].default_value = 1.60
                    hsv.inputs["Value"].default_value = 0.44
                    nt.links.new(src, hsv.inputs["Color"])
                    nt.links.new(hsv.outputs["Color"], inp)
                elif inp.default_value[0] > 0.45 and inp.default_value[1] < 0.35:
                    inp.default_value = (0.62, 0.025, 0.04, 1.0)


def main() -> None:
    scene = sb.reset_scene(samples=64, width=1024, height=1024, exposure=0.12)
    scene.world.node_tree.nodes["Background"].inputs["Color"].default_value = (0.006, 0.022, 0.068, 1.0)
    scene.world.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.45

    build_sky_and_aurora()
    build_snow_mound()
    build_soft_bg_pines()
    build_starlight_and_bokeh()

    # Hero 1: Radiant Glowing Christmas Tree (centered nicely so it fills ~78% square!)
    tree = sb.load_glb("prop_glowing_tree", location=(-0.14, 0.20, 0.01), rot_z_deg=14.0, scale=0.96)
    sb.add_tree_fairy_lights(tree, count=155, seed=303)

    # Pure warm golden point light right inside the topper star (no boxy cone flares!)
    bpy.ops.object.light_add(type="POINT", location=(-0.14, -0.02, 1.72))
    lobj = bpy.context.active_object
    lobj.name = "Topper_Star_Light"
    lobj.data.energy = 110.0
    lobj.data.color = (1.0, 0.80, 0.30)
    lobj.data.shadow_soft_size = 0.18

    # Hero 2: Rich glossy crimson & gold Gift Boxes framing tree base
    g1 = sb.load_glb("prop_gift_box", location=(0.50, -0.18, 0.00), rot_z_deg=-24.0, scale=1.28)
    g2 = sb.load_glb("prop_gift_box", location=(-0.60, -0.14, 0.00), rot_z_deg=26.0, scale=0.96)
    for g in (g1, g2):
        boost_gift_and_fox_materials(g, "gift")

    # Hero 3: Adorable fluffy white Arctic Fox wearing rich red velvet Santa Hat, looking cheerfully toward viewer
    fox = sb.CreatureActor("arctic_fox", location=(0.24, -0.52, 0.00), yaw_deg=-10.0, scale=1.16)
    fox.attach_santa_hat()
    sb.enhance_creature_closeup(fox, fur=True, fur_density=1.15)
    boost_gift_and_fox_materials(fox.hat, "hat")
    fox.pose(0.18, mode="IDLE", amp=0.75, look_yaw=4.0, look_pitch=-6.0)

    # Subtle golden holly alchemy ring glistening around the foreground snow base
    ring = sb.load_glb("workbench_holly_ring", location=(-0.02, -0.14, 0.048), rot_z_deg=10.0, scale=1.52)
    ring.rotation_euler = (0.04, -0.02, math.radians(10.0))

    # Cinema lighting: vibrant warm key + cool aurora rim + delicate snow bounce
    sb._light("Key_Warm", (-1.85, -2.35, 2.65), (1.0, 0.88, 0.68), 260, 1.65)
    sb._light("Fill_Cool_Aurora", (2.45, -1.75, 2.15), (0.30, 0.86, 1.0), 135, 2.1)
    sb._light("Rim_Gold", (0.15, 2.05, 2.55), (1.0, 0.80, 0.44), 250, 1.4)
    sb._light("Snow_Bounce", (0.0, -1.35, 0.25), (0.68, 0.86, 1.0), 38, 1.9)
    sb._light("Fox_Catch", (0.62, -1.60, 0.86), (1.0, 0.94, 0.84), 52, 0.55)

    # Tighter hero framing (78% vertical span) with gentle DOF so bg pines stay dreamy while tree/fox sparkle sharply
    cam = sb.setup_camera(focal_mm=44.0, fstop=2.8)
    sb.set_camera_look_at(cam, pos=(0.10, -2.85, 0.92), target=(-0.02, 0.06, 0.78), dof_target_dist=2.68, fstop=2.8)

    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGB"
    scene.render.filepath = OUT_PNG
    bpy.ops.render.render(write_still=True)
    print(f"RENDERED V2 FULL-BLEED 3D SQUARE ICON: {OUT_PNG}")


if __name__ == "__main__":
    main()
