#!/usr/bin/env python3
"""JumpMapDonation 룰렛 HUD 리소스팩 생성기.

사용:  python3 generate_pack.py [--out ../resourcepack] [--top 6]
필요:  Pillow, 한글 글꼴(Noto Sans CJK KR 등; --font 로 지정 가능)

만들어지는 것
  JumpMapDonationPack.zip   서버에 올릴 리소스팩 (SHA-1 은 .sha1 파일)
  pack/                     압축 전 폴더

글리프 규칙 (플러그인 HudRoulette 과 반드시 같아야 합니다)
  U+E000 + f   스크롤 창 프레임 f (f = 0 .. LOOP/STEP-1)
  U+E100 + i   고정 라벨 i (STATIC 목록 순서)
  U+E200 + b   너비 2^b 인 공백 (b = 0..10)
"""
import argparse, hashlib, json, os, shutil, sys, zipfile
from PIL import Image, ImageDraw, ImageFont

ENTRIES = ["체력 1칸 제거", "구속", "독", "실명", "배고픔 1칸 제거", "조작키 반전"]
STATIC = ["즉사", "밀치기", "태초", "디버프 제거"]

ROW = 16          # 한 줄 높이 (GUI 픽셀)
STEP = 4          # 스크롤 프레임 간격 (GUI 픽셀)
BOX_W, BOX_H = 192, 24
CENTER_TOP = 4    # 창 안에서 가운데 줄이 시작하는 y (한 줄만 보이도록 위아래 여백 4)
SS = 1.25         # 이미지 배율. 글꼴 글리프 한 장은 256x256 글꼴 텍스처에 들어가야 해서 가로가 256px 를 넘으면 안 됩니다(240x30 사용).

FONT_CANDIDATES = [
    ("/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc", 1),
    ("/usr/share/fonts/truetype/noto/NotoSansCJK-Bold.ttc", 1),
    ("C:/Windows/Fonts/malgunbd.ttf", 0),
]


def load_font(path, size):
    if path:
        return ImageFont.truetype(path, size)
    for p, idx in FONT_CANDIDATES:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size, index=idx)
            except OSError:
                pass
    sys.exit("한글 글꼴을 찾지 못했습니다. --font 로 .ttf/.ttc 경로를 지정하세요.")


