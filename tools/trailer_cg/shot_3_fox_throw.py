"""Shot 3 · Blender background render of the arctic fox throw, sampled at 24 fps.

blender --background --python tools/trailer_cg/shot_3_fox_throw.py -- --preview
"""
import argparse
import math
import random
import struct
import sys
from math import cos, pi, radians, sin, tau
from pathlib import Path
from time import perf_counter
from types import SimpleNamespace

import bpy
from mathutils import Vector

HERE = Path(__file__).resolve().parent
OUTPUT = HERE / "renders" / "shot_3_fox_throw"
sys.dont_write_bytecode = True
sys.path.insert(0, str(HERE))
import studio_base as studio


FPS = 24.0
LAST = 132
ZERO = (0., 0., 0.)
FLOOR = .024
CRADLE = Vector((-.35, .90, 1.24))
COIL = Vector((-.46, .85, 1.18))
LAND = Vector((1.35, 1.74, FLOOR))
SETTLE = Vector((1.26, 1.70, FLOOR))


def _ease(x, start=0., end=1.):
    u = min(1., max(0., (x-start)/(end-start)))
    return u*u*(3.-2.*u)


def _lerp(a, b, u):
    return a+(b-a)*u


def fox_flight_pos(u):
    travel = .85*u+.15*(1.-(1.-u)**2)
    return Vector((-.35+1.70*travel, .96+.78*u, 1.28+3.1804*u-4.4364*u*u))


def _apartment(scene):
    room = studio.build_nordic_room(include_snow=True, include_garlands=True, include_volume=True)
    # Hang the swag overhead. On the back wall it projects across the leap.
    room["garland"].location.y = 1.15
    tree = studio.load_glb("prop_glowing_tree", (-1.18, 2.95, 0.), rot_z_deg=12., scale=1.)
    tree_lights = studio.add_tree_fairy_lights(tree, count=165, seed=221)
    room["snow"][0].location.xy = (-1.18, 2.95)
    fireplace = studio.load_glb("prop_fireplace", (1.15, 3.12, 0.), rot_z_deg=-18., scale=1.05)
    fire = studio.attach_fireplace_fire(fireplace)
    fire.light.data.exposure = -.52
    fire.bounce.data.exposure = -.75
    for _, _, light in fire.candles:
        light.data.exposure = -1.45

    studio.load_glb("decor_floor_snow_blanket", (1.25, 1.72, .010), -22., (.80, .80, .24))
    for x, y, yaw, scale in [(-1.72, 2.40, 18., .95), (-.88, 2.55, -26., .82),
                             (-1.38, 2.26, 42., .78)]:
        studio.load_glb("prop_gift_box", (x, y, .012), yaw, scale)
    reindeer = studio.CreatureActor("reindeer", (-.48, 2.50, .016), yaw_deg=-18., scale=.80)
    penguin = studio.CreatureActor("penguin", (.42, 2.34, .016), yaw_deg=16., scale=.78)
    for actor in (reindeer, penguin):
        studio.enhance_creature_closeup(actor, fur=False)

    studio._light("Winter skylight", (-2.2, 1.67, 2.46), "#7DADFF", 44., 2.1,
                  target=(-1.5, 3.1, 1.25))
    studio._light("Blue recess", (-1.66, 3.73, 1.37), "#448DFF", 58., .78,
                  target=(-1.55, 4.2, 1.47), height=2.45, shadow=False)
    studio._light("Hearth wall wash", (2.07, 3.74, 1.28), "#FF9334", 24., .78,
                  target=(2.05, 4.2, 1.29), height=1.86, shadow=False)
    studio._light("Winter spill", (-2.72, 1.42, 1.64), "#538DFF", 82., 1.55,
                  target=(-3.15, 2.15, 1.1), height=2.4, shadow=False)
    studio._light("Book light", (.1, .2, 2.54), "#FFE4C2", 26., 2.,
                  target=(.4, 1.6, .35), height=1.36)
    room_snow = studio.create_snow_and_sparkles(300, ((-2.4, 2.4), (.6, 3.7), (.15, 2.65)))
    studio._move_to_collection(scene, "Apartment", scene.collection.objects)
    return SimpleNamespace(tree=tree_lights, fire=fire, snow=room_snow,
                           reindeer=reindeer, penguin=penguin)


