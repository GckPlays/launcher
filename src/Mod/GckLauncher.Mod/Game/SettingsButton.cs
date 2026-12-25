using System;
using System.Collections.Generic;
using System.Linq;
using TMPro;
using UnityEngine;
using UnityEngine.Events;
using UnityEngine.UI;

namespace GckLauncher.Mod.Game;

/// <summary>
/// Põe "Gck Launcher" na aba Geral das configurações, no menu e dentro da partida. É uma cópia de um botão do próprio jogo,
/// colocada no primeiro espaço livre: os dois menus têm botões diferentes embaixo.
/// </summary>
internal sealed class SettingsButton
{
    private const string Name = "GckLauncherButton";
    private readonly Action _click;
    private OptionsMenuBehaviour? _menu;
    private GameObject? _button;
    private float _nextLook, _lastScale;

    public SettingsButton(Action click) => _click = click;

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
        if (_button is { } button && button && button.transform.IsChildOf(_menu!.transform)) return;
        // O menu abre crescendo: as medidas só valem com ele parado.
        var scale = _menu!.transform.lossyScale.x;
        var still = scale > 0.01f && Mathf.Abs(scale - _lastScale) < 0.0001f;
        _lastScale = scale;
        if (still) _button = Create(_menu);
    }

    private GameObject? Create(OptionsMenuBehaviour menu)
    {
        var models = new[] { menu.CensorChatButton, menu.EnableFriendInvitesButton, menu.ColorBlindButton, menu.StreamerModeButton }
            .Where(b => b && b.gameObject.activeInHierarchy && b.Background).ToList();
        if (models.Count == 0) return null; // outra aba aberta
        var model = models[0];
        var parent = model.transform.parent;
        if (parent.Find(Name) is { } old && old) return old.gameObject;

        var size = model.Background.bounds.size;
        var spot = FindSpot(menu, models, size, out var where);
        var copy = UnityEngine.Object.Instantiate(model.gameObject, parent);
        copy.name = Name;
        copy.transform.position = new Vector3(spot.x, spot.y, model.transform.position.z) + (model.transform.position - model.Background.bounds.center) with { z = 0 };
        var toggle = copy.GetComponent<ToggleButtonBehaviour>();
        var (text, background) = (toggle.Text, toggle.Background);
        UnityEngine.Object.DestroyImmediate(toggle);
        // Sem isto o jogo escreveria o nome antigo por cima ao trocar de idioma.
        foreach (var translator in copy.GetComponentsInChildren<TextTranslatorTMP>(true)) UnityEngine.Object.DestroyImmediate(translator);
        if (text) text.text = "Gck Launcher";
        var green = new Color(0.29f, 0.88f, 0.66f);
        if (background) background.color = green;
        if (copy.GetComponent<ButtonRolloverHandler>() is { } rollover && rollover) (rollover.OutColor, rollover.OverColor) = (green, Color.white);
        var button = copy.GetComponent<PassiveButton>();
        button.OnClick = new Button.ButtonClickedEvent();
        button.OnClick.AddListener((UnityAction)_click);
        Plugin.Output.LogInfo($"Botão nas configurações: {where}.");
        return copy;
    }

    private static Vector2 FindSpot(OptionsMenuBehaviour menu, List<ToggleButtonBehaviour> models, Vector3 size, out string where)
    {
        var centers = models.Select(m => (Vector2)m.Background.bounds.center).ToList();
        float left = centers.Min(c => c.x), right = centers.Max(c => c.x), middle = (left + right) / 2, bottom = centers.Min(c => c.y), top = centers.Max(c => c.y);
        var step = top - bottom > size.y * 0.5f ? (top - bottom) / Math.Max(1, centers.Select(c => Mathf.RoundToInt(c.y / size.y * 2)).Distinct().Count() - 1) : size.y * 1.3f;
        var frame = menu.Background ? menu.Background.bounds : new Bounds(new Vector3(middle, bottom), new Vector3(100, 100));
        var spots = new List<(Vector2 Center, string Where)>
        {
            (new(middle, bottom - step), "embaixo, no centro"), (new(left, bottom - step), "embaixo, à esquerda"), (new(right, bottom - step), "embaixo, à direita"),
            (new(middle, bottom - 2 * step), "duas linhas abaixo"), (new(middle, top + step), "em cima, no centro"), (new(right, top + step), "em cima, à direita"), (new(left, top + step), "em cima, à esquerda")
        };
        var taken = Obstacles(menu, size);
        foreach (var (center, text) in spots)
        {
            var box = new Bounds(new Vector3(center.x, center.y), new Vector3(size.x, size.y));
            var inside = box.min.x >= frame.min.x && box.max.x <= frame.max.x && box.min.y >= frame.min.y && box.max.y <= frame.max.y;
            if (inside && !taken.Any(t => t.min.x < box.max.x && t.max.x > box.min.x && t.min.y < box.max.y && t.max.y > box.min.y)) { where = text; return center; }
        }
        where = "sem espaço livre, então logo abaixo do quadro";
        return new Vector2(middle, frame.min.y - size.y * 0.6f);
    }

    /// <summary>Tudo o que se vê no menu, menos fundos: eles são bem mais altos que um botão.</summary>
    private static List<Bounds> Obstacles(OptionsMenuBehaviour menu, Vector3 size)
    {
        var list = new List<Bounds>();
        void Add(Bounds bounds) { if (bounds.size.x > 0.01f && bounds.size.y > 0.01f && bounds.size.y < size.y * 2.5f) list.Add(bounds); }
        foreach (var renderer in menu.GetComponentsInChildren<Renderer>()) if (renderer.enabled) Add(renderer.bounds);
        foreach (var collider in menu.GetComponentsInChildren<Collider2D>()) if (collider.enabled) Add(collider.bounds);
        return list;
    }
}
