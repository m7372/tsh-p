import json, os, struct, subprocess, zipfile, sys
HERE = os.path.dirname(os.path.abspath(__file__))
KS = "/workspace/shotpremium/keystore/shotpremium.jks"
APKSIGNER = "/tmp/opencode/sdk/bt/android-14/lib/apksigner.jar"
corr_path = os.path.join(HERE, "corrections.json")
if os.path.exists(corr_path): os.remove(corr_path)
for it in range(5):
    subprocess.run([sys.executable, os.path.join(HERE, "rebrand.py")], check=True, cwd=HERE)
    subprocess.run(["java", "-jar", APKSIGNER, "sign", "--ks", KS, "--ks-pass", "pass:shotprem123",
                    "--key-pass", "pass:shotprem123", "--ks-key-alias", "shotpremium",
                    "--min-sdk-version", "24", "--out", os.path.join(HERE, "shotpremium_rebranded.apk"),
                    os.path.join(HERE, "shotpremium_rebranded_unsigned.apk")], check=True)
    z = zipfile.ZipFile(os.path.join(HERE, "shotpremium_rebranded.apk"))
    f = open(os.path.join(HERE, "shotpremium_rebranded.apk"), "rb")
    stored = []
    for i in z.infolist():
        if i.compress_type == 0 and (i.filename.startswith("lib/") or i.filename == "resources.arsc"):
            f.seek(i.header_offset); h = f.read(30); nl, xl = struct.unpack_from("<HH", h, 26)
            do = i.header_offset + 30 + nl + xl
            align = 16384 if i.filename.endswith(".so") else 4096
            stored.append((i.filename, do, align))
    corr = {}; cum = 0; bad = False
    for name, do, align in stored:
        d = (align - ((do + cum) % align)) % align
        if d: bad = True; corr[name] = d; cum += d
    print("iter", it, "bad", bad, "corr", corr)
    if not bad:
        print("ALIGNED OK"); break
    json.dump(corr, open(corr_path, "w"))
