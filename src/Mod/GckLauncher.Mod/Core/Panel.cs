using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Text;

namespace GckLauncher.Mod.Core;

public enum Page { Home, Ranking, Achievements, Quick, Share, Matches }

/// <summary>
/// Janela do GCK Launcher dentro do jogo, com o visual das janelas do launcher (Theme.xaml). Cada mudança redesenha a imagem inteira;
/// as áreas clicáveis são anotadas durante o desenho.
/// </summary>
public sealed class Panel
{
    public const float Width = 1120, Height = 640;
    private const float Side = 34, Top = 96;
    private const uint Bg = 0x091512, Surface1 = 0x12251F, Raised = 0x1C3A30, RaisedHover = 0x275041, Line = 0x2B5445, Text = 0xEFFBF6, Muted = 0x9FC4B5,
        Highlight = 0x4BE0A8, Danger = 0xFF8F9B, Warning = 0xFFD479, AccentA = 0x0B8A55, AccentB = 0x0A7C78, AccentHoverA = 0x0FA466, AccentHoverB = 0x0D918C;
    private const int MatchesPerPage = 4, MaxTitle = 30;
    private static readonly (string Id, string Label)[] Periods = { ("day", "Hoje"), ("week", "Esta semana"), ("all", "Todos os tempos") };

    private readonly Session _session;
    private readonly IGame _game;
    private readonly Surface _view;
    private readonly List<(Box Box, Action Run)> _buttons = new();
    private int _hover = -1, _pressed = -1;
    private Page _page;
    private bool _dirty = true;

    private string _period = "day";
    private RankingPage? _ranking;
    private List<OpenMatch>? _matches;
    private string? _error, _message;
    private int _matchPage, _request;
    private string _title = "";
    private bool _typing;
    private OpenMatch? _asking;

    public Panel(Session session, IGame game, Pack pack)
    {
        (_session, _game) = (session, game);
        _view = new Surface(pack, Width, Height);
        session.Changed += () => _dirty = true;
    }

    public Surface View => _view;
    public bool IsOpen { get; private set; }
    public Page Page => _page;
    public bool IsTyping => _typing;

    public void Open()
    {
        IsOpen = true;
        Go(Page.Home);
    }

    public void Close()
    {
        EndTyping();
        IsOpen = false;
        _asking = null;
        _request++; // respostas atrasadas não mexem mais na janela
    }

    /// <summary>Esc no PC e o botão Voltar do celular.</summary>
    public void Back()
    {
        if (_asking is not null) { _asking = null; _message = null; _dirty = true; }
        else if (_typing) { EndTyping(); _dirty = true; }
        else if (_page == Page.Home) Close();
        else Go(_page is Page.Share or Page.Matches ? Page.Quick : Page.Home);
    }

    /// <summary>Redesenha se algo mudou. True = a imagem é outra.</summary>
    public bool Render()
    {
        if (!IsOpen || !_dirty) return false;
        _dirty = false;
        Draw();
        return true;
    }

    // ---- Entrada, em medidas da janela

    public void Move(float x, float y)
    {
        var over = _buttons.FindLastIndex(b => b.Box.Contains(x, y));
        if (over == _hover) return;
        _hover = over;
        _dirty = true;
    }

    public void Press(float x, float y)
    {
        Move(x, y);
        _pressed = _hover;
        if (_typing && _pressed < 0) EndTyping();
        _dirty = true;
    }

    public void Release(float x, float y, bool touch)
    {
        var target = _buttons.FindLastIndex(b => b.Box.Contains(x, y));
        var run = target >= 0 && target == _pressed ? _buttons[target].Run : null;
        _pressed = -1;
        if (touch) _hover = -1; // o dedo saiu da tela
        _dirty = true;
        run?.Invoke();
    }

    /// <summary>Teclas do PC. \b apaga e Enter termina.</summary>
    public void Type(string input)
    {
        if (!_typing) return;
        foreach (var rune in input.EnumerateRunes())
        {
            if (rune.Value == '\b') { if (_title.Length > 0) _title = _title[..^(_title.Length > 1 && char.IsLowSurrogate(_title[^1]) ? 2 : 1)]; }
            else if (rune.Value is '\n' or '\r') EndTyping();
            else if (!Rune.IsControl(rune) && _title.Length + rune.Utf16SequenceLength <= MaxTitle) _title += rune.ToString();
        }
        _dirty = true;
    }

