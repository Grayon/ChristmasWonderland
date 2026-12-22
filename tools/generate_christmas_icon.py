#!/usr/bin/env python3
"""Christmas Genesis Lab launcher. Pure Python, authored directly in Display P3.

R03 light-on-dark contrast, R08/R29 saturated acrylic, M2 metal and F1 frost.
The night sky is a 155-degree P3 gradient (#061236 to #144776) with a full
aurora and pine horizon. A separate enamel fir, cut-gold star and parcel float
above it. Only the silhouettes drive the 16-pixel PICO signed distance fields.
"""
from math import ceil, cos, exp, hypot, pi, sin, sqrt
from pathlib import Path
from random import Random
from struct import pack, unpack_from
import zlib

N = 1024
SS = 4
RES = Path(__file__).resolve().parents[1] / "app/src/main/res"
TAU = 2 * pi
SIGNATURE = b"\x89PNG\r\n\x1a\n"


def chunk(kind, data):
    return pack(">I", len(data)) + kind + data + pack(">I", zlib.crc32(kind + data))


def save(path, rgba, artwork=True):
    path.parent.mkdir(exist_ok=True, parents=True)
    header = pack(">IIBBBBB", N, N, 8, 6, 0, 0, 0)
    raw = b"".join(b"\0" + rgba[i:i + 4*N] for i in range(0, len(rgba), 4*N))
    png = SIGNATURE + chunk(b"IHDR", header)
    if artwork:
        # Display P3 (D65, sRGB transfer). Include the system ICC where available.
        profile = Path("/System/Library/ColorSync/Profiles/Display P3.icc")
        if profile.is_file():
            png += chunk(b"iCCP", b"Display P3\0\0" + zlib.compress(profile.read_bytes()))
        png += chunk(b"cICP", bytes((12, 13, 0, 1)))
    png += chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    assert len(png) <= 4_000_000
    path.write_bytes(png)
    # Verify the actual on-disk stream, dimensions, CRCs, row lengths and pixels.
    data = path.read_bytes()
    assert data[:8] == SIGNATURE
    pos, tags = 8, {}
    while pos < len(data):
        length, tag = unpack_from(">I4s", data, pos)
        value = data[pos+8:pos+8+length]
        assert zlib.crc32(tag + value) == unpack_from(">I", data, pos+8+length)[0]
        tags[tag] = value
        pos += 12 + length
    assert pos == len(data) and tags[b"IHDR"] == header and tags[b"IEND"] == b""
    assert len(raw) == N * (4*N + 1) and zlib.decompress(tags[b"IDAT"]) == raw
    assert min(rgba[3::4]) == 0 and max(rgba[3::4]) == 255
    print(f"{path.name:26} {N} x {N}  RGBA8  {len(data):7} bytes", flush=True)


def mix(a, b, t):
    return tuple(round(x + (y-x)*t) for x, y in zip(a, b))


def star(buf, x, y, radius, color, rays=False, glow_only=False):
    extent = ceil(radius * 2)
    for j in range(max(0, y-extent), min(N, y+extent+1)):
        for i in range(max(0, x-extent), min(N, x+extent+1)):
            dx, dy = abs(i-x) / radius, abs(j-y) / radius
            r2 = dx*dx + dy*dy
            t = .34*exp(-r2*2)
            if rays:
                t += max(0, min(1, (1.1 - dx - dy*.74 - 11*dx*dy)*5))
            elif not glow_only:
                t += max(0, min(1, (.64 - sqrt(r2))*radius + .5))
            at = (j*N+i)*4
            if t > .002 and buf[at+3]:
                buf[at:at+3] = bytes(mix(buf[at:at+3], color, min(1, t)))


