"""Shot 1 — Hero Two-Hand 3D Alchemy & Room Awakening.

blender --background --python tools/trailer_cg/shot_1_alchemy.py -- --preview
"""
import argparse
from math import atan2, cos, degrees, pi, radians, sin, sqrt, tan, tau
from pathlib import Path
import struct
import sys
from time import perf_counter

import bpy
from mathutils import Vector

HERE = Path(__file__).resolve().parent
sys.dont_write_bytecode = True
sys.path.insert(0, str(HERE))
import studio_base as studio


OUTPUT = HERE / "renders" / "shot_1_alchemy"
FPS = 24.0
LAST_FRAME = 132
BENCH_BASE = Vector((0.0, 0.22, 0.96))
COLLISION = Vector((0.0, 0.160, 1.152))
SNOW_START = Vector((-0.152, 0.155, 1.050))
FLAME_START = Vector((0.152, 0.168, 1.045))


def mix(a, b, u):
    return a + (b - a) * u


def smootherstep(start, end, frame):
    u = min(1.0, max(0.0, (frame - start) / (end - start)))
    return u**3 * (10.0 + u * (6.0*u - 15.0))


def pulse(frame, start, peak, hold, end):
    return smootherstep(start, peak, frame) * (1.0 - smootherstep(hold, end, frame))


def hierarchy(root):
    # hide_render on an Empty alone does not hide its renderable children.
    return (root, *root.children_recursive)


def hide(objects, hidden):
    for obj in objects:
        if obj.hide_render != hidden:
            obj.hide_render = hidden


def room_lights(room):
    key = studio._light("Rug creatures key", (-.82, .42, 1.72), "#FFD8A8", 48., 1.4,
                        target=(0., 1.85, .35), height=1.1)
    key.data.specular_factor = .16
    room["cove"].data.specular_factor = .35
    lights = [
        room["moon"], room["cove"], room["ambilight"], key,
        studio._light("Hearth wall wash", (-2.07, 3.74, 1.28), "#FF9334", 34., .78,
                      target=(-2.05, 4.2, 1.29), height=1.86, shadow=False),
        studio._light("Wreath accent", (-1.56, 3.35, 2.28), "#FFD28A", 13., .65,
                      target=(-1.82, 4.16, 1.88)),
        studio._light("Tree warm wash", (1.95, 3.68, 1.32), "#FFB85C", 44., 1.12,
                      target=(1.92, 4.2, 1.44), height=2.15, shadow=False),
        studio._light("Winter skylight", (-2.2, 1.67, 2.46), "#7DADFF", 44., 2.1,
                      target=(-1.5, 3.1, 1.25)),
        studio._light("Winter spill", (-2.72, 1.42, 1.64), "#538DFF", 96., 1.55,
                      target=(-3.15, 2.15, 1.1), height=2.4, shadow=False),
        studio._light("Console candle glow", (.12, 3.44, .82), "#FFAE52", 11., .24,
                      shadow=False),
    ]
    return [(light.data, light.data.energy) for light in lights]


