// Builds the OpenMuse UI into android/assets/web/.
//   node build.mjs          one build
//   node build.mjs --serve  build + watch + serve on http://localhost:5178 (mock bridge)
//   node build.mjs --rive   ship the Rive runtime even without web/assets/mascot.riv
import * as esbuild from 'esbuild';
import { copyFileSync, existsSync, mkdirSync, readdirSync, rmSync, statSync } from 'fs';
import { join } from 'path';

const out = '../android/assets/web';
const args = process.argv.slice(2);
const serve = args.includes('--serve');
const hasRiv = existsSync('assets/mascot.riv');
const withRive = hasRiv || args.includes('--rive');

// clean old outputs (but keep anything the app itself might add later)
mkdirSync(out, { recursive: true });
for (const f of ['app.js', 'app.css', 'assist.js', 'assist.css', 'index.html', 'assist.html', 'mascot-rive.js', 'rive.wasm', 'mascot.riv']) {
  rmSync(join(out, f), { force: true });
}

const common = {
  bundle: true, minify: true, sourcemap: false, format: 'iife', target: ['chrome100'],
  outdir: out, loader: { '.css': 'css', '.svg': 'text' }, logLevel: 'warning', legalComments: 'none',
  define: { __HAS_RIV__: String(hasRiv) },
};

const builds = [
  { ...common, entryPoints: { app: 'src/main.js', assist: 'src/assist.js' } },
];
// the Rive adapter is its own lazy-loaded script, so the SVG path stays tiny
if (withRive) builds.push({ ...common, entryPoints: { 'mascot-rive': 'src/rive.js' } });

function copyStatic() {
  copyFileSync('index.html', join(out, 'index.html'));
  copyFileSync('assist.html', join(out, 'assist.html'));
  if (existsSync('assets')) {
    for (const f of readdirSync('assets')) {
      if (statSync(join('assets', f)).isFile() && !f.startsWith('.')) copyFileSync(join('assets', f), join(out, f));
    }
  }
  if (withRive) copyFileSync('node_modules/@rive-app/canvas/rive.wasm', join(out, 'rive.wasm'));
}

if (serve) {
  const ctxs = await Promise.all(builds.map((b) => esbuild.context(b)));
  await Promise.all(ctxs.map((c) => c.watch()));
  copyStatic();
  const { host, port } = await ctxs[0].serve({ servedir: out, port: 5178 });
  console.log(`serving http://localhost:${port}/index.html (mock bridge)`);
} else {
  await Promise.all(builds.map((b) => esbuild.build(b)));
  copyStatic();
  const size = (f) => (existsSync(join(out, f)) ? (statSync(join(out, f)).size / 1024).toFixed(1) + ' KB' : '-');
  console.log('built →', out);
  for (const f of ['app.js', 'app.css', 'assist.js', 'assist.css', 'mascot-rive.js', 'rive.wasm']) {
    if (existsSync(join(out, f))) console.log('  ' + f.padEnd(15) + size(f));
  }
  console.log('  mascot: ' + (hasRiv ? 'Rive (assets/mascot.riv)' : 'SVG (no assets/mascot.riv)'));
}
