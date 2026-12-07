import dev.kikugie.stonecutter.controller.task.StonecutterTaskMutexService

plugins {
	// ModDevGradle: NeoForge with Mojang's names, for every NeoForge version built here.
	id("net.neoforged.moddev")
}

// The same version as the Fabric jar; the jar's name gets -neoforge on the end.
version = "${sc.properties["mod.version"]}+${sc.current.version}"
base.archivesName = "falcon-tunnel"

val requiredJava: JavaVersion = when {
	sc.current.parsed >= "26.1" -> JavaVersion.VERSION_25
	sc.current.parsed >= "1.20.5" -> JavaVersion.VERSION_21
	else -> JavaVersion.VERSION_17
}

val neoforgeVersion: String = sc.properties["deps.neoforge"]

// NeoForge 20.5 (Minecraft 1.20.5) renamed META-INF/mods.toml to neoforge.mods.toml and dropped displayTest.
val oldModsToml = sc.current.parsed < "1.20.5"

// As in the Fabric builds: the tunnel itself (main) has no Minecraft code in it; the client source set is the Minecraft side.
val client: SourceSet = sourceSets.create("client") {
	compileClasspath += sourceSets.main.get().output
	runtimeClasspath += sourceSets.main.get().output
	// Fabric's half of the platform layer is only built into the Fabric jars.
	java.exclude("**/client/platform/fabric/**")
}

repositories {
	mavenCentral()
}

neoForge {
	version = neoforgeVersion
	addModdingDependenciesTo(client)

	mods {
		register("falcon_tunnel") {
			sourceSet(sourceSets.main.get())
			sourceSet(client)
		}
	}

	runs {
		register("client") {
			client()
			sourceSet = client
			// `-Psmoke`: opens each of the mod's screens on the title screen, then quits (SmokeTest.java).
			if (providers.gradleProperty("smoke").isPresent) {
				systemProperty("falcon_tunnel.smokeTest", "true")
			}
			// `-PsmokeWorld` as well: then makes a world and checks Share World is in the pause menu.
			if (providers.gradleProperty("smokeWorld").isPresent) {
				systemProperty("falcon_tunnel.smokeTest.world", "true")
			}
			// `-PsmokeMove=<website>` as well: then moves the world to a stand-in website at that address.
			providers.gradleProperty("smokeMove").orNull?.let { website ->
				systemProperty("falcon_tunnel.smokeTest.move", "true")
				systemProperty("falcon_tunnel.website", website)
			}
		}
	}
}

java {
	targetCompatibility = requiredJava
	sourceCompatibility = requiredJava
	toolchain {
		vendor = JvmVendorSpec.ADOPTIUM
		languageVersion = JavaLanguageVersion.of(requiredJava.majorVersion)
	}
}

tasks {
	processResources {
		val props = mapOf(
			"version" to version.toString(),
			"minecraft" to sc.properties["mod.mc_compat"],
			// This build's NeoForge or newer, for the same Minecraft version: 21.1.268 needs [21.1,), 26.3.0.119 needs [26.3.0,).
			"neoforge" to "[${neoforgeVersion.substringBeforeLast('.')},)",
			// Before 20.5, a mod was needed on both sides unless it said otherwise. Only the player sharing the world needs this one.
			"displayTest" to if (oldModsToml) "displayTest = \"IGNORE_ALL_VERSION\"\n" else "",
		)
		inputs.properties(props)
		val modsToml = if (oldModsToml) "mods.toml" else "neoforge.mods.toml"
		filesMatching("META-INF/neoforge.mods.toml") {
			expand(props)
			name = modsToml
		}
		exclude("fabric.mod.json")
	}

	named("createMinecraftArtifacts") {
		dependsOn("stonecutterGenerate")
		usesService(StonecutterTaskMutexService.create(gradle, name))
	}

	// The core tests run in the Fabric builds; the code is the same.
	named("compileTestJava") { enabled = false }
	named("test") { enabled = false }

	jar {
		from(client.output)
		from(rootProject.file("LICENSE"))
		archiveClassifier = "neoforge"
	}

	register<Copy>("buildAndCollect") {
		group = "build"
		description = "Builds this version's jar and copies it to build/libs/{mod version}/ at the top level"
		inputs.property("version", sc.properties["mod.version"])
		from(jar.flatMap { it.archiveFile })
		into(rootProject.layout.buildDirectory.dir("libs/${sc.properties["mod.version"]}"))
	}
}
