#!/usr/bin/env python3
"""Render paired glass hand atlases with an off-axis perspective SDF camera.

    uv run --with numpy --with pillow python3 tools/showcase/generate_virtual_hand.py

All distances are centimetres. In the right hand x runs thumb to little finger,
y runs up the metacarpals, and z points out of the back of the hand. The left
hand reverses x. The camera looks down -z. Only the viewport has y down.
"""

import argparse
from concurrent.futures import ProcessPoolExecutor
from dataclasses import dataclass
import json
import math
import os
from pathlib import Path
import time

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont


OUTPUT = Path(__file__).resolve().parent / "virtual_hand_poses"
HANDS = {"right": 1., "left": -1.}
PREVIEW = (0, 6, 11, 15, 19, 22, 27, 31)
PHASES = {"openToPinch": [0, 11], "cuppedGrabWiggle": [12, 19],
          "twoHandClash": [20, 23], "throwRelease": [24, 31]}
F32 = np.float32

# Wrist, then four landmarks per digit (CMC/MCP/IP/tip for the thumb,
# MCP/PIP/DIP/tip for the other four), in radial-to-ulnar order.
ROOTS = np.array([[-2.08, 2.50, -0.84], [-2.93, 8.22, 0.16],
                  [-0.90, 8.60, 0.36], [1.12, 8.22, 0.14], [2.93, 7.38, -0.46]])
LENGTHS = np.array([[4.3, 3.3, 2.7], [4.2, 2.6, 2.1], [4.7, 3.0, 2.2],
                    [4.3, 2.7, 2.1], [3.4, 2.1, 1.8]])
RADII = np.array([[1.30, 1.02, .86, .65], [.92, .78, .66, .52],
                  [.95, .80, .68, .54], [.89, .75, .64, .50], [.77, .65, .54, .42]])


def unit(v):
    return v / np.linalg.norm(v, axis=-1, keepdims=True)


def ease(t):
    return t * t * (3 - 2 * t)


def smooth(a, b, value):
    return ease(np.clip((value - a) / (b - a), 0, 1))


def finger(fan, flex, twist=0.0):
    """Abduct at the MCP, then curl about the finger's own slightly canted axis."""
    a, b = np.radians([fan, twist])
    along = np.array([np.sin(a), np.cos(a), 0.])
    bend = np.array([np.sin(b)*np.cos(a), -np.sin(b)*np.sin(a), -np.cos(b)])
    f = np.radians(flex)[:, None]
    return np.cos(f)*along + np.sin(f)*bend


def oppose(index_tip, aperture=0.):
    """Solve thumb opposition and flexion in the plane of the two pads.

    On the round distal caps the contact normal fixes the exact centre spacing.
    One angle turns the whole thumb ray and the other couples MCP/IP flexion.
    Newton's 2x2 system has an analytic Jacobian and runs once per pose.
    """
    # Rotate the opposed thumb under both long fingers for a rounded hold.
    normal = unit(np.array([.06, .99, .08] if aperture else [.28, .94, .20]))
    target = index_tip - normal * (RADII[0, 3] + RADII[1, 3] + aperture)
    reach = target - ROOTS[0]
    axis = unit(reach)
    bow = np.array([-.79, 0., -.61])
    bow = unit(bow - axis * (axis @ bow))
    ratios = np.array([1., .15, -1.83])
    angles = np.array([0., .45])
    for _ in range(8):
        a = angles[0] + ratios * angles[1]
        c, s = np.cos(a)*LENGTHS[0], np.sin(a)*LENGTHS[0]
        residual = np.array([c.sum() - np.linalg.norm(reach), s.sum()])
        if np.max(np.abs(residual)) < 1e-11:
            return np.cos(a)[:, None]*axis + np.sin(a)[:, None]*bow
        jac = np.array([[-s.sum(), -s @ ratios], [c.sum(), c @ ratios]])
        angles -= np.linalg.solve(jac, residual)
    raise ValueError("Unreachable thumb contact")


@dataclass
class Pose:
    frame: int
    hand: str
    phase: str
    grip: float
    roll: float
    burst: float
    compression: float
    joints: np.ndarray

    @property
    def sx(self):
        return HANDS[self.hand]

    @property
    def digits(self):
        return self.joints[1:].reshape(5, 4, 3)

    @property
    def inner_pads(self):
        thumb, index = self.digits[:2, 3]
        n = unit(index - thumb)
        return thumb + n*RADII[0, 3], index - n*RADII[1, 3]

    @property
    def focus(self):
        a, b = self.inner_pads
        return (a + b)*.5