    /// <summary>Texto inteiro, vindo do teclado do celular.</summary>
    public void SetTyped(string text, bool finished)
    {
        if (!_typing) return;
        text = string.Concat(text.EnumerateRunes().Where(r => !Rune.IsControl(r)));
        if (text.Length > MaxTitle) text = text[..MaxTitle];
        if (text != _title) { _title = text; _dirty = true; }
        if (finished) { EndTyping(); _dirty = true; }
    }

    private void EndTyping()
    {
        if (!_typing) return;
        _typing = false;
        _game.StopTyping();
    }

    // ---- Navegação e dados

    public void Go(Page page)
    {
        EndTyping();
        (_page, _error, _message, _asking, _hover, _dirty) = (page, null, null, null, -1, true);
        _request++;
        switch (page)
        {
            case Page.Ranking: LoadRanking(_period); break;
            case Page.Achievements: _session.LoadAchievements(); break;
            case Page.Matches: _matchPage = 0; LoadMatches(); break;
            case Page.Share when _title.Length == 0:
                var name = _game.PlayerName;
                _title = name is null ? "Minha partida" : $"Sala de {name}";
                break;
        }
    }

    private void LoadRanking(string period)
    {
        (_period, _ranking, _error, _dirty) = (period, null, null, true);
        Load("/v1/ranking?period=" + period, Answers.Ranking, page => _ranking = page);
    }

    private void LoadMatches()
    {
        (_matches, _error, _dirty) = (null, null, true);
        Load("/v1/matches?platform=" + (_game.IsAndroid ? "android" : "windows"), e => Answers.Matches(e, _game.IsAndroid), list => _matches = list);
    }

    private void Load<T>(string path, Func<System.Text.Json.JsonElement, T> read, Action<T> keep) where T : class
    {
        var request = ++_request;
        _session.Get(path, read, (value, error) =>
        {
            if (request != _request) return;
            _error = error;
            if (value is not null) keep(value);
            _dirty = true;
        });
    }

    private void Proceed(OpenMatch match)
    {
        _message = _session.Missing(match).Count > 0 || _session.Extra(match).Count > 0 ? _game.HandToLauncher(match.Id) : _game.Join(match.Code, match.Region);
        _dirty = true;
        if (_message is null) Close();
    }

    // ---- Desenho

    private void Draw()
    {
        _buttons.Clear();
        _view.Clear();
        var frame = new Box(0, 0, Width, Height);
        _view.Fill(frame, 18, Surface.Rgb(Bg));
        _view.Outline(frame, 18, 1, Surface.Rgb(Line));
        var x = Side;
        if (_page != Page.Home)
        {
            Button(new Box(Side, 26, 44, 44), "", Back, icon: Icon.Back);
            x += 60;
        }
        _view.Text("titulo", x, 22, _page switch
        {
            Page.Ranking => "Ranking", Page.Achievements => "Conquistas", Page.Quick => "Partidas rápidas",
            Page.Share => "Divulgar partida", Page.Matches => "Entrar em partidas", _ => "Gck Launcher"
        }, Surface.Rgb(Text));
        Button(new Box(Width - Side - 44, 26, 44, 44), "", Close, icon: Icon.Close);
        switch (_page)
        {
            case Page.Home: DrawHome(); break;
            case Page.Ranking: DrawRanking(); break;
            case Page.Achievements: DrawAchievements(); break;
            case Page.Quick: DrawQuick(); break;
            case Page.Share: DrawShare(); break;
            case Page.Matches: DrawMatches(); break;
        }
        if (_asking is { } match) DrawQuestion(match);
    }

    private void DrawHome()
    {
        var width = (Width - 2 * Side - 40) / 3;
        Card(new Box(Side, Top + 20, width, 400), "ranking", "Ver ranking", "Os 10 jogadores com mais tempo de GCK Launcher.", () => Go(Page.Ranking));
        Card(new Box(Side + width + 20, Top + 20, width, 400), "medalha", "Ver conquistas", "O que você já desbloqueou jogando com o launcher.", () => Go(Page.Achievements));
        Card(new Box(Side + 2 * (width + 20), Top + 20, width, 400), "tripulante", "Partidas rápidas", "Divulgue a sua sala ou entre na de outra pessoa.", () => Go(Page.Quick));
        _view.Paragraph("miudo", Side, 556, Width - 2 * Side, _session.Shared is { } title ? $"Sua partida \"{title}\" está sendo divulgada."
            : "Para desligar este botão no jogo, abra Ajustes no GCK Launcher.", Surface.Rgb(_session.Shared is null ? Muted : Highlight), 2);
    }

