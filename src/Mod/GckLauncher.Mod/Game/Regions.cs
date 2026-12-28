using System;
using System.Linq;
using GckLauncher.Mod.Core;
using Il2CppInterop.Runtime.InteropTypes.Arrays;
using UnityEngine;

namespace GckLauncher.Mod.Game;

/// <summary>Acrescenta os servidores da comunidade à lista do jogo. Não tira nenhum nem troca o escolhido.</summary>
internal static class Regions
{
    private static float _next;

    /// <summary>De tempos em tempos, porque outro mod ou o próprio jogo pode refazer a lista.</summary>
    public static void Update()
    {
        var now = Time.realtimeSinceStartup;
        if (now < _next) return;
        _next = now + 1;
        if (!DestroyableSingleton<ServerManager>.InstanceExists) return;
        var servers = DestroyableSingleton<ServerManager>.Instance;
        // Vazia = o jogo ainda está lendo a lista gravada.
        if (servers.AvailableRegions is not { Length: > 0 } current || servers.CurrentRegion is null) return;
        var missing = CommunityServers.Missing(current.Select(Address));
        if (missing.Count == 0) return;
        servers.AvailableRegions = new Il2CppReferenceArray<IRegionInfo>(current.Concat(missing.Select(Create)).ToArray());
        Plugin.Output.LogInfo($"Servidores acrescentados: {string.Join(", ", missing.Select(s => s.Name))}. Escolhido: {servers.CurrentRegion.Name}.");
    }

    public static string NameOf(IRegionInfo? region) => CommunityServers.NameOf(region?.Name, Address(region));

    private static string? Address(IRegionInfo? region) => region?.Servers is { Length: > 0 } servers ? servers[0]?.Ip : null;

    private static IRegionInfo Create(CommunityServer server) => new StaticHttpRegionInfo(server.Name, StringNames.NoTranslation, server.Host,
        new Il2CppReferenceArray<ServerInfo>(new[] { new ServerInfo("http-1", server.Url, CommunityServers.Port, false) })).Cast<IRegionInfo>();
}
