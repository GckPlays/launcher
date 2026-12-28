using System;
using System.Collections.Generic;
using System.Linq;

namespace GckLauncher.Mod.Core;

/// <summary>Retângulo com y para cima, como na Unity.</summary>
public readonly record struct Area(float Left, float Bottom, float Right, float Top)
{
    public float Width => Right - Left;
    public float Height => Top - Bottom;
    public static Area Around(float x, float y, float width, float height) => new(x - width / 2, y - height / 2, x + width / 2, y + height / 2);
    public bool Contains(Area a) => a.Left >= Left && a.Right <= Right && a.Bottom >= Bottom && a.Top <= Top;
    public bool Touches(Area a) => a.Left < Right && a.Right > Left && a.Bottom < Top && a.Top > Bottom;
    public Area Overlap(Area a) => new(Math.Max(Left, a.Left), Math.Max(Bottom, a.Bottom), Math.Min(Right, a.Right), Math.Min(Top, a.Top));
}

public readonly record struct Spot(float X, float Y, float Scale, string Where);

/// <summary>Escolhe onde pôr o botão nas configurações. O resultado cabe sempre na tela.</summary>
public static class Placement
{
    private static readonly float[] Scales = { 1, 0.85f, 0.7f, 0.55f };

    /// <param name="buttons">Centros dos botões do jogo que servem de modelo.</param>
    /// <param name="taken">O que já se vê no menu, do tamanho de um botão ou de uma linha.</param>
    /// <param name="large">Peças altas, que podem ser só o fundo de um grupo. Só atrapalham fora das posições alinhadas.</param>
    public static Spot Find(Area frame, Area screen, IReadOnlyList<(float X, float Y)> buttons, IReadOnlyList<Area> taken, IReadOnlyList<Area> large, float width, float height)
    {
        var margin = height * 0.12f;
        screen = new Area(screen.Left + margin, screen.Bottom + margin, screen.Right - margin, screen.Top - margin);
        var inside = frame.Overlap(screen);
        if (inside.Width < width * 0.55f || inside.Height < height * 0.55f) inside = screen;
        bool Free(Area area, float x, float y, float scale, IEnumerable<Area> others)
        {
            var box = Area.Around(x, y, width * scale, height * scale);
            return area.Contains(box) && !others.Any(t => t.Touches(box));
        }

        // Alinhado com os botões do jogo.
        float left = buttons.Min(b => b.X), right = buttons.Max(b => b.X), middle = (left + right) / 2, bottom = buttons.Min(b => b.Y), top = buttons.Max(b => b.Y);
        var rows = buttons.Select(b => (int)Math.Round(b.Y / height * 2)).Distinct().Count();
        var step = top - bottom > height * 0.5f ? (top - bottom) / Math.Max(1, rows - 1) : height * 1.3f;
        foreach (var (x, y, where) in new[]
        {
            (middle, bottom - step, "embaixo, no centro"), (left, bottom - step, "embaixo, à esquerda"), (right, bottom - step, "embaixo, à direita"),
            (middle, bottom - 2 * step, "duas linhas abaixo"), (middle, top + step, "em cima, no centro"), (right, top + step, "em cima, à direita"), (left, top + step, "em cima, à esquerda")
        })
            if (Free(inside, x, y, 1, taken)) return new Spot(x, y, 1, where);

        var all = taken.Concat(large).ToList();
        // Qualquer vão do quadro, de baixo para cima e do centro para os lados, diminuindo o botão se preciso. Depois, fora do quadro.
        foreach (var (area, where) in new[] { (inside, "em um vão do quadro"), (screen, "ao lado do quadro") })
            foreach (var scale in Scales)
            {
                float halfWidth = width * scale / 2, halfHeight = height * scale / 2, dx = width * scale / 8, dy = height * scale / 8, center = (inside.Left + inside.Right) / 2;
                for (var y = area.Bottom + halfHeight; y <= area.Top - halfHeight + 0.0001f; y += dy)
                    for (var away = 0f; away <= area.Width; away += dx)
                    {
                        if (Free(area, center + away, y, scale, all)) return new Spot(center + away, y, scale, where);
                        if (away > 0 && Free(area, center - away, y, scale, all)) return new Spot(center - away, y, scale, where);
                    }
            }
        // Tudo ocupado: por cima, no canto de baixo à esquerda da tela, mas visível.
        return new Spot(screen.Left + width * 0.7f / 2, screen.Bottom + height * 0.7f / 2, 0.7f, "sem espaço livre, no canto da tela");
    }
}