def _animate_room(room, f, t, fox_pos):
    room.tree.update(t)
    studio.update_fireplace_fire(room.fire, f-1, FPS)
    room.snow.update(t)
    watch = _ease(f, 56, 65)
    for actor, yaw, phase in [(room.reindeer, -18., 0.), (room.penguin, 16., .21)]:
        # Let the reindeer turn its shoulders before the head hits its yaw limit.
        if actor is room.reindeer:
            yaw += 34.*_ease(f, 62, 90)
            actor.root.rotation_euler.z = radians(yaw)
        delta = fox_pos-actor.root.location
        turn = math.degrees(math.atan2(delta.x, -delta.y))-yaw
        elevation = math.degrees(math.atan2(delta.z-.15, math.hypot(delta.x, delta.y)))
        # The models face -Y, so negative X rotation raises the nose.
        look = _lerp(4.*sin(3.*t+phase), max(-45., min(54., turn)), watch)
        pitch = -min(34., max(0., elevation*.68))*watch
        if f >= 96:
            actor.pose((f-96)/FPS+phase, "CHEER", 1.12, look, pitch)
        else:
            actor.pose(t+phase, "TROT", .66 if actor == room.reindeer else .80, look, pitch)


def _lights():
    rig = studio._object("Fox | lighting tracker")
    for name, offset, color, watts, w, h in [
            ("silk key", (-.52, -.46, .46), "#FFE3C7", 11.5, .40, .40),
            ("blue kicker", (-.34, .18, .28), "#63B7FF", 12., .28, .34),
            ("warm edge", (.38, .20, .26), "#FF9A41", 13.5, .24, .46)]:
        studio._light("Fox | "+name, offset, color, watts, w, rig, target=ZERO, height=h)
    pad = studio._light("Fox | pad bounce", (-.02, -.10, -.06), "#FFB353", .55, .08,
                        parent=rig, shadow=False)
    for offset, watts in [((-.62, -.05, .42), 28.), ((.63, .02, .20), 16.)]:
        strip = studio._light("Strip reflection", offset, "#FFFAF0", .26*watts, .064,
                              parent=rig, target=ZERO, height=.46, shadow=False)
        strip.data.diffuse_factor = strip.data.volume_factor = 0.
    return rig, pad


def _held_position(f):
    t = (f-1)/FPS
    sway = Vector((.021*sin(tau*.72*t), .009*sin(2.7*t), .012*cos(4.1*t)))
    sway.z -= .048*(1.-_ease(f, 1, 10))
    pos = (CRADLE+sway).lerp(COIL, _ease(f, 56, 60))
    return pos.lerp(fox_flight_pos(0.), _ease(f, 60, 62))


def _wrist(f, t):
    roll = radians(16.*sin(tau*.72*t))
    roll = _lerp(roll, radians(-26.), _ease(f, 56, 60))
    return _lerp(roll, radians(20.), _ease(f, 60, 65))


def _blend_pose(actor, weight, *args, **kwargs):
    """Crossfade local joint transforms from the current sample to a second pose."""
    if weight <= 0.:
        return
    if weight >= 1.:
        actor.pose(*args, **kwargs)
        return
    parts = [actor.pivot, *actor.joints.values()]
    previous = [ob.matrix_basis.copy() for ob in parts]
    actor.pose(*args, **kwargs)
    for ob, old in zip(parts, previous):
        ob.matrix_basis = old.lerp(ob.matrix_basis, weight)


def _flight_pose(fox, u):
    # Finish most of the turn on the way up, keeping the face on the lens.
    turn = _ease(1.-(1.-u)**3)
    fox.root.rotation_euler.z = radians(_lerp(-62., 62., turn))
    look = _lerp(52., -32., _ease(u, 0., .40))
    fox.pose(u, mode="THROWN_ARC", amp=1.05, look_yaw=look, look_pitch=8.)
    leap = sin(pi*u)
    for joint, kick in (("leg_fl", -26.), ("leg_fr", -26.), ("leg_bl", 30.),
                        ("leg_br", 30.), ("tail", 16.)):
        fox.joints[joint].rotation_euler.x += radians(kick*leap)
    fox.pivot.location.z = 0.
    # Counter the actor's full +/-45 degree dive at the outer root. Keep
    # its local pitch, bank and leg animation, with a gentler net pitch.
    apex = 3.1804/(2.*4.4364)
    pitch = -16.*(1.-_ease(u, 0., apex)) + 18.*_ease(u, apex, 1.)
    fox.root.rotation_euler.x = radians(pitch)-fox.pivot.rotation_euler.x


