# Rewrites compiled binary-XML string pools: "\?123" -> "?123 " (same length), "\@" likewise.
import struct
def fix(data):
    if len(data) < 16 or struct.unpack_from('<H', data, 0)[0] != 0x0003: return data, 0
    off = struct.unpack_from('<H', data, 2)[0]
    if struct.unpack_from('<H', data, off)[0] != 0x0001: return data, 0
    hdr, size, count, scount, flags, sstart, _ = struct.unpack_from('<HIIIIII', data, off + 2)
    hsize = struct.unpack_from('<H', data, off + 2)[0]
    # ResStringPool_header: type(2) headerSize(2) size(4) stringCount stylesCount flags stringsStart stylesStart
    _, hsize, size, count, scount, flags, sstart, _ = struct.unpack_from('<HHIIIIII', data, off)
    utf8 = bool(flags & 0x100)
    buf = bytearray(data); n = 0
    for i in range(count):
        so = struct.unpack_from('<I', data, off + hsize + 4 * i)[0] + off + sstart
        if utf8:
            p = so
            for _ in range(2):  # u16 length then u8 length, each 1 or 2 bytes
                p += 2 if buf[p] & 0x80 else 1
            if buf[p] == 0x5c and buf[p + 1] in (0x3f, 0x40):
                end = buf.index(0, p)
                buf[p:end] = buf[p + 1:end] + b' '
                n += 1
        else:
            p = so + (4 if struct.unpack_from('<H', buf, so)[0] & 0x8000 else 2)
            if struct.unpack_from('<H', buf, p)[0] == 0x5c and struct.unpack_from('<H', buf, p + 2)[0] in (0x3f, 0x40):
                e = p
                while struct.unpack_from('<H', buf, e)[0] != 0: e += 2
                buf[p:e] = buf[p + 2:e] + b' \x00'
                n += 1
    return bytes(buf), n
