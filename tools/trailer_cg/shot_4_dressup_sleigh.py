"""Christmas Genesis Lab • dress-up, mantel and sleigh • frames 1–144 at 24 fps.

blender --background --python tools/trailer_cg/shot_4_dressup_sleigh.py -- --preview
blender --background --python tools/trailer_cg/shot_4_dressup_sleigh.py -- --frames 73-144
"""
import argparse
from math import atan2, cos, degrees, exp, pi, radians, sin, tanh, tau
from pathlib import Path
import random
import struct
import sys
from time import perf_counter

import bmesh
import bpy
from mathutils import Euler, Matrix, Quaternion, Vector

HERE = Path(__file__).resolve().parent
OUTPUT = HERE / "renders" / "shot_4_dressup_sleigh"
sys.dont_write_bytecode = True
sys.path.insert(0, str(HERE))
import studio_base as studio


def ease(x):
    x = min(1., max(0., x))
    return x*x*(3.-2.*x)


def aim(cam, pos, target, focus):
    # Focus on the plane through the subject, even near the edge of the frame.
    axis = (Vector(target)-Vector(pos)).normalized()
    studio.set_camera_look_at(cam, pos, target, (focus-Vector(pos)).dot(axis))


def fill_light(*args, **kwargs):
    """Keep the studio rig out of the TV and other polished surfaces."""
    light = studio._light(*args, **kwargs)
    light.data.specular_factor = 0.
    return light


def extend_forearm(hand):
    # Stretch only the rest mesh below the wrist. Carry its fade past the crop
    # without changing finger scale, the skin weights or the grasp solver.
    mesh = hand.skin.data
    fade = mesh.attributes["wrist_fade"].data
    for vertex in mesh.vertices:
        if vertex.co.y < -.024:
            # Keep the arm luminous through the frame edge and soften only its tip.
            fade[vertex.index].value = .95*ease((vertex.co.y+.158)/.035)
            vertex.co.y = -.024 + 4.4*(vertex.co.y+.024)
    mesh.update()


class Wonderland:
    def __init__(self, finale=False, mantel=False):
        room = studio.build_nordic_room(include_snow=True, include_garlands=True, include_volume=True)
        for light in room["root"].children_recursive:
            if light.type == 'LIGHT' and light.data.type == 'AREA' and not light.name.startswith("Garland"):
                light.data.specular_factor = 0.
        if mantel:
            room["moon"].data.energy = 20.
            room["cove"].data.energy = 22.
            room["ambilight"].data.energy = 12.
        if finale:
            self.fireplace = studio.load_glb("prop_fireplace", (-1.62, 2.85, 0.), 24., 1.15)
            studio.load_glb("prop_wreath", (-1.68, 4.18, 1.66), 0., 1.20)
            self.tree = studio.load_glb("prop_glowing_tree", (1.62, 2.75, 0.), -18., 1.10)
        else:
            self.fireplace = studio.load_glb("prop_fireplace", (-1.55, 2.88, 0.), 22., 1.14)
            studio.load_glb("prop_wreath", (-1.65, 4.18, 1.66), 0., 1.18)
            self.tree = studio.load_glb("prop_glowing_tree", (1.58, 2.75, 0.), -16., 1.10)
        self.fire = studio.attach_fireplace_fire(self.fireplace)
        self.fire.bounce.data.specular_factor = 0.
        self.fairy = studio.add_tree_fairy_lights(self.tree, count=210 if finale else 200, seed=221)
        room["snow"][0].location.xy = self.fireplace.location.xy
        room["snow"][1].location.xy = self.tree.location.xy
        for x, y, yaw, size in [(-1., 3.64, -8, .95), (-.70, 3.58, 12, .67),
                                (.60, 3.70, -16, .81), (.94, 3.61, 7, 1.08)]:
            studio.load_glb("prop_gift_box", (x, y, .54), yaw, size)
        for x, y, z, yaw, size in [(-.30, -.69, 0., 12, .88), (.04, -.74, 0., -7, 1.08),
                                   (.04, -.74, .176, 9, .69), (.40, -.61, 0., -22, .82)]:
            studio.load_glb("prop_gift_box", self.tree.location+Vector((x, y, z)), yaw, size)

        fill_light("Winter skylight", (-2.2, 1.67, 2.46), "#7DADFF", 18. if mantel else 44.,
                   2.1, target=(-1.5, 3.1, 1.25), shadow=not finale)
        fill_light("Blue recess", (1.66, 3.73, 1.37), "#448DFF", 12. if mantel else 58., .78,
                   target=(1.55, 4.2, 1.47), height=2.45, shadow=False)
        fill_light("Hearth wall wash", (-2.07, 3.74, 1.28), "#FF9334", 6. if mantel else 24., .78,
                   target=(-2.05, 4.2, 1.29), height=1.86, shadow=False)
        fill_light("Winter spill", (-2.72, 1.42, 1.64), "#538DFF", 0. if mantel else 82., 1.55,
                   target=(-3.15, 2.15, 1.1), height=2.4, shadow=False)
        fill_light("Book light", (.1, .2, 2.54), "#FFE4C2", 4. if mantel else 16., 2.,
                   target=(.1, 1.35, .45), height=1.36, shadow=not finale)
        # The apartment flurry shares the close-up lens with the hero motes.
        near_y = -.4 if finale else (1.68 if mantel else .62)
        self.snow = studio.create_snow_and_sparkles(340, ((-2.4, 2.4), (near_y, 3.6), (.15, 2.65)))
        bpy.context.view_layer.update()

    def update(self, f, t):
        studio.update_fireplace_fire(self.fire, f-1)
        self.fire.bounce.data.energy = 38.+4.*sin(9.4*t+.3)
        for i, (_, _, light) in enumerate(self.fire.candles):
            light.data.energy = 6.+.66*sin(11.*t+i)+.36*cos(17.*t+2.*i)
        self.fairy.update(t)
        self.snow.update(t)


