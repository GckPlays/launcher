using System.Collections;
using System.Reflection;
using System.Runtime.CompilerServices;
using System.Runtime.InteropServices;
using System.Text;
using AsmResolver.DotNet;
using AssetRipper.Primitives;
using Cpp2IL.Core;
using Cpp2IL.Core.Api;
using Cpp2IL.Core.InstructionSets;
using Cpp2IL.Core.OutputFormats;
using Cpp2IL.Core.ProcessingLayers;
using Il2CppInterop.Generator;
using Il2CppInterop.Generator.Contexts;
using Il2CppInterop.Generator.MetadataAccess;
using Il2CppInterop.Generator.Passes;
using LibCpp2IL;
using Microsoft.Extensions.Logging;

namespace Gck;

/// <summary>
/// The work that BepInEx does on the first start, split into two steps. Each runs in its own process, before the
/// game, so that a tablet with little memory never holds the game, Cpp2IL and the generator at the same time.
/// </summary>
public static class Prepare
{
    private static string progressFile = "";
    private static int step;
    private static int steps = 13; // of the read, which always reports the same ones

    /// <summary>Called by the native host. The arguments come in one UTF-8 string, one per line.</summary>
    [UnmanagedCallersOnly(CallConvs = [typeof(CallConvCdecl)])]
    public static unsafe int Start(byte* text)
    {
        try
        {
            Run(Marshal.PtrToStringUTF8((nint)text)!.Split('\n'));
            return 0;
        }
        catch (Exception e)
        {
            Log(6, e.ToString());
            return 1;
        }
    }

    public static void Run(string[] args)
    {
        progressFile = args[1];
        switch (args[0])
        {
            case "read": ReadGame(args[2], args[3], args[4], args[5]); break;
            case "generate": Generate(args[2], args[3], args[4]); break;
            default: throw new ArgumentException(args[0]);
        }
    }

    /// <summary>Reads the game code and saves its types as .NET assemblies without method bodies.</summary>
    private static void ReadGame(string library, string metadata, string unityVersion, string output)
    {
        Cpp2IL.Core.Logging.Logger.InfoLog += (message, _) => Advance(message.Trim());
        Cpp2IL.Core.Logging.Logger.WarningLog += (message, _) => Log(5, message.Trim());
        Cpp2IL.Core.Logging.Logger.ErrorLog += (message, _) => Log(6, message.Trim());
        InstructionSetRegistry.RegisterInstructionSet<NewArmV8InstructionSet>(DefaultInstructionSets.ARM_V8);
        InstructionSetRegistry.RegisterInstructionSet<X86InstructionSet>(DefaultInstructionSets.X86_64);
        LibCpp2IlBinaryRegistry.RegisterBuiltInBinarySupport();

        Cpp2IlApi.RuntimeOptions = new Cpp2IlRuntimeArgs { LowMemoryMode = true };
        Cpp2IlApi.InitializeLibCpp2Il(library, metadata, UnityVersion.Parse(unityVersion));
        var game = Cpp2IlApi.CurrentAppContext!;
        var layer = new AttributeInjectorProcessingLayer();
        layer.PreProcess(game, [layer]);
        layer.Process(game);
        var assemblies = new AsmResolverDllOutputFormatDefault().BuildAssemblies(game);
        Advance($"Saving {assemblies.Count} assemblies");

        Replace(output, folder =>
        {
            foreach (var assembly in assemblies) assembly.Write(Path.Combine(folder, $"{assembly.Name}.dll"));
        });
    }

