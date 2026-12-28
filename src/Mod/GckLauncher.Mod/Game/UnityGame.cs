using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text;
using AmongUs.Data;
using BepInEx.Unity.IL2CPP.Utils;
using GckLauncher.Mod.Core;
using InnerNet;
using UnityEngine;

namespace GckLauncher.Mod.Game;

internal sealed class UnityGame : IGame
{
    private readonly LaunchInfo _info;
    private string? _accountId, _account;
    private float _quitAt;

    public UnityGame(LaunchInfo info)
    {
        _info = info;
        IsAndroid = Application.platform == RuntimePlatform.Android;
        Version = Application.version;
    }

    public string Version { get; }
    public bool IsAndroid { get; }
    /// <summary>Teclado do celular, enquanto aberto.</summary>
    public TouchScreenKeyboard? Keyboard { get; private set; }

    public string? PlayerName
    {
        get
        {
            if (!DataManager.IsPlayerLoaded) return null;
            var name = DataManager.Player?.Customization?.Name;
            return string.IsNullOrWhiteSpace(name) ? null : name.Trim();
        }
    }

    private static bool IsLoggedIn => DestroyableSingleton<EOSManager>.InstanceExists && DestroyableSingleton<EOSManager>.Instance.HasFinishedLoginFlow();

    public string? Account
    {
        get
        {
            if (!IsLoggedIn) return null;
            var id = DestroyableSingleton<EOSManager>.Instance.ProductUserId;
            if (string.IsNullOrEmpty(id)) return null;
            // Só o hash sai daqui. O identificador da conta não vai para o servidor.
            if (id != _accountId) (_accountId, _account) = (id, Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes("gck-conta:" + id))).ToLowerInvariant());
            return _account;
        }
    }

    private static AmongUsClient? Client => AmongUsClient.Instance is { } client && client ? client : null;

    public Room? Room
    {
        get
        {
            if (Client is not { } client || client.NetworkMode != NetworkModes.OnlineGame || client.GameState == InnerNetClient.GameStates.NotJoined || client.GameId == 0) return null;
            var players = GameData.Instance;
            var options = GameOptionsManager.Instance?.CurrentGameOptions;
            return new Room(GameCode.IntToGameName(client.GameId) ?? "", ServerName, players ? Math.Max(1, players.PlayerCount) : 1, options?.MaxPlayers ?? 15, client.AmHost,
                client.GameState == InnerNetClient.GameStates.Joined && LobbyBehaviour.Instance);
        }
    }

    private static string ServerName => DestroyableSingleton<ServerManager>.InstanceExists ? DestroyableSingleton<ServerManager>.Instance.CurrentRegion is { } region ? Regions.NameOf(region) : "" : "";

    public MatchPhase Phase => Client is not { } client || client.NetworkMode == NetworkModes.FreePlay ? MatchPhase.None : client.GameState switch
    {
        InnerNetClient.GameStates.Started => MatchPhase.Playing,
        InnerNetClient.GameStates.Ended => MatchPhase.Ended,
        _ => MatchPhase.None
    };

    /// <summary>Menu inicial carregado e login terminado: dá para entrar em salas.</summary>
    public bool IsAtMainMenu
    {
        get
        {
            if (!IsLoggedIn || Client is not { GameState: InnerNetClient.GameStates.NotJoined }) return false;
            var menu = UnityEngine.Object.FindObjectOfType<MainMenuManager>();
            return menu && menu.finishStartup;
        }
    }

    public string? Join(string code, string region)
    {
        if (Client is not { } client) return "O Among Us ainda está abrindo. Tente de novo em instantes.";
        if (client.GameState != InnerNetClient.GameStates.NotJoined) return "Saia da sala em que você está e tente de novo pelo menu do jogo.";
        if (!IsAtMainMenu) return "Volte ao menu inicial do Among Us e espere o login terminar.";
        var servers = DestroyableSingleton<ServerManager>.Instance;
        if (Regions.NameOf(servers.CurrentRegion) != region)
        {
            var target = servers.AvailableRegions.FirstOrDefault(r => Regions.NameOf(r) == region);
            if (target is null) return $"Seu jogo não tem o servidor \"{region}\" dessa sala.";
            servers.SetRegion(target);
        }
        var id = GameCode.GameNameToInt(code);
        if (id is 0 or -1) return $"O código {code} não é válido.";
        client.NetworkMode = NetworkModes.OnlineGame;
        client.StartCoroutine(client.CoJoinOnlineGameFromCode(id, false));
        return null;
    }

    public string? HandToLauncher(string matchId)
    {
        if (IsAndroid)
        {
            Application.OpenURL($"gcklauncher://entrar/{Uri.EscapeDataString(matchId)}?k={Uri.EscapeDataString(_info.Key ?? "")}");
            return null;
        }
        if (_info.LauncherExe is not { } exe || _info.RequestFile is not { } file || !File.Exists(exe)) return "Não achei o GCK Launcher. Abra o launcher e entre por Partidas Rápidas.";
        try
        {
            var draft = file + ".novo";
            File.WriteAllText(draft, Answers.Json(w => w.WriteString("match", matchId)));
            File.Move(draft, file, true);
            var start = new ProcessStartInfo(exe, "--entrar") { UseShellExecute = false, WorkingDirectory = Path.GetDirectoryName(exe)! };
            // O jogo aberto pelo launcher herdaria estas marcas, e o BepInEx acharia que já está rodando.
            foreach (var name in start.Environment.Keys.Where(k => k.StartsWith("DOORSTOP_", StringComparison.OrdinalIgnoreCase)).ToList()) start.Environment.Remove(name);
            using (Process.Start(start)) { }
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or System.ComponentModel.Win32Exception)
        {
            Plugin.Output.LogError(ex);
            return "Não consegui abrir o GCK Launcher. Abra o launcher e entre por Partidas Rápidas.";
        }
        _quitAt = Time.realtimeSinceStartup + 0.5f;
        return null;
    }

    /// <summary>Teclado e saída do jogo, uma vez por quadro.</summary>
    public void Update(Panel panel)
    {
        if (_quitAt > 0 && Time.realtimeSinceStartup >= _quitAt)
        {
            _quitAt = 0;
            Application.Quit();
        }
        if (!panel.IsTyping) return;
        if (Keyboard is { } keyboard) panel.SetTyped(keyboard.text ?? "", keyboard.status != TouchScreenKeyboard.Status.Visible);
        else if (!IsAndroid && ReadKeys() is { Length: > 0 } keys) panel.Type(keys);
    }

    /// <summary>O Among Us de Android não tem inputString. Separado aqui, ele só é procurado quando este método roda, no PC.</summary>
    [System.Runtime.CompilerServices.MethodImpl(System.Runtime.CompilerServices.MethodImplOptions.NoInlining)]
    private static string ReadKeys() =>
#if CONFERE_ANDROID
        "";
#else
        Input.inputString;
#endif

    public void StartTyping(string text, int maxLength)
    {
        if (IsAndroid) Keyboard = TouchScreenKeyboard.Open(text, TouchScreenKeyboardType.Default, false, false, false, false, "", maxLength);
    }

    public void StopTyping()
    {
        if (Keyboard is not null) Keyboard.active = false;
        Keyboard = null;
    }

    public void Log(string text) => Plugin.Output.LogWarning(text);
}