    private void DrawQuick()
    {
        var width = (Width - 2 * Side - 20) / 2;
        Card(new Box(Side, Top + 20, width, 400), "tripulante", "Divulgar partida", "Coloque a sua sala na lista para outras pessoas entrarem.", () => Go(Page.Share));
        Card(new Box(Side + width + 20, Top + 20, width, 400), "tripulante", "Entrar em partidas", "Veja as salas abertas agora e os mods de cada uma.", () => Go(Page.Matches));
    }

    private void Card(Box box, string picture, string title, string text, Action run)
    {
        var hot = Region(box, run);
        _view.Fill(box, 16, Surface.Rgb(hot ? Raised : Surface1));
        if (hot) _view.Outline(box, 16, 2, Surface.Rgb(Highlight));
        _view.Image(picture, box.X + box.Width / 2, box.Y + 130, hot ? 156 : 146);
        _view.TextCenter("subtitulo", new Box(box.X + 10, box.Y + 230, box.Width - 20, 44), title, Surface.Rgb(Text));
        _view.Paragraph("texto", box.X + 24, box.Y + 292, box.Width - 48, text, Surface.Rgb(Muted), 3, center: true);
    }

    private void DrawRanking()
    {
        var x = Side;
        foreach (var (id, label) in Periods)
        {
            var width = _view.Measure("texto", label) + 40;
            Button(new Box(x, Top, width, 40), label, () => LoadRanking(id), primary: id == _period);
            x += width + 10;
        }
        if (_ranking is not { } ranking) { Waiting("Carregando o ranking", () => LoadRanking(_period)); return; }
        if (ranking.Rows.Count == 0)
            _view.Paragraph("texto", Side, Top + 70, Width - 2 * Side, "Ninguém marcou tempo neste período ainda. O tempo conta com o launcher ou o jogo aberto.", Surface.Rgb(Muted));
        for (var i = 0; i < ranking.Rows.Count; i++) Row(new Box(Side, Top + 54 + i * 40, Width - 2 * Side, 36), ranking.Rows[i]);
        var foot = new Box(Side, Top + 54 + 10 * 40 + 6, Width - 2 * Side, 36);
        if (ranking.You is null) _view.Text("miudo", Side + 4, foot.Y + 9, _game.PlayerName is null
            ? "Escolha um nome no Among Us para aparecer no ranking." : "Você ainda não tem tempo neste período.", Surface.Rgb(Muted));
        else if (ranking.You.Position > 10) Row(foot, ranking.You);
    }

    private void Row(Box box, RankingRow row)
    {
        _view.Fill(box, 9, Surface.Rgb(row.IsYou ? Raised : Surface1));
        if (row.IsYou) _view.Outline(box, 9, 1.5f, Surface.Rgb(Highlight));
        var color = row.Position switch { 1 => 0xFFD34Du, 2 => 0xC3C9DCu, 3 => 0xE08A5Au, _ => Muted };
        var y = box.Y + (box.Height - _view.LineHeight("texto")) / 2;
        _view.Text("texto", box.X + 16, y, row.Position + "º", Surface.Rgb(color));
        var time = Duration(row.Seconds);
        var width = _view.Measure("texto", time);
        _view.Text("texto", box.X + 90, y, row.IsYou ? row.Name + " (você)" : row.Name, Surface.Rgb(Text), box.Width - 130 - width);
        _view.Text("texto", box.Right - 16 - width, y, time, Surface.Rgb(Text));
    }

    public static string Duration(long seconds) => seconds < 60 ? "menos de 1 min" : seconds < 3600 ? $"{seconds / 60} min" : $"{seconds / 3600} h {seconds % 3600 / 60:00} min";