def distance_field(rgba):
    """Signed Euclidean distance to the opposite mask, encoded in all four
    channels like the stock PICO SDFs. Clip searches outside the 16 px ramp.
    """
    span = 16
    mask = bytearray(a >= 128 for a in rgba[3::4])
    field = bytearray(len(mask)*4)
    for inside in (0, 1):
        # Nearest opposite pixel along each row.
        horizontal = bytearray(len(mask))
        for y in range(N):
            start = y*N
            d = span
            for i in range(start, start+N):
                d = min(span, d+1) if mask[i] == inside else 0
                horizontal[i] = d
            d = span
            for i in range(start+N-1, start-1, -1):
                d = min(d+1, horizontal[i])
                horizontal[i] = d
        # Local lower envelope of the squared-distance parabolas in each column.
        lut = [bytes([round(127.5*(1+(1 if inside else -1) *
                      min(1, (sqrt(s)-.5)/(span-.5))))]*4) for s in range(span**2+1)]
        for x in range(N):
            col = horizontal[x::N]
            last = -span
            safe_start = safe_end = -1
            for y, dx in enumerate(col):
                if dx == 0:
                    continue
                best = dx*dx
                if best == span**2 and y >= last:
                    # A constant run is at least span pixels from any feature.
                    stop = y
                    while stop < N and col[stop] == span:
                        stop += 1
                    last = stop
                    safe_start, safe_end = y+span, stop-span
                if best < span**2 or not safe_start <= y < safe_end:
                    for j in range(max(0, y-dx+1), min(N, y+dx)):
                        best = min(best, (y-j)**2 + col[j]**2)
                i = (y*N+x)*4
                field[i:i+4] = lut[best]
    assert all((v >= 128) == bit for v, bit in zip(field[3::4], mask))
    return field



def curve(a, b, c, steps=24):
    return [tuple((1-t)**2*x+2*t*(1-t)*y+t*t*z for x,y,z in zip(a,b,c))
            for t in (j/steps for j in range(steps+1))]


def rounded(points, radius):
    out = []
    for i,p in enumerate(points):
        def inset(q):
            d = min(.44, radius/max(.001,hypot(q[0]-p[0],q[1]-p[1])))
            return (p[0]+(q[0]-p[0])*d,p[1]+(q[1]-p[1])*d)
        out.extend(curve(inset(points[i-1]),p,inset(points[(i+1)%len(points)]),8))
    return out


class Enamel:
    """4x scanline coverage with gradients in Display P3. Polygon holes use even-odd fill."""
    def __init__(self):
        self.width = N*SS
        self.pixels = bytearray(self.width**2*4)

    def face(self, colors, points, radius=0):
        palette = [bytes.fromhex(c) for c in colors.split()]
        points = rounded(points,radius) if radius else points
        points = [(x*SS,y*SS) for x,y in points]
        low, high = min(y for _,y in points), max(y for _,y in points)
        edges = list(zip(points,points[1:]+points[:1]))
        for j in range(max(0,ceil(low-.5)),min(self.width,ceil(high-.5))):
            y = j+.5
            xs = sorted(x1+(x2-x1)*(y-y1)/(y2-y1) for (x1,y1),(x2,y2) in edges
                        if (y1<=y)!=(y2<=y))
            t = (y-low)/(high-low)*(len(palette)-1)
            k = int(t)
            rgb = mix(palette[k],palette[min(k+1,len(palette)-1)],t-k)
            pixel = bytes((*rgb,255))
            for left,right in zip(xs[::2],xs[1::2]):
                a,b = max(0,ceil(left-.5)),min(self.width,ceil(right-.5))
                if a<b:
                    at = 4*(j*self.width+a)
                    self.pixels[at:at+4*(b-a)] = pixel*(b-a)

    def oval(self,x,y,w,h,colors):
        self.face(colors,[(x+w*cos(i*TAU/64),y+h*sin(i*TAU/64)) for i in range(64)])

    def stroke(self,path,r,colors):
        top, bottom = [], []
        for i,(x,y) in enumerate(path):
            a,b = path[max(i-1,0)],path[min(i+1,len(path)-1)]
            u,v = b[1]-a[1],a[0]-b[0]
            d = r/hypot(u,v)
            top.append((x+d*u,y+d*v))
            bottom.append((x-d*u,y-d*v))
        self.face(colors,top+bottom[::-1])
        for x,y in [path[0],path[-1]]:
            self.oval(x,y,r,r,colors.split()[0])

    def render(self, first=0, last=N):
        # Average only covered samples. This is equivalent to averaging
        # premultiplied colors and unpremultiplying after the downsample.
        out = bytearray(N*N*4)
        for y in range(first,last):
            for x in range(N):
                start = 4*SS*(y*self.width+x)
                block = b"".join(self.pixels[p:p+4*SS] for p in
                                 range(start,start+4*SS*self.width,4*self.width))
                count = sum(block[3::4])//255
                if count:
                    at = 4*(y*N+x)
                    rgb = [round(sum(block[i::4])/count) for i in range(3)]
                    out[at:at+4] = bytes((*rgb,round(255*count/SS**2)))
        return out


