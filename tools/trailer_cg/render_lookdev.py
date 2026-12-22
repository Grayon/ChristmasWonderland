"""Run with blender --background --python tools/trailer_cg/render_lookdev.py -- --shots all."""
import argparse
import math
import struct
import sys
from pathlib import Path
from time import perf_counter

import bpy
from mathutils import Vector

HERE = Path(__file__).resolve().parent
OUTPUT = HERE / "renders" / "lookdev"
sys.dont_write_bytecode = True
sys.path.insert(0, str(HERE))
import studio_base as studio


def _set(t, wide=False):
    room = studio.build_nordic_room()
    fireplace = studio.load_glb("prop_fireplace", (.95, 3.15, 0.), -13., 1.12 if wide else 1.)
    fire = studio.attach_fireplace_fire(fireplace)
    studio.update_fireplace_fire(fire, t*24.)
    tree_pos = (-1.74, 2.39, 0.) if wide else (-1.45, 3.05, 0.)
    tree = studio.load_glb("prop_glowing_tree", tree_pos, 12.)
    if wide:
        room["snow"][0].location.xy = tree_pos[:2]
    studio.add_tree_fairy_lights(tree).update(t)
    studio._light("Winter skylight", (-2.2, 1.67, 2.46), "#7DADFF", 44., 2.1,
                  target=(-1.5, 3.1, 1.25))
    studio._light("Blue recess", (-1.66, 3.73, 1.37), "#448DFF", 58., .78,
                  target=(-1.55, 4.2, 1.47), height=2.45, shadow=False)
    studio._light("Hearth wall wash", (2.07, 3.74, 1.28), "#FF9334", 24., .78,
                  target=(2.05, 4.2, 1.29), height=1.86, shadow=False)
    studio._light("Winter spill", (-2.72, 1.42, 1.64), "#538DFF", 82., 1.55,
                  target=(-3.15, 2.15, 1.1), height=2.4, shadow=False)
    studio.create_snow_and_sparkles(395, ((-2., 2.), (1.18, 3.6), (.15, 2.62))).update(t)
    # Match the macro proofs with the lower-power wide-shot practicals.
    fire.light.data.exposure = -.524
    fire.bounce.data.exposure = -.754
    for _, _, light in fire.candles:
        light.data.exposure = -1.45
    scene = bpy.context.scene
    studio._move_to_collection(scene, "Apartment", scene.collection.objects)
    studio._light("Book light", (.1, .2, 2.54), "#FFE4C2", 16., 2.,
                  target=(.1, 1.35, .45), height=1.36)
    return room


def _dolly(distance):
    """Move the entire foreground rig together, preserving lens-to-subject distances."""
    for obj in bpy.context.scene.collection.objects:
        if obj.parent is None:
            obj.location.y -= distance


def _accent_motes(t):
    # Sparse, scale-appropriate pin lights close to the focal plane.
    sparks = studio.create_snow_and_sparkles(88, ((-.53, .53), (.79, 1.42), (.82, 1.41)))
    sparks.particles = [(o, loc, speed, r*.34, phase)
                        for o, loc, speed, r, phase in sparks.particles]
    sparks.update(t)


def _strip_reflections(power=1.):
    # The two curved white strokes on the crystals are real reflections.
    # Flag diffuse and volumetric spill so they don't wash out the glyphs.
    for position, watts in [((-.62, .77, 1.53), 28.), ((.63, .84, 1.31), 16.)]:
        strip = studio._light("Strip reflection", position, "#FFFAF0", power*watts,
                              .064, target=(0., .82, 1.11), height=.46, shadow=False)
        strip.data.diffuse_factor = 0.
        strip.data.volume_factor = 0.


