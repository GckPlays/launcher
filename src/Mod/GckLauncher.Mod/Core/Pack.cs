using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Text;

namespace GckLauncher.Mod.Core;

public sealed record Glyph(float Advance, int X, int Y, int Width, int Height, byte[] Alpha);

public sealed class Letters
{
    public int Ascent, Line;
    public readonly Dictionary<int, Glyph> Glyphs = new();
    public Glyph Get(int code) => Glyphs.TryGetValue(code, out var glyph) ? glyph : Glyphs['?'];
}

/// <summary>Imagem com o alfa já multiplicado nas cores.</summary>
public sealed record Picture(int Width, int Height, uint[] Pixels);

/// <summary>Letras e ícones desenhados por scripts/pacote-mod.py. O formato está descrito lá.</summary>
public sealed class Pack
{
    public readonly Dictionary<string, Letters> Fonts = new();
    public readonly Dictionary<string, Picture> Pictures = new();

    public static Pack Read(Stream source)
    {
        using var zip = new GZipStream(source, CompressionMode.Decompress);
        using var memory = new MemoryStream();
        zip.CopyTo(memory);
        memory.Position = 0;
        using var reader = new BinaryReader(memory, Encoding.UTF8);
        if (Encoding.ASCII.GetString(reader.ReadBytes(4)) != "GCK1") throw new InvalidDataException("Pacote de letras inválido.");
        var pack = new Pack();
        for (var fonts = reader.ReadInt32(); fonts > 0; fonts--)
        {
            var name = reader.ReadString();
            var font = new Letters { Ascent = reader.ReadInt32(), Line = reader.ReadInt32() };
            for (var count = reader.ReadInt32(); count > 0; count--)
            {
                var code = reader.ReadInt32();
                var advance = reader.ReadInt32() / 64f;
                int x = reader.ReadInt16(), y = reader.ReadInt16(), width = reader.ReadInt16(), height = reader.ReadInt16();
                font.Glyphs[code] = new Glyph(advance, x, y, width, height, reader.ReadBytes(width * height));
            }
            pack.Fonts[name] = font;
        }
        for (var pictures = reader.ReadInt32(); pictures > 0; pictures--)
        {
            var name = reader.ReadString();
            int width = reader.ReadInt32(), height = reader.ReadInt32();
            var pixels = new uint[width * height];
            for (var i = 0; i < pixels.Length; i++)
            {
                uint r = reader.ReadByte(), g = reader.ReadByte(), b = reader.ReadByte(), a = reader.ReadByte();
                pixels[i] = r * a / 255 | g * a / 255 << 8 | b * a / 255 << 16 | a << 24;
            }
            pack.Pictures[name] = new Picture(width, height, pixels);
        }
        return pack;
    }
}