def _bounce(fox, f):
    s = max(0., min(1., (f-98)/12.))
    pos = LAND.lerp(SETTLE, _ease(s))
    pos.z = FLOOR+.36*4.*s*(1.-s)
    fox.root.location = pos
    # Lead the turn with the face, then let the haunches catch up.
    yaw = 62.-80.*(1.-(1.-s)**1.25)-4.*_ease(f, 110, 115)
    fox.root.rotation_euler.z = radians(yaw)
    look = -32.+14.*_ease(f, 98, 102)+34.*_ease(f, 102, 115)
    pitch = 8.-5.*_ease(f, 96, 102)+5.*_ease(f, 105, 115)
    if f < 98:
        # Carry the last airborne bank and leg positions through impact.
        # Compression is independent of this two-frame joint transition.
        _flight_pose(fox, 1.)
        _blend_pose(fox, _ease(f, 96, 98), (f-96)/FPS, "SQUASH_BOUNCE", 1.15, look, pitch)
    else:
        fox.pose((f-96)/FPS, "SQUASH_BOUNCE", 1.15, look, pitch)
    _blend_pose(fox, _ease(f, 98, 102), (f-115)/FPS, "CHEER", 1.15, look, pitch)
    # Suppress the alternating walk cycle as the paws tuck together in the air.
    tuck = _ease(f, 98, 102)*(1.-_ease(f, 106, 110))
    for key, side in (("leg_fl", 1.), ("leg_fr", -1.), ("leg_bl", 1.), ("leg_br", -1.)):
        leg = fox.joints[key].rotation_euler
        front = key.startswith("leg_f")
        leg.x = _lerp(leg.x, radians(-28. if front else 24.), tuck)
        if front:
            leg.y -= radians(side*12.*tuck)
    fox.head.rotation_euler.y += radians(9.*tuck)
    tail = fox.joints["tail"].rotation_euler
    tail.x += radians(22.*tuck)
    tail.z += radians(16.*sin(tau*s)*tuck)
    # The bounce rhythm also scales and lifts the pivot. Apply the authored
    # compression only once, keeping volume and the animated joint offsets.
    squash = (.85, .60, .78, 1.15, 1.15, 1.09, 1.04, 1.04, 1.04, 1.04,
              1.05, 1.06, 1.08, 1.10, 1.10, .78, .90, .97, 1.)[f-96]
    fox.pivot.location.z = 0.
    fox.pivot.scale = (squash**-.5, squash**-.5, squash)
    torso_pitch = 18.*(1.-_ease(f, 96, 98))-8.*sin(tau*s)
    fox.root.rotation_euler.x = radians(torso_pitch)-fox.pivot.rotation_euler.x


def _pose_fox(fox, f, t):
    wave = sin(tau*.72*t)
    fox.root.rotation_euler = ZERO
    fox.root.scale = (_lerp(.46, .78, _ease(f, 62, 84)),)*3
    if f < 62:
        release = _ease(f, 56, 62)
        fox.root.location = _held_position(f)
        fox.root.rotation_euler.z = radians(-62.+6.5*wave*(1.-release))
        fox.root.rotation_euler.y = .52*_wrist(f, t)*(1.-release)
        fox.pose(t+.30, mode="HELD_WIGGLE", amp=1.35, look_yaw=52.-5.*wave,
                 look_pitch=4.5+3.*cos(tau*.9*t))
        # Fan the curled tip clear of the cheek before blending into launch.
        tail = fox.joints["tail"].rotation_euler
        tail.x -= radians(21.)
        tail.z = .65*tail.z-radians(28.)
        if release:
            # Blend into the exact launch joints while the wrist coils.
            _blend_pose(fox, release, 0., "THROWN_ARC", 1.05, 52., 8.)
            fox.root.rotation_euler.x = radians((1.05*43.-16.)*release)
    elif f < 96:
        u = (f-62)/34.
        fox.root.location = fox_flight_pos(u)
        _flight_pose(fox, u)
    elif f <= 114:
        _bounce(fox, f)
    else:
        cheer_t = t-114./FPS
        turn = _ease(f, 124, 132)
        pos = SETTLE.lerp(Vector((.56, 2.04, FLOOR)), turn)
        if 117 <= f <= 122:
            pos.z += .16*sin(pi*(f-117)/5.)
        if f > 124:
            pos.z += .13*sin(pi*(f-124)/8.)
        fox.root.location = pos
        fox.root.rotation_euler.z = radians(-22.-90.*turn)
        fox.pose(cheer_t, mode="CHEER", amp=1.25,
                 look_yaw=16.+18.*sin(10.*cheer_t), look_pitch=8.)
        _blend_pose(fox, _ease(f, 124, 127), (f-124)/FPS, "BOUND", 1.15)
        fox.pivot.location.z = 0.

    stream = _ease(f, 60, 67)*(1.-_ease(f, 89, 98))
    spring = _ease(f, 95, 97)*math.exp(-.16*max(0, f-97))*sin(1.25*(f-96))
    fox.hat.rotation_euler = (radians(-6.+5.*sin(tau*1.44*t-.65)-10.*stream+12.*spring),
                              radians(-12.+9.*cos(tau*.72*t-.51)-6.*stream), 0.)


