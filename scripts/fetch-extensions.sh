#!/usr/bin/env bash
# Baixa a versão MAIS NOVA de cada extensão direto do addons.mozilla.org
# e descompacta em app/src/main/assets/extensions/<nome>/ (viram extensões embutidas).
set -uo pipefail

DEST="app/src/main/assets/extensions"
rm -rf "$DEST"
mkdir -p "$DEST"

# Para adicionar outra: coloque o "slug" da página dela no addons.mozilla.org
EXTS="ublock-origin istilldontcareaboutcookies clearurls sponsorblock return-youtube-dislike decentraleyes"

for slug in $EXTS; do
  echo "→ $slug"
  if curl -fsSL --retry 3 -o "/tmp/$slug.xpi" "https://addons.mozilla.org/firefox/downloads/latest/$slug/latest.xpi"; then
    mkdir -p "$DEST/$slug"
    unzip -q -o "/tmp/$slug.xpi" -d "$DEST/$slug"
    rm -rf "$DEST/$slug/META-INF"
  else
    echo "   falhou, pulando $slug"
  fi
done

if [ ! -f "$DEST/ublock-origin/manifest.json" ]; then
  echo "ERRO: uBlock Origin não foi baixado" >&2
  exit 1
fi
echo "Extensões prontas:"; ls "$DEST"
