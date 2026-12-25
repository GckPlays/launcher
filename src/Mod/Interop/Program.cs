using AsmResolver.DotNet;
using Il2CppInterop.Generator;
using Il2CppInterop.Generator.Runners;

// Uso: Interop <pasta das DLLs de referência> <pasta de saída>
if (args.Length != 2) throw new ArgumentException("Informe a pasta das DLLs de referência e a de saída.");
Directory.CreateDirectory(args[1]);
var options = new GeneratorOptions
{
    Source = Directory.GetFiles(args[0], "*.dll").Select(f => AssemblyDefinition.FromFile(f)).ToList(),
    OutputDir = args[1]
};
Il2CppInteropGenerator.Create(options).AddInteropAssemblyGenerator().Run();
Console.WriteLine($"{Directory.GetFiles(args[1], "*.dll").Length} DLLs em {args[1]}");
