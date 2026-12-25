using Mono.Cecil;
using Mono.Cecil.Cil;

// Lets the generator work on part of the game at a time: RewriteGlobalContext.Assemblies, which every pass walks,
// returns the new static field "Current" when it is set. Nothing else in the library changes.
var resolver = new DefaultAssemblyResolver();
resolver.AddSearchDirectory(Path.GetDirectoryName(args[0]));
using var library = AssemblyDefinition.ReadAssembly(args[0], new ReaderParameters { AssemblyResolver = resolver });
var context = library.MainModule.GetType("Il2CppInterop.Generator.Contexts.RewriteGlobalContext");
var getter = context.Methods.Single(method => method.Name == "get_Assemblies");
var current = new FieldDefinition("Current", FieldAttributes.Public | FieldAttributes.Static, getter.ReturnType);
context.Fields.Add(current);

var original = getter.Body.Instructions[0];
var il = getter.Body.GetILProcessor();
il.InsertBefore(original, il.Create(OpCodes.Ldsfld, current));
il.InsertBefore(original, il.Create(OpCodes.Brfalse, original));
il.InsertBefore(original, il.Create(OpCodes.Ldsfld, current));
il.InsertBefore(original, il.Create(OpCodes.Ret));
library.Write(args[1]);