class FloorActor:
    """Two cubic spans with continuous velocity and acceleration at the midpoint."""

    def __init__(self, actor, start, middle, finish, yaw, phase):
        self.actor = actor
        self.start, middle, finish = Vector(start), Vector(middle), Vector(finish)
        self.yaw = yaw
        self.side = 1. if yaw > 0. else -1.
        self.phase = phase
        # Tangents are per half of the path. Ease from the idle yaw to 28° inward.
        delta = finish - self.start
        vy = .5*delta.y
        v0 = Vector((-vy*tan(radians(yaw)), vy))
        v1 = Vector((-vy*tan(radians(28.*self.side)), vy))
        vm = .75*delta - .25*(v0 + v1)
        self.spans = (self._span(self.start, middle, v0, vm),
                      self._span(middle, finish, vm, v1))

    @staticmethod
    def _span(start, end, v0, v1):
        delta = end - start
        # The derivative is a convex blend of these three quadratic Bézier controls.
        if max(v0.y, 3*delta.y - v0.y - v1.y, v1.y) >= -.15:
            raise ValueError("Trot must advance toward the camera throughout each span")
        return start, v0, 3*delta - 2*v0 - v1, v0 + v1 - 2*delta

    def update(self, f, t):
        actor = self.actor
        if f <= 72:
            actor.root.location = (*self.start, .016)
            actor.root.rotation_euler.z = radians(self.yaw)
            actor.pose(t + self.phase, mode="IDLE", amp=.78,
                       look_yaw=-.10*self.yaw + 3*sin(2.4*t + self.phase),
                       look_pitch=-16. - 5*smootherstep(36, 68, f))
            return

        u = 2.*mix((f-72)/60., smootherstep(72, 132, f), .62)
        span = 0 if u < 1. else 1
        start, v0, c2, c3 = self.spans[span]
        u -= span
        point = start + u*(v0 + u*(c2 + u*c3))
        vx, vy = v0 + u*(2*c2 + 3*u*c3)
        heading = degrees(atan2(vx, -vy))
        actor.root.location = (*point, .016)
        actor.root.rotation_euler.z = radians(heading)
        trot = smootherstep(72, 81, f)
        glance = -self.side*(5. + 9.*sin(tau*(f-72)/FPS + self.phase))
        actor.pose((f-72)/FPS + self.phase, mode="TROT", amp=.22 + .78*trot,
                   look_yaw=mix(-.1*self.yaw + 3*sin(2.4*t + self.phase), glance, trot),
                   look_pitch=mix(-21., -4., trot))


class Apartment:
    def __init__(self, scene):
        room = studio.build_nordic_room(include_snow=True, include_garlands=True,
                                        include_volume=True)
        for patch, location, yaw in (
                (room["snow"][0], (-1.68, 2.90, .001), -14.),
                (room["snow"][1], (1.82, 2.86, .001), 12.)):
            patch.location = location
            patch.rotation_euler.z = radians(yaw)
            patch.scale = (1.05,)*3

        fireplace = studio.load_glb("prop_fireplace", (-1.74, 3.22, 0.), rot_z_deg=18., scale=1.12)
        self.fire = studio.attach_fireplace_fire(fireplace)
        studio.load_glb("prop_wreath", (-1.82, 4.16, 1.88), rot_z_deg=0., scale=1.05)
        tree = studio.load_glb("prop_glowing_tree", (1.82, 2.84, 0.), rot_z_deg=-16., scale=1.04)
        self.fairy_lights = studio.add_tree_fairy_lights(tree, count=165, seed=221)
        for location, yaw, scale in (
                ((1.18, 2.48, .008), -22., 1.15), ((1.54, 2.24, .008), 18., .88),
                ((2.28, 2.38, .008), -35., .96), ((-1.12, 2.75, .008), 24., .92),
                ((1.02, 3.58, .542), -18., .86)):
            studio.load_glb("prop_gift_box", location, rot_z_deg=yaw, scale=scale)
        studio.load_glb("prop_cocoa", (-.56, 3.56, .625), rot_z_deg=18., scale=1.35)
        studio.load_glb("prop_candle", (-.22, 3.57, .620), rot_z_deg=-8., scale=1.28)
        studio.load_glb("prop_candle", (.54, 3.57, .616), rot_z_deg=14., scale=1.22)

        fox = studio.CreatureActor("arctic_fox", location=(-1.04, 2.38, .016), yaw_deg=34., scale=1.05)
        fox.attach_santa_hat(1.08)
        studio.enhance_creature_closeup(fox, fur=True, fur_density=.22)
        reindeer = studio.CreatureActor("reindeer", location=(1.06, 2.46, .016), yaw_deg=-34., scale=.92)
        reindeer.attach_santa_hat(1.05)
        studio.enhance_creature_closeup(reindeer, fur=True, fur_density=.22)
        self.fox = FloorActor(fox, (-1.04, 2.38), (-.70, 1.96), (-.42, 1.50), 34., 0.)
        self.reindeer = FloorActor(reindeer, (1.06, 2.46), (.72, 2.00), (.44, 1.54), -34., .16)
        self.keys = room_lights(room)
        self.burst = studio._light("Awakening burst light", (0., .35, 1.15), "#FFD278", 0., .38)
        self.room_snow = studio.create_snow_and_sparkles(
            count=200, bounds=((-2.55, 2.55), (-.85, 3.65), (.18, 2.65)))
        studio._move_to_collection(scene, "Apartment", scene.collection.objects)

    def update(self, f, t, awake):
        studio.update_fireplace_fire(self.fire, f, fps=24.0)
        self.fire.light.data.exposure = mix(-1.25, -.18, awake)
        self.fire.bounce.data.exposure = mix(-1.45, -.30, awake)
        for _, _, light in self.fire.candles:
            light.data.exposure = mix(-1.85, -.75, awake)
        self.fairy_lights.update(t)
        self.fairy_lights.light.data.exposure = mix(-1.20, .15, awake)
        for bulb, _ in self.fairy_lights.bulbs:
            bulb.scale *= .72 + .34*awake
        for light, watts in self.keys:
            light.energy = watts * mix(.42, 1., awake)
        self.burst.data.energy = 850. * pulse(f, 70, 72, 75, 94)
        self.room_snow.update(t)
        snow_scale = mix(.85, 1.38, awake)
        for obj, *_ in self.room_snow.particles:
            # Feather the near edge so drifting flakes never pop into the close-up.
            depth = smootherstep(.45, .65, obj.location.y)
            obj.scale *= snow_scale * mix(depth, 1., awake)
        self.fox.update(f, t)
        self.reindeer.update(f, t)