def pose_for(frame, hand="right"):
    """Solve the right skeleton once in anatomical coordinates, then reflect it."""
    burst = compression = aperture = 0.
    if frame < 12:
        phase, grip, roll = "open_to_pinch", ease(frame / 11), 0.
        curl = np.array([[14., 74., 121.], [36., 96., 158.],
                         [40., 105., 162.], [44., 120., 169.]])
        closed_fan = np.array([-17., 4., 11., 22.])
        closed_twist = np.array([-6., 22., 18., 16.])
    elif frame < 20:
        phase, grip = "cupped_grab_wiggle", 1.
        roll = (-4, 4, 11, 14, 7, -3, -11, -14)[frame - 12]
        squeeze = .5 - .5*math.cos((frame-12)*math.pi/3)
        aperture = 2.57 - .24*squeeze
        # The middle finger hooks behind the index, leaving the pocket open.
        curl = np.array([[9., 55., 102.], [18., 72., 123.],
                         [28., 89., 147.], [36., 108., 158.]])
        curl += squeeze*np.array([[1., 2., 2.], [1.5, 2., 3.],
                                  [2., 3., 3.], [2., 3., 4.]])
        closed_fan = np.array([-12., -5., 5., 14.])
        closed_twist = np.array([-4., -13., -6., -3.])
    else:
        if frame < 24:
            phase, grip = "two_hand_clash", 1.
            compression = (0., .35, .72, 1.)[frame - 20]
            roll = (-3, -5, -7, -9)[frame - 20]
        else:
            phase = "throw_release"
            i = frame - 24
            grip = (.92, .76, .41, .12, .028, .006, .001, 0.)[i]
            roll = (-12, -7, 2, 12, 17, 14, 9, 6)[i]
            burst = (0., .12, .53, .91, 1., .98, .88, .74)[i]

        # Unwind the throw from the same compressed three-finger hold.
        squeeze = compression if frame < 24 else 1.
        aperture = 1.79 - .24*squeeze
        curl = np.array([[13., 63., 111.], [19., 82., 137.],
                         [32., 95., 151.], [38., 112., 162.]])
        curl += squeeze*np.array([[2., 3., 4.], [2., 4., 4.],
                                  [3., 4., 5.], [3., 5., 5.]])
        closed_fan = np.array([-14., -5., 4., 14.])
        closed_twist = np.array([-4., -13., -7., -4.])

    # Absolute segment flexion angles. Curl increases progressively toward
    # the ulnar edge. Spread abates slightly after the peak of the flick.
    free = np.array([[5., 13., 21.], [7., 16., 24.],
                     [8., 17., 28.], [9., 18., 29.]])
    fan = (1-grip)*np.array([-11., -.8, 9., 21.]) + grip*closed_fan
    fan += burst*np.array([-14., -5., 5., 13.])
    flex = free*(1-grip) + curl*grip - burst*np.array([11., 12., 13.])
    twist = (1-grip)*np.array([0., 5., 5., 4.]) + grip*closed_twist
    axes = [finger(f, angles, t) for f, angles, t in zip(fan, flex, twist)]

    closed_index = ROOTS[1] + LENGTHS[1] @ finger(closed_fan[0], curl[0], closed_twist[0])
    closed = oppose(closed_index, aperture)
    opened = np.array([[-.77, .68, -.22], [-.37, .90, -.32], [.23, .98, -.17]])
    opened[:, 0] -= burst*np.array([.15, .26, .36])
    opened[:, 2] += burst*.12
    thumb = unit((1-grip)*unit(opened) + grip*closed)
    links = LENGTHS[:, :, None]*np.array([thumb, *axes])
    joints = np.zeros((21, 3))
    digits = joints[1:].reshape(5, 4, 3)
    digits[:, 0] = ROOTS
    digits[:, 1:] = ROOTS[:, None] + np.cumsum(links, axis=1)
    joints[:, 0] *= HANDS[hand]
    return Pose(frame, hand, phase, grip, roll, burst, compression, joints)


def rotation(axis, degrees):
    a = math.radians(degrees)
    c, s = math.cos(a), math.sin(a)
    m = np.eye(3)
    i, j = (axis + 1) % 3, (axis + 2) % 3
    m[i, i] = m[j, j] = c
    m[i, j], m[j, i] = -s, s
    return m


class Camera:
    """Off-axis frustum with its principal point at the carpal anchor."""

    def __init__(self, pose):
        p, b = pose.grip, pose.burst
        flick = 4*p*(1-p) if pose.phase == "throw_release" else 0.
        inward = .6 + .4*pose.compression if pose.phase == "two_hand_clash" else 0.
        self.wrist = np.array([.76 - .024*b - .018*flick, .931 - .012*b - .026*flick])
        self.distance = 38.
        pitch = -22 + 28*p + 4*b + 8*flick + 2*math.sin(math.radians(pose.roll*6))
        m = rotation(0, pitch + 5*inward) @ rotation(1, 26 + 6*p - 6*b + 9*inward)
        # Solve in the right-handed reference pose. Reflecting both the hand
        # and camera bases preserves proper rotation, including the axial roll.
        reflect = np.diag([pose.sx, 1., 1.])
        focus = reflect @ pose.focus
        # The held wrist rolls about the wrist-to-contact axis. This keeps
        # the pads locked even when seen through the asymmetric frustum.
        x, y, z = unit(focus)
        skew = np.array([[0, -z, y], [z, 0, -x], [-y, x, 0]])
        a = math.radians(pose.roll)
        m = m @ (np.eye(3) + math.sin(a)*skew + (1-math.cos(a))*(skew @ skew))
        # Track the gesture with the lens, leaving the hand proportions intact.
        target = np.array([.29 - .005*p - .042*b - .008*flick - .057*inward,
                           .276 - .018*p + .012*b - .038*flick + .056*inward])
        if pose.sx < 0:
            self.wrist[0], target[0] = 1-self.wrist[0], 1-target[0]
        screen = (target - self.wrist) * [pose.sx, -1]
        q = m @ focus
        spin = math.atan2(screen[1], screen[0]) - math.atan2(q[1], q[0])
        self.matrix = reflect @ (rotation(2, math.degrees(spin)) @ m) @ reflect
        self.scale = np.linalg.norm(screen) * (1 - q[2]/self.distance) / np.linalg.norm(q[:2])

    def project(self, points):
        v = points @ self.matrix.T
        return self.wrist + (v[..., :2]*[1, -1]) * self.scale / (1 - v[..., 2:]/self.distance)

    def metadata(self, pose):
        gx, gy = map(float, self.project(pose.focus))
        row = dict(frame=pose.frame, file=f"{pose.hand}_{pose.frame:02d}.png",
                   hand=pose.hand, phase=pose.phase, gripAmount=pose.grip,
                   pinchAmount=pose.grip, wristRollDeg=pose.roll,
                   gripX=gx, gripY=gy, pinchX=gx, pinchY=gy)
        for name, point in (("indexTip", pose.digits[1, 3]), ("thumbTip", pose.digits[0, 3]),
                            ("middleTip", pose.digits[2, 3]), ("wrist", pose.joints[0])):
            x, y = self.project(point)
            row[name+"X"], row[name+"Y"] = float(x), float(y)
        return row


