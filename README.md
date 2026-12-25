# GCK Launcher para Android: código-fonte

Código do app de Android do [GCK Launcher](https://gckplays.github.io/launcher/), o launcher de mods de Among Us do canal GCK Plays. Está sob a [GPL-3.0](LICENSE), porque o app inclui uma versão modificada do [Fusion Core](https://github.com/All-Of-Us-Mods/FusionCore), que usa essa licença.

O app pronto fica na [última versão publicada](https://github.com/GckPlays/launcher/releases/latest), no arquivo `GCK-Launcher.apk`. Este ramo tem o código da versão escrita em `versao.txt`.

| Pasta | Conteúdo |
|---|---|
| `src/Android` | O app, em Kotlin e Jetpack Compose |
| `carregador` | A versão modificada do Fusion Core, que abre o jogo com os mods |
| `src/Desktop/GckLauncher.Desktop/Assets` | A arte usada na compilação. O caminho é o mesmo do projeto original |
| `src/Mod` | O mod do launcher, que vai dentro do app. `bash scripts/gerar-mod.sh` o compila e precisa do .NET SDK 10 |
| `versao.txt` | A versão do app |

O launcher de Windows e o servidor de códigos são programas separados e não fazem parte deste código.

## Compilar

Você precisa do JDK 17 ou mais novo e do Android SDK 36, com o NDK 27.0.12077973 e o CMake 3.22.1.

```
bash scripts/gerar-mod.sh
cd src/Android
./gradlew :core:test :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

Para um APK de lançamento, use a sua própria chave: `./gradlew :app:assembleRelease -Pgck.signing=/caminho/assinatura.properties`, com `storeFile`, `storePassword`, `keyAlias` e `keyPassword`. O Android só instala um APK por cima de outro com a mesma chave: desinstale o app oficial antes de instalar o seu.

`sh carregador/preparador/gerar.sh` recria o `preparador.zip` e precisa do .NET SDK 10.

As fontes Amongus e VCR OSD Mono, os efeitos sonoros e a música do menu não estão aqui, porque não têm licença livre. Sem eles o app usa a fonte Rubik e fica sem som. Para usá-los, coloque os seus em `Assets/Fonts`, `Assets/Sounds` e `musica/menu.mp3`.

## Licenças

O código está sob a GPL-3.0. As partes de outros autores estão em [AVISOS.md](AVISOS.md). O nome GCK Launcher, a logo e a arte são do GCK Plays: a GPL deste código não dá permissão para usá-los em outro app como se fosse o oficial.

## Aviso legal

This mod is not affiliated with Among Us or Innersloth LLC, and the content contained therein is not endorsed or otherwise sponsored by Innersloth LLC. Portions of the materials contained herein are property of Innersloth LLC. © Innersloth LLC.