def orb_position(start, sign, f, t):
    lift = smootherstep(36, 68, f)
    bob = .004 * sin(3.5*t + sign) * (1. - lift)
    pos = start.lerp(Vector((-.088*sign, .160, 1.148)), lift)
    pos.z += bob
    if f >= 72:
        return COLLISION.copy()
    if f > 68:
        pos = pos.lerp(COLLISION, ((f-68)/4.)**3)
    return pos


def arc_intensity(f):
    return (.55*smootherstep(35, 46, f) + 1.30*smootherstep(47, 68, f)
            + .80*smootherstep(68, 71, f)) * (1. - smootherstep(72, 77, f))


class Bridge:
    def __init__(self):
        self.fusion_arc = studio.create_fusion_arc(SNOW_START, FLAME_START, seed=614)
        ice = studio._emission("Ice discharge", "#7AEFFF", 12.)
        self.filaments = []
        for _ in range(2):
            strand = studio._path("Ice filament", [(0., 0., 0.)]*81, .00025, ice,
                                  parent=self.fusion_arc.root)
            for i, pt in enumerate(strand.data.splines[0].points):
                pt.radius = .08 + .92*sin(pi*i/80.)**.6
            self.filaments.append(strand)
        self.objects = hierarchy(self.fusion_arc.root)

    def update(self, left, right, f, t):
        power = arc_intensity(f)
        self.fusion_arc.set_endpoints(left, right, t, intensity=power)
        hide(self.objects, power == 0.)
        span = right - left
        # Both strands live in the bridge's moving midpoint space. Contract
        # their envelopes with the gap so only the contact flash survives.
        gap = max(0., span.length - .12)
        bridge = span.normalized() * gap
        for n, strand in enumerate(self.filaments):
            strand.hide_render = power == 0. or gap == 0.
            if strand.hide_render:
                continue
            strand.data.bevel_depth = (.00028 - .00007*n)*sqrt(power)
            for i, pt in enumerate(strand.data.splines[0].points):
                u = i/80.
                a = tau*1.6*u + pi*n - 7.*t
                ripple = .18*sin(9.*a + 23.*t) + .09*sin(19.*a - 41.*t)
                r = min(.025, .29*gap)*sin(pi*u)
                offset = Vector((0., r*cos(a), r*(sin(a) + ripple)))
                pt.co = (*(bridge*(u-.5) + offset), 1.)