class Field:
    """Object-space narrow-band SDF, shared by all rays and lighting probes.

    Bake each analytic primitive only inside its expanded bounds. This keeps
    the cost of a march step independent of the number of bones. The band is
    wider than both the largest blend kernel and the longest AO probe.
    """

    band = 1.98

    def __init__(self, pose, resolution):
        self.sx = F32(pose.sx)
        self.step = F32(np.clip(64 / resolution, .046875, .0625))
        self.inv = F32(1 / self.step)
        points = pose.digits
        extra = np.array([[-4., -5.6, -2.6], [4., 9., 2.6]])
        lo = np.minimum((points - RADII[..., None]).min(axis=(0, 1)), extra[0]) - 1.6
        hi = np.maximum((points + RADII[..., None]).max(axis=(0, 1)), extra[1]) + 1.6
        self.shape = np.ceil((hi - lo)*self.inv).astype(int) + 1
        # Anchor both voxel lattices at the thumb side, even if the bounds
        # span a fractional number of steps.
        if pose.sx < 0:
            lo[0] = hi[0] - (self.shape[0]-1)*self.step
        self.lo = lo.astype(F32)
        self.axes = [F32(start) + np.arange(n, dtype=F32)*self.step
                     for start, n in zip(lo, self.shape)]
        # Keep the empty value beyond the reach of the smooth-min kernels.
        # Clipping before the unions can imprint primitive bounds on the skin.
        self.grid = np.full(tuple(self.shape[::-1]), 3.4, dtype=F32)
        self.sculpt(points)
        np.minimum(self.grid, 1.35, out=self.grid)
        self.flat = self.grid.ravel()
        self.sy = np.int32(self.shape[0])
        self.sz = np.int32(self.shape[0]*self.shape[1])
        self.maximum = (self.shape-1.001).astype(F32)
        a, b = pose.inner_pads
        self.contact = pose.focus.astype(F32) if np.linalg.norm(b-a) < .35 else None
        self.pads = points[:2, 3].astype(F32)

    def region(self, lower, upper, pad=band):
        start = np.maximum(np.floor((lower-pad-self.lo)*self.inv).astype(int), 0)
        end = np.ceil((upper+pad-self.lo)*self.inv).astype(int) + 1
        slices = tuple(slice(a, b) for a, b in zip(start, end))
        x, y, z = (v[s] for v, s in zip(self.axes, slices))
        return self.grid[slices[::-1]], x, y[:, None], z[:, None, None]

    @staticmethod
    def union(dst, d, k, weight=1.):
        """Compact polynomial smooth minimum with width k in centimetres."""
        h = np.maximum(k - np.abs(dst-d), 0.)
        np.minimum(dst, d, out=dst)
        dst -= h*h*(.25/k)*weight

    def cone(self, start, end, r0, r1, k, flatten=1., distal=False, weight=1.):
        """sdRoundCone via the closest sphere on a linear radius sweep."""
        r0, r1 = F32(r0), F32(r1)
        a, b = np.asarray(start, dtype=F32), np.asarray(end, dtype=F32)
        stretch = np.array([flatten, 1., 1.], dtype=F32)
        dst, x, y, z = self.region(np.minimum(a-r0*stretch, b-r1*stretch),
                                   np.maximum(a+r0*stretch, b+r1*stretch),
                                   1.21 if k < .4 else self.band)
        x, y, z = (x-a[0])/flatten, y-a[1], z-a[2]
        ab = (b-a)/stretch
        length = np.linalg.norm(ab)
        ux, uy, uz = ab/length
        slope = (r0-r1)/length
        height = x*ux + y*uy + z*uz
        rho2 = np.maximum(x*x + y*y + z*z - height*height, 0.)
        along = np.clip(height - np.sqrt(rho2)*(slope/np.sqrt(1-slope*slope)), 0., length)
        d = np.sqrt(rho2 + (height-along)**2) + slope*along - r0
        # Blend into the preceding joint only. Opposing distal pads must
        # remain two tangent surfaces, even at a sub-pixel separation.
        if distal:
            weight *= np.clip(1.3 - 2*along/length, 0., 1.)
        self.union(dst, d, k, weight)

    def oval(self, center, radii, k, tilt=0., carve=False):
        """Ellipsoid distance from the implicit level and its gradient."""
        center = np.asarray(center, dtype=F32)
        r = np.asarray(radii, dtype=F32)
        c, s = F32(math.cos(tilt)), F32(math.sin(tilt))
        extent = np.sqrt((rotation(2, -math.degrees(tilt))**2) @ (r*r))
        dst, x, y, z = self.region(center-extent, center+extent)
        x, y, z = x-center[0], y-center[1], z-center[2]
        x, y = x*c - y*s, x*s + y*c
        u, v, w = (x/r[0])**2, (y/r[1])**2, (z/r[2])**2
        level = np.sqrt(u+v+w)
        grad = np.sqrt(u/(r[0]*r[0]) + v/(r[1]*r[1]) + w/(r[2]*r[2]))
        d = (level-1)*level/np.maximum(grad, 1e-7)
        if carve:
            # Smooth difference via max(hand, -oval).
            np.negative(dst, out=dst)
            self.union(dst, d, k)
            np.negative(dst, out=dst)
        else:
            self.union(dst, d, k)

    def sculpt(self, digits):
        sx = self.sx
        # Flattened distal radius/ulna, carpal arch, palmar vault and heel.
        self.cone((.25*sx, -3.6, -.17), (0, 1.85, -.10), 1.95, 1.48, 1.04, 1.52)
        self.oval((-.08*sx, 2.1, -.05), (2.60, 2.85, 1.49), 1.14)
        self.oval((.03*sx, 4.92, .04), (3.49, 3.65, 1.26), 1.22)
        self.oval((-.25*sx, 6.68, .02), (3.68, 1.86, 1.06), .86, -.09*sx)
        self.oval((2.18*sx, 3.59, -.63), (1.10, 3.14, 1.13), .90, .21*sx)
        self.oval((-2.16*sx, .65, -.08), (.50, 1.20, .93), .83, -.13*sx)
        self.oval((2.19*sx, .92, .01), (.51, 1.09, .93), .77, .12*sx)
        for j, (mcp, pip, *_) in enumerate(digits[1:], 1):
            x = mcp[0]
            root = (x*.51, 1.35, .64 - .071*x*x)
            self.cone(root, mcp + (0., -.12, .24), .94, RADII[j, 0]+.025, .71)
            self.oval(mcp + (0., -.12, .42), (.82, 1.06, .75), .35,
                      math.atan2(pip[0]-x, pip[1]-mcp[1]))
            # Interdigital folds recede towards the little finger.
            if j < 4:
                mid = (mcp + digits[j+1, 0])*.5
                self.oval(mid + (0., -.52, -.10), (.83, 1.30, .78), .42, .05*sx)

        # Thenar muscle and oblique first web. Follow the moving thumb MCP.
        cmc, mcp = digits[0, :2]
        self.oval((-1.86*sx, 3.18, -1.), (1.59, 2.64, 1.32), 1.13, -.37*sx)
        self.cone(cmc, mcp, 1.30, 1.02, .98)
        web = .73*mcp + .27*cmc
        self.cone((-2.17*sx, 5.81, -.32), web, .91, .85, .82)
        self.oval((.12*sx, 5.11, -3.32), (2.53, 3.12, 2.28), .53, carve=True)
        for j, digit in enumerate(digits):
            self.digit(j, digit)

    def digit(self, j, joints):
        """Round the skin over flexed bones without moving the landmarks.

        Sweep (x, y, z, radius) along a tangent quadratic at each hinge.
        Distribute the blend over the short sweeps to avoid a bead at every
        tessellation point. The thumb metacarpal already belongs to the palm.
        """
        controls = np.column_stack((joints, RADII[j]))
        first = 1 if j == 0 else 0
        a = controls[first]
        k, weight = (.21 if j == 0 else .26), 1.
        for i in range(first+1, 3):
            mid = controls[i]
            start = mid + (controls[i-1]-mid)*.31
            end = mid + (controls[i+1]-mid)*.31
            self.cone(a[:3], start[:3], a[3], start[3], k, weight=weight)
            a = start
            k, weight = .18, 1/11
            for t in np.linspace(.1, 1., 10):
                b = (1-t)**2*start + 2*t*(1-t)*mid + t*t*end
                b[3] += .021*4*t*(1-t)
                self.cone(a[:3], b[:3], a[3], b[3], k, weight=weight)
                a = b
        self.cone(a[:3], joints[3], a[3], RADII[j, 3], k, distal=True, weight=weight)

    def sample(self, x, y, z):
        distance = self.interpolate(x, y, z)
        if self.contact is not None:
            # A trilinear interpolant of min(a,b) rounds the crease between
            # touching caps. Restore the exact sphere distances at the kiss.
            cx, cy, cz = self.contact
            r2 = (x-cx)**2 + (y-cy)**2 + (z-cz)**2
            near = r2 < .24**2
            if near.any():
                points = np.array([x[near], y[near], z[near]])
                a = points - self.pads[0, :, None]
                b = points - self.pads[1, :, None]
                exact = np.minimum(np.sqrt(dot(a, a))-F32(RADII[0, 3]),
                                   np.sqrt(dot(b, b))-F32(RADII[1, 3]))
                weight = smooth(.24**2, .18**2, r2[near])
                distance[near] += (exact-distance[near])*weight
        return distance

    def interpolate(self, x, y, z):
        """Trilinear SDF at hand coordinates, using contiguous float32 packets."""
        x = np.clip((x-self.lo[0])*self.inv, 0., self.maximum[0])
        y = np.clip((y-self.lo[1])*self.inv, 0., self.maximum[1])
        z = np.clip((z-self.lo[2])*self.inv, 0., self.maximum[2])
        i, j, k = x.astype(np.int32), y.astype(np.int32), z.astype(np.int32)
        x -= i.astype(F32)
        y -= j.astype(F32)
        z -= k.astype(F32)
        base = i + j*self.sy + k*self.sz

        def row(index):
            a = self.flat[index]
            return a + x*(self.flat[index+1]-a)

        a, b = row(base), row(base+self.sy)
        base += self.sz
        c, d = row(base), row(base+self.sy)
        a += y*(b-a)
        return a + z*(c + y*(d-c) - a)