def _pose_hand(hand, f, t, grip_point, release_point):
    hand.root.scale = (1.08,)*3 if f < 93 else ZERO
    if f >= 93:
        hand.grip_light.data.energy = 0.
        return
    hint = (-.76, .34, .90)
    approach = Vector((-.64, -.50, .48))
    if f <= 62:
        grip = _lerp(.54+.04*sin(4.*t), .62, _ease(f, 56, 60))
        grip = _lerp(grip, .60, _ease(f, 60, 62))
        hand.pose_toward(grip_point, approach, up_hint=hint, grip=grip, spread=.26,
                         wrist_roll=_wrist(f, t), preset="cradle_pet")
        return

    flick = _ease(f, 62, 66)
    exit_left = _ease(f, 76, 92)
    anchor = release_point.lerp(Vector((-.24, .90, 1.33)), flick)
    anchor = anchor.lerp(Vector((-.75, .85, .35)), exit_left)
    approach = approach.lerp(Vector((-.18, -.30, .86)), flick)
    grip = _lerp(.60, .06, flick)
    # The two presets use different palm anchors. Blend both the curls and
    # the evaluated grasp centers to avoid a wrist jump as the fingers open.
    curls = None
    if flick < 1.:
        closed, opened = (hand._PRESETS[k] for k in ("cradle_pet", "open_reach"))
        curls = [_lerp(a*grip+b, c*grip+d, flick)
                 for a, b, c, d in zip(*closed, *opened)]
    hand.pose_toward(anchor, approach, up_hint=hint, grip=grip, spread=.26+.74*flick,
                     wrist_roll=_wrist(f, t), preset="open_reach", finger_curls=curls)
    if flick < 1.:
        center = hand._grasp("cradle_pet").lerp(hand.grip_center, flick)
        hand.root.location = anchor-hand.root.rotation_quaternion @ (center*hand.root.scale.x)
        hand.grip_light.location = center
    hand.grip_light.data.energy *= 1.-exit_left


def _contact_shadow():
    mat, tree, out = studio._material("Fox | contact shadow", blended=True)
    alpha = studio._node(tree, "Value")
    alpha.name = alpha.label = "ShadowAlpha"
    alpha.outputs[0].default_value = 0.
    # Unit disc in object space, stretched into an ellipse under the paws.
    xy = studio._node(tree, "SeparateXYZ", Vector=studio._node(tree, "TexCoord").outputs["Object"])
    x, y = xy.outputs["X"], xy.outputs["Y"]
    r2 = studio._add(tree, studio._mul(tree, x, x), studio._mul(tree, y, y))
    falloff = studio._math(tree, "EXPONENT", studio._mul(tree, -5.5, r2))
    dark = studio._node(tree, "Emission", Color="#140E0C", Strength=1.)
    studio._transparent(tree, out, dark.outputs[0], studio._mul(tree, alpha.outputs[0], falloff))
    verts, faces = [ZERO], []
    sectors = 64
    for ring in range(1, 9):
        for i in range(sectors):
            a = tau*i/sectors
            verts.append((ring*cos(a)/8., ring*sin(a)/8., 0.))
            j = 1+(ring-1)*sectors+i
            k = 1+(ring-1)*sectors+(i+1) % sectors
            faces.append((0, j, k) if ring == 1 else (j-sectors, j, k, k-sectors))
    disc = studio._mesh("Soft paw shadow", verts, faces, mat)
    disc.visible_shadow = False
    return disc, alpha.outputs[0]