def forest():
    c = Enamel()
    rng = Random(6525)
    for layer,(near,far,base) in enumerate([("21759B","175079",696),("0E416A","112652",780),
                                            ("0A2347","06102D",864)]):
        def hill(x):
            return base-abs(x-490)*.23+28*cos(x/113+layer*2)
        c.face(near+" "+far,[(x,hill(x)) for x in range(0,1041,16)]+[(1040,1024),(0,1024)])
        x = -32
        while x<1070:
            h = rng.uniform(68,167)*(1+.32*layer)
            if layer==2 and 260<x<745:
                h *= .6
            w,y = h*.22,hill(x)+19
            path = [(x,y-h)]
            for s in (1,-1):
                edge = []
                for k in range(4):
                    a = y-h*(.65-.19*k)
                    r = w*(.46+.19*k)
                    edge.extend([(x+s*r,a),(x+s*r*.52,a-h*.015)])
                path += edge if s==1 else edge[::-1]
            c.face(near+" "+far,path)
            x += rng.uniform(.88,1.8)*w
    return c.render(220)


def night():
    trees = forest()
    buf = bytearray(N*N*4)
    for j in range(N):
        y = j+.5-512
        for i in range(N):
            x = i+.5-512
            r = hypot(x,y)
            if r>=513:
                continue
            t = .5+(.423*x+.906*y)/N
            # Two undulating curtains of polar light, dispersing into a blue horizon.
            u = x+.19*y
            d = y+78+105*sin(u*.007-.6)+42*sin(u*.013+.1)
            glow = exp(-abs(d)/(115 if d<0 else 30))
            glow *= (.91+.06*sin(.132*u)+.03*cos(.469*u))*(.68+.32*cos(u*.013))
            blue = exp(-((y+92+94*sin(u*.009+1.4))/123)**2)
            haze = exp(-((y-102)/166)**2)
            halo = exp(-((x+25)**2+(y+271)**2)/10800)
            rgb = [6+14*t+22*blue+7*haze+118*halo,
                   18+53*t+156*glow+34*blue+73*haze+71*halo,
                   54+64*t+75*glow+74*blue+69*haze+12*halo]
            idx = 4*(j*N+i)
            if trees[idx+3]:
                rgb = mix(rgb,trees[idx:idx+3],trees[idx+3]/255)
            rim = exp(-abs(r-509)/4)*.34
            rgb = mix(rgb,(105,191,228),rim)
            alpha = 255
            if r>511:
                coverage = sum((x+(a+.5)/SS-.5)**2+(y+(b+.5)/SS-.5)**2<=512**2
                               for a in range(SS) for b in range(SS))
                alpha = round(255*coverage/(SS*SS))
            if alpha:
                buf[idx:idx+4] = bytes((*[min(255,v) for v in rgb],alpha))
    rng = Random(1905)
    for _ in range(545):
        x,y = rng.randrange(N),rng.randrange(N)
        if hypot(x-512,y-512)<499:
            star(buf,x,y,rng.uniform(.75,3.8),rng.choice([(188,244,255),(255,231,156),(191,213,255)]))
    for x,y,r in [(202,259,12),(374,181,8),(768,228,15),(851,426,8),(115,527,6),
                  (245,714,9),(342,818,6),(728,838,8),(881,566,13),(587,117,6)]:
        star(buf,x,y,r,(255,245,205),True)
    return buf