def dot(a, b):
    return a[0]*b[0] + a[1]*b[1] + a[2]*b[2]


def normalized(v):
    return v / np.sqrt(np.maximum(dot(v, v), 1e-12))


def camera_rays(cam, u, v):
    """Factor perspective rays into unit hand-space directions and secants."""
    x = (u-F32(cam.wrist[0])) / F32(cam.scale*cam.distance)
    y = (F32(cam.wrist[1])-v) / F32(cam.scale*cam.distance)
    m = cam.matrix.astype(F32)
    d = np.array([x*a + y*b - c for a, b, c in m.T])
    sec = np.sqrt(1+x*x+y*y)
    return d/sec, sec


def occupied_tiles(field, cam, tiles):
    """Conservative depth brackets for a grid of view cones, dilated two tiles."""
    u = (np.arange(tiles, dtype=F32)+.5)/tiles
    x, y = np.meshgrid(u, u)
    d, sec = camera_rays(cam, x.ravel(), y.ravel())
    eye = (cam.distance*cam.matrix[2]).astype(F32)
    near = np.full(sec.shape, np.inf, dtype=F32)
    far = -near
    # Half the diagonal at the far side of the hand, plus half a depth step.
    radius = .17 + 1.1/(tiles*cam.scale)
    for t in np.arange(cam.distance-16, cam.distance+24, .30, dtype=F32):
        pos = eye[:, None] + d*(sec*t)
        close = field.sample(*pos) < radius
        np.minimum(near, t, out=near, where=close)
        np.maximum(far, t, out=far, where=close)

    def expand(depth):
        plane = np.pad(depth.reshape(tiles, tiles), 2, constant_values=np.inf)
        return np.lib.stride_tricks.sliding_window_view(plane, (5, 5)).min(axis=(2, 3))

    return expand(near)-.24, -expand(-far)+.24


