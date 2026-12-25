using System;
using System.Collections.Generic;
using System.Linq;
using System.Text.Json;

namespace GckLauncher.Mod.Core;

/// <summary>Sala online atual. InLobby fica falso durante a partida e na tela de fim.</summary>
public sealed record Room(string Code, string Region, int Players, int MaxPlayers, bool IsHost, bool InLobby);

public enum MatchPhase { None, Playing, Ended }

/// <summary>O que o mod precisa do Among Us. Nos testes, um jogo de mentira.</summary>
public interface IGame
{
    string Version { get; }
    bool IsAndroid { get; }
    /// <summary>Null até o jogo carregar o jogador.</summary>
    string? PlayerName { get; }
    /// <summary>Hash da conta do Among Us. Null sem login.</summary>
    string? Account { get; }
    Room? Room { get; }
    /// <summary>Partida de verdade, online ou local. O treino não conta.</summary>
    MatchPhase Phase { get; }
    /// <summary>Entra na sala sem reabrir o jogo. Devolve o motivo se não der.</summary>
    string? Join(string code, string region);
    /// <summary>Passa a sala ao launcher, que instala os mods e reabre o jogo. Devolve o motivo se não der.</summary>
    string? HandToLauncher(string matchId);
    /// <summary>Abre o teclado do celular; no PC as teclas chegam por <see cref="Panel.Type"/>.</summary>
    void StartTyping(string text, int maxLength);
    void StopTyping();
    void Log(string text);
}

public interface IServer
{
    /// <summary>Responde na mesma linha de execução do jogo. Status 0 = sem resposta.</summary>
    void Send(string method, string path, string? body, Action<int, string> done);
}

/// <summary>O que acontece com ou sem a janela aberta: tempo de uso, conquistas e a sala divulgada.</summary>
public sealed class Session
{
    public const string FirstMatch = "primeira-partida";
    private const double BeatEvery = 120, ShareEvery = 30, RetryEvery = 30, LeftFor = 20;
    private readonly IGame _game;
    private readonly IServer _server;
    private readonly HashSet<string> _pending = new();
    private double _nextBeat, _nextShare, _nextUnlock, _nextAchievements, _lastSeen;
    private string? _sharedCode;
    private bool _named, _listed, _unlocking, _sharing;
    private MatchPhase _phase;

    public Session(IGame game, IServer server, LaunchInfo info) => (_game, _server, Info) = (game, server, info);

    public LaunchInfo Info { get; }
    public double Now { get; private set; }
    /// <summary>Null até a primeira resposta do servidor.</summary>
    public List<Achievement>? Achievements { get; private set; }
    /// <summary>Nome da partida divulgada. Null = nada divulgado.</summary>
    public string? Shared { get; private set; }
    public string? ShareError { get; private set; }
    /// <summary>A sala já apareceu na lista do servidor.</summary>
    public bool IsListed => _listed;
    public event Action? Changed;
    public event Action<Achievement>? Unlocked;

    public void Update(double now)
    {
        Now = now;
        var name = _game.PlayerName;
        // O nome só carrega depois do menu; quando chega, vai logo, sem esperar o próximo sinal.
        if (now >= _nextBeat || (!_named && name is not null))
        {
            _nextBeat = now + BeatEvery;
            _named = name is not null;
            var account = _game.Account;
            _server.Send("POST", "/v1/beat", Answers.Json(w => { if (name is not null) w.WriteString("name", name); if (account is not null) w.WriteString("account", account); }), (status, _) =>
            {
                // Servidor acordando: tenta antes dos 2 minutos.
                if (status is 0 or >= 500) _nextBeat = Math.Min(_nextBeat, Now + RetryEvery);
            });
        }
        if (Achievements is null && now >= _nextAchievements) LoadAchievements();

        var phase = _game.Phase;
        if (phase == MatchPhase.Ended && _phase == MatchPhase.Playing) Earn(FirstMatch);
        _phase = phase;
        if (_pending.Count > 0 && now >= _nextUnlock && !_unlocking) Unlock(_pending.First());
        UpdateSharing(now);
    }

    public void LoadAchievements()
    {
        _nextAchievements = Now + RetryEvery;
        _server.Send("GET", "/v1/achievements", null, (status, text) => { if (Read(status, text, Answers.Achievements) is { } list) Keep(list); });
    }

    private void Keep(List<Achievement> list)
    {
        Achievements = list;
        Changed?.Invoke();
    }

    private void Earn(string id)
    {
        if (Achievements?.FirstOrDefault(a => a.Id == id)?.UnlockedAt is null) _pending.Add(id);
    }

    private void Unlock(string id)
    {
        _unlocking = true;
        _nextUnlock = Now + RetryEvery;
        var known = Achievements;
        _server.Send("POST", $"/v1/achievements/{id}", null, (status, text) =>
        {
            _unlocking = false;
            if (status is 0 or 429 or >= 500) return; // tenta de novo
            _pending.Remove(id);
            if (Read(status, text, Answers.Achievements) is not { } list) return;
            var isNew = known?.FirstOrDefault(a => a.Id == id) is null or { UnlockedAt: null };
            Keep(list);
            if (isNew && list.FirstOrDefault(a => a.Id == id) is { } earned) Unlocked?.Invoke(earned);
        });
    }

