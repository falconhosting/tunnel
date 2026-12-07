plugins {
	id("dev.kikugie.stonecutter")
}

stonecutter active "1.21.11"

stonecutter parameters {
	// For `//? if fabric {` and `//? if neoforge {` in the code.
	constants.match(if (current.project.endsWith("-neoforge")) "neoforge" else "fabric", "fabric", "neoforge")

	replacements {
		string(current.parsed >= "1.21.11") {
			replace("ResourceLocation", "Identifier")
		}
	}
}
