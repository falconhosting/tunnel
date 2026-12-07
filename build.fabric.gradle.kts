plugins {
	// fabric-loom-remap (Mojang mappings) before Minecraft 26.1, fabric-loom from 26.1 (unobfuscated).
	id("dev.kikugie.loom-back-compat")
}

version = "${sc.properties["mod.version"]}+${sc.current.version}"
base.archivesName = "falcon-tunnel"

val requiredJava: JavaVersion = when {
	sc.current.parsed >= "26.1" -> JavaVersion.VERSION_25
	sc.current.parsed >= "1.20.5" -> JavaVersion.VERSION_21
	else -> JavaVersion.VERSION_17
}

/** Fabric's in-game test framework exists from 1.21.4. Older versions are built and checked to load. */
val hasClientGameTests = sc.current.parsed >= "1.21.4"

repositories {
	mavenCentral()
}

loom {
	// The tunnel itself (main) has no Minecraft code in it; the client source set is the Minecraft side.
	splitEnvironmentSourceSets()

	mods {
		register("falcon_tunnel") {
			sourceSet(sourceSets["main"])
			sourceSet(sourceSets["client"])
		}
	}
}

// NeoForge's half of the platform layer is only built into the NeoForge jars.
sourceSets.named("client") {
	java.exclude("**/client/platform/neoforge/**")
}

if (hasClientGameTests) {
	// A real game, driven by src/gametest: ./gradlew :<version>:runClientGameTest
	fabricApi {
		configureTests {
			createSourceSet = true
			modId = "falcon_tunnel_gametest"
			enableGameTests = false
			enableClientGameTests = true
			eula = true
		}
	}

	loom.runs.matching { it.name == "clientGameTest" }.configureEach {
		// The test pings the world through the relay, which the framework's packet syncing would otherwise stall on.
		vmArg("-Dfabric.client.gametest.disableNetworkSynchronizer=true")
		// Always a relay on this machine, on ports of its own, never Falcon's. Start it in the relay repo with
		// PUBLIC_PORT=35565 DATA_PORT=35566 CONTROL_PORT=38443 npm run local
		vmArg("-Dfalcon_tunnel.relay=ws://127.0.0.1:38443/v1/control")
		vmArg("-Dfalcon_tunnel.test.publicPort=35565")
		vmArg("-Dfalcon_tunnel.website=http://127.0.0.1:1")
	}
}

// `-Psmoke`: runClient opens each of the mod's screens on the title screen, then quits (SmokeTest.java).
if (providers.gradleProperty("smoke").isPresent) {
	loom.runs.named("client") {
		vmArg("-Dfalcon_tunnel.smokeTest=true")
		// `-PsmokeWorld` as well: then makes a world and checks Share World is in the pause menu.
		if (providers.gradleProperty("smokeWorld").isPresent) {
			vmArg("-Dfalcon_tunnel.smokeTest.world=true")
		}
		// `-PsmokeMove=<website>` as well: then moves the world to a stand-in website at that address.
		providers.gradleProperty("smokeMove").orNull?.let { website ->
			vmArg("-Dfalcon_tunnel.smokeTest.move=true")
			vmArg("-Dfalcon_tunnel.website=$website")
		}
	}
}

dependencies {
	minecraft("com.mojang:minecraft:${sc.current.version}")
	// Mojang's mappings on versions before 26.1; nothing to map from 26.1.
	loomx.applyMojangMappings()
	modImplementation("net.fabricmc:fabric-loader:${sc.properties["deps.fabric_loader"]}")
	modImplementation("net.fabricmc.fabric-api:fabric-api:${sc.properties["deps.fabric_api"]}")

	testImplementation(platform("org.junit:junit-bom:5.13.4"))
	testImplementation("org.junit.jupiter:junit-jupiter")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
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
			"java" to requiredJava.majorVersion,
		)
		inputs.properties(props)
		filesMatching("fabric.mod.json") { expand(props) }
		exclude("META-INF/neoforge.mods.toml")
	}

	test {
		useJUnitPlatform()
		// The end-to-end test runs the real relay when FALCON_RELAY_DIR points at its repo (needs Node).
		environment("FALCON_RELAY_DIR", System.getenv("FALCON_RELAY_DIR") ?: "")
		testLogging {
			events("passed", "skipped", "failed")
			exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
		}
	}

	jar {
		from(rootProject.file("LICENSE"))
	}

	register<Copy>("buildAndCollect") {
		group = "build"
		description = "Builds this version's jar and copies it to build/libs/{mod version}/ at the top level"
		inputs.property("version", sc.properties["mod.version"])
		from(loomx.modJar.flatMap { it.archiveFile })
		into(rootProject.layout.buildDirectory.dir("libs/${sc.properties["mod.version"]}"))
	}
}