    // ---- Partida divulgada

    /// <summary>Por que não dá para divulgar agora. Null = pode.</summary>
    public string? WhyNotShare() => _game.Room switch
    {
        null => "Crie uma sala online primeiro. Depois abra as configurações dentro dela e volte aqui.",
        { IsHost: false } => "Só quem criou a sala pode divulgar a partida.",
        { InLobby: false } => "Espere a partida terminar para divulgar a sala.",
        _ => null
    };

    public void Share(string title)
    {
        (Shared, ShareError, _nextShare, _lastSeen, _sharedCode) = (title, null, 0, Now, _game.Room?.Code);
        UpdateSharing(Now);
        Changed?.Invoke();
    }

    public void StopSharing()
    {
        Shared = null;
        Unlist();
        Changed?.Invoke();
    }

    private void UpdateSharing(double now)
    {
        if (Shared is not { } title) return;
        if (_game.Room is not { IsHost: true } room)
        {
            // "Jogar de novo" passa um instante fora da sala: sai da lista já, mas só esquece se não voltar.
            Pause();
            if (now - _lastSeen > LeftFor) StopSharing();
            return;
        }
        if (room.Code != _sharedCode) { StopSharing(); return; } // é outra sala
        _lastSeen = now;
        // Começou: sai da lista, e volta sozinha quando todos voltarem para a sala.
        if (!room.InLobby) { Pause(); return; }
        if (now < _nextShare || _sharing) return;
        _nextShare = now + ShareEvery;
        _sharing = true;
        var body = Answers.Json(w =>
        {
            w.WriteString("title", title);
            w.WriteString("code", room.Code);
            w.WriteString("region", room.Region);
            w.WriteNumber("players", Math.Min(room.Players, room.MaxPlayers));
            w.WriteNumber("maxPlayers", room.MaxPlayers);
            w.WriteString("gameVersion", _game.Version);
            w.WriteString("platform", _game.IsAndroid ? "Android" : "Windows");
            w.WriteStartArray("mods");
            foreach (var mod in Info.Mods)
            {
                w.WriteStartObject();
                w.WriteString("name", mod.Name);
                w.WriteString("version", mod.Version);
                if (mod.Sha256 is not null) w.WriteString("sha256", mod.Sha256);
                w.WriteEndObject();
            }
            w.WriteEndArray();
        });
        _server.Send("POST", "/v1/matches", body, (status, text) =>
        {
            _sharing = false;
            // Parou ou começou enquanto o pedido ia: ele não pode deixar a sala na lista.
            if (Shared is null || _game.Room is not { InLobby: true, IsHost: true }) { _listed = true; Unlist(); return; }
            _listed = status is >= 200 and < 300 || (_listed && status is 0 or >= 500);
            ShareError = status is >= 200 and < 300 ? null : ErrorIn(status, text);
            if (status is >= 400 and < 500 and not 429) Shared = null; // recusada: repetir não adianta
            Changed?.Invoke();
        });
    }

    private void Pause()
    {
        if (_listed) Unlist();
        _nextShare = 0;
    }

    private void Unlist()
    {
        if (_listed) _server.Send("DELETE", "/v1/matches", null, (_, _) => { });
        _listed = false;
    }

    // ---- Entrar

    /// <summary>Mods exigidos que faltam neste perfil.</summary>
    public List<RoomMod> Missing(OpenMatch match) => match.Mods.Where(m => m.Required && (m.Sha256 is null || Info.Mods.All(own => own.Sha256 != m.Sha256))).ToList();

    /// <summary>Mods deste perfil que a sala não usa e que podem atrapalhar.</summary>
    public List<OwnMod> Extra(OpenMatch match) => Info.Mods.Where(own => !own.HostOnly && match.Mods.All(m => m.Sha256 is null || m.Sha256 != own.Sha256)).ToList();

    // ---- Respostas

    public void Get<T>(string path, Func<JsonElement, T> read, Action<T?, string?> done) where T : class => _server.Send("GET", path, null, (status, text) =>
    {
        var value = Read(status, text, read);
        done(value, value is null ? ErrorIn(status, text) : null);
    });

    private T? Read<T>(int status, string text, Func<JsonElement, T> read) where T : class
    {
        if (status is < 200 or >= 300) return null;
        try
        {
            using var document = JsonDocument.Parse(text);
            return read(document.RootElement);
        }
        catch (Exception ex) when (ex is JsonException or InvalidOperationException)
        {
            _game.Log($"Resposta inesperada do servidor: {ex.Message}");
            return null;
        }
    }

    private static string ErrorIn(int status, string text)
    {
        if (status == 0) return "Não consegui falar com o servidor do GCK Launcher. Verifique sua internet e tente de novo.";
        try
        {
            using var document = JsonDocument.Parse(text);
            if (document.RootElement.Text("error") is { } error) return error;
        }
        catch (JsonException) { } // a hospedagem responde em HTML quando ela mesma falha
        return status is >= 200 and < 300 ? "O servidor mandou uma resposta que este mod não entende. Atualize o GCK Launcher."
            : $"O servidor do GCK Launcher está com problemas (HTTP {status}). Tente de novo em alguns minutos.";
    }
}
