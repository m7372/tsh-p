#!/usr/bin/env python3
"""Rebrand Alammna Plus APK -> Shot Premium (شوت بريميوم).
Changes package name (io.shotpremium), launcher label, app icon, and in-app brand strings.
"""
import hashlib
import io
import os
import shutil
import struct
import sys
import zipfile
import zlib

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ORIG = os.path.join(HERE, "orig.apk")
ICON = os.path.join(HERE, "icon.png")
WORK = os.path.join(HERE, "work")
OUT_APK = os.path.join(HERE, "shotpremium_rebranded_unsigned.apk")

OLD_PKG = "com.alamna.plus"
NEW_PKG = "io.shot.premium"
OLD_LABEL = "Alammna Plus"
NEW_LABEL = "شوت بريميوم"

MANIFEST_REPL = {x: x.replace(OLD_PKG, NEW_PKG) for x in (
    OLD_PKG,
    OLD_PKG + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
    OLD_PKG + ".androidx-startup",
    OLD_PKG + ".fileprovider",
    OLD_PKG + ".firebaseinitprovider",
    OLD_PKG + ".mobileadsinitprovider",
)}


def uleb(b, p):
    res = 0
    shift = 0
    while True:
        c = b[p]
        p += 1
        res |= (c & 0x7F) << shift
        if not (c & 0x80):
            break
        shift += 7
    return res, p


def puleb(n):
    out = bytearray()
    while True:
        c = n & 0x7F
        n >>= 7
        if n:
            out.append(c | 0x80)
        else:
            out.append(c)
            return bytes(out)


def parse_pool(b, off):
    typ, hs, size = struct.unpack_from("<HHI", b, off)
    assert typ == 1, (typ, off)
    cnt, stylecnt, flags, strstart, stylestart = struct.unpack_from("<IIIII", b, off + 8)
    offsets = struct.unpack_from("<%dI" % cnt, b, off + hs) if cnt else ()
    utf8 = bool(flags & 0x100)
    entries = []
    for o in offsets:
        p = off + strstart + o
        if utf8:
            n = b[p]; p += 1
            if n & 0x80:
                n = ((n & 0x7F) << 8) | b[p]; p += 1
            n2 = b[p]; p += 1
            if n2 & 0x80:
                n2 = ((n2 & 0x7F) << 8) | b[p]; p += 1
            entries.append((p, n, b[p:p + n].decode("utf-8", "replace")))
        else:
            n = struct.unpack_from("<H", b, p)[0]; p += 2
            if n & 0x8000:
                n = ((n & 0x7FFF) << 16) | struct.unpack_from("<H", b, p)[0]; p += 2
            entries.append((p, 2 * n, b[p:p + 2 * n].decode("utf-16le", "replace")))
    return dict(off=off, hs=hs, size=size, cnt=cnt, stylecnt=stylecnt, flags=flags,
                strstart=strstart, stylestart=stylestart, offsets=offsets,
                utf8=utf8, entries=entries)


def build_utf8_pool(strings):
    data = bytearray()
    offsets = []
    for s in strings:
        offsets.append(len(data))
        raw = s.encode("utf-8")
        u16len = len(s.encode("utf-16-le")) // 2

        def wl(n):
            if n >= 0x80:
                return bytes([0x80 | (n >> 8), n & 0xFF])
            return bytes([n])

        data += wl(u16len) + wl(len(raw)) + raw + b"\x00"
    while len(data) % 4:
        data += b"\x00"
    header_size = 28
    strings_start = header_size + 4 * len(strings)
    size = strings_start + len(data)
    chunk = struct.pack("<HHIIIIII", 1, header_size, size, len(strings), 0, 0x100, strings_start, 0)
    chunk += b"".join(struct.pack("<I", o) for o in offsets)
    chunk += bytes(data)
    return chunk


def patch_arsc(b, icon=False):
    out = bytearray(b)
    # 1) package name (UTF-16 fixed field inside ResTable_package header)
    old16 = OLD_PKG.encode("utf-16le")
    new16 = NEW_PKG.encode("utf-16le")
    pos = out.find(old16)
    assert pos > 0, "package name not found in arsc"
    out[pos:pos + len(old16)] = new16

    # 2) global string pool at offset 12
    pool = parse_pool(out, 12)
    strings = [e[3 - 1] for e in pool["entries"]]
    changed = False
    for i, s in enumerate(strings):
        if s == OLD_LABEL:
            strings[i] = NEW_LABEL
            changed = True
    if changed:
        new_pool = build_utf8_pool(strings)
        old_size = pool["size"]
        out[12:12 + old_size] = new_pool
        # update root header size
        root_size = struct.unpack_from("<I", out, 4)[0]
        struct.pack_into("<I", out, 4, root_size - old_size + len(new_pool))
    return bytes(out)


def patch_axml(b, repl):
    out = bytearray(b)
    assert struct.unpack_from("<H", out, 0)[0] == 3
    off = 8
    total_off = 8
    while off < len(out):
        typ, hs, size = struct.unpack_from("<HHI", out, off)
        if typ == 1:
            pool = parse_pool(out, off)
            data_base = off + pool["strstart"]
            for p_off, nbytes, s in pool["entries"]:
                if s in repl:
                    new = repl[s]
                    raw = new.encode("utf-16le") if not pool["utf8"] else new.encode("utf-8")
                    assert len(raw) == nbytes, ("len mismatch", s, new)
                    out[p_off:p_off + nbytes] = raw
        off += size
    return bytes(out)