def trace(field, eye, direction, t, end, epsilon):
    """Sphere trace the front interface, dropping converged and escaped rays."""
    active = np.arange(t.size, dtype=np.int32)
    depth = np.zeros_like(t)
    dx, dy, dz = direction
    iteration = 0
    while active.size:
        dist = field.sample(eye[0]+dx*t, eye[1]+dy*t, eye[2]+dz*t)
        hit = dist <= epsilon
        if hit.any():
            depth[active[hit]] = t[hit] + np.minimum(dist[hit], 0.)
        # At grazing angles a ray can skim one phalanx for a long time
        # before hitting a second one. March through the whole bracket.
        minimum = epsilon*3 if iteration < 30 else .025
        t += np.maximum(dist*.84, minimum)
        iteration += 1
        keep = (~hit) & (t < end)
        if not keep.any():
            break
        if not keep.all():
            active = active[keep]
            dx, dy, dz = dx[keep], dy[keep], dz[keep]
            t, end = t[keep], end[keep]
    return depth


def surface(field, point, view):
    """Tetrahedral gradient, four outward AO probes and refracted path length."""
    x, y, z = point
    h = field.step*.82
    # Reflect the stencil too, so paired normals sample the same four points.
    hx = field.sx*h
    a = field.sample(x+hx, y-h, z-h)
    b = field.sample(x-hx, y-h, z+h)
    c = field.sample(x-hx, y+h, z-h)
    d = field.sample(x+hx, y+h, z+h)
    n = normalized(np.array([field.sx*(a-b-c+d), -a-b+c+d, -a+b-c+d]))
    nv = np.clip(dot(n, view), 0., 1.)
    occlusion = 0.
    for height, weight in ((.13, .32), (.32, .29), (.64, .24), (1.16, .15)):
        dist = field.sample(*(point + height*n))
        occlusion += weight*np.maximum(1-dist/height, 0.)
    ao = np.clip(1-1.5*occlusion, .12, 1.)

    eta = .78
    inside = -eta*view - (np.sqrt(1-eta*eta*(1-nv*nv))-eta*nv)*n
    # Integrate only the first contiguous layer. A second finger behind
    # a gap must not increase the optical thickness of the first one.
    depth, trans = 0., 1.
    for length, width in ((.30, .60), (.89, .58), (1.50, .64), (2.17, .70), (2.95, .86)):
        dist = field.sample(*(point + length*inside))
        trans = np.minimum(trans, smooth(-.5, .5, -dist/width))
        depth += width*trans
    return n, nv, ao, depth


def gaussian(x):
    return np.exp(-x*x)


def accents(pose, point, nv, pixel):
    """Etch finite, anti-aliased sections of the actual joint planes."""
    line = np.zeros_like(nv)
    sigma = .018 + .30*pixel/np.maximum(nv, .24)
    for j, digit in enumerate(pose.digits):
        links = unit(np.diff(digit, axis=0))
        for k in range(int(j == 0), 3):
            center = digit[k].copy()
            axis = links[k-1] + links[k] if k else links[0]
            if not k:
                center += axis*.47
            delta = point - center.astype(F32)[:, None]
            distance = dot(delta, unit(axis).astype(F32))
            radius = RADII[j, k]
            gate = smooth(2.6, 1.46, dot(delta, delta)/F32(radius*radius))
            ink = gaussian(distance/sigma)*(.020/sigma) + .125*gaussian(distance/.082)
            np.maximum(line, ink*gate, out=line)
    x, y, z = point
    band = y - 1.37 - .065*x*x + .045*z
    cuff = gaussian(band/(sigma+.014)) + .31*gaussian(band/.125)
    return np.clip(1.2*line + .9*cuff, 0., 1.)