def box_base():
    img = Image.new("RGBA", (int(round(BOX_W * SS)), int(round(BOX_H * SS))), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([0, 0, BOX_W * SS - 1, BOX_H * SS - 1], radius=int(round(6 * SS)),
                        fill=(16, 16, 24, 205), outline=(255, 200, 60, 255), width=max(1, int(round(2 * SS))))
    # 가운데 줄 강조 띠
    d.rectangle([4 * SS, CENTER_TOP * SS, (BOX_W - 4) * SS, (CENTER_TOP + ROW) * SS],
                fill=(255, 200, 60, 60))
    # 양쪽 화살표
    cy = (CENTER_TOP + ROW / 2) * SS
    d.polygon([(7 * SS, cy - 4 * SS), (7 * SS, cy + 4 * SS), (13 * SS, cy)], fill=(255, 200, 60, 255))
    d.polygon([((BOX_W - 7) * SS, cy - 4 * SS), ((BOX_W - 7) * SS, cy + 4 * SS), ((BOX_W - 13) * SS, cy)],
              fill=(255, 200, 60, 255))
    return img


def text_layer(strip_rows, offset, font):
    """strip_rows: 줄 문자열 목록(반복 스트립). offset: 창 상단의 스트립 좌표(GUI px)."""
    layer = Image.new("RGBA", (int(round(BOX_W * SS)), int(round(BOX_H * SS))), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    n = len(strip_rows)
    loop = n * ROW
    for k in range(-1, n + 2):
        for rep in (-1, 0, 1):
            pass
    # 창에 걸리는 모든 줄을 그린다 (wrap 포함)
    first = (offset // ROW) - 1
    for idx in range(first, first + BOX_H // ROW + 3):
        y = idx * ROW - offset
        text = strip_rows[idx % n]
        cy = (y + ROW / 2) * SS
        mid = y + ROW / 2
        # 가운데 줄에 가까울수록 진하게
        dist = abs(mid - (CENTER_TOP + ROW / 2))
        alpha = 255 if dist <= ROW / 2 else max(70, int(255 - (dist - ROW / 2) * 18))
        color = (255, 255, 255, alpha) if dist <= ROW / 2 else (200, 200, 200, alpha)
        d.text((BOX_W * SS / 2, cy), text, font=font, fill=color, anchor="mm")
    return layer


def clip_inside(layer):
    mask = Image.new("L", layer.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([3 * SS, CENTER_TOP * SS, (BOX_W - 3) * SS - 1, (CENTER_TOP + ROW) * SS - 1],
                                           radius=int(round(4 * SS)), fill=255)
    out = Image.new("RGBA", layer.size, (0, 0, 0, 0))
    out.paste(layer, (0, 0), mask)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "resourcepack"))
    ap.add_argument("--top", type=int, default=6, help="화면 위에서 박스까지의 거리 (GUI 픽셀)")
    ap.add_argument("--font", default=None)
    a = ap.parse_args()

    out = os.path.abspath(a.out)
    pack = os.path.join(out, "pack")
    if os.path.isdir(pack):
        shutil.rmtree(pack)
    tex = os.path.join(pack, "assets", "jumpmapdonation", "textures", "font")
    fontdir = os.path.join(pack, "assets", "jumpmapdonation", "font")
    spr = os.path.join(pack, "assets", "minecraft", "textures", "gui", "sprites", "boss_bar")
    for p in (tex, fontdir, spr):
        os.makedirs(p)

    font = load_font(a.font, int(round(11 * SS)))  # 줄 높이 16 안에 들어가는 글자 크기
    gold = load_font(a.font, int(round(12 * SS)))
    base = box_base()
    loop = len(ENTRIES) * ROW
    providers = []
    ascent = 10 - a.top   # 보스바 이름 줄 기준(기준선 y=10) → 박스 상단이 화면 위에서 top 이 되도록

    def add_glyph(name, code, img):
        img.save(os.path.join(tex, name + ".png"))
        providers.append({"type": "bitmap", "file": "jumpmapdonation:font/%s.png" % name,
                          "ascent": ascent, "height": BOX_H, "chars": [chr(code)]})

    # 스크롤 창 프레임
    for f in range(loop // STEP):
        s = f * STEP
        frame = base.copy()
        frame.alpha_composite(clip_inside(text_layer(ENTRIES, s, font)))
        add_glyph("w%02d" % f, 0xE000 + f, frame)

    # 고정 라벨 (결과/단일 효과 표시)
    for i, label in enumerate(STATIC):
        frame = base.copy()
        layer = Image.new("RGBA", frame.size, (0, 0, 0, 0))
        ImageDraw.Draw(layer).text((BOX_W * SS / 2, (CENTER_TOP + ROW / 2) * SS), label, font=gold,
                                   fill=(255, 215, 90, 255), anchor="mm")
        frame.alpha_composite(clip_inside(layer))
        add_glyph("s%02d" % i, 0xE100 + i, frame)

    # 공백 글리프 (플러그인이 가로 위치를 맞출 때 사용)
    providers.append({"type": "space", "advances": {chr(0xE200 + b): 1 << b for b in range(11)}})
    with open(os.path.join(fontdir, "roulette.json"), "w", encoding="utf-8") as fp:
        json.dump({"providers": providers}, fp, ensure_ascii=True, indent=1)

    # 보스바 기본 막대를 투명하게 (이 팩을 쓰면 서버의 모든 보스바가 안 보입니다)
    for n in ("white_background", "white_progress"):
        Image.new("RGBA", (182, 5), (0, 0, 0, 0)).save(os.path.join(spr, n + ".png"))

    with open(os.path.join(pack, "pack.mcmeta"), "w", encoding="utf-8") as fp:
        json.dump({"pack": {"description": "JumpMapDonation roulette HUD",
                            "min_format": 75, "max_format": 99}}, fp, indent=1)

    # 결정적인 zip (같은 입력 → 같은 SHA-1)
    zpath = os.path.join(out, "JumpMapDonationPack.zip")
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_DEFLATED) as z:
        for root, _, files in os.walk(pack):
            for fn in sorted(files):
                full = os.path.join(root, fn)
                rel = os.path.relpath(full, pack).replace(os.sep, "/")
                zi = zipfile.ZipInfo(rel, (2020, 1, 1, 0, 0, 0))
                zi.compress_type = zipfile.ZIP_DEFLATED
                with open(full, "rb") as fp:
                    z.writestr(zi, fp.read())
    sha1 = hashlib.sha1(open(zpath, "rb").read()).hexdigest()
    with open(zpath + ".sha1", "w") as fp:
        fp.write(sha1 + "\n")

    # 미리보기 시트
    sheet = Image.new("RGBA", (int(round(BOX_W * SS)), int(round((BOX_H + 4) * SS)) * 3), (60, 90, 60, 255))
    for j, f in enumerate((0, 6, 12)):
        sheet.alpha_composite(Image.open(os.path.join(tex, "w%02d.png" % f)), (0, j * int(round((BOX_H + 4) * SS))))
    sheet.save(os.path.join(out, "preview.png"))
    print("OK", zpath, sha1, "glyphs:", len(providers) - 1)


if __name__ == "__main__":
    main()