def _puff_material():
    mat, tree, out = studio._material("Powder | frosted edges", blended=True)
    alpha = studio._node(tree, "Value")
    alpha.label = "Powder opacity"
    facing = studio._node(tree, "LayerWeight", Blend=.5).outputs["Facing"]
    soft = studio._math(tree, "POWER", studio._math(tree, "SUBTRACT", 1., facing), 2.)
    coords = studio._node(tree, "TexCoord").outputs["Object"]
    noise = studio._node(tree, "TexNoise", Vector=coords, Scale=3.5, Detail=4.)
    noise.noise_dimensions = '3D'
    density = studio._add(tree, .35, studio._mul(tree, .65, noise.outputs["Fac"]))
    opacity = studio._mul(tree, alpha.outputs[0], studio._mul(tree, soft, density))
    snow = studio._node(tree, "BsdfPrincipled", **{
        "Base Color": "#DFEEFF", "Roughness": .93, "Sheen Weight": .44,
        "Emission Color": "#D7EAFF", "Emission Strength": .46})
    studio._transparent(tree, out, snow.outputs[0], opacity)
    return mat, alpha.outputs[0]


def _sparkles(name, count, materials, rng):
    """Alternate pin lights with faceted four-point stars facing the audience."""
    particles = []
    for i in range(count):
        mat = materials[i % 2]
        star = i % 3 == 0
        if star:
            verts = [(0., -.21, 0.), (0., .21, 0.)]
            faces = []
            for j in range(8):
                a = j*pi/4.
                r = .27 if j % 2 else 1.
                verts.append((r*cos(a), 0., 1.27*r*sin(a)))
                k = 2+(j+1) % 8
                faces.extend(((0, j+2, k), (1, k, j+2)))
            ob = studio._mesh(name, verts, faces, mat, smooth=False)
            ob.visible_shadow = False
        else:
            ob = studio._ball(name, ZERO, 0., mat)
        radius = rng.uniform(.003, .0075)*(2.55 if star else 1.)
        particles.append((ob, radius, rng.uniform(0., tau), rng.uniform(.62, 1.)))
    return particles


