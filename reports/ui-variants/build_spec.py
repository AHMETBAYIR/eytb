#!/usr/bin/env python3
"""Üretir: spec.json — dört görsel üslubun ölçülmüş mockup'larıyla.

Mockup'lar elle çizilmiyor: `docs/research/ui-variant-design-languages.md` içindeki
token'lardan üretiliyor. Böylece sayı değişirse görsel de değişir, ikisi ayrışamaz.

Token kaynakları (path:line) → docs/research/ui-variant-design-languages.md
"""

import json
import pathlib

W, H = 360, 720          # telefon çerçevesi (dp)
NAV_H = 64               # M3 alt bar

# ── Token setleri — hepsi araştırma notundan ─────────────────────────────────
VARIANTS = {
    "A": {
        "ad": "A — YouTube gibi",
        "kaynak": "`NP list_stream_card_item.xml:8-26,45-58` · M3",
        "row": 290, "thumb_full": True, "thumb_w": 356, "thumb_h": 200,
        "radius": 0, "pad_x": 8, "pad_img": 2, "pad_y": 12,
        "title": 16, "detail": 12, "dur": 11, "icon": 24,
        "bg": "#FFFFFF", "surface": "#F2F2F2", "fg": "#0F0F0F", "muted": "#606060",
        "accent": "#065FD4", "chrome": "#FFFFFF",
        "note": "Tam kanamalı görsel, kart yok, 12 dp dikey ritim. Tanıdık olan bu.",
    },
    "B": {
        "ad": "B — LibreTube gibi",
        "kaynak": "`LT video_row.xml:12,20-46`, `values/style.xml:151`, `themes.xml:3,21`",
        "row": 103, "thumb_full": False, "thumb_w": 155, "thumb_h": 87,
        "radius": 8, "pad_x": 8, "pad_img": 8, "pad_y": 8,
        "title": 14, "detail": 12, "dur": 11, "icon": 24,
        "bg": "#FFFBFE", "surface": "#EADDFF", "fg": "#1C1B1F", "muted": "#49454F",
        "accent": "#6750A4", "chrome": "#F3EDF7",
        "note": "Tonal yüzeyler, 8 dp köşe, M3 Expressive. En 'ürün' hissi veren.",
    },
    "C": {
        "ad": "C — NewPipe gibi",
        "kaynak": "`NP values/dimens.xml:24-46`, `list_stream_item.xml:13-21`",
        "row": 96, "thumb_full": False, "thumb_w": 124, "thumb_h": 70,
        "radius": 0, "pad_x": 12, "pad_img": 12, "pad_y": 12,
        "title": 14, "detail": 11, "dur": 11, "icon": 24,
        "bg": "#EEEEEE", "surface": "#DDDDDD", "fg": "#212121", "muted": "#757575",
        "accent": "#E53935", "chrome": "#EEEEEE",
        "note": "Minimum chrome, köşesiz, düz app bar. En sade ve en hızlı okunan.",
    },
    "D": {
        "ad": "D — Flow gibi",
        "kaynak": "`FW VideoCardStacked.kt:129-182`, `MediaBadges.kt:37-114`, `Type.kt:160-161`",
        "row": 270, "thumb_full": True, "thumb_w": 336, "thumb_h": 189,
        "radius": 16, "pad_x": 12, "pad_img": 12, "pad_y": 8,
        "title": 16, "detail": 12, "dur": 11, "icon": 24,
        "bg": "#FBF7F2", "surface": "#EFE6DA", "fg": "#221F1A", "muted": "#6B6257",
        "accent": "#8A5A34", "chrome": "#FBF7F2",
        "note": "Kart + 16 dp köşe + sıcak yüzey. 'Dizgi hatası' hissini geometri siliyor.",
    },
}

VIDEOS = [
    ("Me at the zoo", "jawed", "3 gün önce", "0:19", 0.62),
    ("Fil ve arkadaşları", "jawed", "1 hafta önce", "4:07", 0.0),
    ("Bahçede bir gün", "jawed", "2 hafta önce", "12:40", 0.0),
]


