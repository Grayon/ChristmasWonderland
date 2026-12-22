#!/usr/bin/env python3
"""Night-lit GLB inspection sheets, using only the Python standard library.

Run with --heroes (default), --v2 for room decor, --v4 for the hearth and
creatures, or pass GLB paths / stems. Use --posed to exercise the joints.
With --out FILE, write just one PNG and skip the default preview directory.
"""
import argparse
import json
import math
from math import ceil, cos, floor, radians, sin, sqrt
from pathlib import Path
import struct
import zlib

HERE = Path(__file__).resolve().parent
MODELS = HERE.parent / "app/src/main/assets/models"
OUT = HERE / "_preview"
HEROES = ("prop_glowing_tree", "prop_xmas_tree", "decor_snow_drift",
          "prop_fireplace", "prop_gift_box", "prop_gingerbread_house")
V2_HEROES = ("decor_ceiling_garland", "decor_ledge_snow", "decor_floor_snow_blanket",
             "prop_fireplace", "prop_reindeer")
V4_HEROES = ("prop_fireplace", "prop_reindeer", "prop_arctic_fox", "prop_penguin",
             "prop_snowman", "prop_christmas_elf")
TEST_POSE = {
    "head": (-6,18,-5), "tail": (0,25,0),
    "leg_fl": (-30,0,0), "leg_fr": (30,0,0), "leg_bl": (30,0,0), "leg_br": (-30,0,0),
    "leg_l": (-30,0,0), "leg_r": (30,0,0), "foot_l": (-22,0,0), "foot_r": (18,0,0),
    "wing_l": (0,0,32), "wing_r": (0,0,-32), "arm_l": (32,0,0), "arm_r": (-32,0,0),
}
VIEWS = (("FRONT +Z", 0, 0), ("SIDE +X", 90, 0), ("TOP +Y", 0, 90), ("3/4 VIEW", 32, 22))
W, H, AA = 672, 504, 2
SHADOW = 640
GOLD, WHITE, MUTED = (249, 193, 106), (237, 243, 250), (158, 176, 195)


def dot(a, b):
    return a[0]*b[0]+a[1]*b[1]+a[2]*b[2]


def unit(a):
    length = sqrt(dot(a, a))
    return tuple(x/length for x in a)


def halfway(a, b):
    return unit(tuple(x+y for x,y in zip(a,b)))


def basis(yaw, pitch):
    a, b = radians(yaw), radians(pitch)
    return ((cos(a),0,-sin(a)), (-sin(a)*sin(b),cos(b),-cos(a)*sin(b)),
            (sin(a)*cos(b),sin(b),cos(a)*cos(b)))


IDENTITY = ((1,0,0),(0,1,0),(0,0,1))


def transform(matrix, vector):
    return tuple(dot(row,vector) for row in matrix)


def multiply(a, b):
    columns = tuple(zip(*b))
    return tuple(tuple(dot(row,col) for col in columns) for row in a)


def translate(p, t):
    return tuple(x+y for x,y in zip(p,t))


def normal_matrix(m):
    # Cofactors give the inverse transpose up to a common scale. Keep the
    # determinant sign for mirrored instances and normalize after transforming.
    def cross(a,b):
        return a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]
    cof = (cross(m[1],m[2]),cross(m[2],m[0]),cross(m[0],m[1]))
    det = dot(m[0],cof[0])
    if det==0:
        raise ValueError("Singular node transform")
    return tuple(tuple(v/det for v in row) for row in cof),det<0