def fit_hat(actor, size):
    hat = actor.attach_santa_hat(scale_mult=size)
    if actor.species == "reindeer":
        hat.location = (0., -.024, .136)
        hat.rotation_euler = Euler(tuple(map(radians, (-6, -6, 0))), 'XYZ')
    elif actor.species == "snowman":
        hat.location.z = .162
    return hat


def ruby_nose(actor):
    for mat in actor.head.data.materials:
        if mat and mat.name.split('.')[0] == "rudolph_nose":
            for bs in mat.node_tree.nodes:
                if bs.type == 'BSDF_PRINCIPLED':
                    color = bs.inputs["Emission Color"]
                    for link in list(color.links):
                        mat.node_tree.links.remove(link)
                    color.default_value = studio._rgba("#FF1F38")
                    bs.inputs["Emission Strength"].default_value = 2.6
                    bs.inputs["Coat Weight"].default_value = .7
    fill_light("Rudolph | ruby", (0., -.181, .004), "#FF1F38", .075, .023,
               actor.head, shadow=False)


def glass_eyes(head):
    bead, _, surface = studio._pbr("Smoky quartz eyes", "#110E1B", .19, .18, .48)
    surface.inputs["Specular IOR Level"].default_value = .22
    catch = studio._emission("Eye glint", "#F4FBFF", 2.7)
    for x in (-.0545, .0545):
        studio._ball("Glass eye", (x, -.101, .0465), (.015, .011, .0175), bead, head, 40)
        studio._ball("Catchlight", (x-.0042, -.111, .0525), .00275, catch, head, 16)
        studio._ball("Pin glint", (x+.004, -.1116, .0445), .00128, catch, head, 12)


class Snap:
    """Fade both the emissive geometry and the spill, independent of sample order."""
    def __init__(self, radius, peak, light_energy=14.0):
        self.light_energy = light_energy
        self.peak = peak
        self.halo = studio.create_snap_halo(radius=radius, color_hex="#FFE07A")
        self.parts = self.halo.root.children_recursive
        materials = {mat for ob in self.parts if ob.type in {'MESH', 'CURVE'}
                     for mat in ob.data.materials}
        self.emitters = [(n.inputs["Strength"], n.inputs["Strength"].default_value)
                         for mat in materials for n in mat.node_tree.nodes if n.type == 'EMISSION']

    def update(self, f, t, center, rotation):
        age = f-self.peak
        for ob in self.parts:
            ob.hide_render = not -2 <= age <= 7
        rise, decay = ease((age+3)/3), ease(age/8)
        power = rise*(1.-decay)
        halo = self.halo.animate(t)
        halo.root.location = center
        halo.root.rotation_euler = rotation
        halo.root.scale = (.54+.46*rise+.58*decay,)*3
        halo.light.data.energy = self.light_energy*power
        for socket, strength in self.emitters:
            socket.default_value = strength*power


