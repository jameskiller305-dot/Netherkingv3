#!/usr/bin/env python3
"""Generates the Nether King resource packs.

  python3 tools/build_packs.py            -> writes ./packs/NetherKing-ResourcePack.zip (Java)
                                              ./packs/NetherKing-Bedrock.mcpack     (Bedrock, for Geyser)
                                              ./packs/geyser/netherking_mappings.json (Geyser custom item mapping)

Needs: Python 3 with numpy + Pillow, and ffmpeg (for the .ogg voice clip).
To use your own recorded/TTS voice: put it at tools/king_voice_source.wav (any sample rate, mono or stereo)
and run this script again: it is processed (deepened, reverb) and written into BOTH packs.
"""
import json, math, os, shutil, subprocess, sys, uuid, zipfile
import numpy as np
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(os.path.dirname(ROOT), "packs")
SIZE = 32
FRAMES = 8


def shard_frames():
    """Custom crimson crystal: blood-red facets, black metal frame, glowing core, animated pulse + sparks."""
    frames = []
    for f in range(FRAMES):
        pulse = 0.5 + 0.5 * math.sin(f / FRAMES * 2 * math.pi)
        im = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        outline = [(17, 1), (24, 9), (22, 24), (14, 31), (8, 22), (10, 8)]
        # black metallic frame (slightly larger body)
        d.polygon([(17, 0), (25, 9), (23, 25), (14, 31), (7, 22), (9, 8)], fill=(18, 16, 22, 255))
        # blood-red body with three facets
        d.polygon([(17, 2), (23, 9), (21, 23), (14, 29), (9, 21), (11, 9)], fill=(120, 4, 18, 255))
        d.polygon([(17, 2), (11, 9), (9, 21), (14, 29), (15, 14)], fill=(78, 0, 12, 255))      # shadowed left facet
        d.polygon([(17, 2), (23, 9), (21, 23), (14, 29), (15, 14)], fill=(176, 10, 28, 255))   # bright right facet
        # glowing core, pulses
        glow = int(150 + 105 * pulse)
        d.polygon([(16, 7), (19, 13), (18, 22), (15, 25), (13, 18), (14, 11)], fill=(255, glow // 4, glow // 5, 255))
        d.polygon([(16, 11), (17, 15), (16, 21), (15, 17)], fill=(255, 190 + int(60 * pulse), 170 + int(60 * pulse), 255))
        # black metal bands holding the crystal
        d.polygon([(8, 15), (24, 14), (24, 17), (8, 18)], fill=(24, 22, 30, 255))
        d.line([(8, 15), (24, 14)], fill=(84, 80, 96, 255))
        for rx, ry in ((10, 16), (21, 15)):
            d.point((rx, ry), fill=(120, 116, 130, 255))
        # metal claws at the tips
        d.polygon([(16, 0), (18, 0), (19, 5), (15, 5)], fill=(24, 22, 30, 255))
        d.polygon([(13, 30), (15, 31), (16, 31), (17, 28), (13, 27)], fill=(24, 22, 30, 255))
        # small attached shards
        d.polygon([(25, 12), (28, 7), (28, 14)], fill=(160, 8, 24, 255), outline=(18, 16, 22, 255))
        d.polygon([(6, 22), (3, 26), (7, 27)], fill=(110, 4, 16, 255), outline=(18, 16, 22, 255))
        # edge highlights
        for p in [(17, 1), (18, 2), (19, 4), (11, 9), (12, 7), (23, 10), (22, 12)]:
            d.point(p, fill=(255, 90, 100, 255) if (p[0] + f) % 3 else (255, 200, 200, 255))
        # orbiting sparks (animation)
        for k in range(3):
            ang = f / FRAMES * 2 * math.pi + k * 2.1
            sx, sy = 16 + int(round(math.cos(ang) * 13)), 16 + int(round(math.sin(ang) * 14))
            if 0 <= sx < SIZE and 0 <= sy < SIZE and im.getpixel((sx, sy))[3] == 0:
                im.putpixel((sx, sy), (255, 60 + 40 * k, 70, 255))
        frames.append(im)
    return frames


def shard_strip():
    strip = Image.new("RGBA", (SIZE, SIZE * FRAMES), (0, 0, 0, 0))
    for i, fr in enumerate(shard_frames()):
        strip.paste(fr, (0, i * SIZE))
    return strip


def voice_wav(path):
    """Placeholder Nether King voice: deep, reverberant, syllable-timed vowel growl following the line's rhythm.
    It is NOT intelligible speech; replace with a real clip via tools/king_voice_source.wav."""
    sr = 44100
    syl = [  # (start s, dur s, F1, F2)
        (0.00, 0.40, 300, 870), (0.38, 0.30, 500, 900), (0.72, 0.38, 520, 1100), (1.10, 0.30, 400, 1500), (1.42, 0.70, 520, 900),
        (2.35, 0.30, 400, 1500), (2.68, 0.45, 520, 1840), (3.15, 0.55, 430, 1000),
        (3.95, 0.28, 520, 900), (4.28, 0.35, 270, 2200), (4.75, 0.55, 530, 1840),
    ]
    dur = 5.9
    n = int(dur * sr)
    t = np.arange(n) / sr
    f0 = 64 + 3 * np.sin(2 * np.pi * 4.3 * t)
    ph = 2 * np.pi * np.cumsum(f0) / sr
    src = sum(np.sin(h * ph) / h for h in range(1, 40))
    rng = np.random.default_rng(7)
    src = src + 0.35 * rng.standard_normal(n) * 0.1
    out = np.zeros(n)
    for s, d, f1, f2 in syl:
        i0, i1 = int(s * sr), min(n, int((s + d) * sr))
        seg = src[i0:i1]
        k = np.arange(len(seg))
        env = np.sin(np.pi * k / max(1, len(seg))) ** 0.7
        spec = np.fft.rfft(seg)
        fr = np.fft.rfftfreq(len(seg), 1 / sr)
        resp = 1.2 * np.exp(-((fr - f1) / 90) ** 2) + 0.9 * np.exp(-((fr - f2) / 160) ** 2) + 0.15 * np.exp(-fr / 900)
        out[i0:i1] += np.fft.irfft(spec * resp, len(seg)) * env
    # cavernous reverb
    ir_len = int(2.4 * sr)
    ir = rng.standard_normal(ir_len) * np.exp(-np.arange(ir_len) / (0.7 * sr))
    wet = np.convolve(out, ir, mode="full")[:n] * 0.06
    mix = out + wet
    mix /= max(1e-9, np.max(np.abs(mix)))
    import wave
    with wave.open(path, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(sr)
        w.writeframes((mix * 0.9 * 32767).astype(np.int16).tobytes())


def to_ogg(src_wav, dst_ogg, deepen=False):
    flt = "aresample=44100,aformat=channel_layouts=mono"
    if deepen:  # recorded voice: lower the pitch ~4 semitones, add a short echo for the 'god' feel
        flt = "aresample=44100,asetrate=44100*0.79,aresample=44100,aformat=channel_layouts=mono,aecho=0.8:0.7:90|180:0.35|0.2,volume=1.4"
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", src_wav, "-af", flt, "-c:a", "libvorbis", "-q:a", "5", dst_ogg], check=True)


def main():
    work = os.path.join(OUT, "_work")
    shutil.rmtree(OUT, ignore_errors=True)
    os.makedirs(work)
    strip = shard_strip()
    strip.save(os.path.join(work, "shard_strip.png"))
    frames = shard_frames()
    frames[0].save(os.path.join(work, "shard_icon.png"))
    custom_src = os.path.join(ROOT, "king_voice_source.wav")
    wav = custom_src if os.path.exists(custom_src) else os.path.join(work, "voice.wav")
    if not os.path.exists(custom_src):
        voice_wav(wav)
    ogg = os.path.join(work, "king_voice.ogg")
    to_ogg(wav, ogg, deepen=os.path.exists(custom_src))

    # ---------------- Java resource pack ----------------
    java_dir = os.path.join(work, "java")
    base = os.path.join(java_dir, "assets", "netherking")
    for sub in ("items", "models/item", "textures/item", "sounds"):
        os.makedirs(os.path.join(base, sub))
    shutil.copy(os.path.join(work, "shard_strip.png"), os.path.join(base, "textures/item/fallen_shard.png"))
    json.dump({"animation": {"frametime": 3, "interpolate": True}}, open(os.path.join(base, "textures/item/fallen_shard.png.mcmeta"), "w"), indent=2)
    json.dump({"parent": "minecraft:item/generated", "textures": {"layer0": "netherking:item/fallen_shard"}},
              open(os.path.join(base, "models/item/fallen_shard.json"), "w"), indent=2)
    json.dump({"model": {"type": "minecraft:model", "model": "netherking:item/fallen_shard"}},
              open(os.path.join(base, "items/fallen_shard.json"), "w"), indent=2)
    shutil.copy(ogg, os.path.join(base, "sounds/king_voice.ogg"))
    json.dump({"king_voice": {"category": "voice", "subtitle": "netherking.king_voice",
                              "sounds": [{"name": "netherking:king_voice", "volume": 1.0, "attenuation_distance": 64}]}},
              open(os.path.join(base, "sounds.json"), "w"), indent=2)
    os.makedirs(os.path.join(base, "lang"))
    json.dump({"subtitles.netherking.king_voice": "The Nether King speaks"}, open(os.path.join(base, "lang/en_us.json"), "w"), indent=2)
    json.dump({"pack": {"pack_format": 75, "description": "Nether King - Shard of the Fallen Nether God + the King's voice",
                        "supported_formats": {"min_inclusive": 46, "max_inclusive": 99}}},
              open(os.path.join(java_dir, "pack.mcmeta"), "w"), indent=2)
    shutil.copy(os.path.join(work, "shard_icon.png"), os.path.join(java_dir, "pack.png"))
    zpath = os.path.join(OUT, "NetherKing-ResourcePack.zip")
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_DEFLATED) as z:
        for dp, _, fs in os.walk(java_dir):
            for fn in fs:
                full = os.path.join(dp, fn)
                z.write(full, os.path.relpath(full, java_dir))

    # ---------------- Bedrock pack (served to Bedrock players by Geyser) ----------------
    be = os.path.join(work, "bedrock")
    for sub in ("textures/items", "sounds/netherking"):
        os.makedirs(os.path.join(be, sub))
    shutil.copy(os.path.join(work, "shard_icon.png"), os.path.join(be, "textures/items/fallen_shard.png"))
    shutil.copy(os.path.join(work, "shard_icon.png"), os.path.join(be, "pack_icon.png"))
    json.dump({"resource_pack_name": "netherking", "texture_name": "atlas.items",
               "texture_data": {"fallen_shard": {"textures": "textures/items/fallen_shard"}}},
              open(os.path.join(be, "textures/item_texture.json"), "w"), indent=2)
    shutil.copy(ogg, os.path.join(be, "sounds/netherking/king_voice.ogg"))
    sd = {"category": "ui", "min_distance": 0.0, "max_distance": 64.0,
          "sounds": [{"name": "sounds/netherking/king_voice", "volume": 1.0, "load_on_low_memory": True}]}
    json.dump({"format_version": "1.14.0", "sound_definitions": {
        "netherking.king_voice": sd, "netherking:king_voice": sd, "king_voice": sd}},
        open(os.path.join(be, "sounds/sound_definitions.json"), "w"), indent=2)
    json.dump({"format_version": 2,
               "header": {"name": "Nether King", "description": "Nether King shard icon and the King's voice",
                          "uuid": str(uuid.UUID("5b0a4f7e-3c1d-4a52-9e0b-6a2d7c8e1f01")), "version": [1, 1, 0], "min_engine_version": [1, 21, 0]},
               "modules": [{"type": "resources", "uuid": str(uuid.UUID("a3c9d2b4-71e5-4f08-8b6a-0d4e5f6a7b02")), "version": [1, 1, 0]}]},
              open(os.path.join(be, "manifest.json"), "w"), indent=2)
    bpath = os.path.join(OUT, "NetherKing-Bedrock.mcpack")
    with zipfile.ZipFile(bpath, "w", zipfile.ZIP_DEFLATED) as z:
        for dp, _, fs in os.walk(be):
            for fn in fs:
                full = os.path.join(dp, fn)
                z.write(full, os.path.relpath(full, be))

    # ---------------- Geyser custom item mapping (maps the Java item_model to the Bedrock icon) ----------------
    gdir = os.path.join(OUT, "geyser")
    os.makedirs(gdir)
    json.dump({"format_version": 2, "items": {"minecraft:echo_shard": [
        {"type": "definition", "model": "netherking:fallen_shard", "bedrock_identifier": "netherking:fallen_shard",
         "display_name": "Shard of the Fallen Nether God",
         "bedrock_options": {"icon": "fallen_shard", "allow_offhand": True, "display_handheld": False}}]}},
        open(os.path.join(gdir, "netherking_mappings.json"), "w"), indent=2)
    shutil.copy(os.path.join(work, "shard_strip.png"), os.path.join(OUT, "shard_texture_preview.png"))
    shutil.copy(ogg, os.path.join(OUT, "king_voice.ogg"))
    shutil.rmtree(work)
    print("wrote", zpath, bpath, os.path.join(gdir, "netherking_mappings.json"))


if __name__ == "__main__":
    main()