def feathered_emission(name, color, strength):
    mat, tree, out = studio._material(name, blended=True)
    facing = studio._node(tree, "LayerWeight", Blend=.5).outputs["Facing"]
    falloff = studio._math(tree, "POWER", studio._math(tree, "SUBTRACT", 1., facing), 2.2)
    opacity = studio._node(tree, "Value").outputs[0]
    emit = studio._node(tree, "Emission", Color=color, Strength=strength)
    studio._transparent(tree, out, emit.outputs[0], studio._mul(tree, falloff, opacity))
    return mat, opacity, emit


class Starburst:
    def __init__(self):
        core, self.core_alpha, self.core_emit = feathered_emission("White gold", "#FFF6D6", 38.)
        self.core = studio._ball("Fusion core", COLLISION, .05, core, segments=96)
        wave, self.wave_alpha, self.wave_emit = feathered_emission("Ion front", "#FFE294", 15.)
        self.wave = studio._ring("Shockwave", 1., .026, wave, None)
        self.wave.location = COLLISION
        self.wave.rotation_euler = (radians(47.), radians(-9.), radians(-12.))
        self.gold = Vector(studio._rgb("#FFE294"))
        self.cyan = Vector(studio._rgb("#8CEBFF"))

        self.spikes = studio._object("Eight-point diffraction", loc=COLLISION)
        rays, self.ray_alpha, _ = feathered_emission("Solar streaks", "#FFF1C4", 24.)
        for i in range(8):
            angle = i*pi/4.
            axis = Vector((cos(angle), .13*sin(3*angle), sin(angle))).normalized()
            length = (.40, .165, .265, .19)[i % 4]
            ray = studio._path("Diffraction spike", [axis*(u*length) for u in (0., .22, 1.)],
                               .006 if i % 2 == 0 else .0035, rays, parent=self.spikes)
            pts = ray.data.splines[0].points
            pts[1].radius, pts[2].radius = .39, .002
        self.rays = hierarchy(self.spikes)
        self.flash = studio._light("Hero flash", COLLISION, "#FFDE94", 0., .13, shadow=False)

    def update(self, f):
        flash = pulse(f, 70, 72, 75, 84)
        self.flash.data.energy = 59.*flash
        core = pulse(f, 70, 72, 74, 83)
        self.core.hide_render = core == 0.
        self.core_alpha.default_value = core
        self.core_emit.inputs["Strength"].default_value = 38.*core
        self.core.scale = (.018 + .125*smootherstep(70, 74, f) + .09*smootherstep(74, 83, f),)*3

        # A quick initial expansion followed by a longer cooling tail.
        age = min(1., max(0., (f-71)/17.))
        radius = mix(.05, 1.55, 1. - (1. - age)**2)
        self.wave.scale = (radius,)*3
        self.wave.data.bevel_depth = mix(.004, .022, age) / radius
        self.wave.hide_render = f < 71 or f >= 88
        self.wave_alpha.default_value = .83*pulse(f, 70, 72, 74, 88)
        tint = self.gold.lerp(self.cyan, smootherstep(71, 85, f))
        self.wave_emit.inputs["Color"].default_value = (*tint, 1.)
        rays = pulse(f, 70, 72, 75, 84)
        hide(self.rays, rays == 0.)
        self.spikes.scale = (.12 + .88*smootherstep(70, 74, f) + .28*smootherstep(74, 84, f),)*3
        self.ray_alpha.default_value = rays