    private void DrawAchievements()
    {
        if (_session.Achievements is not { } list) { Waiting("Carregando as conquistas", _session.LoadAchievements); return; }
        var done = list.Count(a => a.UnlockedAt is not null);
        _view.Text("texto", Side, Top + 4, $"{done} de {list.Count} desbloqueada{(list.Count == 1 ? "" : "s")}", Surface.Rgb(Muted));
        for (var i = 0; i < Math.Min(list.Count, 4); i++)
        {
            var item = list[i];
            var box = new Box(Side, Top + 40 + i * 116, Width - 2 * Side, 106);
            _view.Fill(box, 14, Surface.Rgb(Surface1));
            if (item.UnlockedAt is not null) _view.Outline(box, 14, 1.5f, Surface.Rgb(Highlight));
            _view.Image("medalha", box.X + 58, box.Y + 53, 82, item.UnlockedAt is null ? 0.25f : 1);
            _view.Text("nome", box.X + 118, box.Y + 18, item.Name, Surface.Rgb(Text), box.Width - 140);
            _view.Text("texto", box.X + 118, box.Y + 44, item.Description, Surface.Rgb(Muted), box.Width - 140);
            _view.Text("miudo", box.X + 118, box.Y + 74, item.UnlockedAt is { } at ? $"Desbloqueada em {at.ToLocalTime().ToString("dd/MM/yyyy", CultureInfo.InvariantCulture)}" : "Bloqueada",
                Surface.Rgb(item.UnlockedAt is null ? Muted : Highlight));
        }
    }

    private void DrawShare()
    {
        if (_session.Shared is { } shared)
        {
            var paused = _game.Room is { InLobby: false };
            var card = new Box(Side, Top, Width - 2 * Side, 300);
            _view.Fill(card, 14, Surface.Rgb(Surface1));
            _view.Text("subtitulo", card.X + 24, card.Y + 18, paused ? "Partida em andamento" : _session.IsListed ? "Sua sala está na lista" : "Colocando na lista", Surface.Rgb(Highlight));
            _view.Text("nome", card.X + 24, card.Y + 76, shared, Surface.Rgb(Text), card.Width - 48);
            if (_game.Room is { } room) _view.Text("texto", card.X + 24, card.Y + 108, $"Código {room.Code}  •  {room.Players}/{room.MaxPlayers} jogadores  •  {room.Region}", Surface.Rgb(Muted), card.Width - 48);
            _view.Paragraph("texto", card.X + 24, card.Y + 146, card.Width - 48, paused ? "A sala volta para a lista quando todos voltarem do jogo."
                : "Pode fechar esta janela. A sala sai da lista quando a partida começar ou quando você sair.", Surface.Rgb(Muted), 3);
            if (_session.ShareError is { } problem) _view.Paragraph("texto", card.X + 24, card.Y + 216, card.Width - 48, problem, Surface.Rgb(Danger), 2);
            Button(new Box(Side, 420, 300, 52), "Parar de divulgar", _session.StopSharing, danger: true);
            return;
        }
        if (_session.WhyNotShare() is { } reason)
        {
            _view.Fill(new Box(Side, Top, Width - 2 * Side, 130), 14, Surface.Rgb(Surface1));
            _view.Paragraph("texto", Side + 24, Top + 28, Width - 2 * Side - 48, reason, Surface.Rgb(Text), 4);
            return;
        }
        var current = _game.Room!;
        _view.Text("texto", Side, Top + 2, "Nome da partida", Surface.Rgb(Muted));
        var field = new Box(Side, Top + 30, Width - 2 * Side, 56);
        Region(field, () =>
        {
            if (_typing) return;
            _typing = true;
            _game.StartTyping(_title, MaxTitle);
        });
        _view.Fill(field, 10, Surface.Rgb(0x050D0B));
        _view.Outline(field, 10, _typing ? 2 : 1, Surface.Rgb(_typing ? Highlight : Line));
        var used = _title.Length == 0 && !_typing ? _view.Text("nome", field.X + 18, field.Y + 18, "Toque para escrever", Surface.Rgb(Muted)) : _view.Text("nome", field.X + 18, field.Y + 18, _title, Surface.Rgb(Text), field.Width - 40);
        if (_typing) _view.Fill(new Box(field.X + 20 + used, field.Y + 14, 2, 28), 0, Surface.Rgb(Highlight));
        _view.Text("miudo", Side, Top + 96, "Todo mundo vê esse nome. Não use dados pessoais.", Surface.Rgb(Muted));

        var info = new Box(Side, Top + 130, Width - 2 * Side, 190);
        _view.Fill(info, 14, Surface.Rgb(Surface1));
        _view.Text("nome", info.X + 24, info.Y + 20, $"Código {current.Code}", Surface.Rgb(Text));
        _view.Text("texto", info.X + 24, info.Y + 50, $"{current.Players}/{current.MaxPlayers} jogadores  •  {current.Region}", Surface.Rgb(Muted), info.Width - 48);
        var mods = _session.Info.Mods;
        _view.Paragraph("texto", info.X + 24, info.Y + 84, info.Width - 48, mods.Count == 0 ? "Sem mods" : "Mods: " + string.Join(", ", mods.Select(m => $"{m.Name} {m.Version}".Trim())), Surface.Rgb(Text), 3);
        Button(new Box(Side, 440, 300, 52), "Divulgar", () => { EndTyping(); _session.Share(_title.Trim()); }, primary: true, enabled: _title.Trim().Length > 0);
        if (_session.ShareError is { } error) _view.Paragraph("texto", Side + 324, 446, Width - 2 * Side - 324, error, Surface.Rgb(Danger), 3);
    }

