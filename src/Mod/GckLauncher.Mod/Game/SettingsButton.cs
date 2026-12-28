using System;
using System.Collections.Generic;
using System.Linq;
using GckLauncher.Mod.Core;
using TMPro;
using UnityEngine;
using UnityEngine.Events;
using UnityEngine.UI;

namespace GckLauncher.Mod.Game;

/// <summary>
/// Põe um botão na aba Geral das configurações, no menu e dentro da partida. É uma cópia de um botão do próprio jogo,
/// colocada em um espaço livre (<see cref="Placement"/>): os dois menus têm botões diferentes embaixo.
/// O mod de pets (src/Pets) usa este mesmo arquivo, com outro nome e outro texto.
/// </summary>
internal sealed class SettingsButton
{
    private readonly string _name;
    private readonly Func<string> _label;
    private readonly Action _click;
    private readonly Action<string> _log;
    private readonly float _wait;
    private TMP_Text? _text;
    private OptionsMenuBehaviour? _menu;
    private GameObject? _button;
    private float _nextLook, _lastScale, _stillAt;

    /// <param name="wait">Segundos com o menu parado antes de escolher o lugar, para outro mod escolher o dele primeiro.</param>
    public SettingsButton(string name, Func<string> label, Action click, Action<string> log, float wait = 0) =>
        (_name, _label, _click, _log, _wait) = (name, label, click, log, wait);

    public bool IsMenuOpen => _menu is { } menu && menu && menu.isActiveAndEnabled;

    public void Update()
    {
        if (!IsMenuOpen)
        {
            if (Time.unscaledTime < _nextLook) return;
            _nextLook = Time.unscaledTime + 0.2f;
            _menu = UnityEngine.Object.FindObjectOfType<OptionsMenuBehaviour>();
            _lastScale = 0;
            if (!IsMenuOpen) return;
        }
        if (_button is { } button && button && button.transform.IsChildOf(_menu!.transform))
        {
            if (_text is { } text && text && _label() is var label && text.text != label) text.text = label;
            return;
        }
        // O menu abre crescendo: as medidas só valem com ele parado.
        var scale = _menu!.transform.lossyScale.x;
        var still = scale > 0.01f && Mathf.Abs(scale - _lastScale) < 0.0001f;
        _lastScale = scale;
        if (!still) _stillAt = Time.unscaledTime;
        else if (Time.unscaledTime - _stillAt >= _wait) _button = Create(_menu);
    }

    private GameObject? Create(OptionsMenuBehaviour menu)
    {
        var models = new[] { menu.CensorChatButton, menu.EnableFriendInvitesButton, menu.ColorBlindButton, menu.StreamerModeButton }
            .Where(b => b && b.gameObject.activeInHierarchy && b.Background).ToList();
        if (models.Count == 0) return null; // outra aba aberta
        var model = models[0];
        var parent = model.transform.parent;
        if (parent.Find(_name) is { } old && old) return old.gameObject;

        var size = model.Background.bounds.size;
        var spot = FindSpot(menu, models, size);
        var copy = UnityEngine.Object.Instantiate(model.gameObject, parent);
        copy.name = _name;
        // Se o modelo se prende a uma borda da tela, a cópia sairia do lugar quando a janela mudasse.
        foreach (var anchor in copy.GetComponentsInChildren<AspectPosition>(true)) UnityEngine.Object.DestroyImmediate(anchor);
        copy.transform.localScale = model.transform.localScale * spot.Scale;
        copy.transform.position = new Vector3(spot.X, spot.Y, model.transform.position.z) + (model.transform.position - model.Background.bounds.center) with { z = 0 } * spot.Scale;
        var toggle = copy.GetComponent<ToggleButtonBehaviour>();
        var (text, background) = (toggle.Text, toggle.Background);
        UnityEngine.Object.DestroyImmediate(toggle);
        // Sem isto o jogo escreveria o nome antigo por cima ao trocar de idioma.
        foreach (var translator in copy.GetComponentsInChildren<TextTranslatorTMP>(true)) UnityEngine.Object.DestroyImmediate(translator);
        if (text) text.text = _label();
        _text = text;
        var green = new Color(0.29f, 0.88f, 0.66f);
        if (background) background.color = green;
        if (copy.GetComponent<ButtonRolloverHandler>() is { } rollover && rollover) (rollover.OutColor, rollover.OverColor) = (green, Color.white);
        var button = copy.GetComponent<PassiveButton>();
        button.OnClick = new Button.ButtonClickedEvent();
        button.OnClick.AddListener((UnityAction)_click);
        return copy;
    }

    private Spot FindSpot(OptionsMenuBehaviour menu, List<ToggleButtonBehaviour> models, Vector3 size)
    {
        var screen = Screen(models[0]);
        var frame = menu.Background ? ToArea(menu.Background.bounds) : screen;
        var buttons = models.Select(m => m.Background.bounds.center).Select(c => (c.x, c.y)).ToList();
        var taken = Obstacles(menu, frame).ToLookup(o => o.Height < size.y * 2.5f);
        var spot = Placement.Find(frame, screen, buttons, taken[true].ToList(), taken[false].ToList(), size.x, size.y);
        _log($"Botão nas configurações: {spot.Where}, escala {spot.Scale}. Quadro {frame}, tela {screen}, botão {size.x} x {size.y}.");
        return spot;
    }

    private static Area ToArea(Bounds b) => new(b.min.x, b.min.y, b.max.x, b.max.y);

    /// <summary>O que a câmera do menu mostra. Dentro da partida, a da interface não é a do mapa.</summary>
    private static Area Screen(ToggleButtonBehaviour model)
    {
        var layer = 1 << model.gameObject.layer;
        var camera = Camera.allCameras.Where(c => c && c.enabled && c.targetTexture == null && (c.cullingMask & layer) != 0).OrderByDescending(c => c.depth).FirstOrDefault();
        if (camera is null) return new Area(-1000, -1000, 1000, 1000);
        var distance = Mathf.Abs(model.transform.position.z - camera.transform.position.z);
        var (low, high) = (camera.ViewportToWorldPoint(new Vector3(0, 0, distance)), camera.ViewportToWorldPoint(new Vector3(1, 1, distance)));
        return new Area(low.x, low.y, high.x, high.y);
    }

    /// <summary>Tudo o que se vê no menu, menos o que cobre quase o quadro inteiro.</summary>
    private static List<Area> Obstacles(OptionsMenuBehaviour menu, Area frame)
    {
        var list = new List<Area>();
        void Add(Bounds bounds)
        {
            var area = ToArea(bounds);
            var seen = area.Overlap(frame);
            if (area.Width > 0.01f && area.Height > 0.01f && !(seen.Width > frame.Width * 0.6f && seen.Height > frame.Height * 0.6f)) list.Add(area);
        }
        foreach (var renderer in menu.GetComponentsInChildren<Renderer>()) if (renderer.enabled) Add(renderer.bounds);
        foreach (var collider in menu.GetComponentsInChildren<Collider2D>()) if (collider.enabled) Add(collider.bounds);
        return list;
    }
}