def cheer_transition(actor, t, pitch, blend):
    # Pose both performances at the current sample to avoid a jump in gait phase.
    actor.pose(t, mode="IDLE", amp=.75, look_yaw=14., look_pitch=pitch)
    if blend <= 0.:
        return
    joints = [actor.pivot, *actor.joints.values()]
    idle = [ob.matrix_basis.copy() for ob in joints]
    actor.pose(t, mode="CHEER", amp=.95, look_yaw=14., look_pitch=4.)
    for ob, start in zip(joints, idle):
        ob.matrix_basis = start.lerp(ob.matrix_basis, blend)


def dress_up(scene):
    room = Wonderland()
    studio._move_to_collection(scene, "Apartment", scene.collection.objects)
    deer = studio.CreatureActor("reindeer", (.02, .85, .72), yaw_deg=-15., scale=.82)
    hat = fit_hat(deer, .90)
    studio.enhance_creature_closeup(deer, fur=True, fur_density=.75)
    ruby_nose(deer)
    glass_eyes(deer.head)
    hand = studio.MRHandRig("right", scale=1.36)
    extend_forearm(hand)
    hand.grip_light.data.exposure = -1.4
    snap = Snap(.175, 22)
    center = (0., .72, 1.12)
    fill_light("Reindeer | silk key", (-.54, .32, 1.55), "#FFE3C7", 11., .37,
               target=center, height=.38)
    fill_light("Reindeer | blue kicker", (-.32, 1.04, 1.34), "#63B7FF", 12., .26,
               target=center, height=.34)
    fill_light("Reindeer | edge", (.36, 1.05, 1.33), "#FF9A41", 13., .20,
               target=center, height=.46)
    fill_light("Pad bounce", (-.014, -.092, -.048), "#FFB353", .46, .065,
               hand.grip_light, shadow=False)
    motes = studio.create_snow_and_sparkles(78, ((-.52, .52), (.62, 1.45), (.82, 1.51)))
    motes.particles = [(ob, p, speed, r*.34, phase) for ob, p, speed, r, phase in motes.particles]
    cam = studio.setup_camera(focal_mm=45., fstop=2.2)
    cam.data.sensor_width = 41.5
    _, hero = studio.enable_rack_focus_split(scene, bg_exposure=-1.18, saturation=1.12)
    # The hand samples evaluated bones. Its dependency graph must include Hero.
    bpy.context.window.view_layer = hero

    def update(f, t):
        room.update(f, t)
        motes.update(t)
        u, drop = ease((f-1)/37), ease((f-1)/21)
        cheer_transition(deer, t, 14.-10.*drop, ease((f-22)/5))
        bounce = .006*sin(pi*min(1., max(0., (f-22)/3)))
        hat.location.z = .136+.25*(1.-drop)+bounce
        bpy.context.view_layer.update()
        grab = hat.matrix_world @ Vector((.004, .003, .155))
        release, leave = ease((f-22)/5), ease((f-22)/12)
        grab += Vector((.64*leave, -.09*release, .09*release+.30*leave))
        # Start with the forearm nearly level, then turn the pads down over the cone.
        hand.pose_toward(grab, (-.88, .24, .04-.28*drop), up_hint=(-.15, -.20, .96),
                         grip=.94-.80*release, spread=.16+.26*release,
                         finger_curls={"middle": .56-.40*release, "ring": .55-.36*release,
                                       "pinky": .58-.34*release},
                         wrist_roll=radians(-180.+12.*drop+18.*release), preset="pinch_orb")
        snap.update(f, t, deer.head.matrix_world @ Vector((0., -.02, .176)),
                    (radians(22.), 0., 0.))
        eye = deer.head.matrix_world @ Vector((0., -.101, .0465))
        cam.data.shift_y = .063*(1.-drop)
        aim(cam, (-.05+.06*u, -.60+.06*u, 1.24-.02*u), (.03, .85, 1.20), eye)

    return update