def node_transform(node, angles):
    """Return a row-major linear transform and translation for T R Rx Ry Rz S."""
    if "matrix" in node:
        m = node["matrix"]  # glTF stores matrices in column-major order.
        linear = tuple(tuple(m[i+4*j] for j in range(3)) for i in range(3))
        t = m[12:15]
        if not angles:
            return linear,t
        scale = [math.hypot(*col) for col in zip(*linear)]
        if normal_matrix(linear)[1]:
            scale[0] *= -1
        rotation = tuple(tuple(v/s for v,s in zip(row,scale)) for row in linear)
    else:
        t = node.get("translation",(0,0,0))
        scale = node.get("scale",(1,1,1))
        x,y,z,w = node.get("rotation",(0,0,0,1))
        rotation = ((1-2*(y*y+z*z), 2*(x*y-z*w), 2*(x*z+y*w)),
                    (2*(x*y+z*w), 1-2*(x*x+z*z), 2*(y*z-x*w)),
                    (2*(x*z-y*w), 2*(y*z+x*w), 1-2*(x*x+y*y)))
    if angles:
        x,y,z = map(radians,angles)
        rx = ((1,0,0),(0,cos(x),-sin(x)),(0,sin(x),cos(x)))
        ry = ((cos(y),0,sin(y)),(0,1,0),(-sin(y),0,cos(y)))
        rz = ((cos(z),-sin(z),0),(sin(z),cos(z),0),(0,0,1))
        rotation = multiply(rotation,multiply(rx,multiply(ry,rz)))
    return tuple(tuple(v*s for v,s in zip(row,scale)) for row in rotation),t


class Model:
    def __init__(self, path, pose=None):
        data = path.read_bytes()
        self.name, self.size = path.stem, len(data)
        magic, version, size, length, tag = struct.unpack_from("<4sIII4s",data)
        if (magic,version,size,tag)!=(b"glTF",2,len(data),b"JSON"):
            raise ValueError(f"{path}: invalid GLB 2.0 header")
        doc = json.loads(data[20:20+length])
        n, kind = struct.unpack_from("<I4s",data,20+length)
        buf = memoryview(data)[28+length:]
        if kind!=b"BIN\0" or n!=len(buf):
            raise ValueError(f"{path}: invalid BIN chunk")

        def read(index):
            a = doc["accessors"][index]
            v = doc["bufferViews"][a["bufferView"]]
            fmt = {5121:"B",5123:"H",5125:"I",5126:"f"}[a["componentType"]]
            width = {"SCALAR":1,"VEC3":3,"VEC4":4}[a["type"]]
            unpack = struct.Struct("<"+str(width)+fmt)
            start = v.get("byteOffset",0)+a.get("byteOffset",0)
            stride = v.get("byteStride",unpack.size)
            rows = [unpack.unpack_from(buf,start+i*stride) for i in range(a["count"])]
            if a.get("normalized"):
                scale = (1 << (8*struct.calcsize(fmt)))-1
                return [tuple(x/scale for x in row) for row in rows]
            return rows

        self.points, self.normals, self.colors, self.faces = [], [], [], []
        pose = pose or {}

        def visit(index, parent, origin):
            node = doc["nodes"][index]
            local,offset = node_transform(node,pose.get(node.get("name")))
            linear = multiply(parent,local)
            t = translate(transform(parent,offset),origin)
            if "mesh" in node:
                append_mesh(doc["meshes"][node["mesh"]],linear,t)
            for child in node.get("children",()):
                visit(child,linear,t)

        def append_mesh(mesh,linear,t):
            if not self.points:
                self.pivot = mesh.get("extras",{}).get("pivot","bottom_center")
            normal,mirror = normal_matrix(linear)
            for prim in mesh["primitives"]:
                if prim.get("mode",4)!=4:
                    raise ValueError("Expected a triangle mesh")
                mat = doc["materials"][prim["material"]]
                pbr = mat["pbrMetallicRoughness"]
                r,g,b,alpha = pbr.get("baseColorFactor",[1]*4)
                mode = mat.get("alphaMode","OPAQUE")
                if mode=="MASK" and alpha<mat.get("alphaCutoff",.5):
                    continue
                material = (pbr.get("metallicFactor",1),pbr.get("roughnessFactor",1),
                            *mat.get("emissiveFactor",(0,0,0)),alpha if mode=="BLEND" else 1)
                offset = len(self.points)
                attrs = prim["attributes"]
                self.points.extend(translate(transform(linear,p),t) for p in read(attrs["POSITION"]))
                self.normals.extend(unit(transform(normal,n)) for n in read(attrs["NORMAL"]))
                self.colors.extend((r*c[0],g*c[1],b*c[2]) for c in read(attrs["COLOR_0"]))
                indices = [i+offset for i, in read(prim["indices"])]
                self.faces.extend((i,k,j,material) if mirror else (i,j,k,material)
                                  for i,j,k in zip(*[iter(indices)]*3))
        for root in doc["scenes"][doc.get("scene",0)]["nodes"]:
            visit(root,IDENTITY,(0,0,0))
        axes = list(zip(*self.points))
        lo,hi = tuple(map(min,axes)),tuple(map(max,axes))
        self.extent = tuple(y-x for x,y in zip(lo,hi))
        self.center = tuple((x+y)/2 for x,y in zip(lo,hi))
        self.points = [tuple(x-y for x,y in zip(p,self.center)) for p in self.points]
        self.dims = " X ".join(str(round(x*1000)) for x in self.extent)+" MM"
        self.stats = f"{len(self.faces):,} TRIS   /   {self.size:,} BYTES"