def patch_dex(b):
    b = bytearray(b)
    if b[:4] != b"dex\n":
        return bytes(b)
    str_ids_size, str_ids_off = struct.unpack_from("<II", b, 56)
    appended = bytearray()
    base_append = len(b)
    for i in range(str_ids_size):
        off = struct.unpack_from("<I", b, str_ids_off + i * 4)[0]
        p = off
        ulen, p = uleb(b, p)
        end = b.index(b"\x00", p)
        raw = bytes(b[p:end])
        try:
            s = raw.decode("utf-8")
        except UnicodeDecodeError:
            s = raw.decode("utf-8", "replace")
        new = s
        if OLD_PKG in new and not new.startswith("L"):
            new = new.replace(OLD_PKG, NEW_PKG)
        if "عالمنا" in new:
            new = new.replace("عالمنا", "شوت بريميوم")
        if "Alammna+" in new:
            new = new.replace("Alammna+", "Shot Premium")
        if new == s:
            continue
        new_raw = new.encode("utf-8")
        # in-place if identical byte length
        if len(new_raw) == len(raw):
            b[p:end] = new_raw
        else:
            entry = puleb(len(new.encode("utf-16-le")) // 2) + new_raw + b"\x00"
            new_off = base_append + len(appended)
            appended += entry
            struct.pack_into("<I", b, str_ids_off + i * 4, new_off)
    if appended:
        b += appended
        struct.pack_into("<I", b, 32, len(b))  # file_size
    # recompute signature + checksum
    sig = hashlib.sha1(bytes(b[32:])).digest()
    b[12:32] = sig
    chk = zlib.adler32(bytes(b[12:])) & 0xFFFFFFFF
    struct.pack_into("<I", b, 8, chk)
    return bytes(b)


def make_icons(files):
    src = Image.open(ICON).convert("RGBA")
    # adaptive foreground 432x432 transparent, safe-zone fit
    fg = Image.new("RGBA", (432, 432), (0, 0, 0, 0))
    inner = src.resize((300, 300), Image.LANCZOS)
    fg.alpha_composite(inner, (66, 66))
    buf = io.BytesIO()
    fg.save(buf, "PNG")
    files["res/qx.png"] = buf.getvalue()
    # legacy square icons (jpg)
    for name in ("res/pp.jpg", "res/hq.jpg", "res/4k.jpg", "res/tA.jpg", "res/km.jpg",
                 "res/W2.jpg", "res/HM.jpg", "res/g-.jpg", "res/FR.jpg", "res/vH.jpg"):
        if name not in files:
            continue
        old = Image.open(io.BytesIO(files[name]))
        w, h = old.size
        bg = Image.new("RGB", (w, h), (9, 14, 28))
        pad = max(1, int(w * 0.04))
        ic = src.resize((w - 2 * pad, h - 2 * pad), Image.LANCZOS)
        bg.paste(ic, (pad, pad), ic)
        buf = io.BytesIO()
        bg.save(buf, "JPEG", quality=95)
        files[name] = buf.getvalue()


def main():
    zin = zipfile.ZipFile(ORIG)
    files = {}
    order = []
    for info in zin.infolist():
        order.append(info.filename)
        files[info.filename] = zin.read(info.filename)

    files["AndroidManifest.xml"] = patch_axml(files["AndroidManifest.xml"], MANIFEST_REPL)
    files["resources.arsc"] = patch_arsc(files["resources.arsc"])
    for dn in ("classes.dex", "classes2.dex", "classes3.dex"):
        if dn in files:
            files[dn] = patch_dex(files[dn])
    make_icons(files)

    shutil.rmtree(WORK, ignore_errors=True)
    os.makedirs(WORK, exist_ok=True)
    orig_info = {i.filename: i for i in zin.infolist()}
    corr_path = os.path.join(HERE, "corrections.json")
    corr = {}
    if os.path.exists(corr_path):
        import json
        corr = json.load(open(corr_path))
    out = zipfile.ZipFile(OUT_APK, "w", zipfile.ZIP_DEFLATED)
    # preserve original compression and alignment for STORED entries
    skip = {"META-INF/ANDROID.RSA", "META-INF/ANDROID.SF", "META-INF/MANIFEST.MF"}
    for name in order:
        if name in skip:
            continue
        data = files[name]
        stored = orig_info[name].compress_type == zipfile.ZIP_STORED or name == "resources.arsc"
        zi = zipfile.ZipInfo(name, date_time=(2026, 1, 1, 0, 0, 0))
        zi.compress_type = zipfile.ZIP_STORED if stored else zipfile.ZIP_DEFLATED
        zi.external_attr = 0o644 << 16
        if stored:
            if name.endswith(".so"):
                align = 16384
            elif name == "resources.arsc":
                align = 4096
            else:
                align = 4
            off = out.fp.tell()
            pad = (align - ((off + 30 + len(name)) % align)) % align
            if pad < 4:
                pad += align
            pad += corr.get(name, 0)
            if pad - 4 > 0:
                zi.extra = struct.pack("<HH", 0xD935, pad - 4) + b"\x00" * (pad - 4)
            else:
                zi.extra = struct.pack("<HH", 0xD935, 0)
        out.writestr(zi, data)
    out.close()
    print("wrote", OUT_APK, os.path.getsize(OUT_APK))


if __name__ == "__main__":
    main()