def rgb(r, g, b):
    return np.array([[r], [g], [b]], dtype=F32)/255.


def shade(field, pose, cam, point, view, pixel):
    n, nv, ao, thickness = surface(field, point, view)
    fresnel = (1-nv)**2.2
    # The room stays fixed. Transform the same three lights into each hand.
    sky = (cam.matrix.T @ unit(np.array([-.63, .74, .51]))).astype(F32)[:, None]
    key = (cam.matrix.T @ unit(np.array([-.78, .57, .33]))).astype(F32)[:, None]
    edge = (cam.matrix.T @ unit(np.array([.91, .28, -.38]))).astype(F32)[:, None]
    diff = smooth(-.54, .99, dot(n, sky))
    bounce = np.maximum(dot(n, edge), 0.)
    half = np.clip(dot(n, normalized(view+key)), 0., 1.)
    spec = .61*half**55 + .61*half**310
    sheen = np.maximum(dot(n, normalized(view+edge)), 0.)**36
    # A broad cool sky reflection and a narrow secondary internal reflection
    # separate the glass silhouette from the pearl suspended in the volume.
    mist = 1-np.exp(-.59*thickness)
    reflection = 2*nv*dot(n, sky) - dot(view, sky)
    strip = gaussian((reflection-.38)/.145)*smooth(.34, .89, diff)
    inner = gaussian((nv-.49)/.09)*(.27 + .29*bounce)
    color = rgb(9, 39, 84) + rgb(16, 54, 83)*(.30 + .70*mist)
    color += rgb(127, 123, 94)*(diff**1.36*(.81+.19*mist))
    color += rgb(18, 64, 94)*bounce + rgb(43, 55, 61)*strip
    color *= (.25 + .75*ao)
    distance = -dot(point, cam.matrix[2].astype(F32)[:, None])
    haze = smooth(1., 9., distance)
    color += (rgb(32, 91, 149)-color)*haze*(.21+.15*pose.grip)
    color += (rgb(255, 232, 184) - color)*spec*ao
    color += (rgb(201, 248, 255) - color)*(.76*sheen + inner)
    rim = np.clip(2.5*fresnel + .12*(1-nv)**.9, 0., 1.)
    ice = rgb(120, 228, 255) + rgb(124, 24, 0)*smooth(.34, .74, fresnel)
    color += (ice - color)*rim
    second = gaussian((nv-.695)/.042)*(.11+.28*diff+.08*bounce)*ao
    color += (rgb(178, 243, 255)-color)*second
    lateral = dot(n, cam.matrix[0].astype(F32)[:, None])
    strand = gaussian((lateral+.52)/.075)*smooth(0., .65, diff)*ao
    color += (rgb(251, 243, 218)-color)*strand*.54
    # Keep the cerulean reflection broader than its high-opacity edge. A
    # fifth-power Fresnel leaves even foreshortened finger centres translucent.
    alpha = .272 + .073*mist + .026*(1-diff) + .068*(1-ao)
    opacity = 5*(1-nv)**5 + .24*spec + .11*sheen + .12*inner
    alpha += (.932-alpha)*np.clip(opacity, 0., 1.)

    rings = accents(pose, point, nv, pixel)
    color += (rgb(234, 254, 255)-color)*rings
    alpha += (.936-alpha)*rings

    # Light the inward-facing cap of each supporting digit. The middle pad
    # contributes only a faint reflection when wrapped around an object.
    warm = np.zeros_like(nv)
    tip = np.zeros_like(nv)
    pads = pose.inner_pads
    if pose.phase in ("cupped_grab_wiggle", "two_hand_clash"):
        middle = pose.digits[2, 3]
        pads += (middle + RADII[2, 3]*unit(pose.focus-middle),)
    for j, center in enumerate(pose.digits[:, -1]):
        delta = point-center.astype(F32)[:, None]
        d2 = np.maximum(dot(delta, delta)-F32(RADII[j, 3]**2), 0.)
        tip = np.maximum(tip, np.exp(-d2/1.18))
        if j < len(pads):
            offset = point-pads[j].astype(F32)[:, None]
            falloff = np.exp(-dot(offset, offset)/.86)
            np.maximum(warm, falloff*(.36 if j == 2 else 1.), out=warm)
    color += rgb(20, 24, 21)*tip*(1-rim)
    warm *= pose.grip**1.4
    gold = rgb(255, 178, 65) + rgb(0, 65, 145)*np.clip(.25*tip+.53*rim+.5*spec, 0., 1.)
    color += (gold-color)*warm
    alpha += np.maximum(.69-alpha, 0.)*warm
    glow = np.clip(.79*rim + .62*rings + .21*sheen + .25*spec, 0., 1.)*(1-warm)
    fade = smooth(-1.25, 1.53, point[1])
    alpha *= fade
    return np.vstack((np.clip(color, 0., 1.)*alpha, alpha, glow*fade, warm*fade))


def over(light, alpha, target):
    """Source-over into premultiplied RGBA."""
    target *= 1-alpha
    target[:3] += light.reshape(3, 1, 1)*alpha
    target[3] += alpha