def studio_lights():
    # Preserve the lookdev softbox and strip offsets as the bench moves closer.
    def at(x, y, z):
        return BENCH_BASE + Vector((x, y, z))

    lights = [
        studio._light("Book light", at(.1, -.71, 1.571), "#FFE4C2", 16., 2.,
                      target=at(.1, .44, -.519), height=1.36),
        studio._light("Icy softbox", at(-.55, -.31, .521), "#92D4FF", 7., .48,
                      target=at(-.119, -.095, .146), height=.075),
        studio._light("Amber softbox", at(.52, -.21, .601), "#FFC582", 7., .45,
                      target=at(.119, -.078, .131), height=.09),
        studio._light("Catchlight", at(0., -.53, .571), "#E3F6FF", 5., .41,
                      target=at(0., -.11, .111), height=.068),
    ]
    for position, watts in ((at(-.62, -.14, .561), 28.), (at(.63, -.07, .341), 16.)):
        strip = studio._light("Strip reflection", position, "#FFFAF0", watts, .064,
                              target=at(0., -.09, .141), height=.46, shadow=False)
        strip.data.diffuse_factor = 0.
        strip.data.volume_factor = 0.
        lights.append(strip)
    return [(light.data, light.data.energy) for light in lights]


class Grasp:
    """A crystal and its hand share one target until the last magnetic snap."""

    def __init__(self, orb, hand, sign, phase):
        self.orb = orb
        self.hand = hand
        self.sign = sign
        self.phase = phase
        self.orb_objects = hierarchy(orb.root)
        self.hand_objects = hierarchy(hand.root)
        self.orb_watts = orb.light.data.energy

    def update(self, pos, f, t):
        sign = self.sign
        shrink = smootherstep(72, 75, f)
        hide(self.orb_objects, f >= 76)
        self.orb.root.location = pos
        self.orb.root.scale = (mix(1., .025, shrink),)*3
        self.orb.animate(t + self.phase)
        self.orb.orbit.rotation_euler.y = sign*.34
        self.orb.light.data.energy = self.orb_watts * (1. - shrink)

        hide(self.hand_objects, f >= 106)
        if f >= 106:
            self.hand.grip_light.data.energy = 0.
            return
        arrive = smootherstep(1, 28, f)
        lift = smootherstep(36, 68, f)
        release = smootherstep(72, 84, f)
        leave = smootherstep(82, 106, f)
        target = Vector((-.34*sign, .04, .85)).lerp(pos, arrive)
        # Keep the pads on opposite sides of the core as the crystals fly free.
        if f > 68:
            target.x = -sign*mix(.088, .074, smootherstep(68, 72, f))
        target = target.lerp(Vector((-.26*sign, .11, 1.125)), release)
        target.z += .036*sin(pi*release)
        target = target.lerp(Vector((-.42*sign, -.02, .45)), leave)

        inward = lift*(1. - release)
        approach = (sign*(.66 + .10*(1. - arrive) + .055*inward - .31*release),
                    (.44 if sign > 0 else .51) + .09*release,
                    .71 - .17*(1. - arrive) - .034*inward + .15*release)
        up_hint = (sign, -.14, .79 if sign > 0 else .51)
        grip = .34*smootherstep(8, 28, f) + .04*smootherstep(28, 36, f)
        grip += .018*pulse(f, 37, 61, 68, 72)
        grip = mix(grip, .06, release)
        spread = mix(.50, .16, arrive) - .01*inward*(1. - smootherstep(68, 72, f))
        preset = "pinch_orb" if f < 72 else "open_reach"
        curls = None
        if 72 <= f < 84:
            # The same grip drives different joint angles in the two presets.
            # Blend their individual curls to avoid a one-frame uncurl.
            pinch_gain, pinch_bias = self.hand._PRESETS["pinch_orb"]
            open_gain, open_bias = self.hand._PRESETS["open_reach"]
            curls = [mix(a*grip + b, c*grip + d, release)
                     for a, b, c, d in zip(pinch_gain, pinch_bias, open_gain, open_bias)]
        self.hand.pose_toward(target, approach, up_hint=up_hint, grip=grip,
                              spread=mix(spread, .65, release), preset=preset, finger_curls=curls)
        self.hand.grip_light.data.energy *= smootherstep(12, 28, f)*(1. - release)