def plush_stocking(parent, loc):
    root = studio.load_glb("prop_mini_stocking", loc, scale=1.08, parent=parent)
    for ob in root.children_recursive:
        if ob.type != 'MESH':
            continue
        # Join the GLB's split triangle corners before smoothing the knit.
        bm = bmesh.new()
        bm.from_mesh(ob.data)
        bmesh.ops.remove_doubles(bm, verts=list(bm.verts), dist=.00001)
        # The loop seats 8 mm ahead of the mantel. Flatten the rear of the
        # fleece against the masonry, keeping the loop and front embroidery.
        for vertex in bm.verts:
            p = vertex.co
            if p.y > 0. and p.z < -.012:
                p.y += ease((p.z+.15)/.065)*(.005*tanh(p.y/.005)-p.y)
        bm.to_mesh(ob.data)
        bm.free()
        ob.data.shade_smooth()
        sub = ob.modifiers.new("Plush silhouette", 'SUBSURF')
        sub.levels = sub.render_levels = 1
        for mat in ob.data.materials:
            if mat and mat.name.startswith("plush_"):
                for bs in mat.node_tree.nodes:
                    if bs.type == 'BSDF_PRINCIPLED':
                        bs.inputs["Sheen Weight"].default_value = .62
    return root


def mantel_pair(fireplace):
    brass = studio._pbr("Antique brass", "#EFB554", .24, .81, .28)[0]
    stockings = []
    for x in (-.23, .08):
        hook = studio._object("Mantel hook", loc=(x, -.214, .728), parent=fireplace)
        studio._ball("Rosette", (0., .006, 0.), (.015, .009, .015), brass, hook, 24)
        studio._path("Bent brass", [(0., .008, -.009), (0., -.012, -.009),
                                    (0., -.017, -.006), (0., -.018, .003)], .003, brass, hook)
        studio._ball("Finial", (0., -.018, .003), .0045, brass, hook, 16)
        stockings.append(plush_stocking(fireplace, (x, -.218, .728)))
    return stockings


def hang_stocking(scene):
    room = Wonderland(mantel=True)
    # Preserve the animated fire and candle cores, limiting bounced light on the brick.
    room.fire.bounce.data.exposure = -1.65
    room.fire.light.data.exposure = -.85
    fp = room.fireplace
    first, stocking = mantel_pair(fp)
    rest = stocking.location.copy()
    hand = studio.MRHandRig("right", scale=1.42)
    extend_forearm(hand)
    hand.grip_light.data.exposure = -5.5
    # Modify only this rig's glass. Leave the wrist fade and grip-driven gold intact.
    for node in hand.material.node_tree.nodes:
        if node.type != 'MATH':
            continue
        if node.operation == 'ADD' and abs(node.inputs[0].default_value-.32) < 1e-5:
            node.inputs[0].default_value = .46
        elif node.operation == 'MULTIPLY' and abs(node.inputs[1].default_value-1.77) < 1e-5:
            node.inputs[1].default_value = 2.45
    snap = Snap(.145, 56, light_energy=3.2)
    cam = studio.setup_camera(focal_mm=38., fstop=2.4)
    cam.data.sensor_width = 38.5  # Keep the tallest wick in frame through the push.
    fill_light("Mantel | silk", (-.50, -1.06, 1.34), "#FFE1BA", 3.8, .62,
               fp, rest, height=.46)
    fill_light("Mantel | window rim", (-.52, -.43, .92), "#72C2FF", 6., .16,
               fp, (.24, -.40, .61), height=.48)
    fill_light("Mantel | cuff rim", (-.08, -.30, .81), "#FFAD51", .34, .46,
               fp, (-.08, -.25, .69), height=.045)
    world = fp.matrix_world.copy()
    orient = world.to_quaternion()
    hook = world @ Vector((.08, -.244, .728))

    def update(f, t):
        room.update(f, t)
        u, place = ease((f-39)/33), ease((f-39)/17)
        age = max(0., (f-56)/24.)
        first.rotation_euler = (radians(-3.), radians(3.2*sin(4.1*t)), 0.)
        stocking.location = rest+Vector((.26, -.24, -.07))*(1.-place)
        stocking.location.z += .040*sin(pi*place)
        swing = 19.*exp(-2.4*age)*sin(9.4*age)
        stocking.rotation_euler = (radians(-3.+2.5*exp(-5.*age)*sin(15.*age)),
                                   radians(swing-9.*sin(pi*place)), 0.)
        bpy.context.view_layer.update()
        grab = stocking.matrix_world @ Vector((-.024, -.021, -.028))
        release, leave = ease((f-56)/5), ease((f-56)/12)
        grab += orient @ Vector((.81*leave, -.16*release-.16*leave, -.49*leave))
        hand.pose_toward(grab, orient @ Vector((-.78, .56, .56)),
                         up_hint=orient @ Vector((.1, .78, .76)),
                         grip=.63-.49*release, spread=.16+.26*release,
                         finger_curls={"middle": .47-.31*release, "ring": .46-.25*release,
                                       "pinky": .34-.08*release},
                         wrist_roll=radians(85.-18.*release), preset="pinch_orb")
        snap.update(f, t, hook, (pi/2, 0., fp.rotation_euler.z))
        pos = world @ Vector((.26-.08*u, -1.78+.12*u, .70-.02*u))
        aim(cam, pos, world @ Vector((-.01, -.08, .59)), hook)

    return update