    private void DrawMatches()
    {
        Button(new Box(Width - Side - 44 - 170, 26, 156, 44), "Atualizar", LoadMatches);
        if (_matches is not { } matches) { Waiting("Procurando partidas", LoadMatches); return; }
        if (matches.Count == 0)
        {
            _view.Paragraph("texto", Side, Top + 10, Width - 2 * Side, "Nenhuma partida divulgada agora. Crie uma sala e divulgue a sua!", Surface.Rgb(Muted));
            return;
        }
        var pages = (matches.Count + MatchesPerPage - 1) / MatchesPerPage;
        _matchPage = Math.Clamp(_matchPage, 0, pages - 1);
        var y = Top;
        foreach (var match in matches.Skip(_matchPage * MatchesPerPage).Take(MatchesPerPage))
        {
            var box = new Box(Side, y, Width - 2 * Side, 110);
            _view.Fill(box, 14, Surface.Rgb(Surface1));
            _view.Text("nome", box.X + 20, box.Y + 14, match.Title, Surface.Rgb(Text), 560);
            _view.Text("texto", box.X + 20, box.Y + 44, string.Join("  •  ", new[] { $"Código {match.Code}", $"{match.Players}/{match.MaxPlayers}", match.Region, match.Platform, match.GameVersion }
                .Where(t => !string.IsNullOrEmpty(t))), Surface.Rgb(Muted), box.Width - 200);
            _view.Text("texto", box.X + 20, box.Y + 74, match.Mods.Count == 0 ? "Sem mods" : "Mods: " + string.Join(", ", match.Mods.Select(m => $"{m.Name} {m.Version}".Trim() + (m.Required ? "" : " (opcional)"))), Surface.Rgb(Text), box.Width - 200);
            var full = match.Players >= match.MaxPlayers;
            Button(new Box(box.Right - 160, box.Y + 30, 140, 50), full ? "Cheia" : "Entrar", () => { (_asking, _message, _hover, _dirty) = (match, null, -1, true); }, primary: true, enabled: !full);
            y += 120;
        }
        if (pages > 1)
        {
            Button(new Box(Side, 580, 130, 40), "Anterior", () => { _matchPage--; _dirty = true; }, enabled: _matchPage > 0);
            _view.TextCenter("texto", new Box(Side + 140, 580, 120, 40), $"{_matchPage + 1} de {pages}", Surface.Rgb(Muted));
            Button(new Box(Side + 270, 580, 130, 40), "Próxima", () => { _matchPage++; _dirty = true; }, enabled: _matchPage < pages - 1);
        }
    }

    /// <summary>Cobre a janela: só os botões da pergunta respondem.</summary>
    private void DrawQuestion(OpenMatch match)
    {
        _buttons.Clear();
        _view.Fill(new Box(0, 0, Width, Height), 18, Surface.Rgb(0x020B09, 0.8f));
        var box = new Box(170, 130, Width - 340, 380);
        _view.Fill(box, 18, Surface.Rgb(Bg));
        _view.Outline(box, 18, 1.5f, Surface.Rgb(Line));
        float x = box.X + 34, width = box.Width - 68;
        _view.Text("subtitulo", x, box.Y + 24, "Entrar na partida", Surface.Rgb(Text));
        _view.Text("texto", x, box.Y + 72, $"{match.Title}  •  {match.Code}", Surface.Rgb(Muted), width);

        var missing = _session.Missing(match);
        var unknown = missing.Where(m => !m.Available).ToList();
        var wrong = missing.Where(m => m.Available && !m.WorksHere).ToList();
        static string Names(IEnumerable<RoomMod> mods) => string.Join(", ", mods.Select(m => m.Name));
        var blocked = unknown.Count > 0 ? $"Não dá para entrar: {Names(unknown)} não está na galeria do GCK Launcher. Peça o mod para quem criou a sala."
            : wrong.Count > 0 ? $"Não dá para entrar: {Names(wrong)} não funciona {(_game.IsAndroid ? "no Android" : "no Windows")}." : null;
        var extra = _session.Extra(match);
        var text = blocked ?? (missing.Count > 0 ? $"Para entrar será necessário instalar alguns mods: {Names(missing)}"
            : extra.Count > 0 ? $"Seu perfil tem mods que essa sala não usa: {string.Join(", ", extra.Select(m => m.Name))}. O jogo vai reabrir só com os mods da sala."
            : "Você já tem tudo o que essa sala usa.");
        var y = box.Y + 112 + _view.Paragraph("texto", x, box.Y + 112, width, text, Surface.Rgb(blocked is null ? Text : Warning), 5);
        if (blocked is null)
        {
            if (missing.Count > 0) y += 4 + _view.Paragraph("miudo", x, y + 4, width, "O jogo vai fechar e abrir de novo já na sala.", Surface.Rgb(Muted), 1);
            _view.Text("nome", x, y + 12, "Prosseguir?", Surface.Rgb(Highlight));
        }
        if (_message is not null) _view.Paragraph("miudo", x, box.Bottom - 116, width, _message, Surface.Rgb(Danger), 2);
        if (blocked is null) Button(new Box(x, box.Bottom - 72, 220, 50), "Prosseguir", () => Proceed(match), primary: true);
        Button(new Box(blocked is null ? x + 236 : x, box.Bottom - 72, 180, 50), blocked is null ? "Cancelar" : "Voltar", Back);
    }