class Effects:
    def __init__(self):
        rng = random.Random(31224)
        self.shadow, self.shadow_alpha = _contact_shadow()
        self.throw_halo = studio.create_snap_halo(radius=.14, location=(-.35, .96, 1.32),
                                                 color_hex="#FFE07A")
        self.throw_halo.root.rotation_euler = (radians(64.), radians(-14.), radians(21.))
        # Fade the contour and dust along with the spill light.
        self.halo_emission = []
        mats = {ob.active_material for ob in self.throw_halo.root.children_recursive
                if ob.type in {"MESH", "CURVE"} and ob.active_material}
        for mat in mats:
            emit = next(n for n in mat.node_tree.nodes if n.type == "EMISSION")
            strength = emit.inputs["Strength"]
            self.halo_emission.append((strength, strength.default_value))
        materials = (studio._emission("Throw | honey", "#FFD96A", 12.),
                     studio._emission("Throw | champagne", "#FFF2BA", 16.))
        self.trail = _sparkles("Parabolic stardust", 68, materials, rng)
        self.landing = _sparkles("Landing glint", 28, materials, rng)
        self.cheer = _sparkles("Cheer star", 22, materials, rng)
        powder, self.puff_alpha = _puff_material()
        self.puffs = []
        # Clumps share a launch direction but separate as the powder curls.
        jets = [rng.uniform(0., tau) for _ in range(9)]
        for i in range(36):
            puff = studio._ball("Powder puff", ZERO, 0., powder, segments=24)
            self.puffs.append((puff, jets[i % len(jets)]+rng.uniform(-.25, .25),
                               rng.uniform(.018, .056), rng.uniform(.10, .46),
                               rng.uniform(.02, .16), rng.uniform(-.45, .45),
                               rng.uniform(0., 2.5), rng.uniform(.50, .94)))
        ice = studio._emission("Powder | ice", "#EBF7FF", 3.2)
        crystal = studio._snow_mesh(ice)
        self.crystals = []
        for i in range(36):
            if i % 3 == 0:
                ob = studio._object("Flying crystal", crystal)
                radius = rng.uniform(.009, .014)
            else:
                ob = studio._ball("Ice mote", ZERO, 0., ice, segments=8)
                radius = rng.uniform(.004, .008)
            ob.visible_shadow = False
            self.crystals.append((ob, rng.uniform(0., tau), radius, rng.uniform(.16, .57),
                                  rng.uniform(.09, .39), rng.uniform(0., 2.5)))
        self.motes = studio.create_snow_and_sparkles(88, ((-.88, .18), (.79, 1.42), (1., 1.59)))
        self.motes.particles = [(ob, loc, speed, r*.34, phase)
                                for ob, loc, speed, r, phase in self.motes.particles]

    def _throw(self, f, t):
        halo = self.throw_halo
        halo.animate(t)
        size = .25+_ease(f, 62, 72) if 62 <= f < 75 else 0.
        halo.root.scale = (size,)*3
        halo.light.data.energy = 5.5*_ease(f, 61, 63)*(1.-_ease(f, 63, 75))
        for strength, base in self.halo_emission:
            strength.default_value = base*(1.-_ease(f, 66, 75))

        for i, (ob, r, phase, speed) in enumerate(self.trail):
            # Fixed emission times along the parabola keep individual grains
            # coherent even when a frame is rendered in isolation.
            u_sample = i/len(self.trail)
            age = f-(62.+34.*u_sample)
            life = _ease(age, -.5, 1.)*(1.-_ease(age, 14., 26.))*(1.-_ease(f, 96, 100))
            if life <= 0.:
                ob.scale = ZERO
                continue
            angle = 7.*tau*u_sample+.35*phase+.17*age
            radius = (.018+.0025*age)*speed
            # Lift the first grains to the fingertips, then follow the paw arc.
            lift = .065+.075*(1.-_ease(u_sample, 0., .15))
            ob.location = fox_flight_pos(u_sample)+Vector((
                radius*cos(angle), radius*sin(angle), lift+radius*sin(angle+.7)-.00012*age**2))
            ob.rotation_euler.y = .35*sin(phase+6.*t)
            ob.scale = (1.35*r*life*(.78+.28*cos(phase+18.*t)),)*3

    def _powder(self, f):
        self.puff_alpha.default_value = .42*_ease(f, 95, 98)*(1.-_ease(f, 102, 112))
        for ob, a, r, reach, height, swirl, delay, thickness in self.puffs:
            q = min(1., max(0., (f-95.-delay)/(17.-delay)))
            angle = a+swirl*q
            d = reach*(1.-(1.-q)**2.5)
            ob.location = LAND+Vector((d*cos(angle), d*sin(angle), height*4.*q*(1.-q)))
            ob.rotation_euler.z = angle
            size = r*_ease(q, 0., .32)*(1.-_ease(q, .65, 1.))
            ob.scale = (size, size*thickness, size*thickness*.84)
        for ob, a, r, reach, height, delay in self.crystals:
            q = min(1., max(0., (f-95.-delay)/(15.-delay)))
            d = .04+reach*q
            ob.location = LAND+Vector((d*cos(a), d*sin(a), height*4.*q*(1.-q)))
            ob.rotation_euler = (1.24+.42*sin(a+tau*q), a+3.*q, .32*cos(a))
            ob.scale = (r*_ease(q, 0., .12)*(1.-_ease(q, .68, 1.)),)*3

    @staticmethod
    def _burst(particles, origin, f, start, end, height):
        for i, (ob, radius, phase, speed) in enumerate(particles):
            delay = 3.*(1.+cos(phase))*.5
            age = f-start-delay
            q = max(0., min(1., (age+1.)/(end-start+1.-delay)))
            angle = tau*i/len(particles)+.16*sin(phase)
            d = .09+.47*speed*(1.-(1.-q)**2)
            ob.location = origin+Vector((d*cos(angle), d*sin(angle),
                                         .02+height*speed*4.*q*(1.-q)))
            ob.rotation_euler.y = .38*sin(phase+5.*q)
            life = _ease(q, 0., .14)*(1.-_ease(q, .56, 1.))
            ob.scale = (radius*life*(1.+.29*sin(phase+age*.87)),)*3

    def update(self, f, t, pos):
        contact = 1.-_ease(pos.z, FLOOR, .65)
        self.shadow.location = (pos.x, pos.y, FLOOR)
        self.shadow.scale = (.37-.12*contact, .48-.13*contact, 1.)
        self.shadow_alpha.default_value = .42*contact
        self._throw(f, t)
        self._powder(f)
        self._burst(self.landing, LAND, f, 96, 114, .52)
        self._burst(self.cheer, SETTLE, f, 115, 133, .64)
        self.motes.update(t)
        for ob, *_ in self.motes.particles:
            ob.scale *= 1.-.72*_ease(f, 58, 80)