# The middle key is a frame index, not the rounded decimal 0.592.
HERO_U = (115-73)/71.
UP = Vector((0., 0., 1.))


def through_keys(u, start, hero, end):
    """Quadratic through three points, with the middle sample exactly on frame 115."""
    a, b, c = map(Vector, (start, hero, end))
    return a.lerp(c, u)+(b-a.lerp(c, HERO_U))*(u*(1.-u)/(HERO_U*(1.-HERO_U)))


def sleigh_path(u):
    # Continue before the cut so the wake is already in flight on frame 73.
    p = through_keys(u, (-2.15, 2.48, 1.44), (.12, 1.85, 1.78), (2.10, 1.62, 1.98))
    p.z += .017*sin(tau*2.5*u)*sin(pi*(u-HERO_U))
    return p


def dress_tree(tree, gold):
    # Find actual terminal sprays in the six staggered whorls. Using the farthest
    # green vertex in a narrow sector follows the irregular cone and snow caps.
    mesh = next(ob for ob in tree.children_recursive if ob.type == 'MESH')
    local = tree.matrix_world.inverted() @ mesh.matrix_world
    pine = next(i for i, mat in enumerate(mesh.data.materials) if mat.name.startswith("festive_pine"))
    indices = {i for face in mesh.data.polygons if face.material_index == pine for i in face.vertices}
    tips = [local @ mesh.data.vertices[i].co for i in sorted(indices)]
    # Angles in tree space, centred on the view from the crane.
    rows = [(.56, (-68, -26, 20, 56), (0, 2)),
            (.78, (-51, -9, 39), (1,)),
            (1.00, (-76, -31, 13, 58), (1, 3)),
            (1.21, (-58, -6, 40), (1,)),
            (1.43, (-39, 26), ())]
    for z, angles, socks in rows:
        for i, angle in enumerate(angles):
            a = radians(angle)
            outward = Vector((sin(a), -cos(a), 0.))
            tip = max((v for v in tips if abs(v.z-z) < .092),
                      key=lambda v: v.dot(outward)-1.3*abs(v.x*cos(a)+v.y*sin(a)))
            sock = i in socks
            loop = tip+outward*(.056 if sock else .072)-UP*.016
            studio._path("Gilt hanger", [tip, loop+UP*.012, loop-UP*.008], .0021, gold, tree)
            if sock:
                studio.load_glb("prop_mini_stocking", loop, .62*angle, .68, tree)
            else:
                studio.load_glb("elem_bell", loop-UP*.067, .62*angle, 1.9, tree)


