// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import assert from "node:assert/strict";
import { test } from "node:test";
import { registerBundlerResolver } from "./helpers/kit.ts";
import { spokenLanguage } from "../src/features/chat/utils/spoken-language.ts";
import { planTtsChunk } from "../src/features/chat/voice/tts-chunk-plan.ts";

const data = new Map<string, string>();
const localStorage = {
  getItem: (key: string) => data.get(key) ?? null,
  setItem: (key: string, value: string) => void data.set(key, value),
  removeItem: (key: string) => void data.delete(key),
};
Object.assign(globalThis, { localStorage, window: { localStorage, addEventListener: () => {} } });
registerBundlerResolver();
const { useVoiceSettingsStore } = await import("../src/features/settings/stores/voice-settings-store.ts");

test("the language of an answer is told from its small words or its letters", () => {
  const said: Record<string, string> = {
    en: "I changed one line in the cart, and all of the tests pass now.",
    de: "Ich habe eine Zeile geändert, und die Tests laufen jetzt wieder durch.",
    fr: "J'ai changé une ligne dans le panier, et tous les tests passent maintenant.",
    es: "He cambiado una línea en el carrito y ahora pasan todas las pruebas.",
    it: "Ho cambiato una riga nel carrello e ora tutti i test sono a posto.",
    pt: "Mudei uma linha no carrinho e agora todos os testes passam, não há mais erros.",
    nl: "Ik heb een regel in het mandje veranderd en nu slagen alle tests.",
    pl: "Zmieniłem jedną linię w koszyku i teraz wszystkie testy są zielone, to już działa.",
    sv: "Jag ändrade en rad i korgen och nu går alla tester igenom, det är klart.",
    tr: "Sepette bir satırı değiştirdim ve artık bütün testler geçiyor, bu kadar.",
    ru: "Я изменил одну строку в корзине, и теперь все тесты проходят.",
    uk: "Я змінив один рядок у кошику, і тепер усі тести проходять.",
    ja: "カートの一行を変更しました。すべてのテストが通ります。",
    ko: "장바구니의 한 줄을 바꿨고 이제 모든 테스트가 통과합니다.",
    zh: "我改了购物车里的一行，现在所有测试都通过了。",
    ar: "غيرت سطرا واحدا في السلة والآن تنجح كل الاختبارات.",
    hi: "मैंने एक पंक्ति बदली और अब सभी परीक्षण पास होते हैं।",
  };
  for (const [code, text] of Object.entries(said)) assert.equal(spokenLanguage(text), code, text);
  // Code words in an English sentence, and too little to tell.
  assert.equal(spokenLanguage("The file cart.py is fine, and I ran npm test on it."), "en");
  for (const text of ["", "42", "Taude", "npm run build", "A lighthouse keeper's day starts early."]) assert.equal(spokenLanguage(text), null, text);
});

test("pieces for the natural voice stay short, a long sentence stays whole", () => {
  const plan = (pending: string[], most?: number) =>
    planTtsChunk({ pending, first: false, final: true, playing: false, waitedMs: 0, most });
  const sentence = "x".repeat(90);
  assert.equal(plan([sentence, sentence, sentence]), 3);
  assert.equal(plan([sentence, sentence, sentence], 160), 1);
  assert.equal(plan(["x".repeat(400), sentence], 160), 1);
  assert.equal(plan(["x".repeat(60), "x".repeat(60), "x".repeat(60)], 160), 2);
});

test("the natural voice reads unless somebody chose another one since", () => {
  const merge = useVoiceSettingsStore.persist.getOptions().merge;
  const engine = (saved: object) => merge?.(saved, useVoiceSettingsStore.getInitialState()).ttsEngine;
  assert.equal(engine({}), "natural");
  // From before there was one: only the default.
  assert.equal(engine({ ttsEngine: "system" }), "natural");
  assert.equal(engine({ ttsEngine: "system", naturalVoice: "" }), "system");
  assert.equal(engine({ ttsEngine: "studio" }), "studio");
  assert.equal(engine({ ttsEngine: "custom" }), "custom");
});

test("only what was said after the last step is read", async () => {
  const { finalAnswerOf } = await import("../src/features/chat/voice/final-answer.ts");
  const text = (words: string) => ({ type: "text", text: words });
  const step = { type: "tool-call" };
  const messages = [
    { role: "user", content: [text("fix it")] },
    { role: "assistant", content: [text("Let me look."), step, text("Found it."), step, text("Fixed."), text("Tests pass.")] },
    { role: "assistant", content: [text("Just words."), text("More.")] },
    { role: "assistant", content: [text("Stopped here."), step] },
  ];
  assert.equal(finalAnswerOf(messages, "Let me look.\n\nFound it.\n\nFixed.\n\nTests pass."), "Fixed.\n\nTests pass.");
  for (const whole of ["Just words.\n\nMore.", "Stopped here.", "Somebody else's words", "fix it"]) {
    assert.equal(finalAnswerOf(messages, whole), null, whole);
  }
});