def contact_light(pose, cam, pixels, depth):
    """Integrate spherical Gaussian emission along perspective camera rays.

    The line integral over a 3D Gaussian is a Gaussian of the perpendicular
    distance to the ray. Attenuate light behind the first glass interface.
    """
    if pose.phase == "two_hand_clash":
        sources = pose.inner_pads
        power = .65 + .2*pose.compression
    elif pose.phase == "open_to_pinch" and pose.grip > .9:
        sources = (pose.focus,)
        power = smooth(.9, 1., pose.grip)
    else:
        # No free-space emission in the cradle. Keep its centre transparent.
        return
    size = pixels.shape[-1]
    cx, cy = cam.project(pose.focus)*size
    radius = math.ceil(cam.scale*size*3.8)
    x0, y0 = max(0, int(cx)-radius), max(0, int(cy)-radius)
    x1, y1 = min(size, int(cx)+radius+1), min(size, int(cy)+radius+1)
    x = (np.arange(x0, x1, dtype=F32)+.5)/size
    y = (np.arange(y0, y1, dtype=F32)+.5)/size
    rays, _ = camera_rays(cam, *np.meshgrid(x, y))
    first = depth[y0:y1, x0:x1]
    target = pixels[:4, y0:y1, x0:x1]
    for center in sources:
        source = (center - cam.matrix[2]*cam.distance).astype(F32)[:, None, None]
        along = dot(source, rays)
        offset = source - rays*along
        d2 = dot(offset, offset)
        visibility = np.where(first > 0, np.exp(-.33*np.maximum(along-first, 0.)), 1.)
        energy = F32(power)*visibility*(1-target[3])
        over(rgb(255, 185, 76), energy*.18*np.exp(-d2/.74), target)
        over(rgb(255, 221, 130), energy*.36*np.exp(-d2/.16), target)
        over(rgb(255, 253, 228), energy*.68*np.exp(-d2/.043), target)


def resolve(pixels, size, ssaa, sx):
    # Filter in premultiplied space. Do not quantize low-alpha colours until
    # after unpremultiplication, or the fade will acquire a black fringe.
    if ssaa > 1:
        pixels = pixels.reshape(6, size, ssaa, size, ssaa).mean(axis=(2, 4))
    rgba = pixels[:4]
    for signal, light, spread, strength in (
        (pixels[4], rgb(146, 231, 255), 3.75, .28),
        (pixels[5], rgb(255, 196, 87), 5.5, .32),
    ):
        blur = Image.fromarray(np.uint8(signal*255)).filter(
            ImageFilter.GaussianBlur(spread*size/512))
        halo = np.asarray(blur, dtype=F32)*(strength/255.)
        over(light, halo*(1-rgba[3]), rgba)

    # The soft local cuff dissolve is backed by an optical falloff, including
    # scattered light, before the bottom edge and the side of the wrist.
    uv = (np.arange(size, dtype=F32)+.5)/size
    side = smooth(.986, .914, uv) if sx > 0 else smooth(.014, .086, uv)
    rgba *= smooth(.977, .823, uv)[:, None]*side[None, :]
    alpha = rgba[3]
    np.divide(rgba[:3], alpha, out=rgba[:3], where=alpha > 0.)
    data = np.rint(np.clip(rgba, 0., 1.)*255.).astype(np.uint8)
    data[:3, data[3] == 0] = 0
    return Image.fromarray(np.ascontiguousarray(data.transpose(1, 2, 0)))


def render(frame, size, ssaa, hand="right"):
    pose = pose_for(frame, hand)
    cam = Camera(pose)
    n = size*ssaa
    field = Field(pose, n)
    tiles = min(n, 64)
    near, far = occupied_tiles(field, cam, tiles)
    tile = np.minimum(((np.arange(n)+.5)*(tiles/n)).astype(np.int32), tiles-1)
    occupied = np.isfinite(near)[tile[:, None], tile]
    y, x = np.nonzero(occupied)
    pixels = np.zeros((6, n*n), dtype=F32)
    depth = np.zeros(n*n, dtype=F32)
    eye = (cam.distance*cam.matrix[2]).astype(F32)
    pixel = 1/(cam.scale*n)
    packet = 16384
    for start in range(0, len(x), packet):
        ix, iy = x[start:start+packet], y[start:start+packet]
        uv = (tile[iy], tile[ix])
        ray, sec = camera_rays(cam, (ix.astype(F32)+.5)/n, (iy.astype(F32)+.5)/n)
        t = trace(field, eye, ray, near[uv]*sec, far[uv]*sec, min(.007, .17*pixel))
        ok = t > 0.
        if not ok.any():
            continue
        indices = iy[ok]*n + ix[ok]
        view = -np.ascontiguousarray(ray[:, ok])
        point = eye[:, None] - view*t[ok]
        depth[indices] = t[ok]
        pixels[:, indices] = shade(field, pose, cam, point, view, pixel)
    pixels = pixels.reshape(6, n, n)
    contact_light(pose, cam, pixels, depth.reshape(n, n))
    return resolve(pixels, size, ssaa, pose.sx), cam.metadata(pose)


def render_job(job):
    hand, frame, size, ssaa, output, preview = job
    image, row = render(frame, size, ssaa, hand)
    if output is not None:
        image.save(output / row["file"], compress_level=3)
    return (hand, frame), row, image if preview else None


def crosshair(draw, x, y):
    """Keep the actual contact pixel visible between the four arms."""
    for color, width in (("#101926", 4), ("#FFFFFF", 2)):
        for dx, dy in ((0, -1), (1, 0), (0, 1), (-1, 0)):
            draw.line((x+3*dx, y+3*dy, x+11*dx, y+11*dy), color, width)