def floor_cast():
    studio.load_glb("decor_floor_snow_blanket", (.06, 2.08, .009), -4., (1.62, 1.12, .48))
    cast = []
    for species, x, y, yaw, size, hat in [
            ("arctic_fox", -.72, 2.02, 18., .92, 1.05),
            ("reindeer", -.18, 2.28, 8., .88, .90),
            ("penguin", .42, 1.98, -14., .96, 1.),
            ("snowman", .94, 2.26, -24., .90, .88)]:
        actor = studio.CreatureActor(species, (x, y, 0.), yaw_deg=yaw, scale=size)
        fit_hat(actor, hat)
        if species == "reindeer":
            ruby_nose(actor)
        cast.append(actor)
    fill_light("Snowfield | silk", (-.22, .78, 1.49), "#FFE8CA", 26., 1.66,
               target=(0., 2.1, .26), height=.8)
    fill_light("Snowfield | rim", (.34, 3.21, 1.12), "#85C4FF", 18., 1.52,
               target=(0., 2.1, .38), height=.32)
    return cast


class Flight:
    def __init__(self, gold):
        self.rig = studio._object("sleigh_rig")
        self.rig.rotation_mode = 'QUATERNION'
        self.sleigh = studio.load_glb("prop_santa_sleigh", (0., .44, 0.), scale=.70, parent=self.rig)
        studio._light("Carriage lamp", (0., -.535, .35), "#FFCC68", 5., .09,
                      self.sleigh, shadow=False)
        fill_light("Runner glow", (0., .22, -.14), "#FFA740", 24., .32,
                   self.rig, shadow=False)
        fill_light("Flight | winter silk", (.56, -.31, .79), "#CBE4FF", 12., .74,
                   self.rig, (0., 0., .23), height=.36, shadow=False)
        self.team, self.reins = [], []
        for side, loc, name in [(-1, (-.18, -.82, .07), "fly_reindeer_l"),
                                (1, (.22, -.38, .04), "fly_reindeer_r")]:
            deer = studio.CreatureActor("reindeer", loc, scale=.58, parent=self.rig)
            deer.root.name = name
            if side < 0:
                ruby_nose(deer)
            self.team.append(deer)
            # The GLB's jade collar is on the body joint, above the little bells.
            collar = studio._object("Bridle", loc=(0., -.173, .091), parent=deer.body)
            studio._ring("Gold collar", .099, .006, gold, collar)
            post = Vector((side*.299, -.445, .36))
            studio._ball("Brass post", post, .024, gold, self.sleigh, 16)
            for flank in (-1, 1):
                eyelet = studio._ball("Rein buckle", (flank*.099, 0., 0.), .012, gold, collar, 12)
                curve = studio._path("Silk rein", [(0., 0., 0.)]*25, .0055, gold, self.rig)
                self.reins.append((curve.data.splines[0].points, post, eyelet, flank))

    def update(self, u, t):
        self.rig.location = sleigh_path(u)
        forward = (sleigh_path(u+.0001)-sleigh_path(u-.0001)).normalized()
        right = UP.cross(forward).normalized()
        orientation = Matrix((right, -forward, forward.cross(right))).transposed().to_quaternion()
        # Turn into the arc as the crane passes broadside. Level out on the
        # climb so even the lead antlers at full extension clear the ceiling.
        turn = Quaternion(UP, radians(26.)*(1.-ease((u-.12)/.60)))
        bank = Quaternion((0., -1., 0.), radians(10.)*sin(pi*u))
        level = Quaternion((1., 0., 0.), radians(2.2)*ease((u-.61)/.20))
        self.rig.rotation_quaternion = turn @ orientation @ bank @ level
        for i, actor in enumerate(self.team):
            actor.pose(t+.24*i, mode="BOUND", amp=1.35)
        bpy.context.view_layer.update()
        inv = self.rig.matrix_world.inverted()
        for points, post, eyelet, flank in self.reins:
            start = inv @ self.sleigh.matrix_world @ post
            end = inv @ eyelet.matrix_world.translation
            sag = .060+.008*sin(8.*t+flank)
            for j, pt in enumerate(points):
                v = j/(len(points)-1)
                arc = Vector((flank*.046, 0., -sag))*(4.*v*(1.-v))
                pt.co = (*(start.lerp(end, v)+arc), 1.)


