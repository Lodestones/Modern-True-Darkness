import net.fabricmc.loom.api.LoomGradleExtensionAPI

plugins {
    java
    `maven-publish`
    //id("dev.kikugie.j52j")
}

class ModData {
    val id = property("mod.id").toString()
    val name = property("mod.name").toString()
    val version = property("mod.version").toString()
    val group = property("mod.group").toString()
    val loader = property("mod.loader").toString()
}

class ModDependencies {
    operator fun get(name: String) = property("deps.$name").toString()
}

val mod = ModData()
val deps = ModDependencies()
val mcVersion = stonecutter.current.version
// 26.x ships unobfuscated: no mappings, no remapping, the jar task is the shipped jar.
val unobf = stonecutter.eval(mcVersion, ">=26.1")
apply(plugin = if (unobf) "net.fabricmc.fabric-loom" else "net.fabricmc.fabric-loom-remap")
val loom = the<LoomGradleExtensionAPI>()
val mcDep = property("mod.mc_dep").toString()
val modId = mod.id
version = "${mod.loader}-${mod.version}+mc$mcVersion"
group = mod.group
base { archivesName.set(mod.id) }

loom.apply {
    splitEnvironmentSourceSets()

    mods {
        create("darkness") {
            sourceSet(sourceSets["main"])
            sourceSet(sourceSets["client"])
        }
    }
}

repositories {
    fun strictMaven(url: String, alias: String, vararg groups: String) = exclusiveContent {
        forRepository { maven(url) { name = alias } }
        filter { groups.forEach(::includeGroup) }
    }
    strictMaven("https://www.cursemaven.com", "CurseForge", "curse.maven")
    strictMaven("https://api.modrinth.com/maven", "Modrinth", "maven.modrinth")

    maven("https://maven.ladysnake.org/releases")
    maven("https://maven.ladysnake.org/snapshots")
    maven("https://maven.quiltmc.org/repository/release")
    maven("https://maven.terraformersmc.com/")
    maven("https://maven.shedaniel.me/")

    if (stonecutter.eval(mcVersion, "<=1.20.4")){ // Statement ensures that it only gets applied to 1.20.4 and below (Not needed above as this is in vanilla from 1.20.5 onwards)
        maven("https://maven.jamieswhiteshirt.com/libs-release")
    }
}

dependencies {
    val modImpl = if (unobf) "implementation" else "modImplementation"

    "minecraft"("com.mojang:minecraft:$mcVersion")


    // mappings("net.fabricmc:yarn:$mcVersion+build.${deps["yarn_build"]}:v2")
    if (!unobf) "mappings"(loom.officialMojangMappings())
    modImpl("net.fabricmc:fabric-loader:${deps["fabric_loader"]}")

    modImpl("net.fabricmc.fabric-api:fabric-api:${deps["fabric_api"]}")

    modImpl("maven.modrinth:modmenu:${deps["mod_menu"]}")

    // Statement ensures that Apoli doesn't get applied to 1.20.6
    if (mcVersion != "1.20.6" && stonecutter.eval(mcVersion, "<=1.21.1")){
        "modCompileOnly"("io.github.apace100:apoli:${deps["apoli"]}")
        //modRuntimeOnly("maven.modrinth:origins:${deps["origins"]}") // (Note that this causes runClient to crash upon opening the world creation screen in 1.20.1. When testing that Minecraft version, insert Origins jar manually)
    }
}

loom.apply {
    decompilers {
        get("vineflower").apply { // Adds names to lambdas - useful for mixins
            options.put("mark-corresponding-synthetics", "1")
        }
    }

    runConfigs.all {
        ideConfigGenerated(true)
        vmArgs("-Dmixin.debug.export=true")
        runDir = "../../run"
    }
}

java {
    withSourcesJar()
    val java = if (unobf) JavaVersion.VERSION_25 else if (stonecutter.eval(mcVersion, ">=1.20.6")) JavaVersion.VERSION_21 else JavaVersion.VERSION_17
    targetCompatibility = java
    sourceCompatibility = java
}

tasks.processResources {
    inputs.property("id", mod.id)
    inputs.property("name", mod.name)
    inputs.property("version", mod.version)
    inputs.property("mcdep", mcDep)

    val map = mapOf(
        "id" to mod.id,
        "name" to mod.name,
        "version" to mod.version,
        "mcdep" to mcDep
    )

    filesMatching("fabric.mod.json") { expand(map) }
}

// 26.1 split the lightmap code and dropped DimensionSpecialEffects, so each side has mixins the
// other can't compile. Leave them out of both the sources and the mixin config.
val skippedMixins = if (unobf) {
    listOf("MixinClientLevel", "MixinGameRenderer", "MixinLightTexture", "MixinEndEffects", "MixinNetherEffects")
} else {
    listOf("MixinLightmapExtractor")
}
sourceSets["client"].java.exclude(skippedMixins.map { "**/$it.java" })
tasks.named<ProcessResources>("processClientResources") {
    inputs.property("skippedMixins", skippedMixins)
    inputs.property("unobf", unobf)
    val skipped = skippedMixins.map { "\"$it\"" }
    val java25 = unobf
    filesMatching("*.mixins.json") {
        filter { line ->
            if (skipped.any { it in line }) null
            else if (java25) line.replace("JAVA_17", "JAVA_25")
            else line
        }
    }
}

tasks.register<Copy>("buildAndCollect") {
    group = "build"
    from(tasks.named<AbstractArchiveTask>(if (unobf) "jar" else "remapJar").flatMap { it.archiveFile })
    into(rootProject.layout.buildDirectory.file("libs/${mod.version}"))
    dependsOn("build")
}
