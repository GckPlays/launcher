package com.gckplays.launcher.core

import java.util.UUID

/** Perfis que a pessoa monta neste aparelho, com quantos mods quiser, da galeria ou de arquivos do celular. As regras são as de LocalProfiles.cs no Windows. */
object LocalProfiles {
    const val MAX_NAME = 60

    /**
     * Põe um mod da galeria e tudo de que ele depende. A versão nova de um mod fica no lugar da antiga.
     * Duas DLLs de mesmo nome vão para o mesmo lugar no jogo, então a nova também substitui a anterior.
     */
    fun add(items: List<ManifestItem>, gallery: List<ModEntry>, id: String): List<ManifestItem> {
        return merge(items, manifestFor(gallery, id).items)
    }

    /** Põe arquivos do aparelho. O que já está no perfil com o mesmo conteúdo fica: o da galeria pode ser baixado de novo. */
    fun addFiles(items: List<ManifestItem>, files: List<ManifestItem>) =
        merge(items, files.filter { file -> items.none { it.file.sha256 == file.file.sha256 } })

    private fun merge(items: List<ManifestItem>, added: List<ManifestItem>): List<ManifestItem> {
        val result = items.toMutableList()
        for (item in added) {
            val replaces = { old: ManifestItem ->
                old.modId == item.modId || old.file.sha256 == item.file.sha256 || (item.file.fileName.endsWith(".dll", true) && old.file.fileName.equals(item.file.fileName, true))
            }
            val at = result.indexOfFirst(replaces)
            result.removeAll(replaces)
            result.add(if (at < 0) result.size else at, item)
        }
        return result
    }

    /** Mods que servem para o celular. O mod de PC que tem uma versão para Android fica de fora. */
    fun choices(gallery: List<ModEntry>) =
        gallery.filter { it.kind == ModKind.Mod && it.android != PlatformSupport.NotSupported && it.androidModId == null }

    /** Mod do perfil que para de funcionar sem esse item. */
    fun neededBy(items: List<ManifestItem>, item: ManifestItem) = items.firstOrNull { it.modId != item.modId && item.modId in it.dependsOn }

    /** @param edited perfil do aparelho que está sendo trocado. O id fica, mesmo com outro nome. */
    fun build(name: String, items: List<ManifestItem>, saved: List<SavedPack>, edited: SavedPack?): Manifest {
        val clean = name.trim()
        if (clean.isEmpty()) throw LauncherException("Dê um nome ao perfil.")
        if (clean.length > MAX_NAME) throw LauncherException("O nome do perfil passa do limite de $MAX_NAME caracteres.")
        if (items.none { it.kind == ModKind.Mod }) throw LauncherException("Escolha pelo menos um mod.")
        val own = edited?.takeIf { it.manifest.isLocal }
        if (saved.any { it.manifest.isLocal && it.id != own?.id && it.manifest.name.equals(clean, true) })
            throw LauncherException("Já existe um perfil com esse nome. Use outro nome ou o botão Editar dele.")
        return Manifest(1, own?.manifest?.modpackId ?: UUID.randomUUID().toString(), 0, clean, items = items)
    }
}