def alchemy():
    _set(.63, wide=True)
    bench = studio.load_glb("workbench_holly_ring", (0., .91, .969), -5., .92)
    bench.rotation_euler.x = math.radians(12.)
    inlay = studio._emission("Fine gilt", "#FFBD4B", 3.6)
    studio._ring("Inner gold tracer", .206, .00076, inlay, bench, .002)
    studio._ring("Outer gold tracer", .274, .00055, inlay, bench, .002)
    left = Vector((-.119, .815, 1.115))
    right = Vector((.119, .832, 1.100))
    for side, center, name, tint, phase in [
            ("left", left, "snow", "#6CE8FF", .83), ("right", right, "flame", "#FF7B24", 2.27)]:
        sign = 1. if side == "left" else -1.
        orb = studio.create_alchemy_orb(name, tint, center, .06).animate(phase)
        orb.orbit.rotation_euler.y = sign*.34
        hand = studio.MRHandRig(side, 1.48)
        hand.pose_toward(center, (.66*sign, .44 if sign > 0 else .51, .71),
                         up_hint=(sign, -.14, .79 if sign > 0 else .51),
                         grip=.32 if sign > 0 else .30, spread=.16, preset="pinch_orb")
    studio.create_fusion_arc(left, right)
    studio._light("Icy softbox", (-.55, .60, 1.49), "#92D4FF", 7., .48,
                  target=left, height=.075)
    studio._light("Amber softbox", (.52, .70, 1.57), "#FFC582", 7., .45,
                  target=right, height=.09)
    studio._light("Catchlight", (0., .38, 1.54), "#E3F6FF", 5., .41,
                  target=(0., .8, 1.08), height=.068)
    _strip_reflections()
    _accent_motes(.63)
    cam = studio.setup_camera(28., 2.)
    studio.set_camera_look_at(cam, (0., .218, 1.093), (0., .84, 1.051), .604)
    _dolly(2.33)


def fox():
    _set(1.28)
    fox = studio.CreatureActor("arctic_fox", (-.018, .86, .953), yaw_deg=-64., scale=.57)
    fox.pose(.374, mode="HELD_WIGGLE", amp=.98, look_yaw=53., look_pitch=4.)
    fox.attach_santa_hat(1.25)
    grip = fox.get_grab_point_world()
    studio.enhance_creature_closeup(fox)
    hand = studio.MRHandRig("right", 1.49)
    hand.pose_toward(grip, (-.66, -.51, .48), up_hint=(-.76, .34, .90),
                     grip=.52, spread=.27, preset="cradle_pet")
    hand.grip_light.data.exposure = -1.4
    # A low, soft return from the fingertips warms the outside of the fur.
    studio._light("Pad bounce", grip+Vector((-.014, -.092, -.048)), "#FFB353",
                  .46, .065, shadow=False)
    studio._light("Fox | silk key", (-.54, .42, 1.50), "#FFE3C7", 11., .37,
                  target=grip, height=.38)
    studio._light("Fox | blue kicker", (-.32, 1.04, 1.34), "#63B7FF", 12., .26,
                  target=grip, height=.34)
    studio._light("Fox | edge", (.36, 1.05, 1.33), "#FF9A41", 13., .20,
                  target=grip, height=.46)
    _strip_reflections(.26)
    _accent_motes(1.28)
    cam = studio.setup_camera(35., 2.)
    eye = fox.head.matrix_world @ Vector((0., -.125, .091))
    studio.set_camera_look_at(cam, (0., .062, 1.135), (0., .83, 1.09))
    cam.data.dof.focus_distance = (eye-cam.location).dot(cam.rotation_euler.to_matrix() @ Vector((0, 0, -1)))
    _dolly(.42)


def render(out_dir, samples, shots):
    for key, build, filename in (
            ("alchemy", alchemy, "lookdev_two_hand_alchemy.png"),
            ("fox", fox, "lookdev_fox_direct_grab.png")):
        if shots not in ("all", key):
            continue
        scene = studio.reset_scene(samples=samples)
        build()
        studio.enable_rack_focus_split(scene)
        path = out_dir / filename
        scene.render.filepath = str(path)
        print(f"Rendering {filename} · {samples} samples · 1920×1080", flush=True)
        start = perf_counter()
        status = bpy.ops.render.render(write_still=True)
        elapsed = perf_counter()-start
        if 'FINISHED' not in status:
            raise RuntimeError(f"Render cancelled for {filename}")
        with path.open("rb") as fp:
            header = fp.read(24)
        if header[:8] != b"\x89PNG\r\n\x1a\n" or struct.unpack(">II", header[16:24]) != (1920, 1080):
            raise RuntimeError(f"Unexpected render format or dimensions for {path}")
        print(f"{filename} · render + PNG write {elapsed:.6f} s · {path.stat().st_size:,} bytes", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out-dir", type=Path, default=OUTPUT)
    parser.add_argument("--samples", type=int, default=24)
    parser.add_argument("--shots", choices=("all", "alchemy", "fox"), default="all")
    args = parser.parse_args(sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else [])
    out = args.out_dir.expanduser().resolve()
    if args.samples < 1:
        parser.error("--samples must be positive")
    out.mkdir(parents=True, exist_ok=True)
    render(out, args.samples, args.shots)


if __name__ == "__main__":
    main()
