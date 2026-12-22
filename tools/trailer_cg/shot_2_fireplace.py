"""Christmas Genesis Lab • Shot 2, direct-grab fireplace and present.

blender --background --python tools/trailer_cg/shot_2_fireplace.py -- --preview
blender --background --python tools/trailer_cg/shot_2_fireplace.py -- --frames 1-60,76,104
"""
import argparse
import random
import re
import struct
import sys
from math import atan2, cos, degrees, pi, radians, sin, tau
from pathlib import Path
from time import perf_counter

import bmesh
import bpy
from mathutils import Quaternion, Vector

HERE = Path(__file__).resolve().parent
OUTPUT = HERE / "renders" / "shot_2_fireplace"
sys.dont_write_bytecode = True
sys.path.insert(0, str(HERE))
import studio_base as studio

WIDTH, HEIGHT = 1920, 1080
FPS, LAST, CUT = 24, 120, 85
PREVIEW = (35, 76, 104)
TABLE = .556
MANTEL = Vector((.492, -.128, .742))
BOW = Vector((.025, -.022, .172))


def ease(f, start, end):
    u = max(0., min(1., (f-start)/(end-start)))
    return u*u*(3.-2.*u)


def pulse(f, start, peak, end):
    return ease(f, start, peak)*(1.-ease(f, peak, end))


def dress_room():
    room = studio.build_nordic_room(include_snow=True, include_garlands=True, include_volume=True)
    left, right, ledge = room["snow"]
    left.location = (-2.60, 1.50, .001)
    left.scale = (.85,)*3
    left.rotation_euler.z = radians(24.)
    right.location = (1.76, 3.44, .001)
    right.scale = (.95,)*3
    room["rug"].location.y = .82
    ledge.location = (-.08, 3.50, .525)

    # Keep the underside and fluting fixed. The shifted snow ends at y=3.661,
    # so the back half of each prop needs 16 mm of additional walnut support.
    top = next(o for o in room["console"].children if o.name.startswith("Solid walnut"))
    top.scale.z = (TABLE-.38)/.16
    top.location.z = (TABLE-.54)*.5
    bpy.context.view_layer.update()
    # Press a shallow clearing into the drift. Retain its scallops, icicles
    # and full depth at the ends, including the crystals on its surface.
    for obj in ledge.children_recursive:
        if obj.type != 'MESH':
            continue
        world = obj.matrix_world.copy()
        local = world.inverted()
        for v in obj.data.vertices:
            p = world @ v.co
            taper = (1.-ease(abs(p.x), .84, 1.04))*ease(p.y, 3.34, 3.40)
            # A thin dusting remains in front of the parcel, below the
            # inlay. Ease it into the wood before the lid's swept footprint.
            limit = TABLE+.001-.004*ease(p.y, 3.44, 3.48)
            if p.z > limit:
                p.z -= taper*(p.z-limit)
                v.co = local @ p
        obj.data.update()
    studio.load_glb("prop_wreath", (-1.72, 4.19, 1.42), rot_z_deg=0., scale=1.06)
    studio._light("Wreath | berries", (-1.68, 3.87, 1.52), "#FFC277", 3.4, .17, shadow=False)


def lighting():
    studio._light("Winter skylight", (-2.2, 1.67, 2.46), "#7DADFF", 44., 2.1,
                  target=(-1.5, 3.1, 1.25))
    studio._light("Window spill", (-2.72, 1.42, 1.64), "#538DFF", 82., 1.55,
                  target=(-3.15, 2.15, 1.1), height=2.4, shadow=False)
    studio._light("Blue edge", (-2.52, 3.51, 1.53), "#72ADFF", 32., .36,
                  target=(-1.13, 2.52, .74), height=1.48)
    studio._light("Hearth wall wash", (2.07, 3.74, 1.28), "#FF9334", 24., .78,
                  target=(2.05, 4.2, 1.29), height=1.86, shadow=False)
    studio._light("Book light", (.1, .2, 2.54), "#FFE4C2", 16., 2.,
                  target=(.1, 1.35, .45), height=1.36)
    macro = []
    for name, pos, color, watts, width, height in (
            ("Ribbon | silk", (-.29, 3.14, 1.21), "#FFE3BE", 9., .42, .33),
            ("Steam | kicker", (.38, 3.84, 1.03), "#87C9FF", 5., .45, .085),
            ("Cocoa | amber rim", (.87, 3.44, 1.01), "#FFB359", 5., .13, .36),
            ("Bow | strip", (.17, 2.94, 1.08), "#FFF5DF", 13., .54, .046)):
        light = studio._light(name, pos, color, 0., width, target=(.20, 3.66, .70),
                              height=height, shadow=False)
        light.data.volume_factor = 0.
        if name == "Bow | strip":
            light.data.diffuse_factor = 0.
        macro.append((light, watts))
    return macro


