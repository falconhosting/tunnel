#!/usr/bin/env node
// Uploads a release's jars to Falcon Tunnel's CurseForge project: one file per jar, each with the Minecraft versions,
// loader and Java it's for (read from stonecutter.properties.toml, so there's no second list to keep up), Client, and
// Fabric API as a required dependency on Fabric. Run by the "Publish to CurseForge" workflow, or by hand:
//
//   node scripts/curseforge-upload.mjs --dir build/libs/0.3.0 --changelog "What changed" [--dry-run] [--skip=a.jar,b.jar]
//
// The token comes from CURSEFORGE_TOKEN, or ~/.curseforge-token on your own computer, and is never printed.
import { existsSync, readFileSync, readdirSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";

const PROJECT_ID = process.env.CURSEFORGE_PROJECT_ID || "1868618";
const API = "https://minecraft.curseforge.com/api";

const arg = (name) => { const a = process.argv.find((x) => x.startsWith(`--${name}=`)); if (a) return a.slice(name.length + 3); const i = process.argv.indexOf(`--${name}`); return i > 0 ? process.argv[i + 1] : undefined; };
const dryRun = process.argv.includes("--dry-run");
const skip = new Set((arg("skip") ?? "").split(",").filter(Boolean));
const releaseType = arg("release-type") ?? "release";
const changelog = arg("changelog");
if (!["release", "beta", "alpha"].includes(releaseType)) throw new Error(`--release-type must be release, beta or alpha, not ${releaseType}`);
if (!dryRun && !changelog?.trim()) throw new Error("--changelog is required");

// stonecutter.properties.toml: mod.version at the top, then a section per jar with mod.loader and mod.mc_releases.
const toml = readFileSync(new URL("../stonecutter.properties.toml", import.meta.url), "utf8");
const version = toml.match(/^mod\.version\s*=\s*"([^"]+)"/m)?.[1];
if (!version) throw new Error("No mod.version in stonecutter.properties.toml");
const targets = [];
for (const block of toml.split(/^\["/m).slice(1)) {
  const name = block.slice(0, block.indexOf('"]'));
  const loader = block.match(/^mod\.loader\s*=\s*"([^"]+)"/m)?.[1];
  const releases = JSON.parse(block.match(/^mod\.mc_releases\s*=\s*(\[[^\]]*\])/m)?.[1] ?? "null");
  if (!loader || !releases?.length) throw new Error(`Section ${name} has no mod.loader or mod.mc_releases`);
  targets.push({ name, loader, releases, jar: `falcon-tunnel-${version}+${name}.jar` });
}

const dir = arg("dir") ?? `build/libs/${version}`;
const jars = new Set(existsSync(dir) ? readdirSync(dir).filter((f) => f.endsWith(".jar")) : []);
const missing = targets.filter((t) => !jars.has(t.jar)).map((t) => t.jar);
const extra = [...jars].filter((j) => !targets.some((t) => t.jar === j));
if (missing.length || extra.length) throw new Error(`${dir} doesn't match ${version}'s versions.${missing.length ? ` Missing: ${missing.join(", ")}.` : ""}${extra.length ? ` Not in the versions list: ${extra.join(", ")}.` : ""}`);

const tokenFile = join(homedir(), ".curseforge-token");
const token = process.env.CURSEFORGE_TOKEN?.trim() || (existsSync(tokenFile) ? readFileSync(tokenFile, "utf8").trim() : "");
if (!token) throw new Error("Set CURSEFORGE_TOKEN, or put the token in ~/.curseforge-token");
const headers = { "X-Api-Token": token };
const get = async (path) => { const r = await fetch(API + path, { headers }); if (!r.ok) throw new Error(`CurseForge ${path}: ${r.status} ${await r.text()}`); return r.json(); };

// CurseForge's ids for Minecraft versions, loaders, Client and Java.
const [types, versions] = await Promise.all([get("/game/version-types"), get("/game/versions")]);
const typeId = (slug) => types.find((t) => t.slug === slug)?.id;
const minecraftTypes = new Set(types.filter((t) => /^minecraft-\d/.test(t.slug)).map((t) => t.id));
const idOf = (test) => versions.find(test)?.id;
const minecraftId = (name) => idOf((v) => minecraftTypes.has(v.gameVersionTypeID) && v.name === name);
const loaderId = (loader) => idOf((v) => v.gameVersionTypeID === typeId("modloader") && v.name.toLowerCase() === loader);
const clientId = idOf((v) => v.gameVersionTypeID === typeId("environment") && v.name === "Client");
const javaId = (n) => idOf((v) => v.gameVersionTypeID === typeId("java") && v.name === `Java ${n}`);
// The same cut-offs as build.fabric.gradle.kts.
const javaFor = (mc) => { const [a, b, c = 0] = mc.split(".").map(Number); return a >= 26 ? 25 : b > 20 || (b === 20 && c >= 5) ? 21 : 17; };

const loaderName = { fabric: "Fabric", neoforge: "NeoForge" };
const plan = targets.filter((t) => !skip.has(t.jar)).map((t) => {
  const ids = [...t.releases.map(minecraftId), loaderId(t.loader), clientId, javaId(javaFor(t.releases.at(-1)))];
  const span = t.releases.length > 1 ? `${t.releases[0]}–${t.releases.at(-1)}` : t.releases[0];
  return { ...t, ids, displayName: `Falcon Tunnel ${version} for ${span} (${loaderName[t.loader] ?? t.loader})` };
});
const unknown = plan.filter((p) => p.ids.some((id) => !id));
for (const p of plan) console.log(`${p.jar}  ${p.loader}  ${p.releases.join(", ")}  Java ${javaFor(p.releases.at(-1))}${p.ids.some((id) => !id) ? "  <- CurseForge doesn't know one of these yet" : ""}`);
if (unknown.length) throw new Error(`CurseForge has no id for part of: ${unknown.map((p) => p.jar).join(", ")}`);
if (dryRun) { console.log(`\nDry run: ${plan.length} files for project ${PROJECT_ID}, nothing uploaded.`); process.exit(0); }

for (const p of plan) {
  const metadata = {
    changelog,
    changelogType: "markdown",
    displayName: p.displayName,
    gameVersions: p.ids,
    releaseType,
    ...(p.loader === "fabric" ? { relations: { projects: [{ slug: "fabric-api", type: "requiredDependency" }] } } : {}),
  };
  const form = new FormData();
  form.append("metadata", JSON.stringify(metadata));
  form.append("file", new Blob([readFileSync(join(dir, p.jar))]), p.jar);
  const r = await fetch(`${API}/projects/${PROJECT_ID}/upload-file`, { method: "POST", headers, body: form });
  const body = await r.text();
  if (!r.ok) throw new Error(`${p.jar}: ${r.status} ${body}`);
  console.log(`Uploaded ${p.jar} (${JSON.parse(body).id})`);
}
console.log(`\n${plan.length} files uploaded to https://www.curseforge.com/minecraft/mc-mods (project ${PROJECT_ID}).`);
