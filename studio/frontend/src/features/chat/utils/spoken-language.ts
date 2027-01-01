// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** Letters only one language, or nearly only one, is written with. Looked at in this order. */
const SCRIPTS: [string, RegExp][] = [
  ["ja", /[\u3040-\u30ff]/g],
  ["ko", /[\uac00-\ud7af]/g],
  ["zh", /[\u4e00-\u9fff]/g],
  ["th", /[\u0e00-\u0e7f]/g],
  ["he", /[\u0590-\u05ff]/g],
  ["hi", /[\u0900-\u097f]/g],
  ["el", /[\u0370-\u03ff]/g],
  ["fa", /[\u067e\u0686\u0698\u06af\u06cc]/g],
  ["ar", /[\u0600-\u06ff]/g],
  ["uk", /[\u0456\u0457\u0454\u0491]/gi],
  ["ru", /[\u0400-\u04ff]/g],
];

/** Small words that turn up in nearly every sentence. */
const WORDS: Record<string, string> = {
  en: "the and is are to of in it that this with for you was not have on be can i",
  de: "der die das und ist nicht ein eine ich du mit für auf den dem zu es auch sich wird sind",
  fr: "le la les des est et une un pas que dans pour vous je ce sur avec au qui sont",
  es: "el la los las es y una un no que en para con por se del lo está como más",
  it: "il la che è di un una non per con sono del della le gli si questo nel ho più",
  pt: "o a os as é e um uma não que em para com por do da se está você mais",
  nl: "de het een en is niet van ik je dat op te met voor zijn er maar ook wordt aan",
  pl: "i w nie na się to jest z że do jak o co ale po tak czy są dla przez",
  sv: "och är det att en ett som på inte jag för med av den har till om kan du var",
  tr: "ve bir bu için ile de da çok ne var değil gibi daha olarak ben sen o ama kadar mı",
  cs: "a je se na to že v s není jsem pro jako ale do tak co jsou by už nebo",
  id: "yang dan di ini itu untuk dengan tidak dari ke pada adalah saya anda akan bisa ada juga atau sudah",
  vi: "và là của không có được cho một này trong với người bạn các tôi đã những để khi thì",
};
const LISTS = Object.entries(WORDS).map(([code, words]) => [code, new Set(words.split(" "))] as const);

/** The language [text] is most likely written in; null when there is too little to tell. */
export function spokenLanguage(text: string): string | null {
  const start = text.slice(0, 4000);
  const letters = start.match(/\p{L}/gu)?.length ?? 0;
  if (letters === 0) return null;
  for (const [code, script] of SCRIPTS) {
    const found = start.match(script)?.length ?? 0;
    // Japanese, Persian and Ukrainian share most of their letters with a neighbour; a few of their own tell.
    const enough = code === "ja" || code === "fa" || code === "uk" ? 0.03 : 0.3;
    if (found / letters >= enough) return code;
  }
  // An "s" of its own is a Czech word, the one in "day's" is not.
  const words = start.toLowerCase().replace(/['\u2019]s\b/g, "").match(/[\p{L}\p{M}]+/gu) ?? [];
  let best: string | null = null;
  let most = 0;
  let second = 0;
  for (const [code, list] of LISTS) {
    const hits = words.reduce((sum, word) => sum + (list.has(word) ? 1 : 0), 0);
    if (hits > most) [best, second, most] = [code, most, hits];
    else if (hits > second) second = hits;
  }
  return most >= 2 && most > second ? best : null;
}