    /// <summary>
    /// Turns those assemblies into the ones that mods use to call the game. BepInEx does the same passes over the
    /// whole game at once. Here only the types stay in memory for the whole run, while the members of an assembly are
    /// created, saved and released before the next one. mscorlib and the Unity libraries refer to each other's
    /// members, so they are done together.
    /// </summary>
    private static void Generate(string source, string unityLibraries, string output) => Replace(output, folder =>
    {
        Assembly.Load("Il2CppInterop.Common").GetType("Il2CppInterop.Common.Logger")!
            .GetProperty("Instance")!.SetValue(null, new GeneratorLog());
        var options = new GeneratorOptions { OutputDir = folder, UnityBaseLibsDir = unityLibraries, NoXrefCache = true, Parallel = false };
        var game = new AssemblyMetadataAccess(Directory.EnumerateFiles(source, "*.dll").Order());
        var unity = new AssemblyMetadataAccess(Directory.EnumerateFiles(unityLibraries, "*.dll").Order());
        using var context = new RewriteGlobalContext(options, game, unity);
        steps = context.Assemblies.Count() + 6;
        Advance("Creating types");
        Pass05CreateRenameGroups.DoPass(context);
        Pass10CreateTypedefs.DoPass(context);
        Pass11ComputeTypeSpecifics.DoPass(context);
        Pass12FillTypedefs.DoPass(context);
        Pass13FillGenericConstraints.DoPass(context);

        var pointers = new PointerMap();
        var all = context.Assemblies.ToList();
        var unityNames = unity.Assemblies.Select(assembly => assembly.Name!.Value).ToHashSet();
        var library = context.CorLib;
        var together = all.Where(a => a != library && (unityNames.Contains(a.OriginalAssembly.Name!) || IsSystem(a.OriginalAssembly.Name!))).ToList();

        foreach (var assembly in together.Prepend(library)) CreateMembers(context, options, assembly);
        RewriteGlobalContext.Current = null;
        Advance("Restoring Unity members");
        Pass79UnstripTypes.DoPass(context);
        Pass80UnstripFields.DoPass(context);
        Pass80UnstripMethods.DoPass(context);
        Pass81FillUnstrippedMethodBodies.DoPass(context);
        // Restoring can also add whole Unity libraries that the game left out.
        foreach (var assembly in together.Concat(context.Assemblies.Except(all).ToList())) Save(context, options, assembly, pointers);

        foreach (var assembly in all.Except(together).Where(a => a != library))
        {
            CreateMembers(context, options, assembly);
            Save(context, options, assembly, pointers);
        }

        Save(context, options, library, pointers);
        pointers.Write(Path.Combine(folder, "MethodAddressToToken.db"));
    });

    private static bool IsSystem(string name) => name == "System" || name.StartsWith("System.") || name.StartsWith("Mono.") || name == "netstandard";

    private static void CreateMembers(RewriteGlobalContext context, GeneratorOptions options, AssemblyRewriteContext assembly)
    {
        Advance($"Creating {assembly.NewAssembly.Name}");
        RewriteGlobalContext.Current = [assembly];
        Pass15GenerateMemberContexts.DoPass(context);
        Pass16ScanMethodRefs.DoPass(context, options);
        Pass18FinalizeMethodContexts.DoPass(context);
        Pass19CopyMethodParameters.DoPass(context);
        Pass20GenerateStaticConstructors.DoPass(context);
        Pass21GenerateValueTypeFields.DoPass(context);
        Pass22GenerateEnums.DoPass(context);
        Pass23GeneratePointerConstructors.DoPass(context);
        Pass25GenerateNonBlittableValueTypeDefaultCtors.DoPass(context);
        Pass30GenerateGenericMethodStoreConstructors.DoPass(context);
        Pass40GenerateFieldAccessors.DoPass(context);
        Pass50GenerateMethods.DoPass(context);
        // The full pass also adds the conversions of System.String and System.Object, which belong to mscorlib.
        if (assembly == context.CorLib) Pass60AddImplicitConversions.DoPass(context);
        else delegateConversions(context);
        Pass61ImplementAwaiters.DoPass(context);
        Pass70GenerateProperties.DoPass(context);
    }

    private static readonly Action<RewriteGlobalContext> delegateConversions = typeof(Pass60AddImplicitConversions)
        .GetMethod("AddDelegateConversions", BindingFlags.NonPublic | BindingFlags.Static)!.CreateDelegate<Action<RewriteGlobalContext>>();

    private static void Save(RewriteGlobalContext context, GeneratorOptions options, AssemblyRewriteContext assembly, PointerMap pointers)
    {
        Log(4, $"Saving {assembly.NewAssembly.Name}");
        RewriteGlobalContext.Current = [assembly];
        Pass90WriteToDisk.DoPass(context, options);
        pointers.Add(assembly);

        // Other assemblies still refer to the types, so the types stay. Enums and structs keep their fields.
        foreach (var type in assembly.Types)
        {
            foreach (var name in new[] { "myMethodContexts", "myMethodContextsByName", "myFieldContexts" })
                ((IDictionary)Field(type, name).GetValue(type)!).Clear();
            Release(type.OriginalType);
        }

        foreach (var type in assembly.NewAssembly.ManifestModule!.GetAllTypes()) Release(type);

        // AsmResolver keeps its own lists of the members it has read or numbered. It fills them again if asked to.
        Forget(assembly.NewAssembly.ManifestModule!, "_tokenAllocator");
        if (assembly.OriginalAssembly?.ManifestModule is not { } original) return;
        Forget(original, "_customAttributes", "_semantics", "_semanticMethods", "_constants");
        Forget(Field(original, "_memberFactory").GetValue(original)!, "_methodDefinitions", "_fieldDefinitions", "_parameterDefinitions",
            "_propertyDefinitions", "_eventDefinition", "_methodSemantics", "_customAttributes", "_memberReferences", "_constants");
    }