class Wake:
    def __init__(self):
        root = studio._object("Stardust wake")
        gold = studio._emission("Sun dust", "#FFB539", 8.)
        pearl = studio._emission("Champagne", "#FFE5A4", 6.5)
        crystal = studio._snow_mesh(studio._emission("Starlit ice", "#DEFAFF", 4.6))
        self.strands = []
        for i, mat in enumerate((pearl, gold, pearl)):
            strand = studio._path("Spun starlight", [(0., 0., 0.)]*80, .0085 if i == 1 else .0044,
                                  mat, root)
            points = strand.data.splines[0].points
            for j, pt in enumerate(points):
                v = j/79
                pt.radius = (.24+.76*ease(v/.14))*(1.-ease(v))**.65
            self.strands.append(points)
        rng = random.Random(41225)
        self.dust = []
        count = 220
        for i in range(count):
            if i % 7 == 0:
                ob = studio._object("Wake crystal", crystal, parent=root)
                ob.visible_shadow = False
                radius = rng.uniform(.015, .036)
            else:
                ob = studio._ball("Comet spark", (0., 0., 0.), 1., gold if i % 3 else pearl, root, 8)
                radius = rng.uniform(.0028, .010)
            self.dust.append((ob, (i+rng.random())/count, rng.uniform(0., tau),
                              rng.uniform(.34, 1.95), radius))
        self.lights = [fill_light("Wake light", (0., 0., 0.), "#FFB744", w, .26,
                                  root, shadow=False) for w in (7., 4.)]

    def update(self, u, t, sleigh):
        # Join the trailing curls in sleigh space, then drift onto the flight
        # history. The short attachment follows banking as well as translation.
        tail = sleigh.matrix_world @ Vector((0., .586, .111))
        axle = sleigh.matrix_world.to_3x3() @ Vector((.257, 0., 0.))
        offset = tail-sleigh_path(u-.01)

        def sample(v, phase, spread=1., side=0):
            free = ease(v)
            p = sleigh_path(u-.01-.63*v)+(offset+side*axle)*(1.-free)
            a = tau*(1.78*v+.06*sin(tau*v))+.97*t+phase
            r = (.036+.114*ease(v/.50))*spread*ease(v/.12)
            p.y += r*cos(a)
            p.z += r*sin(a)+(.015+.026*sin(11.*v+2.3*t))*ease(v/.12)
            return p

        for k, strand in enumerate(self.strands):
            for j, point in enumerate(strand):
                point.co = (*sample(j/79, tau*k/3, side=-1 if k < 2 else 1), 1.)
        for ob, v, phase, spread, radius in self.dust:
            ob.location = sample(v, phase+.52*t, spread)
            ob.rotation_euler = (1.38+.4*cos(phase+t), .48*sin(t+phase), phase+1.6*t)
            twinkle = .62+.38*sin(8.*t+phase+17.*v)
            ob.scale = (radius*twinkle*(1.-ease((v-.67)/.33)),)*3
        for light, v in zip(self.lights, (.35, .73)):
            light.location = sample(v, 0., 0.)