def remove_static_detail(root, material):
    """Remove only the baked animation stand-ins from the imported mesh."""
    for obj in root.children_recursive:
        if obj.type != 'MESH':
            continue
        slots = {i for i, mat in enumerate(obj.data.materials)
                 if mat and mat.name.split('.')[0] == material}
        if slots:
            bm = bmesh.new()
            bm.from_mesh(obj.data)
            faces = [face for face in bm.faces if face.material_index in slots]
            bmesh.ops.delete(bm, geom=faces, context='FACES')
            bm.to_mesh(obj.data)
            bm.free()
            obj.data.update()


class Steam:
    """Three feathered ribbons with a travelling curl and a dissipating tip."""
    ROWS = 24

    def __init__(self, mug):
        mat, tree, out = studio._material("Cocoa | steam", blended=True)
        mat.use_backface_culling = False
        uv = studio._node(tree, 'SeparateXYZ', Vector=studio._node(tree, 'TexCoord').outputs['UV'])
        across, height = uv.outputs[0], uv.outputs[1]
        profile = studio._math(tree, 'SINE', studio._mul(tree, across, pi))
        fade = studio._math(tree, 'SINE', studio._mul(tree, height, pi))
        opacity = studio._mul(tree, studio._mul(tree, profile, profile), studio._mul(tree, fade, .18))
        emit = studio._node(tree, 'Emission', Color="#E3F4FF", Strength=1.65)
        studio._transparent(tree, out, emit.outputs[0], opacity)
        coords = [(x, j/self.ROWS) for j in range(self.ROWS+1) for x in (0., 1.)]
        faces = [(i, i+1, i+3, i+2) for i in range(0, 2*self.ROWS, 2)]
        self.ribbons = []
        for i in range(3):
            ribbon = studio._mesh("Steam curl", [(u, 0., v) for u, v in coords], faces,
                                  mat, (-.034+.019*i, .005*sin(i*4.), .088), mug)
            uv_layer = ribbon.data.uv_layers.new(name="Falloff")
            for loop in ribbon.data.loops:
                uv_layer.data[loop.index].uv = coords[loop.vertex_index]
            ribbon.visible_shadow = False
            self.ribbons.append(ribbon)

    def update(self, t):
        for i, ribbon in enumerate(self.ribbons):
            phase = 2.6*t+2.1*i
            for j in range(self.ROWS+1):
                u = j/self.ROWS
                a = 7.6*u-phase
                x = (.002+.010*u)*sin(a)+.016*u*u
                y = .005*cos(a*.73)
                z = u*(.112+.021*sin(phase*.62)+.015*i)
                width = .003+.009*u
                ribbon.data.vertices[2*j].co = (x-width, y, z)
                ribbon.data.vertices[2*j+1].co = (x+width, y, z)
            ribbon.data.update()


