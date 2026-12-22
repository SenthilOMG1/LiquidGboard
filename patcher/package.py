#!/usr/bin/env python3
"""
Assemble the final unsigned APK:
  - takes apktool's rebuilt APK, adds the LiquidGboard helper dex,
  - reuses the ORIGINAL compiled res/xml keyboard layouts (apktool+aapt2 mangles raw key labels
    like "\\?123"; see fixlabels.py), except the settings screens we patch,
  - stores .so files 16 KiB-aligned (extractNativeLibs=false) and resources.arsc 4-aligned.
Usage: package.py <rebuilt.apk> <original.apk> <helper.dex> <resmap_original.json> <resmap_rebuilt.json> <out.apk>
(resmaps from resmap.py; files are matched by resource ID)
"""
import json, re, struct, sys, zipfile, zlib, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fixlabels

SRC, ORIG, DEX, RESMAP, RESMAP_NEW, OUT = sys.argv[1:7]
zin = zipfile.ZipFile(SRC)
orig = zipfile.ZipFile(ORIG)
resmap = json.load(open(RESMAP))
# rebuilt path -> (id, config)
where = {path: (rid, cfg) for rid, cfgs in json.load(open(RESMAP_NEW)).items() for cfg, path in cfgs.items()}
KEEP_REBUILT = {'settings', 'settings_legacy'}
# META-INF: only the old signature goes; bundled libraries' licences and notices stay
SIGNATURE = re.compile(r'META-INF/([^/]+\.(RSA|DSA|EC|SF)|MANIFEST\.MF)$', re.I)
names = [i.filename for i in zin.infolist() if not SIGNATURE.match(i.filename)]
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
NOTICES = {'assets/liquidgboard/NOTICE': os.path.join(ROOT, 'NOTICE')}
NOTICES.update({f'assets/liquidgboard/licenses/{n}': os.path.join(ROOT, 'licenses', n) for n in sorted(os.listdir(os.path.join(ROOT, 'licenses')))})
helper = f"classes{1 + sum(1 for x in names if x.startswith('classes') and x.endswith('.dex'))}.dex"
reused = fixed = 0

def pick(x):
    global reused, fixed
    mm = re.match(r'res/xml(?:-[^/]+)?/([^/]+)\.xml$', x)
    if mm and mm.group(1) not in KEEP_REBUILT and x in where:
        rid, cfg = where[x]
        src = resmap.get(rid, {}).get(cfg)
        if src:
            reused += 1
            data, k = fixlabels.fix(orig.read(src))
            fixed += k
            return data
    return zin.read(x)

def added(path):
    with open(path, 'rb') as f: return f.read()

def entries():
    """One entry in memory at a time: a whole decompressed keyboard doesn't fit on a phone."""
    for x in names: yield x, pick(x)
    yield helper, added(DEX)
    for x, path in NOTICES.items(): yield x, added(path)

with open(OUT, 'wb') as fp:
    central = []
    for name_s, data in entries():
        name = name_s.encode()
        info = zin.NameToInfo.get(name_s)
        stored = name_s.endswith(('.so', '.arsc')) or (info is not None and info.compress_type == zipfile.ZIP_STORED)
        if stored:
            ctype, body, align = zipfile.ZIP_STORED, data, (16384 if name_s.endswith('.so') else 4)
        else:
            co = zlib.compressobj(9, zlib.DEFLATED, -15)
            ctype, body, align = zipfile.ZIP_DEFLATED, co.compress(data) + co.flush(), 0
        crc = zlib.crc32(data); off = fp.tell(); extra = b''
        if align:
            pad = (-(off + 30 + len(name))) % align
            while 0 < pad < 4: pad += align
            if pad: extra = struct.pack('<HH', 0xD935, pad - 4) + b'\0' * (pad - 4)
        fp.write(struct.pack('<IHHHHHIIIHH', 0x04034b50, 20, 0, ctype, 0, 0x21, crc, len(body), len(data), len(name), len(extra)) + name + extra + body)
        central.append((name, ctype, crc, len(body), len(data), off))
    cd = fp.tell()
    for name, ctype, crc, cl, ul, off in central:
        fp.write(struct.pack('<IHHHHHHIIIHHHHHII', 0x02014b50, 20, 20, 0, ctype, 0, 0x21, crc, cl, ul, len(name), 0, 0, 0, 0, 0, off) + name)
    end = fp.tell()
    fp.write(struct.pack('<IHHHHIIH', 0x06054b50, 0, 0, len(central), len(central), end - cd, cd, 0))
assert zipfile.ZipFile(OUT).testzip() is None
print(f'packaged {len(central)} entries, helper as {helper}, original layouts reused {reused}, escaped labels fixed {fixed}')