def esc(s: str) -> str:
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def thumb_frame(v, x, y, w, h, prog):
    """Küçük bir 'video karesi' + süre rozeti + izleme ilerlemesi."""
    r = v["radius"]
    out = [
        f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" fill="#3C3C46"/>',
        # basit sahne: gök + zemin + figür
        f'<rect x="{x}" y="{y}" width="{w}" height="{h*0.62:.0f}" rx="{r}" fill="#5A6472"/>',
        f'<rect x="{x}" y="{y+h*0.62:.0f}" width="{w}" height="{h*0.38:.0f}" fill="#6E5C4B"/>',
        f'<circle cx="{x+w*0.5:.0f}" cy="{y+h*0.44:.0f}" r="{max(6,h*0.12):.0f}" fill="#C9A98C"/>',
    ]
    # süre rozeti (sağ alt)
    bw, bh = 34, 18
    bx, by = x + w - bw - 4, y + h - bh - 4
    out.append(
        f'<rect x="{bx}" y="{by}" width="{bw}" height="{bh}" rx="{min(r,4)}" fill="#000" opacity="0.72"/>'
    )
    return out


def svg_feed(key):
    v = VARIANTS[key]
    o = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="100%" role="img">']
    o.append(f'<rect width="{W}" height="{H}" fill="{v["bg"]}"/>')
    # app bar
    o.append(f'<rect width="{W}" height="56" fill="{v["chrome"]}"/>')
    o.append(f'<text x="16" y="36" font-family="sans-serif" font-size="20" font-weight="700" fill="{v["fg"]}">eytb</text>')
    # tazelik şeridi + yeni videolar
    o.append(f'<rect x="0" y="56" width="{W}" height="34" fill="{v["surface"]}"/>')
    o.append(f'<text x="16" y="78" font-family="sans-serif" font-size="11" fill="{v["muted"]}">Son güncelleme: 12 dk önce</text>')
    o.append(f'<text x="{W-16}" y="78" text-anchor="end" font-family="sans-serif" font-size="11" font-weight="600" fill="{v["accent"]}">Yeni videolar (2)</text>')

    y = 100
    for i, (title, ch, when, dur, prog) in enumerate(VIDEOS):
        if v["thumb_full"]:
            tw, th = v["thumb_w"], v["thumb_h"]
            tx = (W - tw) // 2
            ty = y + v["pad_y"]
            o += thumb_frame(v, tx, ty, tw, th, prog)
            # süre metni (rozet içinde)
            o.append(f'<text x="{tx+tw-6}" y="{ty+th-11}" text-anchor="end" font-family="sans-serif" font-size="{v["dur"]}" font-weight="600" fill="#fff">{dur}</text>')
            if prog:
                o.append(f'<rect x="{tx}" y="{ty+th-4}" width="{int(tw*prog)}" height="4" fill="{v["accent"]}"/>')
            ty2 = ty + th + 10
            o.append(f'<text x="{v["pad_x"]}" y="{ty2+14}" font-family="sans-serif" font-size="{v["title"]}" font-weight="600" fill="{v["fg"]}">{esc(title)}</text>')
            o.append(f'<text x="{v["pad_x"]}" y="{ty2+14+18}" font-family="sans-serif" font-size="{v["detail"]}" fill="{v["muted"]}">{esc(ch)} · {esc(when)}</text>')
            y = ty2 + 14 + 18 + 12
        else:
            tw, th = v["thumb_w"], v["thumb_h"]
            tx, ty = v["pad_img"], y + (v["row"] - th) // 2
            o += thumb_frame(v, tx, ty, tw, th, prog)
            o.append(f'<text x="{tx+tw-5}" y="{ty+th-9}" text-anchor="end" font-family="sans-serif" font-size="{v["dur"]}" fill="#fff">{dur}</text>')
            if prog:
                o.append(f'<rect x="{tx}" y="{ty+th-3}" width="{int(tw*prog)}" height="3" fill="{v["accent"]}"/>')
            mx = tx + tw + 10
            o.append(f'<text x="{mx}" y="{ty+16}" font-family="sans-serif" font-size="{v["title"]}" font-weight="600" fill="{v["fg"]}">{esc(title[:18])}</text>')
            o.append(f'<text x="{mx}" y="{ty+16+16}" font-family="sans-serif" font-size="{v["title"]}" font-weight="600" fill="{v["fg"]}">{esc(title[18:])}</text>')
            o.append(f'<text x="{mx}" y="{ty+16+16+18}" font-family="sans-serif" font-size="{v["detail"]}" fill="{v["muted"]}">{esc(ch)}</text>')
            o.append(f'<text x="{mx}" y="{ty+16+16+18+15}" font-family="sans-serif" font-size="{v["detail"]}" fill="{v["muted"]}">{esc(when)}</text>')
            y += v["row"]

    # "Tekrar izle" şeridi (v1 özelliği) — kısaca alt bölüm başlığı
    o.append(f'<line x1="0" y1="{H-NAV_H}" x2="{W}" y2="{H-NAV_H}" stroke="{v["muted"]}" stroke-opacity="0.2"/>')
    # bottom nav
    o.append(f'<rect y="{H-NAV_H}" width="{W}" height="{NAV_H}" fill="{v["chrome"]}"/>')
    for i, lbl in enumerate(["İzle", "Ara", "Ebeveyn"]):
        cx = W * (i + 0.5) / 3
        col = v["accent"] if i == 0 else v["muted"]
        o.append(f'<circle cx="{cx:.0f}" cy="{H-NAV_H+22}" r="10" fill="none" stroke="{col}" stroke-width="2"/>')
        o.append(f'<text x="{cx:.0f}" y="{H-NAV_H+48}" text-anchor="middle" font-family="sans-serif" font-size="10" fill="{col}">{lbl}</text>')
    o.append("</svg>")
    return "\n".join(o)


