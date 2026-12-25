# Partes de outros autores

**Fusion Core**, GPL-3.0, de All Of Us Mods. A pasta `carregador` parte do commit [bf4c69d](https://github.com/All-Of-Us-Mods/FusionCore/tree/bf4c69d) e foi modificada em dezembro de 2026. As mudanças estão em [carregador/README.md](carregador/README.md).

Estes arquivos prontos vieram desse commit sem nenhuma mudança (os hashes do git são iguais):

| Arquivo | Conteúdo | Projeto de origem |
|---|---|---|
| `assets/BepInEx-arm64.zip` | BepInEx adaptado ao Android, com Il2CppInterop, HarmonyX, MonoMod, Cpp2IL, AsmResolver e Mono.Cecil | [BepInEx](https://github.com/BepInEx/BepInEx), [Il2CppInterop](https://github.com/BepInEx/Il2CppInterop), [HarmonyX](https://github.com/BepInEx/HarmonyX), [MonoMod](https://github.com/MonoMod/MonoMod), [Cpp2IL](https://github.com/SamboyCoding/Cpp2IL), [AsmResolver](https://github.com/Washi1337/AsmResolver), [Cecil](https://github.com/jbevain/cecil) |
| `assets/dotnet-arm64.zip`, `libcoreclr.so`, `libclrjit.so`, `libmscor*.so`, `libSystem.*.so` | .NET 10 | [dotnet/runtime](https://github.com/dotnet/runtime) |
| `assets/il2cpp2mono-arm64.zip` | Mono e a ponte il2cpp2mono | [mono](https://github.com/mono/mono) |
| `libdobby.so` | Dobby | [jmpews/Dobby](https://github.com/jmpews/Dobby) |
| `libcrypto.so`, `libssl.so` | OpenSSL | [openssl](https://github.com/openssl/openssl) |

`assets/preparador.zip` é feito por `carregador/preparador`. Ele leva o `Il2CppInterop.Generator.dll` do pacote acima com um ajuste, que está em `carregador/preparador/ajuste`.

**Rubik**, SIL Open Font License, em `src/Desktop/GckLauncher.Desktop/Assets/Fonts/OFL.txt`.

As bibliotecas baixadas na compilação (AndroidX, Compose, Kotlin, Material, Protobuf e outras) estão nos arquivos `build.gradle.kts`, cada uma com a própria licença.

Este repositório não contém nenhum arquivo do Among Us nem do Unity.