class Console:
    def __init__(self, fire):
        self.gift = studio.load_glb("prop_gift_box", (-.16, 3.67, TABLE), rot_z_deg=-10., scale=.82)
        for ob in self.gift.children_recursive:
            if ob.type == 'MESH':
                for mat in ob.data.materials:
                    if mat and mat.name.split('.')[0] == "festive_red":
                        for node in mat.node_tree.nodes:
                            if node.type == 'BSDF_PRINCIPLED':
                                node.inputs["Coat Weight"].default_value = .38
                                node.inputs["Coat Roughness"].default_value = .14
        mug = studio.load_glb("prop_cocoa", (.52, 3.66, TABLE), rot_z_deg=18., scale=1.15)
        candle = studio.load_glb("prop_candle", (.78, 3.70, TABLE), rot_z_deg=-15., scale=1.12)
        studio.load_glb("prop_snow_globe", (-.58, 3.68, TABLE), rot_z_deg=12., scale=1.06)
        remove_static_detail(mug, "steam")
        self.steam = Steam(mug)
        remove_static_detail(candle, "bulb_gold")
        self.images = fire.candle
        self.wicks = []
        # The GLB has two unequal pillars on a shared brass saucer.
        for x, y, z, height in [(-.0203, .0081, .144, .046), (.0254, -.0163, .099, .036)]:
            card, tex = studio._card("Credenza flame", candle, (x, y, z-.004),
                                     self.images, 7.5, crossed=True)
            light = studio._light("Candle | pool", (x, y, z+.018), "#FFAC4C", 0., .04,
                                  candle, shadow=False)
            self.wicks.append((card, tex, light, height))

    def update(self, f, t):
        self.steam.update(t)
        for i, (card, tex, light, height) in enumerate(self.wicks):
            wave = .7*sin(11.*t+3.*i)+.3*sin(24.*t+i)
            tex.image = self.images[(int(20.*t)+5*i) % len(self.images)]
            card.rotation_euler = (0., .09*sin(8.3*t+i), .38)
            card.scale = (.54*height, .54*height, height*(1.+.12*wave))
            light.data.energy = (2.8-.9*i)*(1.+.15*wave)
        slide = ease(f, 94, 109)
        lift = ease(f, 92, 96)*(1.-ease(f, 110, 113))
        squash = -.14*pulse(f, 113, 114, 116)+.07*pulse(f, 114, 116, 118)
        squash -= .022*pulse(f, 116, 118, 120)
        self.gift.location = (-.16+.46*slide, 3.67-.01*slide,
                              TABLE+.06*lift+.012*pulse(f, 114, 116, 118))
        self.gift.rotation_euler = (0., radians(4.*sin(tau*slide)*lift), radians(-10.+19.*slide))
        xy = .82*(1.-.5*squash)
        self.gift.scale = (xy, xy, .82*(1.+squash))


def luminous(name, color, strength):
    """Alpha control for a complete set of shared emissive meshes."""
    mat, tree, out = studio._material(name, blended=True)
    alpha = studio._node(tree, 'Value').outputs[0]
    emission = studio._node(tree, 'Emission', Color=color, Strength=strength)
    studio._transparent(tree, out, emission.outputs[0], alpha)
    return mat, alpha


class Reticle:
    def __init__(self, halo, strength, spill):
        self.halo, self.spill = halo, spill
        self.parts = list(halo.root.children_recursive)
        edge, self.opacity = luminous("Placement | fine gold", "#FFD36B", strength)
        for ob in self.parts:
            if ob.type == 'CURVE':
                ob.data.materials[0] = edge
        # Preserve the studio veil's height gradient under the same fade.
        tree = halo.veil.data.materials[0].node_tree
        fac = next(n for n in tree.nodes if n.type == 'MIX_SHADER').inputs[0]
        self.veil = studio._node(tree, 'Value').outputs[0]
        faded = studio._mul(tree, fac.links[0].from_socket, self.veil)
        tree.links.new(faded, fac)

    def update(self, t, position, appear, release, expansion):
        alpha = appear*(1.-release)
        self.halo.animate(t)
        self.halo.root.location = position
        self.halo.root.scale = (.65+.35*appear+expansion*release,)*3
        self.opacity.default_value = self.veil.default_value = alpha
        # animate() has just written the unattenuated, pulsing lamp power.
        self.halo.light.data.energy *= self.spill*alpha
        for ob in self.parts:
            ob.hide_render = alpha <= 0.


