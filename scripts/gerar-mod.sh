#!/usr/bin/env bash
# Compila o mod que o launcher põe no Among Us e grava em src/Mod/GckLauncher.Mod.dll, de onde os dois launchers o embutem.
# Precisa do .NET SDK 10. Confere o código contra o jogo do PC e o de Android; a DLL entregue é uma só.
set -euo pipefail
jogo="${1:-2026.9.29}"
raiz="$(cd "$(dirname "$0")/.." && pwd)"
pasta="$raiz/src/Mod/Interop/jogo"
for plataforma in Steam Android; do
  marca="$pasta/$plataforma/versao-$jogo.txt"
  [ -f "$marca" ] && continue
  rm -rf "${pasta:?}/$plataforma"
  libs="$(mktemp -d)"
  nome="amongus.gamelibs.${plataforma,,}"
  curl -fsSL -o "$libs/libs.zip" "https://nuget.bepinex.dev/v3/package/$nome/$jogo/$nome.$jogo.nupkg"
  unzip -q "$libs/libs.zip" -d "$libs"
  dotnet run --project "$raiz/src/Mod/Interop" -c Release -- "$libs/build" "$pasta/$plataforma"
  touch "$marca"
  rm -rf "$libs"
done
saida="$(mktemp -d)"
for plataforma in Android Steam; do
  dotnet build "$raiz/src/Mod/GckLauncher.Mod" -c Release -v quiet --nologo -p:GamePlatform=$plataforma -o "$saida/$plataforma"
done
cp "$saida/Steam/GckLauncher.Mod.dll" "$raiz/src/Mod/GckLauncher.Mod.dll"
rm -rf "$saida"
sha256sum "$raiz/src/Mod/GckLauncher.Mod.dll"