def crystal(c,x,y,r,angle):
    for i in range(6):
        a = angle+i*pi/3
        def point(d,b=0):
            return (x+r*d*cos(a+b),y+r*d*sin(a+b))
        c.stroke([(x,y),point(.95)],r*.075,"E9FFFF 89EAFF")
        for s in (-1,1):
            c.stroke([point(.50),point(.78,.32*s)],r*.056,"FFFFFF 9AEAFC")
    c.oval(x,y,r*.19,r*.19,"FFFFFF 8DE5FF")


def ornament(c,x,y,r,gold):
    c.oval(x+1,y+4,r+2,r+2,"094055 006B66")
    c.oval(x,y,r,r,"FFF799 FFAB1B A54700" if gold else "FF9382 FE2940 9B032F")
    c.oval(x-r*.28,y-r*.36,r*.36,r*.25,"FFFFED FFD07C" if gold else "FFE8CD FF9376")
    c.oval(x+r*.31,y+r*.54,r*.24,r*.11,"FFDA5F" if gold else "FF5762")


def topper(c,x,y,r):
    points = [(x+sin(i*pi/5)*r*(.47 if i%2 else 1), y-cos(i*pi/5)*r*(.47 if i%2 else 1))
              for i in range(10)]
    c.face("FFFFD0 FFA519 A94B05",[(u,v+6) for u,v in points],12)
    c.face("FFFFDF FFE558 FFAD13",points,12)
    colors = ["FFE66A FF9E08","FFFFE5 FFDE39","FFC02A EE6F02","FFFFBA FFD11A",
              "FFDF49 EB7701","FFFFEC FFF28B","FFE14A FF950B","FFFFE0 FFE357",
              "FFED6E FFAD0A","FFFFED FFE97C"]
    for i,color in enumerate(colors):
        a,b = points[i],points[(i+1)%10]
        c.face(color,[(x,y)]+[(x+(u-x)*.93,y+(v-y)*.93) for u,v in [a,b]],2)


def tier(c, cx, top, base, w):
    """Three folded enamel panels with a convex gold hem and raised centre fold."""
    h = base-top
    def point(x,y):
        return cx+x*w,top+y*h
    def panel(scale,dy):
        path = curve(point(-scale,.88+dy),point(0,1.17+dy),point(scale,.88+dy),36)
        return [point(0,dy)]+path
    c.face("166456 062D40 031C36",panel(1.018,.058),13)
    c.face("FFFCE4 FFEA77 FFA518",panel(1.014,.028),13)
    c.face("045847 12D686 01A374",panel(1,0),13)
    c.face("075A59 048863 016059",[point(0,.038),point(.97,.877)]+
           curve(point(.97,.877),point(.48,1.012),point(0,1.022)),5)
    c.face("007264 10BD82 30F5A3",[point(0,.041),point(-.95,.874),point(-.37,.813)],6)
    c.face("0A8C62 0ECC83 97FFD7",[point(-.018,.066),point(-.95,.867),point(-.78,.767)],5)
    c.face("064C50 069A6D 04CE88",[point(0,.04),point(.34,.813),point(.945,.873)],5)
    c.face("036965 00AD75 01D58D",[point(0,.093),point(-.37,.813),point(0,1.016)],5)
    c.face("094953 05695B 008263",[point(0,.09),point(.34,.813),point(0,1.013)],4)
    # A single diagonal ribbon catches a warm highlight at the leading edge.
    line = curve(point(-.86,.779),point(-.11,.832),point(.595,.54))
    c.stroke([(x,y+6) for x,y in line],h*.032,"A65B0F 86400E")
    c.stroke(line,h*.032,"FFF7A6 FFB812 FFEF78")
    c.stroke([(x,y-h*.019) for x,y in line],h*.008,"FFFECD")