class Burst:
    """Seed launch parameters once. Evaluate ballistic arcs at absolute shot time."""
    def __init__(self, count, radius, start, peak, end, snap=False):
        self.start, self.peak, self.end = start, peak, end
        self.radius = radius
        self.root = studio._object("Touchdown | sparks")
        gold, self.gold = luminous("Flash | amber", "#FFB637", 14.)
        pearl, self.pearl = luminous("Flash | champagne", "#FFE8A4", 19.)
        self.ring = None
        if snap:
            mat, self.trace = luminous("Snap | shockwave", "#FFD470", 9.)
            self.ring = studio._ring("Snap | expanding wave", radius, .003, mat, self.root, .004)
        rng = random.Random(2420+count)
        self.drops = []
        for i in range(count):
            angle = tau*(i+rng.uniform(-.4, .4))/count
            spark = studio._ball("Snap | spark", (0., 0., 0.), 1., pearl if i % 3 == 0 else gold,
                                 self.root, segments=8)
            direction = Vector((cos(angle), sin(angle), 0.))
            size = radius*rng.uniform(.005, .012) * (1.35 if snap else 1.45)
            self.drops.append((spark, direction, rng.uniform(.86, 1.), rng.uniform(.33, .82),
                               rng.uniform(.18, .52/radius if snap else .63), size))

    def update(self, f, position):
        self.root.location = position
        u = min(1., max(0., (f-self.start)/(self.end-self.start)))
        alpha = pulse(f, self.start, self.peak, self.end)
        self.gold.default_value = self.pearl.default_value = alpha
        if self.ring is not None:
            self.ring.hide_render = alpha <= 0.
            self.ring.scale = (.90+.79*(2.*u-u*u),)*3
            self.trace.default_value = alpha
        for i, (spark, direction, origin, reach, height, size) in enumerate(self.drops):
            spark.hide_render = alpha <= 0.
            p = direction*(self.radius*(origin+reach*u))
            p.z = self.radius*height*4.*u*(1.-u)
            spark.location = p
            velocity = direction*reach
            velocity.z = 4.*height*(1.-2.*u)
            spark.rotation_euler = velocity.to_track_quat('Z', 'Y').to_euler()
            r = size*(.76+.24*cos(i*4.3+u*11.))*(.5+.5*alpha)
            spark.scale = (r, r, r*(1.+2.4*(1.-u)**2))


def move_hearth(fireplace, fire, f):
    slide = ease(f, 20, 66)
    lift = ease(f, 18, 25)*(1.-ease(f, 68, 73))
    bank = 1.2*lift*sin(tau*slide)
    rebound = pulse(f, 74, 76, 80)
    squash = -.03*pulse(f, 73, 74, 76)+.014*rebound
    xy = 1.04*(1.-.5*squash)
    fireplace.location = (-1.75+1.10*slide, 2.65+.20*slide, .055*lift+.008*rebound)
    fireplace.rotation_euler = (0., radians(bank), radians(18.-11.*slide))
    fireplace.scale = (xy, xy, 1.04*(1.+squash))

    studio.update_fireplace_fire(fire, f, fps=24.0)
    flare = pulse(f, 73, 76, 83)
    # Derive the reflection from the newly sampled firebox, including its
    # three-frequency flicker. The studio resets every tongue on each call.
    fire.light.data.energy *= 1.+.42*flare
    fire.bounce.data.energy = 38.*fire.light.data.energy/140.
    for tongue, _ in fire.flames:
        tongue.scale.z *= 1.+.16*flare


def bystanders(reindeer, penguin, fireplace, f, t):
    walk = ease(f, 1, 72)
    arc = sin(pi*walk)
    reindeer.root.location = (1.06-.20*walk, 2.74+.06*walk, 0.)
    penguin.root.location = (.76-.14*walk+.024*sin(tau*1.88*t)*arc, 2.28-.02*walk, 0.)
    for actor, yaw, phase in ((reindeer, -64.+6.*walk, .0), (penguin, -56.+6.*walk, .16)):
        actor.root.rotation_euler.z = radians(yaw)
        to_fire = fireplace.location-actor.root.location
        gaze = degrees(atan2(to_fire.x, -to_fire.y))-yaw
        # Follow the hearth with a small head turn, keeping both faces in three-quarter view.
        gaze = max(-6., min(6., .14*gaze))
        if 72 <= f <= 84:
            mode, time = "CHEER", (f-72)/FPS+phase*.34
            amp = 1.14*pulse(f, 71, 75, 85)
        elif f < 72:
            mode, time, amp = "TROT", t+phase, .63*ease(f, 0, 10)*(1.-ease(f, 61, 72))
        else:
            mode, time, amp = "IDLE", t+phase, .65
        actor.pose(time, mode=mode, amp=amp, look_yaw=gaze, look_pitch=-8.-5.*walk)