# Frame, camera XYZ, aim XYZ, focal length, f-stop, room exposure.
# Lead the rising arc, then follow the faster last third of the descent.
_CAMERA = (
    (56, -.56,  .08, 1.44, -.34,  .90, 1.35, 44., 2.0, -1.18),
    (62, -.46, -.15, 1.50, -.27,  .98, 1.45, 40., 2.0, -1.12),
    (69, -.22, -.51, 1.64, -.09, 1.09, 1.66, 34., 2.0, -1.01),
    (76,  .12, -.64, 1.72,  .12, 1.20, 1.64, 32., 2.0, -.88),
    (85,  .77, -.48, 1.42,  .60, 1.42, 1.40, 32., 2.4, -.62),
    (92, 1.30, -.21, 1.01, 1.02, 1.64,  .81, 32., 2.85, -.45),
    (96, 1.52, -.08,  .84, 1.16, 1.72,  .34, 32., 3.0, -.40),
    (102, 1.68, .02,  .76, 1.12, 1.72,  .35, 32., 3.0, -.38),
    (115, 1.66, .04,  .76, 1.12, 1.72,  .34, 32., 3.0, -.38),
    (132, 1.38, .14,  .80,  .72, 1.92,  .34, 32., 3.0, -.38),
)


def _camera_sample(f):
    """C1 cubic Hermite interpolation with slope limiting at direction changes."""
    if f <= _CAMERA[0][0]:
        return _CAMERA[0][1:]
    i = next(j for j in range(len(_CAMERA)-1) if f <= _CAMERA[j+1][0])
    a, b = _CAMERA[i:i+2]
    span = b[0]-a[0]
    u = (f-a[0])/span

    def tangent(j, channel):
        if j == 0 or j == len(_CAMERA)-1:
            return 0.
        left, mid, right = _CAMERA[j-1:j+2]
        before = (mid[channel]-left[channel])/(mid[0]-left[0])
        after = (right[channel]-mid[channel])/(right[0]-mid[0])
        return 2.*before*after/(before+after) if before*after > 0. else 0.

    return tuple(_lerp(a[k], b[k], _ease(u)) +
                 span*u*(1.-u)*((1.-u)*tangent(i, k)-u*tangent(i+1, k))
                 for k in range(1, len(a)))


def _camera(cam, grade, eye, f, t):
    sample = _camera_sample(f)
    pos, target = Vector(sample[:3]), Vector(sample[3:6])
    focal, fstop, exposure = sample[6:]
    if f < 56:
        drift = 1.-_ease(f, 48, 56)
        pos += drift*Vector((.009*sin(2.3*t), .007*sin(1.7*t), .005*cos(2.9*t)))
        target += .83*drift*(_held_position(f)-CRADLE)
    cam.data.lens = focal
    # Reserve hat clearance at the apex without moving the focus plane.
    cam.data.shift_y = .035*_ease(f, 62, 76)*(1.-_ease(f, 76, 90))
    studio.set_camera_look_at(cam, pos, target, fstop=fstop)
    forward = cam.rotation_euler.to_matrix() @ Vector((0., 0., -1.))
    cam.data.dof.focus_distance = (eye-cam.location).dot(forward)
    grade.inputs["Exposure"].default_value = exposure


