// Assemble the Windows zip layout next to the release binaries:
//   NIO Mate/NIO Mate.exe
//   NIO Mate/Resources/app/web/...   (built by scripts/build-tauri.mjs)
//   NIO Mate/Resources/bin/nio-mated.exe
// The shell finds Resources beside its own executable (see supervisor.rs).
import fs from "node:fs";
import path from "node:path";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const appName = "NIO Mate";
const outDir = path.join(root, "release-windows");
const appDir = path.join(outDir, appName);
const resources = path.join(appDir, "Resources");

const mainBin = path.join(root, "target", "release", "nio-mate-desktop.exe");
const matedBin = path.join(root, "target", "release", "nio-mated.exe");
if (!fs.existsSync(mainBin) || !fs.existsSync(matedBin)) {
  console.error("missing release binaries: cargo build --release -p nio-mated -p nio-mate-desktop");
  process.exit(1);
}

fs.rmSync(outDir, { recursive: true, force: true });
fs.mkdirSync(path.join(resources, "bin"), { recursive: true });

fs.copyFileSync(mainBin, path.join(appDir, `${appName}.exe`));
fs.copyFileSync(matedBin, path.join(resources, "bin", "nio-mated.exe"));

// Stage the web assets built by scripts/build-tauri.mjs.
execFileSync(process.execPath, [path.join(root, "scripts", "build-tauri.mjs")], {
  stdio: "inherit",
});
fs.cpSync(path.join(root, "src-tauri", "resources"), path.join(resources, "app"), {
  recursive: true,
});

console.log("Bundled:", appDir);
