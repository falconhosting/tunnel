pluginManagement {
	repositories {
		mavenCentral()
		gradlePluginPortal()
		maven("https://maven.fabricmc.net/") { name = "Fabric" }
		maven("https://maven.neoforged.net/releases/") { name = "NeoForged" }
		maven("https://maven.kikugie.dev/releases") { name = "KikuGie Releases" }
		maven("https://maven.kikugie.dev/snapshots") { name = "KikuGie Snapshots" }
	}
}

plugins {
	// One codebase, built for each Minecraft version below (https://codeberg.org/stonecutter/stonecutter).
	id("dev.kikugie.stonecutter") version "0.10"
	// The right Loom for each version: fabric-loom-remap with Mojang mappings before 26.1, fabric-loom after.
	id("dev.kikugie.loom-back-compat") version "0.4.3"
	// NeoForge's Gradle plugin, for the NeoForge builds.
	id("net.neoforged.moddev") version "2.0.149" apply false
	// Downloads the Java each version needs (17, 21 or 25).
	id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

stonecutter {
	create(rootProject) {
		// Fabric, built by build.fabric.gradle.kts. These keep plain names so their folders, tasks and jars stay as they were.
		for (version in listOf("1.20.1", "1.20.2", "1.20.4", "1.20.6", "1.21.1", "1.21.3", "1.21.4", "1.21.5", "1.21.6", "1.21.8", "1.21.9", "1.21.10", "1.21.11", "26.1.2", "26.2", "26.3")) {
			version(version, version).buildscript("build.fabric.gradle.kts")
		}
		// NeoForge, built by build.neoforge.gradle.kts: the versions with a stable NeoForge release.
		for (version in listOf("1.20.4", "1.20.6", "1.21.1", "1.21.3", "1.21.4", "1.21.5", "1.21.8", "1.21.10", "1.21.11", "26.1.2", "26.2", "26.3")) {
			version("$version-neoforge", version).buildscript("build.neoforge.gradle.kts")
		}
		// The version the code in src/ is written for, as committed.
		vcsVersion = "1.21.11"
	}
}

rootProject.name = "falcon-tunnel"
