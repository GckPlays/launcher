#!/bin/sh
# Gera fusionApp/src/main/assets/preparador.zip. Precisa do .NET SDK 10.
set -e
cd "$(dirname "$0")"
work=$(mktemp -d)
unzip -q -d "$work/bepinex" ../fusionApp/src/main/assets/BepInEx-arm64.zip 'core/*'
core="$work/bepinex/core"
dotnet run --project ajuste -p:Core="$core" -- "$core/Il2CppInterop.Generator.dll" "$work/Il2CppInterop.Generator.dll"
cp "$work/Il2CppInterop.Generator.dll" "$core/"
dotnet build GckPrepare.csproj -c Release -p:Core="$core" -o "$work/out"
rm -f ../fusionApp/src/main/assets/preparador.zip
zip -jX ../fusionApp/src/main/assets/preparador.zip "$work/out/GckPrepare.dll" "$work/Il2CppInterop.Generator.dll"
rm -rf "$work"