def pose_hand(hand, fireplace, gift, f, t):
    """Keep the grip pivot in prop space, including bank and impact deformation."""
    macro = f >= CUT
    if macro:
        prop, socket, yaw = gift, BOW, -10.
        approach, up = Vector((-.56, .62, -.55)), Vector((-.42, -.35, -.84))
        reach, release = ease(f, 85, 92), ease(f, 110, 113)
        offset = Vector((.18, -.14, .16))*(1.-reach)+Vector((.14, -.10, .15))*release
        preset, scale = "pinch_orb", 1.08
        grip = .12+.72*reach-.79*release
        spread = .55-.40*reach+.57*release
        thumb = Vector((.061, -.082, .2195))
        flex, twist = -22., -26.
    else:
        prop, socket, yaw = fireplace, MANTEL, 18.
        approach, up = Vector((-.78, .42, -.46)), Vector((-.24, -.28, -.93))
        reach, release = ease(f, 1, 18), ease(f, 73, 77)
        # Open on the impact beat, then let the wrist coast through the cut.
        coast = ease(f, 73, 84)
        retreat = .58*ease(f, 73, 78)+.42*coast
        offset = Vector((.34, -.34, .16))*(1.-reach)
        offset += Vector((.26*retreat, -.16*retreat, .22*(.75*release+.25*coast)))
        preset, scale = "grab_wide", 1.18
        grip = .82*reach-.78*release
        spread = .65-.45*reach+.52*release
        thumb = Vector((.504, -.1648, .765))
        flex, twist = -36., -30.

    anchor = prop.matrix_world @ socket
    turn = prop.rotation_euler.to_quaternion() @ Quaternion((0., 0., 1.), radians(-yaw))
    hold = reach*(1.-release)
    gain, bias = hand._PRESETS[preset]
    curls = [g*grip+b for g, b in zip(gain, bias)]
    if not macro:
        # Index on the 774 mm lip, remaining pads on the raised 778 mm field.
        # Lock the wrist roll to the stone while the whole prop banks.
        for i, seated in enumerate((.565, .561, .518, .512), 1):
            curls[i] += (seated-curls[i])*reach
    open_gain, open_bias = hand._PRESETS["open_reach"]
    curls = [c+(g*grip+b-c)*release for c, g, b in zip(curls, open_gain, open_bias)]
    hand.root.scale = (scale,)*3
    hand.armature.location = (0., 0., 0.)
    hand._rotate("palm")
    hand.pose_toward(anchor+offset, turn @ approach.normalized(), up_hint=turn @ up,
                     grip=grip, spread=spread, wrist_roll=radians(.65*sin(4.3*t))*hold if macro else 0.,
                     preset=preset, finger_curls=curls)

    # The rig centres a free-space grip between opposing pads. Flex at
    # the wrist and seat the distal thumb against the bevel/ribbon while
    # retaining the original grab pivot and forearm approach. All offsets
    # are in the rig's unscaled local coordinates.
    hand._rotate("palm", flex*hold, twist*hold)
    hand._rotate("thumb_1", 8.+32.*curls[0]+10.*(1.-release),
                 -9.-54.*curls[0], -17.*spread)
    bpy.context.view_layer.update()
    tip = hand.armature.pose.bones["thumb_3"].tail
    local = hand.root.matrix_world.inverted()
    contact = local @ (prop.matrix_world @ thumb+offset)
    hand.armature.location = (contact-tip)*hold
    hand.grip_light.location = hand.grip_center.lerp(contact, .72*hold)
    hand.grip_light.data.exposure = -4.65 if macro else -2.65


