using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.Json;

namespace GckLauncher.Mod.Core;

public sealed record OwnMod(string Name, string Version, string? Sha256, bool HostOnly);

/// <summary>
/// O que o launcher deixa ao lado do mod a cada abertura do jogo: servidor, jogador, mods do perfil e a sala para entrar.
/// Lido campo a campo, sem reflexão, para funcionar igual no .NET do PC e no do Android.
/// </summary>
public sealed class LaunchInfo
{
    public const string FileName = "gck-launcher.json";
    public string Server = "", Player = "";
    public List<OwnMod> Mods = new();
    public (string Code, string Region)? Join;
    /// <summary>Só no Windows: o .exe do launcher e o arquivo onde o jogo deixa o pedido de entrar em uma sala.</summary>
    public string? LauncherExe, RequestFile;
    /// <summary>Só no Android: prova ao launcher que o pedido saiu do jogo, e não de um link qualquer.</summary>
    public string? Key;

    public static LaunchInfo Read(string json)
    {
        using var document = JsonDocument.Parse(json);
        var root = document.RootElement;
        var info = new LaunchInfo
        {
            Server = root.Text("server")?.TrimEnd('/') ?? "", Player = root.Text("player") ?? "",
            LauncherExe = root.Text("launcherExe"), RequestFile = root.Text("requestFile"), Key = root.Text("key")
        };
        foreach (var mod in root.List("mods"))
            info.Mods.Add(new OwnMod(mod.Text("name") ?? "", mod.Text("version") ?? "", mod.Text("sha256"), mod.Text("scope") == "HostOnly"));
        if (root.TryGetProperty("join", out var join) && join.ValueKind == JsonValueKind.Object && join.Text("code") is { } code)
            info.Join = (code, join.Text("region") ?? "");
        return info;
    }
}

public sealed record RankingRow(int Position, string Name, long Seconds, bool IsYou);
public sealed record RankingPage(IReadOnlyList<RankingRow> Rows, RankingRow? You);
public sealed record Achievement(string Id, string Name, string Description, DateTimeOffset? UnlockedAt);
public sealed record RoomMod(string Name, string Version, string? Sha256, bool Required, bool WorksHere, bool Available);
public sealed record OpenMatch(string Id, string Title, string Code, string Region, int Players, int MaxPlayers, string? GameVersion, string? Platform, IReadOnlyList<RoomMod> Mods);

public static class Answers
{
    public static string? Text(this JsonElement e, string name) =>
        e.ValueKind == JsonValueKind.Object && e.TryGetProperty(name, out var value) && value.ValueKind == JsonValueKind.String ? value.GetString() : null;
    public static long Number(this JsonElement e, string name) => e.TryGetProperty(name, out var value) && value.TryGetInt64(out var number) ? number : 0;
    public static IEnumerable<JsonElement> List(this JsonElement e, string name) =>
        e.TryGetProperty(name, out var value) && value.ValueKind == JsonValueKind.Array ? value.EnumerateArray() : Enumerable.Empty<JsonElement>();

    public static RankingPage Ranking(JsonElement e) => new(e.List("entries").Select(Row).ToList(),
        e.TryGetProperty("you", out var you) && you.ValueKind == JsonValueKind.Object ? Row(you) : null);

    private static RankingRow Row(JsonElement e) => new((int)e.Number("position"), e.Text("name") ?? "", e.Number("seconds"),
        e.TryGetProperty("isYou", out var you) && you.ValueKind == JsonValueKind.True);

    public static List<Achievement> Achievements(JsonElement e) => e.EnumerateArray().Select(a => new Achievement(a.Text("id") ?? "", a.Text("name") ?? "", a.Text("description") ?? "",
        a.TryGetProperty("unlockedAt", out var at) && at.TryGetDate(out var date) ? date : null)).ToList();

    private static bool TryGetDate(this JsonElement e, out DateTimeOffset date)
    {
        date = default;
        return e.ValueKind == JsonValueKind.String && e.TryGetDateTimeOffset(out date);
    }

    public static List<OpenMatch> Matches(JsonElement e, bool android) => e.EnumerateArray().Select(m => new OpenMatch(m.Text("id") ?? "", m.Text("title") ?? "", m.Text("code") ?? "",
        m.Text("region") ?? "", (int)m.Number("players"), (int)m.Number("maxPlayers"), m.Text("gameVersion"), m.Text("platform"), m.List("mods").Select(mod =>
        {
            var item = mod.TryGetProperty("item", out var i) && i.ValueKind == JsonValueKind.Object ? i : default;
            var file = item.ValueKind == JsonValueKind.Object && item.TryGetProperty("file", out var f) ? f : default;
            return new RoomMod(mod.Text("name") ?? "", mod.Text("version") ?? "", file.ValueKind == JsonValueKind.Object ? file.Text("sha256") : null,
                mod.TryGetProperty("required", out var required) && required.ValueKind == JsonValueKind.True,
                mod.Text(android ? "android" : "windows") != "NotSupported", file.ValueKind == JsonValueKind.Object);
        }).ToList())).ToList();

    public static string Json(Action<Utf8JsonWriter> write)
    {
        using var memory = new MemoryStream();
        using (var writer = new Utf8JsonWriter(memory))
        {
            writer.WriteStartObject();
            write(writer);
            writer.WriteEndObject();
        }
        return Encoding.UTF8.GetString(memory.ToArray());
    }
}