def svg_player(key):
    v = VARIANTS[key]
    o = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="100%" role="img">']
    o.append(f'<rect width="{W}" height="{H}" fill="#000"/>')
    # 16:9 video alanı ortada
    vy, vh = int(H / 2 - (W * 9 / 16) / 2), int(W * 9 / 16)
    o.append(f'<rect x="0" y="{vy}" width="{W}" height="{vh}" fill="#22252B"/>')
    o.append(f'<rect x="0" y="{vy}" width="{W}" height="{int(vh*0.6)}" fill="#5A6472"/>')
    o.append(f'<rect x="0" y="{vy+int(vh*0.6)}" width="{W}" height="{vh-int(vh*0.6)}" fill="#6E5C4B"/>')
    o.append(f'<circle cx="{W//2}" cy="{vy+int(vh*0.45)}" r="{int(vh*0.10)}" fill="#C9A98C"/>')
    # üst bar: geri + başlık
    o.append(f'<text x="14" y="34" font-family="sans-serif" font-size="18" fill="#fff">‹</text>')
    tt = 18 if key == "B" else (14 if key in ("C",) else 16)
    o.append(f'<text x="40" y="34" font-family="sans-serif" font-size="{tt}" font-weight="600" fill="#fff">Me at the zoo</text>')
    # orta kontroller: ±10 + oynat
    cy = vy + vh // 2
    r = {"A": 20, "B": 42, "C": 34, "D": 26}[key]
    o.append(f'<circle cx="{W//2}" cy="{cy}" r="{r}" fill="#fff" opacity="0.92"/>')
    o.append(f'<polygon points="{W//2-6},{cy-9} {W//2-6},{cy+9} {W//2+10},{cy}" fill="#111"/>')
    for dx, lab in ((-r - 34, "10"), (r + 34, "10")):
        o.append(f'<circle cx="{W//2+dx}" cy="{cy}" r="14" fill="none" stroke="#fff" stroke-width="1.5" opacity="0.8"/>')
        o.append(f'<text x="{W//2+dx}" y="{cy+4}" text-anchor="middle" font-family="sans-serif" font-size="9" fill="#fff">{lab}</text>')
    # alt bar: 2 dp scrub + süreler + hız + kalan bütçe
    by = H - 96
    bar_h = 4 if key == "C" else 2
    o.append(f'<rect x="16" y="{by}" width="{W-32}" height="{bar_h}" rx="{bar_h//2}" fill="#ffffff" opacity="0.3"/>')
    o.append(f'<rect x="16" y="{by}" width="{int((W-32)*0.37)}" height="{bar_h}" rx="{bar_h//2}" fill="{v["accent"]}"/>')
    o.append(f'<circle cx="{16+(W-32)*0.37:.0f}" cy="{by+bar_h/2}" r="6" fill="{v["accent"]}"/>')
    o.append(f'<text x="16" y="{by+24}" font-family="sans-serif" font-size="12" font-weight="700" fill="#fff">0:07</text>')
    o.append(f'<text x="70" y="{by+24}" font-family="sans-serif" font-size="12" fill="#ffffff" opacity="0.65">/ 0:19</text>')
    # hız — tek dokunuş (ürün sahibi şartı)
    o.append(f'<rect x="{W-124}" y="{by+10}" width="44" height="24" rx="{8 if key in ("B","D") else 2}" fill="#ffffff" opacity="0.16"/>')
    o.append(f'<text x="{W-102}" y="{by+26}" text-anchor="middle" font-family="sans-serif" font-size="12" font-weight="600" fill="#fff">1×</text>')
    # kalan bütçe rozeti
    o.append(f'<rect x="{W-72}" y="{by+10}" width="56" height="24" rx="{8 if key in ("B","D") else 2}" fill="{v["accent"]}" opacity="0.9"/>')
    o.append(f'<text x="{W-44}" y="{by+26}" text-anchor="middle" font-family="sans-serif" font-size="11" font-weight="600" fill="#fff">21 dk</text>')
    o.append(f'<text x="16" y="{H-24}" font-family="sans-serif" font-size="10" fill="#ffffff" opacity="0.55">kontrol katmanı 3 sn sonra kaybolur</text>')
    o.append("</svg>")
    return "\n".join(o)