class Camera:
    def __init__(self, model, yaw, pitch, width, height, margin, perspective=False):
        self.right,self.up,self.eye = basis(yaw,pitch)
        self.distance = 3.25*max(model.extent) if perspective else 0
        xyz = [self.project(p) for p in model.points]
        x,y,_ = zip(*xyz)
        self.scale = min((width-2*margin)/(max(x)-min(x)), (height-2*margin)/(max(y)-min(y)))
        self.cx = width*.5-(max(x)+min(x))*.5*self.scale
        self.cy = height*.5+(max(y)+min(y))*.5*self.scale
        self.points = [(self.cx+u*self.scale,self.cy-v*self.scale,z) for u,v,z in xyz]

    def project(self,p):
        x,y,z = dot(self.right,p),dot(self.up,p),dot(self.eye,p)
        if self.distance:
            w = self.distance/(self.distance-z)
            return x*w,y*w,w  # Reciprocal camera depth, up to a constant
        return x,y,z


def raster(points, faces, width, height, shade=None):
    """Cull backfaces, walk spans at sample centres and defer expensive shading.
    Transparent triangles composite far to near against the opaque depth buffer.
    """
    depth = [-math.inf]*(width*height)
    owner = [-1]*(width*height) if shade else None
    blend = []
    for face_id,(i,j,k,mat) in enumerate(faces):
        if mat[-1]<1:
            if shade:
                blend.append((sum(points[q][2] for q in (i,j,k)),face_id))
            continue
        x0,y0,z0 = points[i]
        x1,y1,z1 = points[j]
        x2,y2,z2 = points[k]
        ax,ay,bx,by = x1-x0,y1-y0,x2-x0,y2-y0
        area = ax*by-ay*bx
        if area>=-1e-9:  # screen-space Y runs down
            continue
        dzdx = ((z1-z0)*by-(z2-z0)*ay)/area
        dzdy = ((z2-z0)*ax-(z1-z0)*bx)/area
        v0,v1,v2 = sorted(((y0,x0),(y1,x1),(y2,x2)))
        for (l,x),(h,u) in ((v0,v1),(v1,v2)):
            first, stop = max(0,ceil(l-.5)),min(height,ceil(h-.5))
            if first>=stop:
                continue
            da = (v2[1]-v0[1])/(v2[0]-v0[0])
            db = (u-x)/(h-l)
            for y in range(first,stop):
                a = v0[1]+(y+.5-v0[0])*da
                b = x+(y+.5-l)*db
                if b<a:
                    a,b = b,a
                left,right = max(0,ceil(a-.5)),min(width,ceil(b-.5))
                w = z0+(y+.5-y0)*dzdy+(left+.5-x0)*dzdx
                row = y*width
                for idx in range(row+left,row+right):
                    if w>depth[idx]:
                        depth[idx] = w
                        if owner is not None:
                            owner[idx] = face_id
                    w += dzdx
    if not shade:
        return depth

    # Bucket visible samples by triangle to reuse the interpolation constants.
    buckets = [[] for _ in faces]
    for idx,face_id in enumerate(owner):
        if face_id>=0:
            buckets[face_id].append(idx)
    for face_id,indices in enumerate(buckets):
        if indices:
            shade(faces[face_id],indices,depth)
    for _,face_id in sorted(blend):
        face = faces[face_id]
        corners = [points[t] for t in face[:3]]
        x,y,_ = zip(*corners)
        indices = (v*width+u for v in range(max(0,ceil(min(y)-.5)),min(height,ceil(max(y)-.5)))
                   for u in range(max(0,ceil(min(x)-.5)),min(width,ceil(max(x)-.5))))
        shade(face,indices,depth)


