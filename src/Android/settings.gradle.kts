pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "gck-launcher-android"
include(":core", ":app")

// Carregador de mods (FusionCore modificado, GPL-3.0). No repositório público ele vem junto, em carregador/. Fora dele: -Pgck.loader=<pasta>.
val loader = providers.gradleProperty("gck.loader").orNull?.let(::file) ?: file("../../carregador")
if (loader.resolve("fusionApp").isDirectory) {
    include(":loader")
    project(":loader").projectDir = loader.resolve("fusionApp")
}
