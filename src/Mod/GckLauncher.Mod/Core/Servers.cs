using System;
using System.Collections.Generic;
using System.Linq;

namespace GckLauncher.Mod.Core;

/// <summary>Servidor da comunidade que o launcher põe na lista de regiões do jogo.</summary>
public sealed record CommunityServer(string Name, string Host)
{
    public string Url => "https://" + Host;
}

public static class CommunityServers
{
    public const ushort Port = 443;

    /// <summary>Nomes e endereços publicados em cricribr.com.br/jogar e au.niko233.top.</summary>
    public static readonly IReadOnlyList<CommunityServer> All = new CommunityServer[]
    {
        new("CriCri BR", "cricribr.com.br"),
        new("Niko233(NA)", "au-us.niko233.top")
    };

    /// <summary>O servidor da comunidade que atende neste endereço, com ou sem "https://".</summary>
    public static CommunityServer? At(string? address)
    {
        if (string.IsNullOrWhiteSpace(address)) return null;
        var text = address.Trim();
        if (!Uri.TryCreate(text.Contains("://") ? text : "https://" + text, UriKind.Absolute, out var uri)) return null;
        return All.FirstOrDefault(s => string.Equals(s.Host, uri.Host, StringComparison.OrdinalIgnoreCase));
    }

    /// <summary>
    /// Nome para mostrar e comparar. Quem já tinha o servidor por outro caminho pode ter outro nome para ele
    /// ("CriCri-BR" no link do celular), e as salas precisam do mesmo nome para todos.
    /// </summary>
    public static string NameOf(string? name, string? address) => At(address)?.Name ?? name ?? "";

    /// <summary>Os que faltam em um jogo que já tem estes endereços.</summary>
    public static List<CommunityServer> Missing(IEnumerable<string?> addresses)
    {
        var known = addresses.Select(At).ToList();
        return All.Where(s => !known.Contains(s)).ToList();
    }
}
