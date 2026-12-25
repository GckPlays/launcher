using System;
using System.Collections.Generic;
using System.Text;

namespace GckLauncher.Mod.Core;

public readonly record struct Box(float X, float Y, float Width, float Height)
{
    public float Right => X + Width;
    public float Bottom => Y + Height;
    public bool Contains(float x, float y) => x >= X && x < Right && y >= Y && y < Bottom;
}

/// <summary>
/// Desenho em memória. A janela inteira vira uma imagem só, então fica igual no PC e no celular e não depende das fontes,
/// dos materiais nem dos menus do jogo. As medidas são as das janelas do launcher; Scale converte para pixels.
/// </summary>
public sealed class Surface
{
    public const float Scale = 1.5f;
    public readonly int Width, Height;
    /// <summary>RGBA de cima para baixo, com o alfa multiplicado nas cores.</summary>
    public readonly uint[] Pixels;
    private readonly Pack _pack;

    public Surface(Pack pack, float width, float height)
    {
        _pack = pack;
        (Width, Height) = ((int)MathF.Ceiling(width * Scale), (int)MathF.Ceiling(height * Scale));
        Pixels = new uint[Width * Height];
    }

    /// <summary>0xRRGGBB, com o alfa à parte.</summary>
    public static uint Rgb(uint color, float alpha = 1)
    {
        var a = (uint)(Math.Clamp(alpha, 0, 1) * 255 + 0.5f);
        return (color >> 16 & 255) * a / 255 | (color >> 8 & 255) * a / 255 << 8 | (color & 255) * a / 255 << 16 | a << 24;
    }

    public void Clear() => Array.Clear(Pixels, 0, Pixels.Length);

    public void Fill(Box box, float radius, uint color) => Fill(box, radius, color, color);

    /// <summary>Retângulo de cantos redondos, com degradê do canto de cima à esquerda até o de baixo à direita.</summary>
    public void Fill(Box box, float radius, uint from, uint to)
    {
        float left = box.X * Scale, top = box.Y * Scale, right = box.Right * Scale, bottom = box.Bottom * Scale, r = radius * Scale;
        int x0 = Math.Max(0, (int)left), x1 = Math.Min(Width, (int)MathF.Ceiling(right)), y0 = Math.Max(0, (int)top), y1 = Math.Min(Height, (int)MathF.Ceiling(bottom));
        var plain = from == to;
        for (var y = y0; y < y1; y++)
        {
            var py = y + 0.5f;
            var corner = py < top + r || py > bottom - r;
            var row = y * Width;
            // Longe dos cantos e das bordas a cobertura é total.
            int solid0 = (int)MathF.Ceiling(left + (corner ? r : 1)), solid1 = (int)(right - (corner ? r : 1));
            var edgeRow = py < top + 1 || py > bottom - 1;
            for (var x = x0; x < x1; x++)
            {
                if (plain && !edgeRow && x == solid0 && solid1 > solid0 && from >> 24 == 255)
                {
                    Array.Fill(Pixels, from, row + x, Math.Min(solid1, x1) - x);
                    x = Math.Min(solid1, x1) - 1;
                    continue;
                }
                var px = x + 0.5f;
                var cover = 1f;
                if (edgeRow || x < solid0 || x >= solid1) cover = Cover(px, py, left, top, right, bottom, r);
                if (cover <= 0) continue;
                var color = plain ? from : Mix(from, to, ((px - left) / (right - left) + (py - top) / (bottom - top)) / 2);
                Blend(row + x, color, cover);
            }
        }
    }

    public void Outline(Box box, float radius, float thickness, uint color)
    {
        float left = box.X * Scale, top = box.Y * Scale, right = box.Right * Scale, bottom = box.Bottom * Scale, r = radius * Scale, t = thickness * Scale;
        for (var y = Math.Max(0, (int)top); y < Math.Min(Height, MathF.Ceiling(bottom)); y++)
        {
            var middle = y + 0.5f > top + r + t && y + 0.5f < bottom - r - t;
            for (var x = Math.Max(0, (int)left); x < Math.Min(Width, MathF.Ceiling(right)); x++)
            {
                if (middle && x > left + t + 1 && x < right - t - 1) { x = (int)(right - t - 1); continue; }
                float px = x + 0.5f, py = y + 0.5f;
                var cover = Cover(px, py, left, top, right, bottom, r) - Cover(px, py, left + t, top + t, right - t, bottom - t, Math.Max(0, r - t));
                if (cover > 0) Blend(y * Width + x, color, cover);
            }
        }
    }

    private static float Cover(float x, float y, float left, float top, float right, float bottom, float r)
    {
        // Distância até a borda do retângulo arredondado; meio pixel para cada lado suaviza.
        float qx = MathF.Abs(x - (left + right) / 2) - (right - left) / 2 + r, qy = MathF.Abs(y - (top + bottom) / 2) - (bottom - top) / 2 + r;
        float ox = Math.Max(qx, 0), oy = Math.Max(qy, 0);
        return Math.Clamp(0.5f - (MathF.Sqrt(ox * ox + oy * oy) + Math.Min(Math.Max(qx, qy), 0) - r), 0, 1);
    }

