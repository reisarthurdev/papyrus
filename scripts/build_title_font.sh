#!/bin/sh
# Gera assets/fonts/GoogleSansFlex-Title.ttf a partir da Google Sans Flex variável (Google Fonts, OFL):
# só caracteres latinos e os eixos fixados (peso 650, arredondado), para o APK não levar 3,9 MB.
# Requer: pip install fonttools
set -e
SRC="$1" # GoogleSansFlex[ROND,opsz,slnt,wdth,wght].ttf
pyftsubset "$SRC" --unicodes="U+0020-007E,U+00A0-00FF,U+0100-017F,U+2010-2027,U+2030-203A,U+20AC" \
  --layout-features='*' --output-file=/tmp/gsf-latin.ttf
fonttools varLib.instancer /tmp/gsf-latin.ttf opsz=22 slnt=0 wdth=100 ROND=100 wght=650 \
  -o app/src/main/assets/fonts/GoogleSansFlex-Title.ttf