class Hero:
    def __init__(self):
        bench = studio.load_glb("workbench_holly_ring", BENCH_BASE, rot_z_deg=-5., scale=.92)
        bench.rotation_euler.x = radians(12.)
        inlay = studio._emission("Fine gilt", "#FFBD4B", 3.6)
        studio._ring("Inner gold tracer", .206, .00076, inlay, bench, .002)
        studio._ring("Outer gold tracer", .274, .00055, inlay, bench, .002)
        self.bench = bench
        self.bench_objects = hierarchy(bench)

        snow_orb = studio.create_alchemy_orb("snow", "#6CE8FF", SNOW_START, radius=.060)
        flame_orb = studio.create_alchemy_orb("flame", "#FF7B24", FLAME_START, radius=.060)
        left_hand = studio.MRHandRig("left", 1.48)
        right_hand = studio.MRHandRig("right", 1.48)
        self.left = Grasp(snow_orb, left_hand, 1., .83)
        self.right = Grasp(flame_orb, right_hand, -1., 2.27)
        self.bridge = Bridge()
        self.starburst = Starburst()
        self.lights = studio_lights()
        self.fg_motes = studio.create_snow_and_sparkles(
            54, ((-.65, .65), (-.15, .65), (.75, 1.45)))
        self.motes = hierarchy(self.fg_motes.root)

    def update(self, f, t, left, right):
        drop = smootherstep(78, 104, f)
        self.bench.location.z = mix(BENCH_BASE.z + .004*sin(2.3*t), .30, drop)
        self.bench.rotation_euler.z = radians(-5. + 4.*sin(1.35*t))
        self.bench.scale = (mix(.92, .69, drop),)*3
        hide(self.bench_objects, f > 104)
        self.left.update(left, f, t)
        self.right.update(right, f, t)
        self.bridge.update(left, right, f, t)
        self.starburst.update(f)
        for light, watts in self.lights:
            light.energy = watts*(1. - smootherstep(95, 106, f))
        self.fg_motes.update(t)
        mote_scale = .34*(1. - smootherstep(82, 100, f))
        hide(self.motes, f >= 100)
        for obj, *_ in self.fg_motes.particles:
            obj.scale *= mote_scale


def update_camera(cam, f, midpoint):
    glide = smootherstep(1, 36, f)
    follow = smootherstep(36, 74, f)
    recoil = smootherstep(72, 75, f)
    crane = smootherstep(75, 120, f)
    drift = smootherstep(120, LAST_FRAME, f)

    pos = Vector((-.08, -.74, 1.22)).lerp(Vector((0., -.60, 1.135)), glide)
    pos = pos.lerp(Vector((0., -.59, 1.155)), follow)
    pos = pos.lerp(Vector((0., -.63, 1.16)), recoil)
    pos.z += .004*pulse(f, 72, 73, 73, 75)
    pos = pos.lerp(Vector((0., -1.94, 1.47)), crane)
    pos = pos.lerp(Vector((.04, -2.02, 1.50)), drift)
    target = Vector((0., .18, 1.045)).lerp(Vector((0., .17, 1.078)), follow)
    target.z += .002*recoil
    target = target.lerp(Vector((0., 2.55, 1.12)), crane)

    # Leave space for the tilted near rim below the optical axis at full lift.
    cam.data.shift_y = -(.022*glide + .035*follow)*(1. - crane)
    cam.data.lens = mix(38., 30., crane)
    # Depth is measured along the optical axis, including the opening sidestep.
    depth = (midpoint - pos).dot((target - pos).normalized())
    focus = mix(depth, 4.30, smootherstep(75, 117, f))
    studio.set_camera_look_at(cam, pos, target, dof_target_dist=focus, fstop=mix(2.2, 3.6, crane))