class Shot:
    def __init__(self, args):
        scene = studio.reset_scene(samples=args.samples, width=1920, height=1080, exposure=.15,
                                   bloom_threshold=.82, bloom_strength=.44, bloom_size=.65)
        scene.frame_start, scene.frame_end = 1, LAST
        self.scene = scene
        self.room = _apartment(scene)
        self.fox = studio.CreatureActor("arctic_fox", (-.35, .90, 1.24), yaw_deg=-62., scale=.46)
        self.fox.attach_santa_hat(1.25)
        studio.enhance_creature_closeup(self.fox, fur=True, fur_density=.65)
        self.hand = studio.MRHandRig(side="right", scale=1.08)
        # Extend only this hand's forearm below the wrist. The palm, fingertip
        # solver and the rig's existing fade at the end of the cuff stay intact.
        for vertex in self.hand.skin.data.vertices:
            if vertex.co.y < -.024:
                vertex.co.y = -.024+2.6*(vertex.co.y+.024)
        self.hand.skin.data.update()
        self.hand.grip_light.data.exposure = -1.4
        self.light_rig, self.pad = _lights()
        self.fx = Effects()
        self.cam = studio.setup_camera(44., 2.)
        # Sample the release once so a direct seek to 63..66 has a fixed anchor.
        _pose_fox(self.fox, 62, 61./FPS)
        self.release_point = self.fox.get_grab_point_world()
        _, self.hero = studio.enable_rack_focus_split(
            scene, bg_collection="Apartment", fg_collection="Hero", bg_exposure=-1.18,
            saturation=1.13)
        self.grade = next(n for n in scene.compositing_node_group.nodes
                          if n.bl_idname == "CompositorNodeExposure")
        # The studio grasp solver evaluates bones on the current view layer.
        # Room excludes the armature, fleece, and every other Hero object.
        if bpy.context.window is not None:
            bpy.context.window.view_layer = self.hero

    def sample(self, f):
        t = (f-1)/FPS
        self.scene.frame_set(f)
        _pose_fox(self.fox, f, t)
        pos = self.fox.root.location.copy()
        _animate_room(self.room, f, t, pos)
        with bpy.context.temp_override(view_layer=self.hero):
            fox_center = self.fox.get_grab_point_world()
            eye = self.fox.head.matrix_world @ Vector((0., -.125, .091))
            _pose_hand(self.hand, f, t, fox_center, self.release_point)
        self.light_rig.location = fox_center
        self.pad.data.energy = .55-.41*_ease(f, 62, 74)+.20*(1.-_ease(pos.z, FLOOR, .65))
        self.fx.update(f, t, pos)
        _camera(self.cam, self.grade, eye, f, t)


def _valid_png(path):
    try:
        with path.open("rb") as fp:
            header = fp.read(24)
            if (len(header) != 24 or header[:8] != b"\x89PNG\r\n\x1a\n" or
                    header[12:16] != b"IHDR" or struct.unpack(">II", header[16:24]) != (1920, 1080)):
                return False
            # A cancelled write can leave an intact header and partial pixels.
            fp.seek(-12, 2)
            return fp.read() == b"\x00\x00\x00\x00IEND\xaeB\x60\x82"
    except OSError:
        return False


def _frames(args, parser):
    if args.preview:
        return [32, 76, 102]
    if args.frames is not None:
        try:
            frames = list(dict.fromkeys(int(part) for part in args.frames.split(",")))
        except ValueError:
            parser.error("--frames requires comma-separated integers")
        if not all(1 <= f <= LAST for f in frames):
            parser.error(f"--frames must be in 1..{LAST}")
        return frames
    if not 1 <= args.start <= args.end <= LAST:
        parser.error(f"expected 1 <= --start <= --end <= {LAST}")
    return range(args.start, args.end+1)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--preview", action="store_true", help="render only frames 32, 76 and 102")
    parser.add_argument("--frames", help="comma-separated frame indices, overrides the range")
    parser.add_argument("--start", type=int, default=1)
    parser.add_argument("--end", type=int, default=LAST)
    parser.add_argument("--samples", type=int, default=12)
    parser.add_argument("--out-dir", type=Path, default=OUTPUT)
    parser.add_argument("--skip-existing", action="store_true")
    args = parser.parse_args(sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else [])
    if args.samples < 1:
        parser.error("--samples must be positive")
    frames = _frames(args, parser)
    out = args.out_dir.expanduser().resolve()
    out.mkdir(parents=True, exist_ok=True)
    start = perf_counter()
    shot = None
    rendered = skipped = 0
    print(f"Shot 3 · {len(frames)} frames · {args.samples} samples · {out}", flush=True)
    for i, f in enumerate(frames, 1):
        path = out / f"frame_{f:04d}.png"
        tick = perf_counter()
        if args.skip_existing and _valid_png(path):
            skipped += 1
            result = "skipped"
        else:
            if shot is None:
                shot = Shot(args)
            shot.sample(f)
            shot.scene.render.filepath = str(path)
            status = bpy.ops.render.render(write_still=True)
            if "FINISHED" not in status:
                raise RuntimeError(f"Render cancelled for {path}")
            if not _valid_png(path):
                raise RuntimeError(f"Expected a complete 1920×1080 PNG at {path}")
            rendered += 1
            result = f"{path.stat().st_size:,} bytes"
        now = perf_counter()
        print(f"[{i}/{len(frames)}] {path.name} · {result} · {now-tick:.3f} s · "
              f"elapsed {now-start:.3f} s", flush=True)
    print(f"Shot 3 · {rendered} rendered · {skipped} skipped · "
          f"total elapsed {perf_counter()-start:.3f} s", flush=True)


if __name__ == "__main__":
    main()
