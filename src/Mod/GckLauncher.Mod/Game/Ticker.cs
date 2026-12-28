using System;
using GckLauncher.Mod.Core;
using Il2CppInterop.Runtime.Attributes;
using UnityEngine;

namespace GckLauncher.Mod.Game;

/// <summary>Coração do mod: um componente que acompanha o jogo do começo ao fim.</summary>
public sealed class Ticker : MonoBehaviour
{
    public Ticker(IntPtr pointer) : base(pointer) { }

    private const int MaxErrors = 10;
    private UnityGame _game = null!;
    private UnityServer _server = null!;
    private Session _session = null!;
    private Panel _panel = null!;
    private PanelView _view = null!;
    private SettingsButton _button = null!;
    private AutoJoin? _join;
    private Action[] _steps = Array.Empty<Action>();
    private float _nextSession;
    private int _errors;

    private void Start()
    {
        _game = new UnityGame(Plugin.Info);
        _server = new UnityServer(Plugin.Info);
        _session = new Session(_game, _server, Plugin.Info);
        _panel = new Panel(_session, _game, Plugin.Pack);
        _view = new PanelView(transform, _panel, _game);
        _button = new SettingsButton("GckLauncherButton", () => "Gck Launcher", _panel.Open, Plugin.Output.LogInfo);
        _session.Unlocked += achievement => _view.Notify("Conquista desbloqueada", achievement.Name);
        if (Plugin.Info.Join is { } join) _join = new AutoJoin(_game, join.Code, join.Region, error => _view.Notify("Não deu para entrar na sala", error, "tripulante", true));
        _steps = new Action[] { _server.Update, Regions.Update, UpdateSession, _button.Update, UpdatePanel, UpdateJoin };
    }

    private void Update()
    {
        if (_errors >= MaxErrors) return;
        // Uma parte com defeito, por exemplo depois de o jogo mudar, não pode parar as outras nem o jogo.
        foreach (var step in _steps) Try(step);
    }

    private void UpdateSession()
    {
        var now = Time.realtimeSinceStartup;
        if (now < _nextSession) return;
        _nextSession = now + 0.25f;
        _session.Update(now);
    }

    private void UpdateJoin()
    {
        if (_join is not null && _join.Update()) _join = null;
    }

    private void UpdatePanel()
    {
        if (_panel.IsOpen && !_button.IsMenuOpen) _panel.Close();
        _view.Update();
    }

    [HideFromIl2Cpp]
    private void Try(Action action)
    {
        try { action(); }
        catch (Exception ex)
        {
            Plugin.Output.LogError(ex);
            if (++_errors < MaxErrors) return;
            Plugin.Output.LogError("Erros demais: o mod do GCK Launcher parou nesta sessão.");
            try { _panel.Close(); _view.Update(); } catch (Exception) { /* já registrado acima */ }
        }
    }
}

/// <summary>Entra na sala pedida pelo launcher assim que o menu do jogo fica pronto.</summary>
internal sealed class AutoJoin
{
    private const float Limit = 180, Settle = 2;
    private readonly UnityGame _game;
    private readonly string _code, _region;
    private readonly Action<string> _failed;
    private float _started, _ready;

    public AutoJoin(UnityGame game, string code, string region, Action<string> failed) => (_game, _code, _region, _failed) = (game, code, region, failed);

    /// <summary>True = terminou, com ou sem sucesso.</summary>
    public bool Update()
    {
        var now = Time.realtimeSinceStartup;
        if (_started == 0) _started = now;
        if (_game.IsAtMainMenu)
        {
            // Um instante a mais: o menu ainda abre avisos e confere a conta logo depois do login.
            if (_ready == 0) _ready = now + Settle;
            if (now < _ready) return false;
            Plugin.Output.LogInfo($"Entrando na sala {_code} ({_region}).");
            if (_game.Join(_code, _region) is { } error) _failed(error);
            return true;
        }
        if (_game.Room is not null) return true; // a pessoa já entrou em outra
        if (now - _started < Limit) return false;
        _failed($"O login do Among Us demorou. Entre pelo código {_code}.");
        return true;
    }
}