class Shot:
    def __init__(self, args):
        scene = studio.reset_scene(samples=args.samples, width=1920, height=1080,
                                   exposure=0.15, bloom_threshold=0.82,
                                   bloom_strength=0.46, bloom_size=0.65)
        self.scene = scene
        scene.frame_start, scene.frame_end = 1, LAST_FRAME
        scene.render.fps = int(FPS)
        scene.eevee.use_raytracing = True
        scene.eevee.taa_render_samples = args.samples
        self.apartment = Apartment(scene)
        self.hero = Hero()
        self.cam = studio.setup_camera(focal_mm=38.0, fstop=2.2)
        # A fixed, slightly wider gate gives the hands and the rug some margin.
        self.cam.data.sensor_width = 39.5
        _, self.hero_layer = studio.enable_rack_focus_split(
            scene, bg_collection="Apartment", fg_collection="Hero", bg_exposure=-1.10,
            saturation=1.13)
        nodes = scene.compositing_node_group.nodes
        self.grade = next(n for n in nodes if n.bl_idname == "CompositorNodeExposure")
        self.glare = next(n for n in nodes if n.bl_idname == "CompositorNodeGlare")

    def sample(self, f):
        self.scene.frame_set(f)
        t = (f-1)/FPS
        awake = smootherstep(70, 84, f)
        self.grade.inputs["Exposure"].default_value = mix(-1.10, -.28, awake)
        self.glare.inputs["Strength"].default_value = mix(.46, .78, pulse(f, 70, 72, 75, 84))
        self.apartment.update(f, t, awake)
        left = orb_position(SNOW_START, 1., f, t)
        right = orb_position(FLAME_START, -1., f, t)
        # MRHandRig samples evaluated finger bones. The Room layer excludes them.
        with bpy.context.temp_override(view_layer=self.hero_layer):
            self.hero.update(f, t, left, right)
        update_camera(self.cam, f, (left + right)*.5)


def validate_png(path):
    with path.open("rb") as fp:
        header = fp.read(24)
    if (len(header) != 24 or header[:8] != b"\x89PNG\r\n\x1a\n"
            or header[12:16] != b"IHDR" or struct.unpack(">II", header[16:24]) != (1920, 1080)):
        raise RuntimeError(f"Expected a 1920×1080 PNG at {path}")


def render(args, frames):
    started = perf_counter()
    out = args.out_dir.expanduser().resolve()
    out.mkdir(parents=True, exist_ok=True)
    shot = Shot(args)
    prefix = "preview_f" if args.preview else "frame_"
    for f in frames:
        frame_start = perf_counter()
        path = out / f"{prefix}{f:04d}.png"
        shot.sample(f)
        shot.scene.render.filepath = str(path)
        status = bpy.ops.render.render(write_still=True)
        if "FINISHED" not in status:
            raise RuntimeError(f"Render cancelled for {path.name}")
        validate_png(path)
        elapsed = perf_counter() - frame_start
        print(f"{path.name} · {elapsed:.3f} s · {path.stat().st_size:,} bytes", flush=True)
    print(f"Shot 1 · {len(frames)} frames · {perf_counter() - started:.3f} s total · {out}",
          flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--preview", action="store_true", help="Render only frames 28, 68 and 120")
    parser.add_argument("--frames", help="Comma-separated frame numbers, e.g. 28,68,120")
    parser.add_argument("--start", type=int, default=1)
    parser.add_argument("--end", type=int, default=LAST_FRAME)
    parser.add_argument("--samples", type=int, default=12)
    parser.add_argument("--out-dir", type=Path, default=OUTPUT)
    args = parser.parse_args(sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else [])
    if args.samples < 1:
        parser.error("--samples must be positive")
    if args.preview:
        frames = [28, 68, 120]
    elif args.frames is not None:
        try:
            frames = [int(item) for item in args.frames.split(",")]
        except ValueError:
            parser.error("--frames must be a comma-separated list of integers")
        if any(f < 1 or f > LAST_FRAME for f in frames):
            parser.error(f"Frame numbers must be in 1..{LAST_FRAME}")
    else:
        if not 1 <= args.start <= args.end <= LAST_FRAME:
            parser.error(f"Expected 1 <= --start <= --end <= {LAST_FRAME}")
        frames = range(args.start, args.end + 1)
    render(args, frames)


if __name__ == "__main__":
    main()