def track_camera(cam, fireplace, gift, f):
    if f < CUT:
        u = ease(f, 1, 84)
        pos = Vector((-.54, -1.18, 1.14)).lerp(Vector((.31, -.91, 1.125)), u)
        target = Vector((-.61, 2.75, .804)).lerp(Vector((.11, 2.88, .817)), u)
        focus = fireplace.matrix_world @ Vector((.17, -.135, .57))
        lens, stop = 32., 2.8
    else:
        u = ease(f, 85, 120)
        # Look past the bow to the tree, easing back out as the gift lands.
        settle = ease(f, 104, 116)
        pos = Vector((-.62+.23*u+.33*settle, 2.46+.34*u-.20*settle, .94-.014*u))
        pan = .6*u+.4*ease(f, 94, 109)
        # Follow the landing down to leave room for the expanding table ring.
        target = Vector((.105+.40*pan-.030*settle, 3.66, .70+.021*u-.043*settle))
        focus = gift.matrix_world @ Vector((0., 0., .115))
        lens, stop = 42., 2.2
    # DOF is measured along the optical axis even for off-centre subjects.
    distance = (focus-pos).dot((target-pos).normalized())
    cam.data.lens = lens
    cam.data.shift_y = -.012 if f < CUT else 0.
    # The macro dolly passes just above the hearth. Clear the mantel candles
    # without losing the near edge of the console or the table brackets.
    cam.data.clip_start = .012 if f < CUT else .865-.24*u
    studio.set_camera_look_at(cam, pos, target, dof_target_dist=distance, fstop=stop)


class Shot:
    def __init__(self, samples):
        self.scene = studio.reset_scene(samples=samples, width=WIDTH, height=HEIGHT, exposure=.15,
                                        bloom_threshold=.82, bloom_strength=.44, bloom_size=.65)
        self.scene.frame_start, self.scene.frame_end = 1, LAST
        self.scene.render.fps = FPS
        dress_room()
        self.macro_lights = lighting()
        self.fireplace = studio.load_glb("prop_fireplace", (-1.75, 2.65, 0.), rot_z_deg=18., scale=1.04)
        self.fire = studio.attach_fireplace_fire(self.fireplace)
        self.fire.light.data.exposure = -.524
        self.fire.bounce.data.exposure = -.754
        for _, _, light in self.fire.candles:
            light.data.exposure = -1.45
        tree = studio.load_glb("prop_glowing_tree", (1.76, 3.44, 0.), rot_z_deg=-24., scale=.98)
        self.fairy = studio.add_tree_fairy_lights(tree, count=175)
        self.console = Console(self.fire)
        self.reindeer = studio.CreatureActor("reindeer", location=(1.06, 2.74, 0.), yaw_deg=-64., scale=.95)
        self.penguin = studio.CreatureActor("penguin", location=(.76, 2.28, 0.), yaw_deg=-56., scale=.96)
        for actor in (self.reindeer, self.penguin):
            studio.enhance_creature_closeup(actor, fur=False)
        self.snow = studio.create_snow_and_sparkles(260, ((-2.5, 2.5), (.6, 3.85), (.18, 2.55)))
        self.motes = studio.create_snow_and_sparkles(44, ((-.49, .87), (3.22, 3.86), (.59, 1.14)))
        self.motes.particles = [(o, loc, speed, r*.31, phase)
                                for o, loc, speed, r, phase in self.motes.particles]
        self.floor = Reticle(studio.create_floor_reticle(radius=.72, location=(-1.75, 2.65, .008),
                                                          color_hex="#FFD36B"), 7.2, 1.35)
        self.table = Reticle(studio.create_floor_reticle(radius=.20, location=(-.16, 3.67, TABLE+.006),
                                                          color_hex="#FFD36B"), 7.5, .16)
        self.snap = Burst(68, .72, 73, 76, 84, snap=True)
        self.pop = Burst(32, .132, 113, 115, 120)
        self.hand = studio.MRHandRig(side="right", scale=1.18)
        self.rim = studio._light("Ice pearl | rim", (0., 0., 0.), "#92D8FF", 0., .28,
                                 target=(0., -1., 0.), height=.085, shadow=False)
        self.rim.data.diffuse_factor = .32
        self.rim.data.specular_factor = .55
        self.rim.data.volume_factor = 0.
        self.cam = studio.setup_camera(focal_mm=32., fstop=2.8)

    def sample(self, f):
        self.scene.frame_set(f)
        t = (f-1)/FPS
        for light, watts in self.macro_lights:
            light.data.energy = watts if f >= CUT else 0.
        self.fairy.update(t)
        self.snow.update(t)
        self.motes.update(t)
        move_hearth(self.fireplace, self.fire, f)
        self.console.update(f, t)
        gift_x = self.console.gift.location.x
        for field in (self.snow, self.motes):
            for ob, *_ in field.particles:
                if f < CUT:
                    ob.hide_render = field is self.motes
                else:
                    ob.hide_render = ob.location.y < 3.58 and abs(ob.location.x-gift_x) < .42
        bystanders(self.reindeer, self.penguin, self.fireplace, f, t)
        floor = (*self.fireplace.location.xy, .008)
        table = (*self.console.gift.location.xy, TABLE+.006)
        self.floor.update(t, floor, ease(f, 15, 22), ease(f, 73, 84), .38)
        self.table.update(t, table, ease(f, 90, 95), ease(f, 113, 120), .45)
        self.snap.update(f, floor)
        self.pop.update(f, table)
        bpy.context.view_layer.update()
        pose_hand(self.hand, self.fireplace, self.console.gift, f, t)
        self.rim.data.energy = 2.4 if f < CUT else 0.
        wrist = self.hand.root.matrix_world @ self.hand.armature.location
        self.rim.location = wrist + Vector((.04, .20, .18))
        self.rim.rotation_euler = (wrist-self.rim.location).to_track_quat('-Z', 'Y').to_euler()
        track_camera(self.cam, self.fireplace, self.console.gift, f)
        bpy.context.view_layer.update()


