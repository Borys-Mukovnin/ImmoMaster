#!/usr/bin/env node
// Splits the Pflichtenheft PDF into small markdown chapter files so agents can load
// only the part they need. Re-run whenever a new spec version arrives:
//
//   node scripts/split-spec.mjs [path/to/Pflichtenheft.pdf]
//
// Requires `pdftotext` on PATH (text extraction, raw mode keeps table rows together).
// Optional `pdftoppm` (poppler) renders figure pages to docs/spec/figures/ if they are missing;
// delete the PNGs to force re-rendering for a new spec version.
// Output: docs/spec/*.md (overwritten). Do not edit generated files by hand; record
// interpretations in docs/decisions/.

import { execFileSync } from "node:child_process";
import { existsSync, mkdirSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { basename, join, relative } from "node:path";

const ROOT = new URL("..", import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, "$1");
const PDF = process.argv[2] ?? join(ROOT, "docs/spec/Pflichtenheft_ImmoMaster_v1.0.pdf");
const OUT = join(ROOT, "docs/spec");
const FIG_DIR = join(OUT, "figures");
const PDF_REL = relative(ROOT, PDF).replaceAll("\\", "/");

// [file name, display title, line prefix that starts the section]
const SECTIONS = [
  ["00-dokumentinfo-hinweise", "Deckblatt, Rollen, 0 Hinweise zu diesem Dokument", null],
  ["01-ausgangssituation-zielsetzung", "1.1–1.3 Ausgangssituation, Zielsetzung, Konsolidierung", "1 Ausgangssituation und Zielsetzung"],
  ["01.4-fachliche-entscheidungen", "1.4 Fachliche Entscheidungen (E-xx)", "1.4 Fachliche Entscheidungen"],
  ["01.5-releases-priorisierung", "1.5 Ausbaustufen und Priorisierung (R1/R2/R3)", "1.5 Ausbaustufen und Priorisierung"],
  ["02.1-architektur-technologie-module", "2.1.1–2.1.3 Architektur, Technologien, Module", "2 Funktionale Anforderungen"],
  ["02.1.4-funktionen-masterdata", "2.1.4 Funktionen – Modul Stammdaten (masterdata)", "2.1.4 Funktionen im Detail"],
  ["02.1.4-funktionen-lease", "2.1.4 Funktionen – Modul Verträge (lease)", "Modul Verträge"],
  ["02.1.4-funktionen-ledger", "2.1.4 Funktionen – Modul Mietkonto (ledger)", "Modul Mietkonto"],
  ["02.1.4-funktionen-costs", "2.1.4 Funktionen – Modul Kosten und Heizung (costs)", "Modul Kosten und Heizung"],
  ["02.1.4-funktionen-settlement", "2.1.4 Funktionen – Modul Abrechnung (settlement)", "Modul Abrechnung"],
  ["02.1.4-funktionen-reporting", "2.1.4 Funktionen – Modul Berichte und Alerts (reporting)", "Modul Berichte und Alerts"],
  ["02.1.4-funktionen-document", "2.1.4 Funktionen – Module Dokumente/CRM (document)", "Module Dokumente/CRM"],
  ["02.1.4-funktionen-admin", "2.1.4 Funktionen – Modul Administration (admin)", "Modul Administration"],
  ["02.1.5-berechnungsregeln", "2.1.5 Berechnungsregeln der Abrechnungs-Engine (R-xx)", "2.1.5 Berechnungsregeln"],
  ["02.1.6-geschaeftsregeln", "2.1.6 Geschäfts- und Validierungsregeln (BR-xx)", "2.1.6 Geschäfts- und Validierungsregeln"],
  ["02.2-use-cases", "2.2 Anwendungsfälle (UC-xx)", "2.2 Anwendungsfälle"],
  ["02.3-datenmodell", "2.3 Datenmodell, Statusmodelle, Klassendiagramm", "2.3 Datenmodell"],
  ["02.4-abgrenzung", "2.4 Abgrenzungskriterien", "2.4 Abgrenzungskriterien"],
  ["03.1-umgebung-rollen-datenvolumen", "3.1–3.4 Einsatzumgebung, Rollen und Berechtigungen, Datenvolumen", "3 Nicht funktionale Anforderungen"],
  ["03.5-benutzerfuehrung", "3.5 Benutzerführung (UI, Masken)", "3.5 Benutzerführung"],
  ["03.6-performance-datenschutz-qualitaet", "3.6–3.8 Performance, Datenschutz/Sicherheit, Genauigkeit/Wartbarkeit", "3.6 Verarbeitungsgeschwindigkeit"],
  ["04-lebenszyklus-projektplan", "4 Lebenszyklus, Projektplan, Risiken, Organisation", "4 Lebenszyklus des Gesamtsystems"],
  ["05-schnittstellen-csv", "5 Schnittstellen, CSV-Format (S-xx)", "5 Schnittstellenübersicht"],
  ["06-lieferumfang", "6 Lieferumfang, Installation", "6 Lieferumfang"],
  ["07-abnahme-tests", "7 Abnahmekriterien, Testkonzept, Testszenarien (T-xx)", "7 Abnahmekriterien"],
  ["08-genehmigung-anhaenge-glossar", "8 Genehmigung, Anhang A–C (Rückverfolgbarkeit, Glossar, Quellen)", "8 Genehmigung"],
];

// Requirement-ID prefixes defined by the Pflichtenheft (Lastenheft IDs like M-01, US-04 are ignored).
const ID_PREFIXES = ["F", "E", "R", "BR", "UC", "NF", "S", "T", "RI"];
const ID_RE = new RegExp(`\\b(${ID_PREFIXES.join("|")})-(\\d{2,3})\\b`, "g");

const HEADER_RE = /^\s*Pflichtenheft ImmoMaster\s+Version/;
const FOOTER_RE = /^\s*Projektteam FA_24_1 · LF12(\s+Seite \d+ von \d+)?\s*$/;
const PAGE_RE = /^\s*Seite \d+ von \d+\s*$/;
const TOC_RE = /\.{6,}/;
const FIRST_CONTENT_PAGE = 5; // pages 3–4 are the table of contents

const text = execFileSync("pdftotext", ["-enc", "UTF-8", "-raw", PDF, "-"], {
  encoding: "utf8",
  maxBuffer: 64 * 1024 * 1024,
});

const lines = [];
text.split("\f").forEach((pageText, i) => {
  for (const raw of pageText.split(/\r?\n/)) {
    // Captions sometimes carry the footer's page number on the same line
    const line = raw.replace(/\s+Seite \d+ von \d+\s*$/, "").replace(/\s+$/, "");
    if (HEADER_RE.test(line) || FOOTER_RE.test(line) || PAGE_RE.test(line) || TOC_RE.test(line)) continue;
    lines.push({ page: i + 1, text: line });
  }
});

// Locate section starts sequentially.
const starts = [0];
let cursor = 0;
for (const [file, , prefix] of SECTIONS.slice(1)) {
  const idx = lines.findIndex(
    (l, i) => i > cursor && l.page >= FIRST_CONTENT_PAGE && l.text.trim().startsWith(prefix),
  );
  if (idx < 0) throw new Error(`Section start not found for ${file}: "${prefix}"`);
  starts.push(idx);
  cursor = idx;
}

// Figures: caption → page; rendered PNG if available (or renderable with pdftoppm).
const figures = [];
for (const l of lines) {
  const m = l.text.match(/^Abbildung (\d+): (.+)$/);
  if (m && !figures.some((f) => f.n === Number(m[1]))) {
    figures.push({ n: Number(m[1]), caption: m[2].trim(), page: l.page });
  }
}
const figName = (f) => `fig-${String(f.n).padStart(2, "0")}-p${f.page}`;
mkdirSync(FIG_DIR, { recursive: true });
let canRender = true;
for (const f of figures) {
  const png = join(FIG_DIR, `${figName(f)}.png`);
  if (existsSync(png) || !canRender) continue;
  try {
    execFileSync("pdftoppm", ["-png", "-r", "144", "-f", `${f.page}`, "-l", `${f.page}`, "-singlefile", PDF, png.slice(0, -4)]);
  } catch {
    canRender = false;
    console.warn("Note: pdftoppm not available, so missing figure PNGs were not rendered.");
  }
}
for (const f of figures) f.png = existsSync(join(FIG_DIR, `${figName(f)}.png`)) ? `figures/${figName(f)}.png` : null;
const figLink = (f) => (f.png ? `[Abbildung ${f.n}](${f.png})` : `Abbildung ${f.n} (PDF p. ${f.page}, not rendered)`);

for (const f of readdirSync(OUT)) {
  if (/^\d\d.*\.md$/.test(f)) rmSync(join(OUT, f));
}

const idToFiles = new Map();
const chapterRows = [];

SECTIONS.forEach(([file, title], s) => {
  const chunk = lines.slice(starts[s], starts[s + 1] ?? lines.length);
  const pages = [...new Set(chunk.filter((l) => l.text.trim()).map((l) => l.page))];
  const pageRange = pages.length > 1 ? `${pages[0]}–${pages.at(-1)}` : `${pages[0]}`;
  const body = chunk
    .map((l) => l.text)
    .join("\n")
    .replace(/\n{3,}/g, "\n\n")
    .trim();

  const ids = new Set();
  for (const m of body.matchAll(ID_RE)) ids.add(m[0]);
  for (const id of ids) {
    if (!idToFiles.has(id)) idToFiles.set(id, []);
    idToFiles.get(id).push(file);
  }
  const chapterFigures = figures.filter((f) => chunk.some((l) => l.text.startsWith(`Abbildung ${f.n}:`)));
  for (const f of chapterFigures) f.file = file;
  chapterRows.push(`| [${file}.md](${file}.md) | ${title} | ${pageRange} |`);

  const figLine = chapterFigures.length
    ? `\n> **Figures in this chapter:** ${chapterFigures.map((f) => `${figLink(f)} (${f.caption})`).join(" · ")}`
    : "";

  writeFileSync(
    join(OUT, `${file}.md`),
    `# ${title}

> **Source:** Pflichtenheft ImmoMaster v1.0, PDF pages ${pageRange} (\`${PDF_REL}\`).
> Auto-generated by \`scripts/split-spec.mjs\`. **Do not edit by hand.**
> Tables are plain text: each row starts with its ID (F-xx, E-xx, R-xx …); long cells continue on the
> following lines, and the release/source columns follow the description.
> German term → code name: [docs/glossary.md](../glossary.md).${figLine}

\`\`\`text
${body}
\`\`\`
`,
  );
});

const sortId = (a, b) => {
  const [pa, na] = a.split("-");
  const [pb, nb] = b.split("-");
  return ID_PREFIXES.indexOf(pa) - ID_PREFIXES.indexOf(pb) || Number(na) - Number(nb);
};
const idLines = [...idToFiles.keys()]
  .sort(sortId)
  .map((id) => `- **${id}**: ${idToFiles.get(id).map((f) => `[${f}](${f}.md)`).join(", ")}`);

const figureRows = figures
  .sort((a, b) => a.n - b.n)
  .map((f) => `| ${f.n} | ${f.caption} | ${f.png ? `[${figName(f)}.png](${f.png})` : "–"} | ${f.page} | ${f.file ? `[${f.file}](${f.file}.md)` : ""} |`);

writeFileSync(
  join(OUT, "00-INDEX.md"),
  `# Spec index: Pflichtenheft ImmoMaster v1.0

Auto-generated by \`scripts/split-spec.mjs\` from \`${PDF_REL}\`. **Do not edit by hand.**

**How to use:** find the requirement ID below (\`grep -n "F-22" docs/spec/00-INDEX.md\`) and open only the listed
chapter file(s). The first file listed for an ID is usually where it is defined; later files reference it.
Tables are plain text, with each row starting with its ID. Diagrams and UI mockups exist only as images, so
open the PNG under [figures/](figures/) (any agent that can read images; the UI mockups are binding per 3.5).
Need a single page as text? \`pdftotext -enc UTF-8 -raw -f <page> -l <page> ${PDF_REL} -\`

## ID prefixes

| Prefix | Meaning |
|---|---|
| F-xx | Function (functional requirement), grouped by module in 2.1.4 |
| E-xx | Domain decision on an open point (1.4) |
| R-xx | Calculation rule of the settlement engine (2.1.5) |
| BR-xx | Business/validation rule (2.1.6) |
| UC-xx | Use case (2.2) |
| NF-xx | Non-functional requirement (3.x) |
| S-xx | Interface (5) |
| T-xx | Acceptance test scenario (7.3) |
| RI-xx | Project risk (4.5) |

## Chapters

| File | Content | PDF pages |
|---|---|---|
${chapterRows.join("\n")}

## Figures (images of the PDF pages)

| # | Caption | Image | PDF page | Chapter |
|---|---|---|---|---|
${figureRows.join("\n")}

## Requirement ID → chapter files

${idLines.join("\n")}
`,
);

console.log(`Wrote ${SECTIONS.length} chapters + 00-INDEX.md to ${relative(ROOT, OUT) || OUT}`);
console.log(`${idToFiles.size} requirement IDs indexed, ${figures.length} figures (${figures.filter((f) => f.png).length} with image).`);
console.log(`Source PDF: ${basename(PDF)}`);
