#!/usr/bin/env python3
"""Gera os ícones Android do e-look a partir de docs/imagens/logo.png.

Antes de gerar qualquer ícone, cria uma versão com margem transparente
(`docs/imagens/logo-com-margem.png`) para que o artefato nunca seja cortado
pelas máscaras circular/squircle do Android.

Uso: python3 tools/generate_icons.py
Requer: Pillow
"""

from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "docs" / "imagens" / "logo.png"
PADDED = ROOT / "docs" / "imagens" / "logo-com-margem.png"
RES = ROOT / "android" / "app" / "src" / "main" / "res"

# Obsidiana Roxa (docs/paleta-cores.md), mesma base de logo-fundo.webp.
BACKGROUND = (0x0F, 0x0A, 0x1F, 255)

# A área segura do ícone adaptativo é um círculo de 66dp em 108dp (~61%).
# 60% de margem de segurança garante que nada seja cortado em nenhum OEM.
SAFE_RATIO = 0.60

# Densidades Android e tamanho base do ícone legado (48dp).
DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}
ADAPTIVE_DP = 108


def make_icon(canvas_size: int, *, with_background: bool) -> Image.Image:
    """Centraliza o logo em um quadrado com margem de segurança."""
    logo = Image.open(SOURCE).convert("RGBA")
    max_dim = round(canvas_size * SAFE_RATIO)
    scale = min(max_dim / logo.width, max_dim / logo.height)
    new_size = (max(1, round(logo.width * scale)), max(1, round(logo.height * scale)))
    resized = logo.resize(new_size, Image.Resampling.LANCZOS)

    background = BACKGROUND if with_background else (0, 0, 0, 0)
    canvas = Image.new("RGBA", (canvas_size, canvas_size), background)
    offset = ((canvas_size - new_size[0]) // 2, (canvas_size - new_size[1]) // 2)
    canvas.alpha_composite(resized, offset)
    return canvas


def make_round_icon(size: int) -> Image.Image:
    """Ícone legado circular com borda anti-aliased (supersampling 4x)."""
    scale = 4
    large = make_icon(size * scale, with_background=True)
    mask = Image.new("L", (size * scale, size * scale), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, size * scale - 1, size * scale - 1), fill=255)
    large.putalpha(mask)
    return large.resize((size, size), Image.Resampling.LANCZOS)


def main() -> None:
    if not SOURCE.is_file():
        raise SystemExit(f"Fonte não encontrada: {SOURCE}")

    # 1) Artefato com margem, usado como base de todos os ícones.
    padded = make_icon(1024, with_background=False)
    padded.save(PADDED)
    print(f"Margem aplicada: {PADDED} ({padded.size[0]}x{padded.size[1]})")

    # 2) Ícones por densidade.
    for density, px in DENSITIES.items():
        folder = RES / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)

        make_icon(px, with_background=True).convert("RGB").save(folder / "ic_launcher.png")
        make_round_icon(px).save(folder / "ic_launcher_round.png")

        foreground_px = round(ADAPTIVE_DP * (px / 48))
        make_icon(foreground_px, with_background=False).save(
            folder / "ic_launcher_foreground.png"
        )
        print(f"{density}: ic_launcher={px}px, foreground={foreground_px}px")

    # 3) Ícone adaptativo (API 26+; minSdk do app é 31).
    anydpi = RES / "mipmap-anydpi-v26"
    anydpi.mkdir(parents=True, exist_ok=True)
    adaptive_xml = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
</adaptive-icon>
"""
    (anydpi / "ic_launcher.xml").write_text(adaptive_xml, encoding="utf-8")
    (anydpi / "ic_launcher_round.xml").write_text(adaptive_xml, encoding="utf-8")

    # 4) Cor de fundo do ícone adaptativo.
    values = RES / "values"
    values.mkdir(parents=True, exist_ok=True)
    (values / "colors.xml").write_text(
        """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="ic_launcher_background">#0F0A1F</color>
</resources>
""",
        encoding="utf-8",
    )
    print("Ícones adaptativos e cores gerados.")


if __name__ == "__main__":
    main()