def frame_spec(spec):
    """Inclusive ranges, retaining the requested order without duplicate writes."""
    frames = {}
    for item in spec.split(","):
        match = re.fullmatch(r"\s*([0-9]+)(?:\s*-\s*([0-9]+))?\s*", item)
        if not match:
            raise argparse.ArgumentTypeError(f"Invalid frame selection {item!r}, expected e.g. 1-60,76")
        first = int(match[1])
        last = int(match[2] or first)
        if not 1 <= first <= last <= LAST:
            raise argparse.ArgumentTypeError(f"Expected ascending frames in 1..{LAST}, got {item!r}")
        frames.update(dict.fromkeys(range(first, last+1)))
    return tuple(frames)


def verify_png(path):
    with path.open("rb") as fp:
        header = fp.read(24)
    if (len(header) != 24 or header[:8] != b"\x89PNG\r\n\x1a\n" or header[8:16] != b"\0\0\0\rIHDR"
            or struct.unpack(">II", header[16:24]) != (WIDTH, HEIGHT)):
        raise RuntimeError(f"Expected a {WIDTH}×{HEIGHT} PNG at {path}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    select = parser.add_mutually_exclusive_group()
    select.add_argument("--preview", action="store_true", help="Render only frames 35, 76 and 104")
    select.add_argument("--frames", type=frame_spec, metavar="SPEC", help="Frames or ranges, e.g. 1-60,76")
    parser.add_argument("--samples", type=int, default=12)
    parser.add_argument("--out-dir", type=Path, default=OUTPUT)
    args = parser.parse_args(sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else [])
    if args.samples < 1:
        parser.error("--samples must be positive")
    frames = PREVIEW if args.preview else args.frames or range(1, LAST+1)
    out = args.out_dir.expanduser().resolve()
    out.mkdir(parents=True, exist_ok=True)
    shot = Shot(args.samples)
    start = perf_counter()
    for i, f in enumerate(frames, 1):
        path = out / f"frame_{f:04d}.png"
        print(f"[{i}/{len(frames)}] {path.name} · {args.samples} samples · {WIDTH}×{HEIGHT}", flush=True)
        tick = perf_counter()
        shot.sample(f)
        shot.scene.render.filepath = str(path)
        if 'FINISHED' not in bpy.ops.render.render(write_still=True):
            raise RuntimeError(f"Render cancelled for {path}")
        verify_png(path)
        print(f"{path.name} · {perf_counter()-tick:.3f} s · {path.stat().st_size:,} bytes", flush=True)
    print(f"Total render time · {perf_counter()-start:.3f} s · {len(frames)} frames · {out}", flush=True)


if __name__ == "__main__":
    main()
