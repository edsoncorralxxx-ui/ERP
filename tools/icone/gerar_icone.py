#!/usr/bin/env python3
"""Gera o ícone do aplicativo do Mac a partir da marca oficial (design-system/assets/Logos/renda-erp.png).

Recorta do PNG da marca o "R", o "+" e o "ERP" (as letras e cores reais, sem redesenhar) e os monta numa placa
branca no formato dos ícones do macOS (área útil de 824 px num quadro de 1024 px, cantos arredondados e sombra
suave). Saída: apps/desktop/build/icon.png (1024 px) e apps/desktop/build/icon.icns, usados pelo electron-builder.
Uso: python3 tools/icone/gerar_icone.py
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

RAIZ = Path(__file__).resolve().parents[2]
MARCA = RAIZ / "design-system" / "assets" / "Logos" / "renda-erp.png"
SAIDA = RAIZ / "apps" / "desktop" / "build"

LADO = 1024
PLACA = 824          # área útil do ícone no macOS (Big Sur em diante)
RAIO = 185           # cantos da placa
FUNDO = (255, 255, 255, 255)
BORDA = (226, 229, 236, 255)


def recorte(img, x0, x1):
    """Glifos entre as colunas x0 e x1, aparados pela transparência."""
    parte = img.crop((x0, 0, x1, img.height))
    return parte.crop(parte.getbbox())


def componente(img, semente):
    """Só a forma conectada à `semente` (o "R" encosta no "e" nas colunas, mas não nos pixels)."""
    alfa = img.getchannel("A").load()
    largura, altura = img.size
    vistos, pilha = set(), [semente]
    while pilha:
        x, y = pilha.pop()
        if (x, y) in vistos or not (0 <= x < largura and 0 <= y < altura) or alfa[x, y] <= 40:
            continue
        vistos.add((x, y))
        pilha.extend(((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)))
    mascara = Image.new("L", img.size, 0)
    m = mascara.load()
    for x, y in vistos:
        m[x, y] = 255
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    out.paste(img, (0, 0), mascara)
    return out.crop(out.getbbox())


def main():
    marca = Image.open(MARCA).convert("RGBA")
    # Colunas medidas no PNG da marca (1462 × 512): "Renda" 89–814, "+" 842–1001, "ERP" 1051–1272.
    r = componente(marca, (100, 300))
    mais = recorte(marca, 842, 1001)
    erp = recorte(marca, 1051, 1272)

    base = Image.new("RGBA", (LADO, LADO), (0, 0, 0, 0))
    m = (LADO - PLACA) // 2
    caixa = (m, m, m + PLACA, m + PLACA)
    sombra = Image.new("RGBA", (LADO, LADO), (0, 0, 0, 0))
    ImageDraw.Draw(sombra).rounded_rectangle((m, m + 12, m + PLACA, m + PLACA + 12), RAIO, fill=(20, 30, 60, 70))
    base.alpha_composite(sombra.filter(ImageFilter.GaussianBlur(18)))
    ImageDraw.Draw(base).rounded_rectangle(caixa, RAIO, fill=FUNDO, outline=BORDA, width=4)

    # "R+" grande no centro, "ERP" embaixo; tudo na proporção original das letras.
    alvo_r = 330
    esc = alvo_r / r.height
    r2 = r.resize((round(r.width * esc), alvo_r), Image.LANCZOS)
    mais2 = mais.resize((round(mais.width * esc), round(mais.height * esc)), Image.LANCZOS)
    erp2 = erp.resize((round(erp.width * esc * 1.1), round(erp.height * esc * 1.1)), Image.LANCZOS)
    espaco = round(18 * esc)
    largura = r2.width + espaco + mais2.width
    topo = m + 150
    x0 = (LADO - largura) // 2
    base.alpha_composite(r2, (x0, topo))
    # O "+" alinhado como na marca: o centro do "+" um pouco abaixo do meio do "R".
    base.alpha_composite(mais2, (x0 + r2.width + espaco, topo + round((r2.height - mais2.height) * 0.72)))
    base.alpha_composite(erp2, ((LADO - erp2.width) // 2, topo + r2.height + 60))

    SAIDA.mkdir(parents=True, exist_ok=True)
    base.save(SAIDA / "icon.png")
    base.save(SAIDA / "icon.icns", sizes=[(16, 16), (32, 32), (64, 64), (128, 128), (256, 256), (512, 512), (1024, 1024)])
    print(f"{(SAIDA / 'icon.png').relative_to(RAIZ)} e icon.icns gerados")


if __name__ == "__main__":
    main()