def qa_sheet(results):
    """Composite each matched pair over the two opaque room colours."""
    side = min(320, max(256, results["left", PREVIEW[0]][1].width))
    footer, gap, banner = 76, 16, 64
    card = 2*side
    width = 4*card + 5*gap
    section = banner + 2*(side+footer+gap)
    sheet = Image.new("RGB", (width, 2*section))
    draw = ImageDraw.Draw(sheet)
    heading = ImageFont.load_default(size=25)
    title = ImageFont.load_default(size=18)
    label = ImageFont.load_default(size=16)
    for row, (name, room, canvas, panel, ink, accent) in enumerate((
        ("Dark Night", "#1B1816", "#0D141E", "#1D2A39", "#F4FCFF", "#80E5FF"),
        ("Bright Day", "#C8C2B8", "#E3E7EA", "#F6F8FA", "#182432", "#125779")
    )):
        start = row*section
        draw.rectangle((0, start, width-1, start+section-1), canvas)
        draw.text((gap, start+32), name, ink, font=heading, anchor="lm")
        draw.text((gap+155, start+33), room, accent, font=title, anchor="lm")
        draw.text((width-gap, start+32), "Left  /  Right      +  Grip center     (x, y) from top left",
                  ink, font=title, anchor="rm")
        for i, frame in enumerate(PREVIEW):
            x = gap + (i % 4)*(card+gap)
            y = start + banner + (i // 4)*(side+footer+gap)
            top = y+side
            draw.rectangle((x, top, x+card-1, top+footer-1), panel)
            data = results["right", frame][0]
            draw.text((x+14, top+21), f"{frame:02d}    {data['phase']}", ink, font=title, anchor="lm")
            draw.text((x+card-14, top+21),
                      f"Grip  {data['gripAmount']:.3f}      Roll  {data['wristRollDeg']:+.0f}°",
                      ink, font=label, anchor="rm")
            for col, hand in enumerate(("left", "right")):
                entry, rgba = results[hand, frame]
                image = Image.alpha_composite(Image.new("RGBA", rgba.size, room), rgba)
                left = x + col*side
                sheet.paste(image.convert("RGB").resize((side, side), Image.Resampling.LANCZOS),
                            (left, y))
                px, py = entry["gripX"], entry["gripY"]
                crosshair(draw, left+round(px*side-.5), y+round(py*side-.5))
                draw.text((left+side//2, top+53), f"{hand[0].upper()}   ({px:.4f}, {py:.4f})",
                          accent, font=label, anchor="mm")
            draw.line((x+side, y, x+side, top-1), canvas)
    return sheet


def hand_list(value):
    hands = list(dict.fromkeys(s.strip().lower() for s in value.split(",")))
    if not all(hand in HANDS for hand in hands):
        raise argparse.ArgumentTypeError("expected right, left or right,left")
    return hands


def frame_list(value):
    try:
        frames = list(dict.fromkeys(int(s.strip()) for s in value.split(",")))
    except ValueError as exc:
        raise argparse.ArgumentTypeError("expected comma-separated frame numbers") from exc
    if not all(0 <= f < 32 for f in frames):
        raise argparse.ArgumentTypeError("frame numbers must be in 0..31")
    return frames


def positive(value):
    n = int(value)
    if n < 1:
        raise argparse.ArgumentTypeError("expected a positive integer")
    return n


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out-dir", type=Path, default=OUTPUT)
    parser.add_argument("--size", type=positive, default=512)
    parser.add_argument("--ssaa", type=positive, default=2)
    parser.add_argument("--hands", type=hand_list, default="right,left",
                        help="comma-separated hands to export (default: right,left)")
    parser.add_argument("--frames", type=frame_list, default=list(range(32)),
                        help="comma-separated frame indices in 0..31")
    parser.add_argument("--workers", type=positive, default=min(os.cpu_count() or 4, 10))
    parser.add_argument("--qa-sheet", type=Path, metavar="PNG",
                        help="eight matched left/right pairs on night and day backgrounds")
    args = parser.parse_args()
    start = time.perf_counter()
    args.out_dir.mkdir(parents=True, exist_ok=True)
    # An optional sheet may require extra poses. Keep those in memory only,
    # leaving the output manifest and files scoped to the requested frames.
    requested = [(hand, f) for f in args.frames for hand in args.hands]
    preview = [(hand, f) for f in PREVIEW for hand in HANDS] if args.qa_sheet else []
    jobs = [(hand, f, args.size, args.ssaa, args.out_dir if (hand, f) in requested else None,
             (hand, f) in preview) for hand, f in dict.fromkeys(requested + preview)]
    workers = min(args.workers, len(jobs))
    with ProcessPoolExecutor(max_workers=workers) as pool:
        results = {i: (row, image) for i, row, image in pool.map(render_job, jobs)}
    metadata = dict(version=2, width=args.size, height=args.size, coordinateOrigin="top-left",
                    frameCount=len(args.frames), phases=PHASES)
    for hand in HANDS:
        metadata[hand] = [results[hand, f][0] for f in args.frames if hand in args.hands]
    (args.out_dir / "metadata.json").write_text(json.dumps(metadata, indent=2)+"\n",
                                                encoding="utf-8")
    if args.qa_sheet:
        args.qa_sheet.parent.mkdir(parents=True, exist_ok=True)
        qa_sheet(results).save(args.qa_sheet, format="PNG")
    elapsed = time.perf_counter()-start
    print(f"Rendered {len(jobs)} poses in {elapsed:.2f}s with {workers} workers. "
          f"Saved {len(requested)} frames and metadata in {args.out_dir}")


if __name__ == "__main__":
    main()