def finale(scene):
    room = Wonderland(finale=True)
    first, second = mantel_pair(room.fireplace)
    gold, _, bs = studio._pbr("Gleaming harness", "#FFC75A", .21, .78, .35)
    bs.inputs["Emission Color"].default_value = studio._rgba("#FFBC40")
    bs.inputs["Emission Strength"].default_value = 2.3
    dress_tree(room.tree, gold)
    cast = floor_cast()
    flight = Flight(gold)
    wake = Wake()
    cam = studio.setup_camera(focal_mm=28., fstop=2.8)
    # Open the gate for the vertical span from snowy paws to antlers at mid-crane.
    cam.data.sensor_width = 43.0

    def update(f, t):
        u = (f-73)/71.
        room.update(f, t)
        first.rotation_euler = (radians(-3.), radians(3.2*sin(4.1*t)), 0.)
        second.rotation_euler = (radians(-3.), radians(4.6*sin(4.8*t+1.1)), 0.)
        flight.update(u, t)
        wake.update(u, t, flight.sleigh)
        for i, actor in enumerate(cast):
            delta = flight.rig.location-actor.root.location
            yaw = degrees(atan2(delta.x, max(.55, -delta.y)))-degrees(actor.root.rotation_euler.z)
            # Positive local X pitches the -Y muzzle down.
            pitch = -18.-11.*exp(-delta.x**2)
            if actor.species == "arctic_fox":
                yaw *= .30
                pitch += 7.
            actor.pose(t+.137*i, mode="CHEER", amp=1., look_yaw=max(-42., min(42., yaw)),
                       look_pitch=pitch)
        pos = through_keys(u, (-2.20, -1.55, .79), (-.33, -1.36, 1.34), (-.46, -1.18, 1.82))
        target = through_keys(u, (-.56, 2.25, 1.02), (.01, 2.05, 1.36), (.65, 1.92, 1.85))
        focus = flight.sleigh.matrix_world @ Vector((0., 0., .36))
        cam.data.shift_y = -.009*ease((u-.40)/(HERO_U-.40))
        aim(cam, pos, target, target.lerp(focus, ease(u/HERO_U)))

    return update


def parse_frames(selector):
    frames = set()
    for part in selector.split(","):
        lo, sep, hi = part.strip().partition("-")
        if not lo.strip().isdecimal() or (sep and not hi.strip().isdecimal()):
            raise ValueError(f"Invalid frame selection {part!r}")
        start, end = int(lo), int(hi) if sep else int(lo)
        if not 1 <= start <= end <= 144:
            raise ValueError(f"Expected ascending frame numbers in 1–144, got {part!r}")
        frames.update(range(start, end+1))
    return sorted(frames)


def render_frame(scene, path):
    scene.render.filepath = str(path)
    start = perf_counter()
    if 'FINISHED' not in bpy.ops.render.render(write_still=True):
        raise RuntimeError(f"Render cancelled for {path}")
    elapsed = perf_counter()-start
    with path.open("rb") as fp:
        header = fp.read(24)
    if (len(header) != 24 or header[:8] != b"\x89PNG\r\n\x1a\n" or header[12:16] != b'IHDR'
            or struct.unpack(">II", header[16:24]) != (1920, 1080)):
        raise RuntimeError(f"Unexpected render format or dimensions for {path}")
    print(f"{path.name} · render + PNG write {elapsed:.6f} s · {path.stat().st_size:,} bytes", flush=True)


def render(out_dir, samples, frames):
    start = perf_counter()
    for first, last, build in [(1, 38, dress_up), (39, 72, hang_stocking), (73, 144, finale)]:
        requested = [f for f in frames if first <= f <= last]
        if not requested:
            continue
        scene = studio.reset_scene(samples=samples, width=1920, height=1080, exposure=.15,
                                   bloom_threshold=.82, bloom_strength=.46, bloom_size=.65)
        scene.frame_start, scene.frame_end = 1, 144
        update = build(scene)
        for f in requested:
            scene.frame_set(f)
            update(f, (f-1)/24.)
            bpy.context.view_layer.update()
            render_frame(scene, out_dir / f"frame_{f:04d}.png")
    print(f"{len(frames)} frames · total elapsed {perf_counter()-start:.3f} s", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--preview", action="store_true", help="Render only frames 22, 56 and 115")
    parser.add_argument("--frames", default="1-144", help="Comma-separated frame numbers or ranges")
    parser.add_argument("--samples", type=int, default=12)
    parser.add_argument("--out-dir", type=Path, default=OUTPUT)
    args = parser.parse_args(sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else [])
    if args.samples < 1:
        parser.error("--samples must be positive")
    try:
        frames = [22, 56, 115] if args.preview else parse_frames(args.frames)
    except ValueError as error:
        parser.error(str(error))
    out = args.out_dir.expanduser().resolve()
    out.mkdir(parents=True, exist_ok=True)
    render(out, args.samples, frames)


if __name__ == "__main__":
    main()