    private void Waiting(string text, Action retry)
    {
        if (_error is { } error)
        {
            _view.Paragraph("texto", Side, Top + 70, Width - 2 * Side, error, Surface.Rgb(Danger), 4);
            Button(new Box(Side, Top + 160, 240, 48), "Tentar de novo", retry, primary: true);
        }
        else _view.Paragraph("texto", Side, Top + 70, Width - 2 * Side, text + "... Se o servidor estava dormindo, leva cerca de um minuto.", Surface.Rgb(Muted), 3);
    }

    private enum Icon { None, Close, Back }

    private bool Region(Box box, Action run)
    {
        _buttons.Add((box, run));
        return _hover == _buttons.Count - 1;
    }

    private void Button(Box box, string label, Action run, bool primary = false, bool danger = false, bool enabled = true, Icon icon = Icon.None)
    {
        var hot = enabled && Region(box, run);
        if (hot && _pressed == _buttons.Count - 1) box = new Box(box.X + 2, box.Y + 2, box.Width - 4, box.Height - 4);
        var alpha = enabled ? 1 : 0.45f;
        if (primary) _view.Fill(box, 10, Surface.Rgb(hot ? AccentHoverA : AccentA, alpha), Surface.Rgb(hot ? AccentHoverB : AccentB, alpha));
        else _view.Fill(box, 10, Surface.Rgb(hot ? RaisedHover : Raised, alpha));
        if (icon == Icon.None) { _view.TextCenter("texto", box, label, Surface.Rgb(danger ? Danger : Text, alpha)); return; }
        float x = box.X + box.Width / 2, y = box.Y + box.Height / 2;
        // Traços de quadradinhos redondos: bastam para um X e uma seta.
        for (var i = -8f; i <= 8; i += 0.5f)
        {
            void Dot(float dx, float dy) => _view.Fill(new Box(x + dx - 1.5f, y + dy - 1.5f, 3, 3), 1.5f, Surface.Rgb(Text));
            if (icon == Icon.Close) { Dot(i, i); Dot(i, -i); }
            else Dot(MathF.Abs(i) - 4, i);
        }
    }
}

/// <summary>Aviso mostrado por alguns segundos no topo da tela.</summary>
public static class Toast
{
    public const float Width = 460, Height = 92;

    public static Surface Draw(Pack pack, string title, string text, string picture = "medalha", bool problem = false)
    {
        var color = problem ? 0xFF8F9Bu : 0x4BE0A8;
        var view = new Surface(pack, Width, Height);
        var box = new Box(0, 0, Width, Height);
        view.Fill(box, 16, Surface.Rgb(0x091512));
        view.Outline(box, 16, 1.5f, Surface.Rgb(color));
        view.Image(picture, 50, 46, 68);
        view.Text("miudo", 98, 20, title, Surface.Rgb(color));
        if (problem) view.Paragraph("miudo", 98, 42, Width - 116, text, Surface.Rgb(0xEFFBF6), 2);
        else view.Text("nome", 98, 46, text, Surface.Rgb(0xEFFBF6), Width - 116);
        return view;
    }
}