    private static uint Mix(uint a, uint b, float t)
    {
        var k = (uint)(Math.Clamp(t, 0, 1) * 256);
        uint even = ((a & 0xFF00FF) * (256 - k) + (b & 0xFF00FF) * k) >> 8 & 0xFF00FF, odd = ((a >> 8 & 0xFF00FF) * (256 - k) + (b >> 8 & 0xFF00FF) * k) & 0xFF00FF00;
        return even | odd;
    }

    private void Blend(int index, uint color, float cover)
    {
        if (cover < 1) color = Mix(0, color, cover);
        var alpha = color >> 24;
        Pixels[index] = alpha == 255 ? color : color + Mix(Pixels[index], 0, alpha / 255f);
    }

    public void Image(string name, float centerX, float centerY, float size, float alpha = 1)
    {
        var art = _pack.Pictures[name];
        var step = Math.Max(art.Width, art.Height) / (size * Scale);
        int width = (int)(art.Width / step), height = (int)(art.Height / step), left = (int)(centerX * Scale - width / 2f), top = (int)(centerY * Scale - height / 2f);
        for (var y = 0; y < height; y++)
            for (var x = 0; x < width; x++)
            {
                if (left + x < 0 || left + x >= Width || top + y < 0 || top + y >= Height) continue;
                Blend((top + y) * Width + left + x, Average(art, x * step, y * step, step), alpha);
            }
    }

    private static uint Average(Picture art, float x, float y, float step)
    {
        int x0 = (int)x, y0 = (int)y, x1 = Math.Min(art.Width, Math.Max(x0 + 1, (int)MathF.Round(x + step))), y1 = Math.Min(art.Height, Math.Max(y0 + 1, (int)MathF.Round(y + step)));
        uint r = 0, g = 0, b = 0, a = 0, n = 0;
        for (var j = y0; j < y1; j++)
            for (var i = x0; i < x1; i++, n++)
            {
                var p = art.Pixels[j * art.Width + i];
                (r, g, b, a) = (r + (p & 255), g + (p >> 8 & 255), b + (p >> 16 & 255), a + (p >> 24));
            }
        return n == 0 ? 0 : r / n | g / n << 8 | b / n << 16 | a / n << 24;
    }

    // ---- Texto

    public float Measure(string font, string text)
    {
        var letters = _pack.Fonts[font];
        float width = 0;
        foreach (var rune in text.EnumerateRunes()) width += letters.Get(rune.Value).Advance;
        return width / Scale;
    }

    public float LineHeight(string font) => _pack.Fonts[font].Line / Scale;

    /// <summary>Uma linha, a partir do topo. O que passa de maxWidth é cortado com reticências. Devolve a largura usada.</summary>
    public float Text(string font, float x, float y, string text, uint color, float maxWidth = float.MaxValue)
    {
        if (Measure(font, text) > maxWidth) text = Shorten(font, text, maxWidth);
        var letters = _pack.Fonts[font];
        var pen = x * Scale;
        var baseline = (int)MathF.Round(y * Scale) + letters.Ascent;
        foreach (var rune in text.EnumerateRunes())
        {
            var glyph = letters.Get(rune.Value);
            var left = (int)MathF.Round(pen) + glyph.X;
            for (var j = 0; j < glyph.Height; j++)
            {
                var row = baseline + glyph.Y + j;
                if (row < 0 || row >= Height) continue;
                for (var i = 0; i < glyph.Width; i++)
                {
                    var alpha = glyph.Alpha[j * glyph.Width + i];
                    if (alpha != 0 && left + i >= 0 && left + i < Width) Blend(row * Width + left + i, color, alpha / 255f);
                }
            }
            pen += glyph.Advance;
        }
        return pen / Scale - x;
    }

    public void TextCenter(string font, Box box, string text, uint color)
    {
        var width = Math.Min(Measure(font, text), box.Width);
        Text(font, box.X + (box.Width - width) / 2, box.Y + (box.Height - LineHeight(font)) / 2, text, color, box.Width + 0.5f);
    }

    /// <summary>Quebra em linhas. Devolve a altura usada.</summary>
    public float Paragraph(string font, float x, float y, float width, string text, uint color, int maxLines = 99, bool center = false)
    {
        var lines = Wrap(font, text, width);
        var step = LineHeight(font) * 1.18f;
        for (var i = 0; i < Math.Min(lines.Count, maxLines); i++)
        {
            var line = i == maxLines - 1 && lines.Count > maxLines ? Shorten(font, lines[i] + " " + lines[i + 1], width) : lines[i];
            Text(font, center ? x + (width - Math.Min(width, Measure(font, line))) / 2 : x, y + i * step, line, color, width + 0.5f);
        }
        return Math.Min(lines.Count, maxLines) * step;
    }

    private List<string> Wrap(string font, string text, float width)
    {
        var lines = new List<string>();
        foreach (var part in text.Split('\n'))
        {
            var line = "";
            foreach (var word in part.Split(' '))
            {
                var longer = line.Length == 0 ? word : line + " " + word;
                if (line.Length > 0 && Measure(font, longer) > width) { lines.Add(line); line = word; }
                else line = longer;
            }
            lines.Add(line);
        }
        return lines;
    }

    private string Shorten(string font, string text, float width)
    {
        var runes = new List<Rune>(text.EnumerateRunes());
        while (runes.Count > 0)
        {
            runes.RemoveAt(runes.Count - 1);
            var shorter = string.Concat(runes).TrimEnd() + "...";
            if (Measure(font, shorter) <= width) return shorter;
        }
        return "";
    }
}