    private static void Forget(object owner, params string[] names)
    {
        foreach (var name in names) Field(owner, name).SetValue(owner, null);
    }

    private static FieldInfo Field(object owner, string name)
    {
        for (var type = owner.GetType(); type != null; type = type.BaseType)
            if (type.GetField(name, BindingFlags.NonPublic | BindingFlags.Instance | BindingFlags.DeclaredOnly) is { } field) return field;
        throw new MissingFieldException(owner.GetType().FullName, name);
    }

    private static void Release(TypeDefinition? type)
    {
        if (type == null) return;
        type.Properties.Clear();
        type.Events.Clear();
        type.Methods.Clear();
        type.CustomAttributes.Clear();
        if (!type.IsValueType && !type.IsEnum) type.Fields.Clear();
    }

    /// <summary>The table that turns a native method address into a token, in the format of Il2CppInterop.</summary>
    private sealed class PointerMap
    {
        private readonly List<string> assemblies = [];
        private readonly List<(long Address, int Token, int Assembly)> methods = [];

        public void Add(AssemblyRewriteContext assembly)
        {
            assemblies.Add(assembly.NewAssembly.FullName);
            foreach (var method in assembly.Types.SelectMany(type => type.Methods).Where(method => method.Rva != 0))
                methods.Add((method.Rva, method.NewMethod.MetadataToken.ToInt32(), assemblies.Count - 1));
        }

        public void Write(string path)
        {
            methods.Sort((a, b) => a.Address.CompareTo(b.Address));
            using var file = new BinaryWriter(File.Create(path), Encoding.UTF8);
            void Header(int data)
            {
                foreach (var value in new[] { 1297370453, 1, assemblies.Count, methods.Count, data }) file.Write(value);
            }

            Header(0);
            foreach (var assembly in assemblies) file.Write(assembly);
            var data = (int)file.BaseStream.Position;
            foreach (var method in methods) file.Write(method.Address);
            foreach (var method in methods)
            {
                file.Write(method.Token);
                file.Write(method.Assembly);
            }

            file.BaseStream.Position = 0;
            Header(data);
        }
    }

    /// <summary>The folder only gets its final name when complete.</summary>
    private static void Replace(string output, Action<string> fill)
    {
        var partial = output + ".partial";
        if (Directory.Exists(partial)) Directory.Delete(partial, true);
        Directory.CreateDirectory(partial);
        fill(partial);
        if (!Directory.EnumerateFiles(partial, "*.dll").Any()) throw new InvalidOperationException($"Nothing was written to {output}");
        if (Directory.Exists(output)) Directory.Delete(output, true);
        Directory.Move(partial, output);
    }

    private static void Advance(string message)
    {
        Log(4, $"{message} [{Environment.WorkingSet >> 20} MB]");
        try { File.WriteAllText(progressFile, $"{Math.Min(99, ++step * 100 / steps)}"); } catch (IOException) { }
    }

    private static void Log(int priority, string message)
    {
        if (OperatingSystem.IsAndroid() || File.Exists("/system/build.prop")) AndroidLog(priority, "GckPrepare", message);
        else Console.WriteLine(message);
    }

    [DllImport("liblog.so", EntryPoint = "__android_log_write")]
    private static extern int AndroidLog(int priority, [MarshalAs(UnmanagedType.LPUTF8Str)] string tag, [MarshalAs(UnmanagedType.LPUTF8Str)] string text);

    private sealed class GeneratorLog : ILogger
    {
        public IDisposable? BeginScope<TState>(TState state) where TState : notnull => null;
        public bool IsEnabled(LogLevel level) => level >= LogLevel.Information;

        public void Log<TState>(LogLevel level, EventId id, TState state, Exception? error, Func<TState, Exception?, string> format)
        {
            if (level >= LogLevel.Warning) Prepare.Log(5, format(state, error));
            else if (level == LogLevel.Information) Advance(format(state, error));
        }
    }
}