def _inner(svg_text: str) -> str:
    """`<svg ...>` sarmalayıcısını at, içeriği döndür (iç içe svg için)."""
    return svg_text[svg_text.index(">") + 1: svg_text.rindex("</svg>")]


def svg_pair(key):
    """Feed + oynatıcı, iki telefon yan yana — tek görselde karşılaştırma."""
    feed = _inner(svg_feed(key))
    player = _inner(svg_player(key))
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 776 744" width="100%" role="img">'
        '<rect width="776" height="744" fill="none"/>'
        f'<svg x="8" y="6" width="360" height="720">{feed}</svg>'
        f'<svg x="400" y="6" width="360" height="720">{player}</svg>'
        '<text x="8" y="742" font-family="sans-serif" font-size="11" fill="#666">feed</text>'
        '<text x="400" y="742" font-family="sans-serif" font-size="11" fill="#666">oynatıcı</text>'
        "</svg>"
    )


def main():
    stats = [
        {"n": "4", "label": "görsel üslup, ölçülmüş token'larla"},
        {"n": "24/11", "label": "dördünde de ikon 24 dp, süre rozeti 11 sp"},
        {"n": "0–16", "label": "köşe yarıçapı aralığı (dp) — 'tasarlandı' hissini belirleyen"},
        {"n": "2", "label": "metadata alanı kaldırılıyor (görüntüleme, avatar)"},
    ]

    variants_blocks = []
    for key in "ABCD":
        v = VARIANTS[key]
        variants_blocks.append({"type": "divider"})
        variants_blocks.append({"type": "p", "text": f"**{v['ad']}** — {v['note']}"})
        variants_blocks.append({"type": "svg", "svg": svg_pair(key), "caption": f"{v['ad']} — solda çocuk feed'i (tazelik şeridi, izleme ilerlemesi, alt navigasyon), sağda oynatıcı (hız tek dokunuşta, kalan bütçe rozeti)."})
        variants_blocks.append({"type": "table", "head": ["Token", "Değer"], "rows": [
            ["Satır yüksekliği", f"{v['row']} dp"],
            ["Thumbnail", ("tam genişlik " if v["thumb_full"] else "solda ") + f"{v['thumb_w']}×{v['thumb_h']} dp"],
            ["Köşe yarıçapı", f"{v['radius']} dp"],
            ["Tipografi", f"başlık {v['title']} sp · detay {v['detail']} sp · süre {v['dur']} sp"],
            ["Yatay padding", f"{v['pad_x']} dp (görsel {v['pad_img']} dp)"],
            ["İkon", f"{v['icon']} dp"],
            ["Kaynak", v["kaynak"]],
        ]})

    spec = {
        "title": "Hangi görünüm? Dört ölçülmüş üslup",
        "kicker": "TASARIM KARARI · eytb v1",
        "subtitle": "Aynı görevde dört gerçek istemcinin görünümü: çocuk feed'i ve oynatıcı. "
                    "Her sayı kaynaktan alındı; mockup'lar da o sayılardan üretildi.",
        "answer": [
            "Önerim **D (Flow üslubu)**: 16 dp köşe ve 12 dp iç boşluk, 'dizgi hatası' hissini renk değiştirmeden siliyor. "
            "Kanıt: WizeStream, NewPipe'ın 96 dp / 124×70 / 12 dp ölçülerini birebir koruyup yalnız 12 dp köşe ekledi ve liste başka bir uygulama gibi okunmaya başladı [S1].",
            "Ama **A (YouTube gibi)** en tanıdık olan [S2]: tam kanamalı 16:9, kart yok. Bir çocuk için 'bu YouTube' demek değerliyse A doğru cevap. "
            "C (NewPipe) en sade, B (LibreTube) en 'ürün' hissi veren.",
            "Metadata'da YouTube'a yaklaşmayı öneriyorum [S3] ama iki alanı **atıyorum**: görüntüleme sayısı (sosyal kanıt, ebeveyn denetimli üründe gürültü) ve kanal avatarı "
            "(5–10 kanallık allowlist'te kimlik zaten belli). Tarih + süre + izleme ilerlemesi kalıyor.",
        ],
        "confidence": [
            {"label": "Mockup'lar token'lardan üretildi", "level": "high"},
            {"label": "Token'lar kaynaktan ölçüldü", "level": "high"},
            {"label": "YouTube uygulamasının kendi ölçüleri", "level": "low"},
        ],
        "stats": stats,
        "sections": [
            {"id": "sec", "label": "01 — Seçim", "title": "Sen ne istiyorsun", "blocks": [
                {"type": "callout", "tone": "note", "title": "Nasıl cevap verilir",
                 "text": "Aşağıdaki dört karttan birini seç ve bana söyle (\"A\" demen yeter), ya da karıştır: "
                         "\"A'nın feed'i + D'nin oynatıcısı\" gibi. Mockup'lar gerçek token'larla üretildi; "
                         "seçtiğin üslubun sayıları doğrudan koda gider."},
                {"type": "table", "head": ["", "Üslup", "Ne hissettiriyor", "Risk"], "rows": [
                    ["A", "YouTube gibi [S2]", "Tanıdık, 'bu YouTube'", "Tam kanamalı satır bir ekrana 1,2 video sığdırıyor"],
                    ["B", "LibreTube gibi", "Renkli, yumuşak, ürün gibi", "Tonal renkler çocuk için fazla 'kurumsal' olabilir"],
                    ["C", "NewPipe gibi", "Sade, hızlı okunan", "Köşesiz ve düz; 'dizilmemiş' hissi verebilir"],
                    ["D", "Flow gibi", "Ferah, kart = dokunulacak şey", "En çok boşluk tüketen; kaydırma artar"],
                ]},
            ]},
            {"id": "vars", "label": "02 — Dört üslup", "title": "Mockup'lar ve token'lar", "blocks": variants_blocks},
            {"id": "meta", "label": "03 — Metadata", "title": "Feed satırında ne yazacak", "blocks": [
                {"type": "p", "text": "Dördü de aynı üç şeyi gösteriyor: **tarih + süre + izleme ilerlemesi**. Fark, fazlalıkta [S3]."},
                {"type": "table", "head": ["Alan", "A", "B", "C", "D", "v1 önerim"], "rows": [
                    ["Görüntüleme", "var", "var", "var", "var", "**hayır**"],
                    ["Göreli tarih", "var", "var", "var", "var", "**evet**"],
                    ["Süre rozeti", "var", "var", "var", "var", "**evet** (erişilebilirlik metnine dâhil)"],
                    ["İzleme ilerlemesi", "var", "4 dp", "4 dp", "3 dp", "**evet**"],
                    ["Kanal adı", "var", "ayrı satır", "ayrı satır", "ayrı satır", "**evet**, tek satır"],
                    ["Kanal avatarı", "var", "27 dp", "yok", "40 dp", "**hayır**"],
                ], "caption": "Not: 'NewPipe'ta görüntüleme/tarih yok' yanlıştı — var. NewPipe'ta eksik olan avatar."},
            ]},
            {"id": "player", "label": "04 — Oynatıcı", "title": "Kontrol katmanı", "blocks": [
                {"type": "p", "text": "Ürün sahibi hızı istedi. İstemcilerde en ucuz iyi yer [S1][S4]: **alt sağda `1×` düğmesi**, menüde saklı değil. "
                                     "Flow'un süre hapı fikri değerli: dokununca geçen ↔ kalan döner — bizde bu, videonun süresi ile **kalan bütçe** arasında geçiş olabilir."},
                {"type": "table", "head": ["Üslup", "Bar", "±10 sn", "Otomatik gizlenme"], "rows": [
                    ["A YouTube", "2 dp", "yalnız çift dokunma", "3 sn"],
                    ["B LibreTube", "2 dp", "42 dp daireler", "2 sn"],
                    ["C NewPipe", "kalın (seekbar)", "35 dp metin düğmeleri", "2 sn"],
                    ["D Flow", "3 dp", "48/36 dp yüzen hap", "3 sn"],
                ]},
                {"type": "callout", "tone": "warn", "title": "Bir karar gerekiyor",
                 "text": "±10 sn **görünür düğme** olarak kalsın mı? Agent'ın notu: 'çocuk jesti keşfetmez'. "
                         "Görünür tutmak kalabalık yapar, gizlemek keşfedilmez bırakır. Ben görünürden yanayım."},
            ]},
            {"id": "kid", "label": "06 — Çocuk kanıtı", "title": "Yoğunluk normal kalıyor — kanıtla", "blocks": [
                {"type": "p", "text": "Ürün sahibi \"büyük olmasın, normal istemciler gibi\" dedi. Araştırma bunu **destekliyor**: 48 dp zaten ≈9 mm ve çocuk-HCI literatürü boyut **çarpanı** istemiyor [S5]."},
                {"type": "quote", "text": "The only child-HCI guidance that touches size asks for forgiveness — out-of-bounds hits, spacing, edge avoidance — not scale. Children's targeting does not even obey Fitts' law, so there is no model behind \"make it 25 % bigger\".", "cite": "ui-variant-kid-and-player.md, K1 #48/#52/#53, K3"},
                {"type": "table", "head": ["Kural", "Genel", "Çocuk için", "Bizim karar"], "rows": [
                    ["Dokunma hedefi", "48×48 dp ≈9 mm", "mm normalizasyonu yok, **alanı büyüt**", "48 dp — değişmiyor"],
                    ["Aralık", "≥8 dp", "daha fazla (hedef hatasını emer)", "8–12 dp; iki ikon bitişik olmaz"],
                    ["Kenar", "serbest", "kaçın", "oynatıcıda ≥16 dp iç boşluk"],
                    ["Hedef hatası", "~0", "10 mm kayma kabul edilir", "tüm satır tıklanabilir"],
                    ["Çift dokunma", "sorun yok", "kaçın", "**asla tek yol değil**"],
                    ["Metin", "14–16 sp", "≥14 pt (7–11 yaş)", "çocuğun okuduğu hiçbir metin 12 sp altı değil"],
                ]},
                {"type": "callout", "tone": "bad", "title": "Kodumuzda bulunan gerçek kusur",
                 "text": "`DenyTexts.kt:22-24` — süre/pencere reddi şu cümleyle bitiyor: **\"Program penceresi dışındasın.\"** "
                         "Bu **veli sözlüğü**, çocuğun ekranında. Çocuk 'program penceresi' bilmez. Değiştirilecek: "
                         "\"Şimdi izleme saati değil. Saat 17.00'de açılır.\""},
                {"type": "table", "head": ["Durum", "Bugün", "Olması gereken"], "rows": [
                    ["Süre bitti", "Bugünlük izleme süren doldu.", "Bugünlük süre bitti. Yarın yine izleyebilirsin."],
                    ["Pencere dışı", "…Program penceresi dışındasın.", "Şimdi izleme saati değil. Saat 17.00'de açılır."],
                    ["Kanal izinsiz", "Bu video artık izinli listede değil.", "Bu video izinli kanallarda yok."],
                ], "caption": "Kural: eylem başına tek cümle, geniş zaman, ≤6 kelime, 10'dan küçük sayılar yazıyla."},
                {"type": "p", "text": "**Süre hissi:** 6 yaşındaki bir çocuk geçen süreyi hissedemiyor (4.5 yaşında 'zaman nasıl geçti' yargısı duyguya bağlı; ancak 8–9'da yetişkine benziyor) [S5]. Bu yüzden kalan süre **dakika olarak** yazılmalı, ince bir çubuk tek başına yetmez."},
                {"type": "callout", "tone": "note", "title": "Çocuk uygulamalarında gerçek zarar nerede",
                 "text": "3–5 yaş, 160 çocukla yapılan bir çalışmada uygulamaların **yalnızca %20'sinde** manipülatif tasarım yoktu; "
                         "zararın yoğunlaştığı yer: **otomatik oynatma, uydurma zaman baskısı, satın alma baskısı** — tipografi değil. "
                         "Yani bizim yasak listemiz (autoplay, bildirim, satın alma) tam doğru yerden vuruyor."},
                {"type": "p", "text": "**Hız için en ucuz iyi yer:** alt barda **hep görünen `1×` hapı** → tek sheet, altı çip = **2 dokunuş**, iç içe menü yok. "
                                     "(NewPipe 3, LibreTube 4 dokunuş.) Ve **±10 sn görünür düğme kalmalı** — çift dokunma tek yol olamaz [S5]."},
            ]},
            {"id": "q", "label": "05 — Sorular", "title": "Sana sorduklarım", "blocks": [
                {"type": "list", "items": [
                    "**Hangi üslup?** A / B / C / D — ya da karışım (\"A feed + D oynatıcı\").",
                    "**Görüntüleme sayısını** gerçekten atalım mı? YouTube'da var; çocuk için gürültü olabilir, ama 'popüler mi' sinyali de olabilir.",
                    "**Kanal avatarı** atılsın mı? 5–10 kanallık allowlist'te gereksiz görünüyor.",
                    "**±10 sn görünür düğme** mi, jest mi?",
                    "**Dinamik renk** (duvar kağıdından renk) açık mı olsun, kapalı mı? Kapalıysa marka rengi sabit kalır.",
                    "**Karanlık mod** varsayılanı: sistem / açık / koyu?",
                ]},
                {"type": "callout", "tone": "note", "title": "Cevabı nasıl vereceksin",
                 "text": "Sohbette \"B\" ya da \"A feed + D oynatıcı\" yazman yeterli. Seçtiğin üslubun token'ları doğrudan tasarım dokümanına ve koda gider."},
            ]},
        ],
        "sources": [
            {"text": "Görsel dil token'ları (path:line ile)", "url": "docs/research/ui-variant-design-languages.md", "why": "bu raporun tüm sayıları buradan"},
            {"text": "İstemci UI yapısı karşılaştırması", "url": "docs/research/yt-clients-ui.md", "why": "navigasyon ve ekran envanteri"},
            {"text": "Özellik matrisi", "url": "docs/research/yt-clients-features.md", "why": "hangi özellik var/yok"},
            {"text": "Ekran planı", "url": "docs/design/v1-screens.md", "why": "5 ekran ve ilkeler"},
            {"text": "Çocuk arayüzü + oynatıcı kanıtı (K1..K14)", "url": "docs/research/ui-variant-kid-and-player.md", "why": "TIDRC/IDC'19 çerçevesi, Fitts çalışması, zaman algısı, manipülatif tasarım taraması"},
        ],
        "provenance": [
            {"label": "Mockup'lar", "text": "`reports/ui-variants/build_spec.py` tarafından, araştırma notundaki token'lardan üretildi; elle çizilmedi."},
            {"label": "Token'lar", "text": "`docs/research/ui-variant-design-languages.md` — her sayı `path:line` ile."},
            {"label": "Sınır", "text": "Korpusta YouTube uygulaması yok; A'nın sayıları NewPipe'ın tam kanamalı kartından ve M3'ten, `(unverified)` işaretli."},
        ],
    }

    out = pathlib.Path(__file__).with_name("spec.json")
    out.write_text(json.dumps(spec, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"yazıldı: {out} ({out.stat().st_size} bayt)")


if __name__ == "__main__":
    main()
