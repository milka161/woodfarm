"""Turns the pictures of the film scene into docs/demo.gif, build/demo.mp4 and stills: python tools/film.py (LAST=506 stops at that frame)"""
import os, re, shutil, subprocess
from PIL import Image, ImageDraw, ImageFont
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__))); os.chdir(root)
run = 'build/run/film'; shots = run + '/screenshots'; out = 'build/film'; shutil.rmtree(out, ignore_errors=True); os.makedirs(out); os.makedirs('docs', exist_ok=True)
frames = re.findall(r'FRAME (f\d+) (.*)', open(run + '/out.log', encoding='utf-8', errors='replace').read())
font = ImageFont.load_default(20)
def caption(s):
    s = s.strip()
    for a, b in (('felling: up', 'cutting a staircase up the trunk'), ('felling: cutting', 'cutting down from the top'), ('felling', 'walking to the next spruce'), ('collecting', 'collecting logs and saplings'), ('planting', 'replanting 2x2'), ('bringing', 'bringing the logs to the chest'), ('going to bed', 'night: going to bed'), ('sleeping', 'night: going to bed'), ('waiting', 'waiting for the trees to grow')):
        if s.startswith(a): return b
    return s
frames = frames[:int(os.environ.get('LAST', 10**6))]; n = 0
for name, status in frames:
    try: big = Image.open(f'{shots}/out-{name}.png').convert('RGB'); eye = Image.open(f'{shots}/eye-{name}.png').convert('RGB')
    except FileNotFoundError: continue
    w, h = big.size; iw, ih = w * 32 // 100, h * 32 // 100
    big.paste((20, 20, 20), (w - iw - 14, h - ih - 14, w - 10, h - 10)); big.paste(eye.resize((iw, ih), Image.LANCZOS), (w - iw - 12, h - ih - 12))
    d = ImageDraw.Draw(big); d.text((16, h - 38), caption(status), font=font, fill='white', stroke_width=2, stroke_fill='black')
    big.save(f'{out}/{n:05d}.png'); n += 1
print(n, 'frames')
src = ['ffmpeg', '-v', 'error', '-y', '-framerate', '30', '-i', out + '/%05d.png']
subprocess.run([*src, '-c:v', 'libx264', '-crf', '20', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', 'build/demo.mp4'], check=True)
subprocess.run([*src, '-vf', 'setpts=0.9*PTS,fps=10,scale=560:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=96[p];[b][p]paletteuse=dither=bayer:bayer_scale=4:diff_mode=rectangle', 'docs/demo.gif'], check=True)
for f in ('build/demo.mp4', 'docs/demo.gif'): print(f, round(os.path.getsize(f) / 1e6, 1), 'MB')
