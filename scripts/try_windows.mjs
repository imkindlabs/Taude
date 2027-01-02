// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

// Installs Taude from its setup file and goes through the first start as a person would: Get Started, the welcome
// pages, the smallest model on offer, one question. Takes a picture of every step. For a clean machine, such as the
// one that .github/workflows/release.yml starts.
//
//   npm install --no-save playwright-core && node scripts/try_windows.mjs Taude-Windows.exe pictures
//
// With a version behind it, such as 0.1.1, it then waits for the offer of that update, takes it and looks whether the
// app comes back as that version with the chat still in it. See .github/workflows/update.yml.

import { spawn, spawnSync } from "node:child_process";
import { existsSync, mkdirSync, readdirSync, readFileSync } from "node:fs";
import { homedir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { chromium } from "playwright-core";

const [setup, pictures] = process.argv.slice(2, 4).map((path) => resolve(path));
const newer = process.argv[4]?.replace(/^v/, "");
mkdirSync(pictures, { recursive: true });
const began = Date.now();
const say = (...words) => console.log(`[${Math.round((Date.now() - began) / 1000)} s]`, ...words);
const wait = (ms) => new Promise((done) => setTimeout(done, ms));

say("installing");
const installed = spawnSync(setup, ["/S"], { stdio: "inherit" });
if (installed.status !== 0) throw new Error(`The setup file ended with ${installed.status}`);
const folder = join(process.env.LOCALAPPDATA, "Taude");
const program = join(folder, "taude.exe");
if (!existsSync(program)) throw new Error(`${program} is not there`);
say("installed:", readdirSync(folder).join(", "));

// The machine runs this as its administrator, where a window only takes such wishes from a policy.
const wish = "--remote-debugging-port=9222";
spawnSync("reg", ["add", "HKLM\\Software\\Policies\\Microsoft\\Edge\\WebView2\\AdditionalBrowserArguments", "/v", "taude.exe", "/t", "REG_SZ", "/d", wish, "/f"], { stdio: "inherit" });
const app = spawn(program, [], { env: { ...process.env, WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS: wish }, stdio: "ignore" });
app.on("exit", (code) => say("the app ended with", code));

/** The whole screen, for when the window itself can't be asked. */
function screen(name) {
  const path = join(pictures, `${name}.png`);
  spawnSync("powershell", ["-NoProfile", "-Command", `Add-Type -AssemblyName System.Windows.Forms, System.Drawing; $s = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds; $b = New-Object System.Drawing.Bitmap $s.Width, $s.Height; [System.Drawing.Graphics]::FromImage($b).CopyFromScreen($s.Location, [System.Drawing.Point]::Empty, $s.Size); $b.Save('${path}')`], { stdio: "inherit" });
}

async function connect() {
  for (let at = 0; at < 60; at += 1) {
    try {
      return await chromium.connectOverCDP("http://127.0.0.1:9222");
    } catch {
      await wait(1000);
    }
  }
  screen("no-answer");
  spawnSync("powershell", ["-NoProfile", "-Command", "Get-CimInstance Win32_Process | Where-Object { $_.Name -match 'taude|msedgewebview2' } | ForEach-Object { $_.Name + ' ' + $_.CommandLine }"], { stdio: "inherit" });
  throw new Error("The window does not answer");
}
let page;
async function find() {
  const browser = await connect();
  page = undefined;
  for (let at = 0; at < 60 && !page; at += 1) {
    page = browser.contexts().flatMap((context) => context.pages()).find((one) => /^(http:\/\/tauri\.localhost|tauri:)/.test(one.url()));
    if (!page) await wait(500);
  }
  page.on("pageerror", (error) => say("PAGE ERROR", String(error).slice(0, 300)));
}
await find();

let count = 0;
async function picture(name) {
  count += 1;
  const path = join(pictures, `${String(count).padStart(2, "0")}-${name}.png`);
  await page.screenshot({ path }).catch((error) => say("no picture:", String(error).slice(0, 120)));
  say("picture", name);
}
async function text() {
  return (await page.locator("body").innerText().catch(() => "")).replace(/\s+/g, " ");
}
/** Waits for one of the given places in the page and says which came. */
async function first(places, minutes, each = () => {}) {
  const end = Date.now() + minutes * 60_000;
  let round = 0;
  while (Date.now() < end) {
    for (const [name, place] of Object.entries(places)) if (await place.first().isVisible().catch(() => false)) return name;
    await wait(1000);
    round += 1;
    if (round % 45 === 0) await each();
  }
  throw new Error(`None of ${Object.keys(places)} came in ${minutes} minutes. On the screen: ${(await text()).slice(0, 600)}`);
}

const python = join(homedir(), ".taude", "studio", "unsloth_studio", "Scripts", "python.exe");
const version = () => spawnSync("powershell", ["-NoProfile", "-Command", "(Get-ItemProperty HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\* | Where-Object DisplayName -eq 'Taude').DisplayVersion"], { encoding: "utf8" }).stdout.trim();

async function update() {
  say("this is", version());
  // Up to 0.1.1 a card asked. Since then a dot on the gear leads to the first page of Settings. The sidebar is closed in
  // a window this narrow.
  const offer = page.getByTestId("tauri-update-banner");
  const dot = page.locator('[data-testid="update-dot"]:visible');
  await page.keyboard.press("Control+b");
  const how = await first({ offer, dot }, 5);
  await picture(how);
  if (how === "offer") {
    say("offered:", (await offer.innerText()).replace(/\s+/g, " "));
    await offer.getByRole("button", { name: /update/i }).last().click();
  } else {
    await page.getByRole("button", { name: "Settings", exact: true }).last().click();
    const now = page.getByRole("button", { name: "Update now", exact: true });
    await first({ now }, 1);
    await picture("settings");
    if (await dot.count()) throw new Error("The dot stays after its owner has looked");
    await now.click();
  }
  for (let at = 0; at < 120 && version() !== newer; at += 1) {
    if (at % 4 === 0) screen(`updating-${String(at).padStart(3, "0")}`);
    await wait(5000);
  }
  if (version() !== newer) throw new Error(`It is still ${version()}`);
  say("installed:", version());
  // The old window is gone; the installer starts the new one.
  await wait(15_000);
  await find();
  const chat = page.getByText("Say hello in five words", { exact: false });
  await first({ chat }, 15, () => picture("starting-again"));
  await wait(8000);
  await picture("updated");
  const has = spawnSync(python, ["-c", "from studio.backend.utils.taude_version import TAUDE_VERSION as v; print(v)"], { encoding: "utf8", cwd: homedir() }).stdout.trim();
  say("its server is", has);
  if (has !== newer) throw new Error(`The app is ${newer}, but its server is still ${has}`);
  // The sidebar comes back the way it was left, and a closed one can't be clicked.
  if (await chat.first().evaluate((line) => Boolean(line.closest("[inert]")))) await page.keyboard.press("Control+b");
  await wait(1000);
  await picture("sidebar");
  await chat.first().click();
  const box = page.locator("textarea").first();
  await first({ box }, 2);
  await box.fill("And now goodbye in three words.");
  await page.keyboard.press("Enter");
  const answers = page.locator('[data-role="assistant"]');
  for (let at = 0; at < 60 && !((await answers.count()) > 1 && /tok\/s/.test(await answers.last().innerText().catch(() => ""))); at += 1) await wait(5000);
  await picture("answered-after");
  if ((await answers.count()) < 2) throw new Error("No answer after the update");
  say("the answer:", (await answers.last().innerText()).replace(/\s+/g, " ").slice(0, 300));
  if (await offer.isVisible().catch(() => false)) throw new Error("The update is offered again");
}

try {
  const button = (name) => page.getByRole("button", { name, exact: false });
  await first({ start: button("Get Started") }, 2);
  await picture("first-start");
  await button("Get Started").click();
  say("pressed Get Started");
  const welcome = page.locator("[data-answer]");
  const go = button("Continue");
  const arrived = await first({ welcome: go, answers: welcome, failed: button("Try again") }, 25, () => picture("installing"));
  await picture("installed");
  if (arrived === "failed") throw new Error(`Setting up failed: ${(await text()).slice(0, 1500)}`);

  const choice = page.locator("[data-answer]");
  for (let at = 0; at < 6 && !(await choice.count()); at += 1) {
    await button("Continue").first().click();
    await wait(1200);
    await picture("welcome");
  }
  await page.locator("[data-answer]", { hasText: "On this computer" }).click();
  const models = page.locator("[data-answer]", { hasText: "smallest download" });
  await first({ models }, 2);
  await picture("models");
  say("taking", (await models.innerText()).replace(/\s+/g, " "));
  // A question takes no answer in its first moment, so that a double click can't answer two.
  for (let at = 0; at < 10 && (await models.isVisible().catch(() => false)); at += 1) {
    await wait(1000);
    await models.click({ timeout: 3000 }).catch(() => {});
    await wait(1000);
  }
  if (await page.locator("[data-onboarding]").count()) throw new Error("The welcome does not close");

  const box = page.locator("textarea").first();
  await first({ box }, 2);
  await wait(5000);
  await picture("downloading");
  // The chosen model answers once it is here and loaded.
  await box.fill("Say hello in five words.");
  await page.keyboard.press("Enter");
  const answer = page.locator('[data-role="assistant"]').last();
  await first({ answer }, 25, () => picture("waiting"));
  await picture("answering");
  let before = "";
  for (let at = 0; at < 120; at += 1) {
    await wait(5000);
    const now = await answer.innerText().catch(() => "");
    if (now && now === before && /tok\/s|[a-z]{3}/i.test(now) && !(await button("Stop").count())) break;
    before = now;
  }
  await picture("answered");
  say("the answer:", before.replace(/\s+/g, " ").slice(0, 300));
  if (!/[a-z]{3}/i.test(before)) throw new Error("There is no answer");
  if (newer) await update();
  const line = spawnSync(python, [join(dirname(fileURLToPath(import.meta.url)), "try_direct.py")], { encoding: "utf8", timeout: 180_000 });
  say(line.stdout?.trim());
  if (line.status !== 0) throw new Error(line.stderr?.slice(-2000) || "The direct line check failed");
  say("done");
} catch (error) {
  await picture("problem");
  say("PROBLEM", String(error?.stack ?? error).slice(0, 3000));
  process.exitCode = 1;
} finally {
  const logs = join(homedir(), ".taude", "studio", "logs");
  if (process.exitCode && existsSync(logs)) {
    for (const one of readdirSync(logs, { withFileTypes: true })) if (one.isFile()) say(one.name, "\n", readFileSync(join(logs, one.name), "utf8").slice(-4000));
  }
  spawnSync("powershell", ["-NoProfile", "-Command", "Get-Process | Sort-Object WorkingSet64 -Descending | Select-Object -First 12 Name,@{n='MB';e={[int]($_.WorkingSet64/1MB)}} | Format-Table -AutoSize; '{0:N0} MB in the .taude folder' -f ((Get-ChildItem -Recurse -Force $HOME\\.taude -ErrorAction SilentlyContinue | Measure-Object Length -Sum).Sum/1MB)"], { stdio: "inherit" });
  app.kill();
  process.exit();
}