def tone(v):
    return round(255*min(1,v/(1+.35*v))**(1/2.2))


# Linear lookup avoids repeated gamma exponentiation for each subpixel.
LUT = bytes(tone(i/4096) for i in range(8193))
LINEAR = [(v/255)**2.2/(1-.35*(v/255)**2.2) for v in range(256)]


def backdrop(model, camera, width, height):
    """Project a y=0 grid with a soft contact footprint. In the two horizontal
    orthographic elevations, the plane collapses to a ruled baseline.
    """
    pixels = bytearray()
    sx,sy,sz = model.extent
    dist = camera.distance
    base = -model.center[1]
    scale, cx, cy = camera.scale/AA, camera.cx/AA, camera.cy/AA
    pitch = camera.eye[1]
    grid = max(sx,sz)/6
    supported = model.pivot in ("bottom_center","ledge_top")
    for j in range(height):
        y = (cy-j-.5)/scale
        if dist:
            ratio = (dist*pitch-base)/(dist*pitch-y*camera.up[1]) if y*camera.up[1]<dist*pitch else -1
            away = y*ratio
            near = dist*(1-ratio)
        elif pitch>.99:
            ratio,away,near = 1,y,base
        else:
            ratio,away,near = 0,0,0
        fall = 1-((j-height*.48)/(height*.68))**2
        for i in range(width):
            x = (i+.5-cx)/scale
            u = (i+.5)/width
            light = 12*fall*(1-(u-.5)**2*2.75)
            line = shadow = warm = 0
            if supported and ratio>0:
                dx = x*ratio*camera.right[0]+away*camera.up[0]+near*camera.eye[0]+model.center[0]
                dz = x*ratio*camera.right[2]+away*camera.up[2]+near*camera.eye[2]+model.center[2]
                d = (dx/sx)**2+(dz/sz)**2
                fade = max(0,1-d*.48)
                gx,gz = abs(dx/grid-round(dx/grid)),abs(dz/grid-round(dz/grid))
                line = 15*fade*max(0,1-min(gx,gz)*grid*scale/ratio*.86)
                warm = 8*fade
                shadow = 19*max(0,1-d*2.85)**2
            elif supported and not pitch and not dist:
                offset = (base-y)*scale
                if offset>=-1:
                    line = max(0,1-abs(offset))*(78 if model.pivot=="ledge_top" else 21)
                    if offset>0:
                        warm = 7*max(0,1-offset/60)
                        tick = abs(x/grid-round(x/grid))*grid*scale
                        line += max(0,1-tick)*max(0,1-offset/8)*13
                        if model.pivot!="ledge_top":
                            shadow = max(0,1-abs(x)/sx*1.64)*max(0,1-offset/10)*21
            v = light+line-shadow
            pixels.extend((max(4,int(13+v+warm)),max(6,int(18+v+warm*.53)),max(9,int(29+v+warm*.32))))
    return pixels


