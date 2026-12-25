using System;
using System.IO;
using System.Linq;
using System.Reflection;
using BepInEx;
using BepInEx.Logging;
using BepInEx.Unity.IL2CPP;
using GckLauncher.Mod.Core;

namespace GckLauncher.Mod.Game;

/// <summary>
/// Posto e tirado pelo GCK Launcher a cada abertura do jogo. Não altera nenhuma função do Among Us (sem Harmony):
/// só observa o jogo a cada quadro, então uma atualização do jogo desliga o que mudou, sem derrubar o resto.
/// </summary>
[BepInPlugin("com.gckplays.launcher", "GCK Launcher", MyVersion)]
public sealed class Plugin : BasePlugin
{
    // O BepInEx só aceita três números; a versão de verdade fica no arquivo.
    private const string MyVersion = "1.0.0";
    internal static ManualLogSource Output = null!;
    internal static LaunchInfo Info = null!;
    internal static Pack Pack = null!;

    public override void Load()
    {
        Output = Log;
        var assembly = Assembly.GetExecutingAssembly();
        // Sem depender do caminho da própria DLL, que o .NET do celular pode não informar.
        var file = Directory.EnumerateFiles(Paths.PluginPath, LaunchInfo.FileName, SearchOption.AllDirectories).FirstOrDefault();
        if (file is null)
        {
            Log.LogWarning($"Sem {LaunchInfo.FileName} ao lado do mod: o jogo não foi aberto pelo GCK Launcher.");
            return;
        }
        try { Info = LaunchInfo.Read(File.ReadAllText(file)); }
        catch (Exception ex) when (ex is IOException or System.Text.Json.JsonException) { Log.LogError($"{file}: {ex.Message}"); return; }
        if (!Uri.TryCreate(Info.Server, UriKind.Absolute, out _) || Info.Player.Length == 0)
        {
            Log.LogWarning("O GCK Launcher está sem servidor: ranking, conquistas e partidas rápidas ficam desligados.");
            return;
        }
        using (var pack = assembly.GetManifestResourceStream("pacote.bin")!) Pack = Pack.Read(pack);
        AddComponent<Ticker>();
        Log.LogInfo($"GCK Launcher {assembly.GetName().Version?.ToString(3)} ligado, com {Info.Mods.Count} mods no perfil.");
    }
}
