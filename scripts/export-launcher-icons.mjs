// Regenerate Android launcher vectors after editing the approved SVG master.
// No image service, rasterization or third-party dependencies are required.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const master = 'docs/design/slim-duo-browser/icon-concept-a.svg';
const svg = fs.readFileSync(path.join(root, master), 'utf8');
if (!/viewBox="0 0 1080 1080"/.test(svg)) throw Error('Expected the approved 1080 × 1080 master viewBox.');
const paths = [...svg.matchAll(/<path\b([^>]*?)\bd="([^"]+)"([^>]*)\/?\s*>/gs)]
  .map(m => ({ attributes: m[1] + m[3], data: m[2].replace(/\s+/g, ' ').trim() }));
const tile = paths.find(p => /id="launcher-tile"/.test(p.attributes));
const marks = paths.filter(p => !/id="launcher-tile"/.test(p.attributes));
if (!tile || marks.length !== 1) throw Error('Expected one launcher tile and one expanded mark path.');
const mark = marks[0].data;
for (const data of [tile.data, mark]) if (/[^a-zA-Z0-9.,+\-\s]/.test(data)) throw Error('Unexpected path syntax.');
const header = `<?xml version="1.0" encoding="utf-8"?>
<!-- Generated from ${master}; run node scripts/export-launcher-icons.mjs. -->
`;
const vector = body => `${header}<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="48dp" android:height="48dp"
    android:viewportWidth="1080" android:viewportHeight="1080">
${body}
</vector>
`;
function save(relative, text) {
  const destination = path.join(root, 'app/src/main/res', relative);
  fs.mkdirSync(path.dirname(destination), { recursive: true });
  fs.writeFileSync(destination, text);
}
// Scale around the master center to retain its exact curves inside the adaptive safe area.
save('drawable/ic_launcher_foreground.xml', `${header}<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="1080" android:viewportHeight="1080">
    <group android:pivotX="540" android:pivotY="540" android:scaleX="0.60" android:scaleY="0.60">
        <path android:fillColor="#FFFFFFFF" android:pathData="${mark}" />
    </group>
</vector>
`);
save('mipmap-anydpi/ic_launcher.xml', vector(`    <path android:fillColor="#FF000000" android:pathData="${tile.data}" />
    <path android:fillColor="#FFFFFFFF" android:pathData="${mark}" />`));
save('mipmap-anydpi/ic_launcher_round.xml', vector(`    <path android:fillColor="#FF000000" android:pathData="M540,0 A540,540 0 1,0 540,1080 A540,540 0 1,0 540,0 Z" />
    <path android:fillColor="#FFFFFFFF" android:pathData="${mark}" />`));
for (const version of [26, 33]) {
  const adaptive = `${header}<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />${version >= 33 ? '\n    <monochrome android:drawable="@drawable/ic_launcher_foreground" />' : ''}
</adaptive-icon>
`;
  for (const name of ['ic_launcher', 'ic_launcher_round']) save(`mipmap-anydpi-v${version}/${name}.xml`, adaptive);
}
console.log('Generated legacy, adaptive and themed launcher resources from the approved SVG.');