def present(c):
    # Candy lacquer, shaded right return, overlapping lid and a folded brass ribbon.
    c.face("AD032A FF2832 D20539",[(554,675),(742,681),(742,826),(554,808)],13)
    c.face("9E0638 C60833 EF2046",[(735,684),(813,661),(813,799),(735,827)],11)
    c.face("FFCF37 FFF88A FFA311",[(628,691),(663,697),(663,819),(628,815)],4)
    c.face("DE6D0C FFC32B FF8D12",[(764,691),(788,682),(788,808),(764,817)],2)
    c.face("8E0029 A20024",[(555,699),(740,711),(814,683),(814,708),(740,738),(555,721)],5)
    c.face("FF776C FF2A45",[(542,657),(626,628),(825,644),(741,686)],9)
    c.face("FF5A50 FF0A38",[(542,654),(744,676),(744,725),(542,705)],9)
    c.face("DE0926 A20032",[(739,676),(825,643),(825,695),(739,726)],8)
    c.face("FFE760 FFC31C",[(617,662),(696,633),(732,637),(655,669)],3)
    c.face("FFFCCC FFC42C FFEC65",[(623,663),(663,667),(663,717),(623,713)],3)
    c.face("FF9A0D FFDD42",[(764,666),(789,657),(789,705),(764,714)],3)
    c.face("FFF56F FFA51B",[(586,642),(615,632),(792,657),(766,667)],3)
    c.stroke([(554,657),(735,677)],2.4,"FFAE89")
    for s in (-1,1):
        path = curve((682,646),(682+s*48,561),(682+s*78,593))
        path += curve(path[-1],(682+s*111,639),(682,646))[1:]
        c.stroke([(x,y+6) for x,y in path],13,"B85500 F18809 9B3200")
        c.stroke(path,12,"FFFF96 FFBD12 FFDF41")
        c.stroke([(x,y-6) for x,y in path[:29]],3,"FFFFCC")
    c.oval(682,641,24,21,"FFF7A1 FFBF0F E26903")
    c.oval(676,634,10,6,"FFFCD1")


def subject():
    c = Enamel()
    c.face("612D17 BC5726 F4A13B",[(446,711),(526,711),(531,797),(441,797)],10)
    c.oval(485,794,82,16,"FFD33D B8500D")
    c.oval(485,788,80,12,"FFFFA8 FFBA22")
    for top,base,w,balls in [
            (408,733,267,[(335,698,20,True),(427,696,25,False),(526,653,17,True)]),
            (321,601,208,[(386,560,17,False),(490,565,18,True),(584,532,20,False)]),
            (238,471,145,[(425,435,14,True),(505,431,19,False),(568,404,12,True)])]:
        tier(c,485,top,base,w)
        for args in balls:
            ornament(c,*args)
    topper(c,485,237,101)
    present(c)
    for args in [(263,380,53,.16),(724,354,45,-.27),(211,562,31,-.46),(801,499,30,.17)]:
        crystal(c,*args)
    out = c.render(96,884)
    for x,y,r in [(485,231,75),(673,639,33),(583,759,104),(422,689,26),(501,424,16)]:
        star(out,x,y,r,(255,245,143) if x!=583 else (255,127,53),glow_only=True)
    for x,y,r in [(485,231,44),(554,218,10),(334,689,11),(576,522,9),(625,668,15),
                  (741,677,12),(411,338,8),(263,380,13),(724,354,11)]:
        star(out,x,y,r,(255,255,244),True)
    return out


def generate():
    background, foreground = night(), subject()
    flat = background.copy()
    partial = 0
    for i in range(0,len(flat),4):
        x,y = (i//4)%N, i//(4*N)
        d = hypot(x+.5-512,y+.5-512)
        b,a = background[i+3],foreground[i+3]
        assert (d>511 or b==255) and (d<513 or b==0)
        partial += 0<b<255
        if a:
            assert b==255 and d<445
            for k in range(i,i+3):
                flat[k] = (foreground[k]*a+background[k]*(255-a)+127)//255
    assert partial>1000 and .08<sum(foreground[3::4])/(255*N*N)<.5
    for i,layer in enumerate((background,foreground)):
        save(RES / f"drawable/icon_3d_layer_{i}.png",layer)
        save(RES / f"drawable/icon_3d_sdf_{i}.png",distance_field(layer),artwork=False)
    save(RES / "mipmap-xxxhdpi/ic_spatial_launcher.png",flat)
    save(RES / "drawable/ic_launcher_foreground.png",flat)


if __name__ == "__main__":
    generate()

