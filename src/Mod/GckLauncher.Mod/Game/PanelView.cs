using System;
using System.Linq;
using GckLauncher.Mod.Core;
using UnityEngine;

namespace GckLauncher.Mod.Game;

/// <summary>Uma imagem do mod na frente de tudo na tela.</summary>
internal sealed class Picture2D
{
    private const int Front = 32000;
    private readonly GameObject _object;
    private readonly SpriteRenderer _renderer;
    private Texture2D? _texture;
    private uint[] _pixels = Array.Empty<uint>();

    public Picture2D(Transform owner, string name, int order)
    {
        _object = new GameObject(name) { hideFlags = HideFlags.HideAndDontSave };
        _object.transform.SetParent(owner, false);
        _renderer = _object.AddComponent<SpriteRenderer>();
        _renderer.sortingOrder = Front + order;
        _object.SetActive(false);
    }

    public bool Visible { get => _object.activeSelf; set { if (_object.activeSelf != value) _object.SetActive(value); } }
    public float Alpha { set => _renderer.color = new Color(1, 1, 1, value); }

    public unsafe void Draw(Surface view)
    {
        var (width, height) = (view.Width, view.Height);
        if (_texture is null || !_texture || _texture.width != width || _texture.height != height)
        {
            if (_texture is not null && _texture) UnityEngine.Object.Destroy(_texture);
            // HideAndDontSave: sem isso o jogo descarta a imagem ao trocar de cena.
            _texture = new Texture2D(width, height, TextureFormat.RGBA32, false) { hideFlags = HideFlags.HideAndDontSave, wrapMode = TextureWrapMode.Clamp };
            var sprite = Sprite.Create(_texture, new Rect(0, 0, width, height), new Vector2(0.5f, 0.5f), 100);
            sprite.hideFlags = HideFlags.HideAndDontSave;
            _renderer.sprite = sprite;
            _pixels = new uint[width * height];
        }
        // A Unity guarda de baixo para cima e espera as cores sem o alfa multiplicado.
        for (var y = 0; y < height; y++)
        {
            int from = y * width, to = (height - 1 - y) * width;
            for (var x = 0; x < width; x++)
            {
                var p = view.Pixels[from + x];
                var a = p >> 24;
                if (a is not (0 or 255)) p = Math.Min(255, (p & 255) * 255 / a) | Math.Min(255, (p >> 8 & 255) * 255 / a) << 8 | Math.Min(255, (p >> 16 & 255) * 255 / a) << 16 | a << 24;
                _pixels[to + x] = p;
            }
        }
        fixed (uint* data = _pixels) _texture.LoadRawTextureData((IntPtr)data, _pixels.Length * 4);
        _texture.Apply(false);
    }

    /// <summary>Centro e largura em pixels da tela, contados de baixo para cima como na Unity.</summary>
    public void Place(Camera camera, int layer, float x, float y, float width, float height)
    {
        _object.layer = layer;
        // Encostada na câmera, fica na frente do que o jogo desenhar.
        var distance = camera.nearClipPlane + 0.2f;
        var center = camera.ScreenToWorldPoint(new Vector3(x, y, distance));
        var corner = camera.ScreenToWorldPoint(new Vector3(x + width / 2, y + height / 2, distance));
        _object.transform.position = center;
        _object.transform.rotation = camera.transform.rotation;
        var parent = _object.transform.parent.lossyScale;
        _object.transform.localScale = new Vector3((corner.x - center.x) * 2 / (_texture!.width / 100f) / parent.x, (corner.y - center.y) * 2 / (_texture.height / 100f) / parent.y, 1);
    }
}

/// <summary>Mostra a janela e os avisos e entrega cliques, toques e teclas. Com a janela aberta, o menu do jogo não recebe cliques.</summary>
internal sealed class PanelView
{
    private const float NoticeTime = 5, Pop = 0.18f;
    private readonly Panel _panel;
    private readonly UnityGame _game;
    private readonly Transform _owner;
    private Picture2D? _window, _shade, _notice;
    private PassiveButtonManager? _clicks;
    private KeyboardJoystick? _keys;
    private bool _wasOpen, _waitRelease;
    private float _openedAt, _noticeAt = -100;

    public PanelView(Transform owner, Panel panel, UnityGame game) => (_owner, _panel, _game) = (owner, panel, game);

    public void Notify(string title, string text, string picture = "medalha", bool problem = false)
    {
        _notice ??= new Picture2D(_owner, "GckAviso", 3);
        _notice.Draw(Toast.Draw(Plugin.Pack, title, text, picture, problem));
        _noticeAt = Time.unscaledTime;
    }