def render(model, view, light, shadow, panel_width=W, panel_height=H, margin=47):
    _,yaw,pitch = view
    width,height = panel_width*AA,panel_height*AA
    cam = Camera(model,yaw,pitch,width,height,AA*margin,perspective=pitch==22)
    pixels = backdrop(model,cam,panel_width,panel_height)
    samples = [None]*(width*height)
    key = light.eye
    rim = unit((.83,.42,-.51))
    hx,hy,hz = halfway(key,cam.eye)
    rx,ry,rz = halfway(rim,cam.eye)
    ex,ey,ez = cam.eye
    lx,ly,lz = key
    bias = 1.4/light.scale

    def shade(face,indices,depth):
        a,b,c,(metal,rough,er,eg,eb,alpha) = face
        x0,y0,z0 = cam.points[a]
        x1,y1,z1 = cam.points[b]
        x2,y2,z2 = cam.points[c]
        ax,ay,bx,by = x1-x0,y1-y0,x2-x0,y2-y0
        area = ax*by-ay*bx
        if area>=-1e-9:
            return
        du,dv,eu,ev = by/area,-bx/area,-ay/area,ax/area
        (r0,g0,b0),(r1,g1,b1),(r2,g2,b2) = (model.colors[k] for k in (a,b,c))
        (i0,j0,k0),(i1,j1,k1),(i2,j2,k2) = (model.normals[k] for k in (a,b,c))
        (s0,t0,d0),(s1,t1,d1),(s2,t2,d2) = (light.points[k] for k in (a,b,c))
        gloss = 1-rough
        power = 8+162*gloss**3
        strength = gloss*(.33+1.55*metal)
        for idx in indices:
            y,x = divmod(idx,width)
            dx,dy = x+.5-x0,y+.5-y0
            v,w = dx*du+dy*dv,dx*eu+dy*ev
            u = 1-v-w
            if alpha<1 and (min(u,v,w)<0 or u*z0+v*z1+w*z2<=depth[idx]):
                continue
            if cam.distance:
                u,v,w = u*z0,v*z1,w*z2
                scale = 1/(u+v+w)
                u,v,w = u*scale,v*scale,w*scale
            nx,ny,nz = u*i0+v*i1+w*i2,u*j0+v*j1+w*j2,u*k0+v*k1+w*k2
            scale = 1/sqrt(max(1e-20,nx*nx+ny*ny+nz*nz))
            nx,ny,nz = nx*scale,ny*scale,nz*scale
            r,g,b = u*r0+v*r1+w*r2,u*g0+v*g1+w*g2,u*b0+v*b1+w*b2
            sun = max(0,nx*lx+ny*ly+nz*lz)
            # Four-tap shadow visibility in the key's orthographic depth map.
            vis = 1
            if sun>0:
                s,t = int(u*s0+v*s1+w*s2-.5),int(u*t0+v*t1+w*t2-.5)
                q = t*SHADOW+s
                # A grazing receiver spans more depth per shadow texel.
                d = u*d0+v*d1+w*d2+bias/max(.16,sun)
                vis -= .195*((shadow[q]>d)+(shadow[q+1]>d)+
                             (shadow[q+SHADOW]>d)+(shadow[q+SHADOW+1]>d))
            sun *= vis
            edge = max(0,nx*rim[0]+ny*rim[1]+nz*rim[2])
            fresnel = (1-max(0,min(1,nx*ex+ny*ey+nz*ez)))**3
            sky = .78+.22*ny
            # Cool indirect light, warm low key and a blue edge light. The
            # broad reflection lobe keeps gold readable away from its hot spot.
            kd = 1-.55*metal
            spec = strength*(vis*max(0,nx*hx+ny*hy+nz*hz)**power
                             +.66*max(0,nx*rx+ny*ry+nz*rz)**power)
            reflection = metal*(.08+.28*max(0,ny)+.39*fresnel+.5*sun**5)
            f = .10*gloss*fresnel
            hr = spec*(1-metal+metal*r)+f
            hg = spec*(1-metal+metal*g)+f
            hb = spec*(1-metal+metal*b)+f
            # Emission bypasses vertex colour, shadow, metal and diffuse terms.
            r = er+hr+r*(reflection+kd*(.205*sky+.72*sun+.20*edge))
            g = eg+hg+g*(reflection+kd*(.232*sky+.52*sun+.32*edge))
            b = eb+hb+b*(reflection+kd*(.323*sky+.34*sun+.54*edge))
            if alpha<1:
                back = samples[idx]
                if back is None:
                    p = ((y//AA)*panel_width+x//AA)*3
                    back = tuple(LINEAR[j] for j in pixels[p:p+3])
                r,g,b = (alpha*i+(1-alpha)*j for i,j in zip((r,g,b),back))
            samples[idx] = r,g,b

    raster(cam.points,model.faces,width,height,shade)
    # Resolve in linear space before display mapping, including silhouette pixels.
    for y in range(panel_height):
        row = y*AA*width
        for x in range(panel_width):
            q = row+x*AA
            batch = samples[q],samples[q+1],samples[q+width],samples[q+width+1]
            if not any(batch):
                continue
            p = (y*panel_width+x)*3
            r = g = b = 0
            for item in batch:
                if item is None:
                    r += LINEAR[pixels[p]]
                    g += LINEAR[pixels[p+1]]
                    b += LINEAR[pixels[p+2]]
                else:
                    r += item[0]
                    g += item[1]
                    b += item[2]
            pixels[p] = LUT[min(8192,int(r*1024))]
            pixels[p+1] = LUT[min(8192,int(g*1024))]
            pixels[p+2] = LUT[min(8192,int(b*1024))]
    if model.pivot=="ledge_top" and pitch==0 and panel_width>=W:
        baseline = round((cam.cy+model.center[1]*cam.scale)/AA)
        text(pixels,panel_width,6,baseline-17,"Y=0",GOLD)
    return pixels


# Five columns per glyph, seven low bits per column, least significant bit first.
FONT = {
    "A":"7e1111117e","B":"7f49494936","C":"3e41414122","D":"7f4141221c",
    "E":"7f49494941","F":"7f09090901","G":"3e4149497a","H":"7f0808087f",
    "I":"00417f4100","J":"2040413f01","K":"7f08142241","L":"7f40404040",
    "M":"7f020c027f","N":"7f0408107f","O":"3e4141413e","P":"7f09090906",
    "Q":"3e4151215e","R":"7f09192946","S":"4649494931","T":"01017f0101",
    "U":"3f4040403f","V":"1f2040201f","W":"7f2018207f","X":"6314081463",
    "Y":"0304780403","Z":"6151494543","0":"3e5149453e","1":"00427f4000",
    "2":"4261514946","3":"2141454b31","4":"1814127f10","5":"2745454539",
    "6":"3c4a494930","7":"0171090503","8":"3649494936","9":"064949291e",
    "+":"08083e0808","/":"2010080402","-":"0808080808","_":"4040404040",
    ",":"0050300000",".":"0060600000","=":"1414141414"," ":"0000000000",
}


def text(pixels, width, x, y, string, color, size=2):
    ink = bytes(color)*size
    for ch in string.upper():
        for col,bits in enumerate(bytes.fromhex(FONT[ch])):
            for row in range(7):
                if bits & (1<<row):
                    off = ((y+row*size)*width+x+col*size)*3
                    for j in range(size):
                        p = off+j*width*3
                        pixels[p:p+len(ink)] = ink
        x += 6*size


def paste(dst, width, src, w, x, y):
    for j in range(len(src)//(w*3)):
        p = ((j+y)*width+x)*3
        dst[p:p+w*3] = src[j*w*3:(j+1)*w*3]


def png(path, width, height, pixels):
    def chunk(name, data):
        return (struct.pack(">I",len(data))+name+data+
                struct.pack(">I",zlib.crc32(name+data)))
    if len(pixels)!=width*height*3:
        raise ValueError("Incorrect image dimensions")
    rows = b"".join(b"\0"+pixels[j*width*3:(j+1)*width*3] for j in range(height))
    header = struct.pack(">IIBBBBB",width,height,8,2,0,0,0)
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_bytes(b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",header)+
                     chunk(b"IDAT",zlib.compress(rows,6))+chunk(b"IEND",b""))
    print(f"{path}   {width} x {height}",flush=True)


def thumbnail(pixels):
    """Half-size area filter for the overview; keep the labels at native resolution."""
    dst = bytearray(W*H*3//4)
    p = 0
    for y in range(0,H,2):
        for x in range(0,W,2):
            q = (y*W+x)*3
            for i in range(q,q+3):
                dst[p] = (pixels[i]+pixels[i+3]+pixels[i+W*3]+pixels[i+W*3+3]+2)//4
                p += 1
    return dst


def sheet(model, path, overview=None, row=0):
    light = Camera(model,-35,49,SHADOW,SHADOW,8)
    shadow = raster(light.points,model.faces,SHADOW,SHADOW)
    wide = model.extent[0]>4*max(model.extent[1:])
    if wide:
        # Give the long elevations their own column. Fit the end view
        # independently, preserving the true aspect in every projection.
        front,plan,oblique = 338,300,470
        width,height = 3*W+2,front+plan+oblique+4
        panels = [(0,0,2*W,front),(2*W+2,0,W,height),
                  (0,front+2,2*W,plan),(0,front+plan+4,2*W,oblique)]
    else:
        width,height = 2*W+2,2*H+2
        panels = [(i%2*(W+2),i//2*(H+2),W,H) for i in range(4)]
    canvas = bytearray((7,11,18))*width*height if path else None
    for i,view in enumerate(VIEWS):
        left,top,w,h = panels[i]
        if path:
            panel = render(model,view,light,shadow,w,h)
        if overview is not None:
            thumb = render(model,view,light,shadow,W//2,H//2,12) if wide or not path else thumbnail(panel)
            x,y = (W//2+2)*i,44+row*(H//2+34)
            paste(overview,2*W+6,thumb,W//2,x,y)
        if not path:
            continue
        text(panel,w,20,19,view[0],GOLD)
        text(panel,w,w-19-12*len(model.name),19,model.name,WHITE)
        text(panel,w,20,h-32,model.stats,MUTED)
        text(panel,w,w-19-12*len(model.dims),h-32,model.dims,WHITE)
        paste(canvas,width,panel,w,left,top)
    if overview is not None:
        w = 2*W+6
        y = 44+row*(H//2+34)+H//2+9
        text(overview,w,14,y,model.name,WHITE)
        text(overview,w,440,y,model.stats,MUTED)
        text(overview,w,w-14-12*len(model.dims),y,model.dims,GOLD)
    if path:
        png(path,width,height,canvas)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--heroes",action="store_true",help="Render the original six heroes (default)")
    group.add_argument("--v2",action="store_true",help="Render the five room decor heroes")
    group.add_argument("--v4",action="store_true",help="Render the hearth and five articulated creatures")
    parser.add_argument("--out",type=Path,metavar="FILE",help="Write only the contact sheet to this PNG")
    parser.add_argument("--posed",action="store_true",help="Pose the head, limbs and tail at their hinges")
    parser.add_argument("models",nargs="*",help="GLB paths or model names")
    args = parser.parse_args()
    if args.models and (args.heroes or args.v2 or args.v4):
        parser.error("choose a collection or individual models")
    heroes = V4_HEROES if args.v4 else V2_HEROES if args.v2 else HEROES
    paths = [p if p.is_file() else MODELS/(p.stem+".glb") for p in map(Path,args.models or heroes)]
    suffix = "_posed" if args.posed else ""
    overview = None
    if not args.models or (args.out and len(paths)>1):
        width,height = 2*W+6,44+len(paths)*(H//2+34)
        overview = bytearray((8,13,22))*width*height
        for i,(label,_,_) in enumerate(VIEWS):
            text(overview,width,i*(W//2+2)+16,15,label,GOLD)
    for i,path in enumerate(paths):
        pose = TEST_POSE if args.posed else None
        if pose and path.stem in ("prop_snowman","prop_gingerbread_man"):
            # Wave in the frontal plane, lifting the lower hand clear of the face.
            pose = dict(pose,arm_l=(0,0,-32),arm_r=(0,0,-32))
        model = Model(path,pose)
        target = OUT/(model.name+suffix+"_4view.png")
        if args.out:
            target = args.out if overview is None else None
        sheet(model,target,overview,i)
    if overview is not None:
        stem = "v4_heroes_4view" if args.v4 else "v2_heroes_3view" if args.v2 else "hero_three_view"
        png(args.out or OUT/(stem+suffix+".png"),width,height,overview)


if __name__=="__main__":
    main()
