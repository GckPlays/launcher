using System;
using System.Collections.Generic;
using System.Text;
using GckLauncher.Mod.Core;
using UnityEngine.Networking;

namespace GckLauncher.Mod.Game;

/// <summary>Pedidos pela rede da própria Unity: funciona igual no PC e no Android, com os certificados do sistema.</summary>
internal sealed class UnityServer : IServer
{
    // O servidor gratuito leva cerca de um minuto para acordar.
    private const int Timeout = 100;
    private readonly LaunchInfo _info;
    private readonly List<(UnityWebRequest Request, Action<int, string> Done)> _running = new();

    public UnityServer(LaunchInfo info) => _info = info;

    public void Send(string method, string path, string? body, Action<int, string> done)
    {
        var request = new UnityWebRequest(_info.Server + path, method) { downloadHandler = new DownloadHandlerBuffer(), timeout = Timeout };
        if (body is not null)
        {
            request.uploadHandler = new UploadHandlerRaw(Encoding.UTF8.GetBytes(body));
            request.SetRequestHeader("Content-Type", "application/json");
        }
        request.SetRequestHeader("Authorization", "Bearer " + _info.Player);
        request.SendWebRequest();
        _running.Add((request, done));
    }

    public void Update()
    {
        for (var i = _running.Count - 1; i >= 0; i--)
        {
            var (request, done) = _running[i];
            if (!request.isDone) continue;
            _running.RemoveAt(i);
            var (status, text) = ((int)request.responseCode, request.downloadHandler?.text ?? "");
            request.Dispose();
            done(status, text);
        }
    }
}