    public void Update()
    {
        _game.Update(_panel);
        if (_panel.IsOpen != _wasOpen)
        {
            _wasOpen = _panel.IsOpen;
            if (_wasOpen) Show(); else Hide();
        }
        var notice = Time.unscaledTime - _noticeAt < NoticeTime;
        if (!_wasOpen && !notice) { if (_notice is not null) _notice.Visible = false; return; }
        if (FindCamera() is not { } camera) return;
        var layer = LayerFor(camera);
        if (_wasOpen) UpdateWindow(camera, layer);
        if (_notice is null) return;
        _notice.Visible = notice;
        if (!notice) return;
        var age = Time.unscaledTime - _noticeAt;
        var shown = Mathf.Clamp01(Mathf.Min(age, NoticeTime - age) / 0.3f);
        var width = Mathf.Min(Screen.width * 0.8f, Screen.height * 0.6f);
        var height = width * Toast.Height / Toast.Width;
        // Desce de fora da tela e volta para lá.
        _notice.Place(camera, layer, Screen.width / 2f, Screen.height + height * (0.6f - 1.4f * shown * (2 - shown)), width, height);
    }

    private void Show()
    {
        if (_window is null)
        {
            _window = new Picture2D(_owner, "GckJanela", 2);
            _shade = new Picture2D(_owner, "GckFundo", 1);
            var dark = new Surface(Plugin.Pack, 4, 4);
            Array.Fill(dark.Pixels, Surface.Rgb(0, 0.72f));
            _shade.Draw(dark);
        }
        _openedAt = Time.unscaledTime;
        _waitRelease = true; // o clique que abriu não vale para a janela
        if (DestroyableSingleton<PassiveButtonManager>.InstanceExists) (_clicks = DestroyableSingleton<PassiveButtonManager>.Instance).enabled = false;
        _keys = UnityEngine.Object.FindObjectOfType<KeyboardJoystick>();
        if (_keys is not null && _keys) _keys.enabled = false;
    }

    private void Hide()
    {
        if (_window is not null) _window.Visible = false;
        if (_shade is not null) _shade.Visible = false;
        if (_clicks is not null && _clicks) _clicks.enabled = true;
        if (_keys is not null && _keys) _keys.enabled = true;
        (_clicks, _keys) = (null, null);
    }

    private void UpdateWindow(Camera camera, int layer)
    {
        float width = Screen.width, height = Screen.height;
        var scale = Mathf.Min(width * 0.92f / Panel.Width, height * 0.9f / Panel.Height);
        ReadInput(width, height, scale);
        if (!_panel.IsOpen) return; // fechou neste clique; some no próximo quadro
        if (_panel.Render()) _window!.Draw(_panel.View);
        var grown = Mathf.Clamp01((Time.unscaledTime - _openedAt) / Pop);
        grown = 1 - (1 - grown) * (1 - grown);
        _shade!.Alpha = grown;
        _shade.Visible = _window!.Visible = true;
        _shade.Place(camera, layer, width / 2, height / 2, width * 1.1f, height * 1.1f);
        _window.Alpha = grown;
        _window.Place(camera, layer, width / 2, height / 2, Panel.Width * scale * (0.9f + 0.1f * grown), Panel.Height * scale * (0.9f + 0.1f * grown));
    }

    private void ReadInput(float width, float height, float scale)
    {
        if (Input.GetKeyDown(KeyCode.Escape)) { _panel.Back(); return; }
        // Na Unity o primeiro toque também aparece como mouse, então isto serve aos dois.
        var mouse = Input.mousePosition;
        float x = (mouse.x - width / 2) / scale + Panel.Width / 2, y = (height / 2 - mouse.y) / scale + Panel.Height / 2;
        if (_waitRelease) { if (!Input.GetMouseButton(0) && !Input.GetMouseButtonUp(0)) _waitRelease = false; return; }
        if (Input.GetMouseButtonDown(0)) _panel.Press(x, y);
        else if (Input.GetMouseButtonUp(0)) _panel.Release(x, y, _game.IsAndroid);
        else if (!_game.IsAndroid) _panel.Move(x, y);
    }

    private static Camera? FindCamera() => Camera.allCameras.Where(c => c && c.enabled && c.targetTexture == null && c.cullingMask != 0).OrderByDescending(c => c.depth).FirstOrDefault();

    /// <summary>Uma camada que esta câmera mostra; a da interface (5), se der.</summary>
    private static int LayerFor(Camera camera)
    {
        var mask = camera.cullingMask;
        if ((mask & 1 << 5) != 0) return 5;
        for (var i = 0; i < 32; i++) if ((mask & 1 << i) != 0) return i;
        return 0;
    }
}
