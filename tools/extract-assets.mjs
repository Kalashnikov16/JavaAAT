// One-time asset export from the Next.js app into the desktop app's resources:
//  - Lucide icons used by the web UI (rendered to SVG markup)
//  - Kannada / Hindi translations and runtime text templates
//  - BBMP GeoJSON reference layers
// Run from this folder:  FLOODSENSE_WEB=~/Downloads/FloodSense2/FloodSense-Next/frontend node --import "$FLOODSENSE_WEB/node_modules/tsx/dist/esm/index.mjs" tools/extract-assets.mjs
import fs from "node:fs";
import path from "node:path";
import { createRequire } from "node:module";

const web = path.resolve(process.env.FLOODSENSE_WEB ?? "../FloodSense2/FloodSense-Next/frontend");
const out = path.resolve("src/main/resources/com/floodsense");
const require = createRequire(path.join(web, "package.json"));
const React = require("react");
const { renderToStaticMarkup } = require("react-dom/server");
const lucide = require("lucide-react");

const ICONS = "Activity ArrowDownUp ArrowRight ArrowUpRight Award Bell BellOff BellRing Bot Check CheckCircle2 CircleAlert CircleCheck CircleX CloudRain Code2 Crosshair Download Droplets ExternalLink Eye FileText Gift HelpCircle ImageIcon Info LayoutDashboard LifeBuoy Loader2 Lock Mail Map MapPin Megaphone Menu MessageSquare Monitor Moon Navigation Phone Play Plus Radio RefreshCw Route ShieldCheck ShieldQuestion Square Sun Thermometer Ticket ToggleRight Trash2 TriangleAlert Umbrella Users WifiOff Wind X ChevronDown ChevronRight LogOut Minus ChevronUp ChevronLeft Search ArrowLeft Clock Car Layers LocateFixed Star Trophy Shield Flag Upload Camera Copy Pause CircleDot Waves Footprints Building2 Siren Undo2 UserPlus LogIn Timer Zap".split(" ").filter((n) => lucide[n]);
const icons = {};
for (const name of ICONS) {
  const svg = renderToStaticMarkup(React.createElement(lucide[name]));
  icons[name] = svg.replace(/^<svg[^>]*>/, "").replace(/<\/svg>$/, "");
}
fs.writeFileSync(path.join(out, "icons.json"), JSON.stringify(icons, null, 1));

const { MESSAGES } = await import(path.join(web, "lib/i18n/index.ts"));
const { DYNAMIC_TEXT } = await import(path.join(web, "lib/i18n/dynamic.ts"));
for (const lang of ["kn", "hi"])
  fs.writeFileSync(path.join(out, "i18n", `${lang}.json`), JSON.stringify(MESSAGES[lang], null, 1));
fs.writeFileSync(path.join(out, "i18n", "templates.json"), JSON.stringify(DYNAMIC_TEXT.filter((k) => /\{\w+\}/.test(k)), null, 1));

for (const f of ["flood-prone", "low-lying", "flood-vulnerable"])
  fs.copyFileSync(path.join(web, "public/data", `${f}.geojson`), path.join(out, "data", `${f}.geojson`));
console.log(`icons: ${Object.keys(icons).length}, kn: ${Object.keys(MESSAGES.kn).length}, hi: ${Object.keys(MESSAGES.hi).length}`);
