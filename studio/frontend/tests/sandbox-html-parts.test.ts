// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import test from "node:test";
import { embedSandboxFiles, embedSandboxParts } from "../src/components/assistant-ui/sandbox-html-parts.ts";

const target = { sessionId: "chat/1", file: "site/index.html" };
const PNG = new Uint8Array([0x89, 0x50, 0x4e, 0x47]);
const PNG_URL = "data:image/png;base64,iVBORw==";

function folder(files: Record<string, string | Uint8Array>) {
  const asked: string[] = [];
  const read = (async (address: string) => {
    const name = decodeURIComponent(String(address).split("/sandbox/_/")[1].split("?")[0]);
    asked.push(name);
    const body = files[name];
    if (body === undefined) return new Response("", { status: 404 });
    const bytes = typeof body === "string" ? new TextEncoder().encode(body) : body;
    return new Response(bytes, {
      headers: {
        "Content-Length": String(bytes.length),
        "Content-Type": name.endsWith(".png") ? "image/png" : "application/octet-stream",
      },
    });
  }) as unknown as typeof fetch;
  return { asked, read };
}

test("a page carries the stylesheets and scripts beside it, and the rest of it is untouched", async () => {
  const { asked, read } = folder({ "site/css/main.css": "h1 { color: red }", "site/app.js": "start()" });
  const html =
    '<!doctype html><head><LINK rel="stylesheet" href="./css/main.css?v=2" media="print"></head><body><h1>Hi</h1><script src="app.js" data-shop="a &amp; &quot;b&quot;" crossorigin></script></body>';
  assert.equal(
    await embedSandboxParts(html, target, read),
    '<!doctype html><head><style media="print">h1 { color: red }</style></head><body><h1>Hi</h1><script data-shop="a &amp; &quot;b&quot;">start()</script></body>',
  );
  assert.deepEqual(asked.sort(), ["site/app.js", "site/css/main.css"]);
});

test("a stylesheet's pictures are found from where the stylesheet lies", async () => {
  const { asked, read } = folder({
    "site/css/main.css": "a { background: url('img/a.png') } b { background: url(https://example.org/b.png) } c { background: url(../up.png) }",
    "site/css/img/a.png": PNG,
  });
  assert.equal(
    await embedSandboxParts('<link rel=stylesheet href=css/main.css>', target, read),
    `<style>a { background: url("${PNG_URL}") } b { background: url(https://example.org/b.png) } c { background: url(../up.png) }</style>`,
  );
  assert.deepEqual(asked, ["site/css/main.css", "site/css/img/a.png"]);
});

test("a script that waits for the page still runs after it", async () => {
  const { read } = folder({ "site/a.js": "a()", "site/b.js": "b()", "site/m.js": "m()" });
  assert.equal(
    await embedSandboxParts(
      '<head><script defer src="a.js"></script><script type="module" src="m.js"></script><script src="b.js"></script></head><body><p>x</p></body>',
      target,
      read,
    ),
    '<head><script type="module">m()</script><script>b()</script></head><body><p>x</p><script>a()</script></body>',
  );
});

test("what a file holds cannot end the element it is put into", async () => {
  const { read } = folder({ "site/a.css": "i::after { content: '</style><b>' }", "site/a.js": "x = '</script><!--'" });
  assert.equal(
    await embedSandboxParts('<link rel=stylesheet href=a.css><script src=a.js></script>', target, read),
    "<style>i::after { content: '<\\/style><b>' }</style><script>x = '<\\/script><\\!--'</script>",
  );
});

test("a file that is not there is named in the console, not asked for again from the frame", async () => {
  const { read } = folder({});
  assert.equal(
    await embedSandboxParts('<link rel="stylesheet" href="later.css"><p>x</p>', target, read),
    '<script>console.warn("Could not load later.css")</script><p>x</p>',
  );
});

test("addresses that lead elsewhere are never read", async () => {
  const { asked, read } = folder({});
  const html = [
    '<link rel="stylesheet" href="https://example.org/a.css">',
    '<link rel="stylesheet" href="//example.org/a.css">',
    '<link rel="stylesheet" href="/a.css">',
    '<link rel="stylesheet" href="../a.css">',
    '<link rel="stylesheet" href="%2e%2e/a.css">',
    '<link rel="alternate stylesheet" href="a.css">',
    '<link rel="icon" href="a.css">',
    '<script src="secrets.txt"></script>',
    '<script src="..%2fa.js"></script>',
    "<script>const s = '<link rel=stylesheet href=a.css>'</script>",
  ].join("");
  assert.equal(await embedSandboxParts(html, target, read), html);
  assert.equal(await embedSandboxParts('<base href="https://example.org/"><script src="a.js"></script>', target, read), '<base href="https://example.org/"><script src="a.js"></script>');
  assert.deepEqual(asked, []);
});

test("a stalled or too large file does not hold the page", { timeout: 5000 }, async () => {
  const stalled = (() => new Promise(() => {})) as unknown as typeof fetch;
  assert.match(await embedSandboxParts("<script src=a.js></script>", target, stalled, { deadlineMs: 20 }), /Could not load a\.js/);
  const { read } = folder({ "site/a.js": "0123456789" });
  assert.match(await embedSandboxParts("<script src=a.js></script>", target, read, { maxBytes: 5 }), /Could not load a\.js/);
});

test("pictures of the page go in together with its files", async () => {
  const { read } = folder({ "site/a.css": "p {}", "site/a.png": PNG });
  assert.equal(
    await embedSandboxFiles('<link rel=stylesheet href=a.css><img src="a.png">', target, read),
    `<style>p {}</style><img src="${PNG_URL}">`,
  );
});
